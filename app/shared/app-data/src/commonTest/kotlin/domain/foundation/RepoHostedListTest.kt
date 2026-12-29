/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.data.models.preference.EndpointUrls
import me.him188.ani.app.data.models.preference.RepoHostedListCache
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.utils.ktor.asScopedHttpClient
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 仓库维护的清单: 各份清单合在一份文件里一份一节, 文件按入口顺序取, 取到后每份清单拿自己那一节逐条归一化, 取不到或没有这一节用存下的或内置的.
 */
class RepoHostedListTest {
    private class MemorySettings<T>(initial: T) : Settings<T> {
        val state = MutableStateFlow(initial)
        override val flow: Flow<T> get() = state
        override suspend fun set(value: T) {
            state.value = value
        }
    }

    private val hostsBundled = listOf("https://images.tmdb.org", "https://image.tmdb.org")

    private class Harness(
        scheduler: TestCoroutineScheduler,
        /** 文件的作用域; 默认是已取消的, 建出来时的自动检查不会跑, 由用例自己触发. */
        scope: CoroutineScope = CoroutineScope(Job().apply { cancel() }),
        sectioned: Boolean = true,
    ) {
        /** 按地址给响应体; 返回 `null` = 连不上. */
        var bodies: (url: String) -> String? = { null }

        /** 这些地址连接一直挂着, 不回也不断. */
        var hanging: (url: String) -> Boolean = { false }

        /** 接口说的文件的提交号; `null` = 接口连不上, 走分支地址直接取. */
        var version: String? = null

        /** 下载文件的请求 (不含问接口的). */
        val requested = mutableListOf<String>()

        // 引擎跑在测试调度器上: 请求与超时走同一个虚拟时钟 (默认的 IO 线程上回响应时, 测试调度器以为没事可做, 直接把时间拨过超时)
        private val client = HttpClient(MockEngine) {
            engine {
                dispatcher = StandardTestDispatcher(scheduler)
                addHandler { request ->
                    val url = request.url.toString()
                    if (request.url.host == "api.github.com") {
                        val sha = version ?: throw IOException("blocked")
                        return@addHandler if ("/search/" in url) respond("""{"items": []}""") else respond("""[{"sha": "$sha"}]""")
                    }
                    requested += url
                    if (hanging(url)) awaitCancellation()
                    respond(bodies(url) ?: throw IOException("blocked"), HttpStatusCode.OK)
                }
            }
        }

        private val updates = RepoFileUpdates(listOf("owner/repo"), { client.asScopedHttpClient() })

        val file = if (sectioned) {
            RepoHostedListFile.endpoints(updates, scope = scope, repository = { "owner/repo" })
        } else {
            RepoHostedListFile("report-endpoints.json", sectioned = false, updates = updates, scope = scope, repository = { "owner/repo" }, branch = "main")
        }

        fun list(
            name: String,
            field: String,
            bundled: List<String>,
            cached: RepoHostedListCache = RepoHostedListCache(),
        ): Pair<RepoHostedList, MemorySettings<RepoHostedListCache>> {
            val cache = MemorySettings(cached)
            return RepoHostedList(RepoHostedList.Spec(name, field, bundled, EndpointUrls::normalizeBaseUrl), cache, file) to cache
        }
    }

    /** 刚从分支地址直接取的. */
    private fun fresh() = RepoFileStamp(source = "https://cdn.example.com/endpoints.json", etag = "\"v1\"", checkedAt = currentTimeMillis())

    private fun Harness.hosts(cached: RepoHostedListCache = RepoHostedListCache()) = list("tmdb-image-hosts", "hosts", hostsBundled, cached).first

    @Test
    fun `uses the bundled list until one is fetched`() = runTest {
        val harness = Harness(testScheduler)
        assertEquals(hostsBundled, harness.hosts().entries.first())
    }

    @Test
    fun `normalizes its section and drops what it cannot read or repeats`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts()
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["images.tmdb.org", "https://images.tmdb.org/", "not a url", 3, "img.example.com/tmdb"]}}""" }
        list.refreshIfStale()
        assertEquals(listOf("https://images.tmdb.org", "https://img.example.com/tmdb"), list.entries.first())
    }

    @Test
    fun `tries the sources in order - the lists branch file on jsDelivr first and raw last`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts()
        harness.bodies = { url -> if ("raw.githubusercontent.com" in url) """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}}""" else null }
        list.refreshIfStale()
        assertEquals(
            listOf(
                "https://testingcf.jsdelivr.net/gh/owner/repo@lists/endpoints.json",
                "https://gcore.jsdelivr.net/gh/owner/repo@lists/endpoints.json",
                "https://cdn.jsdelivr.net/gh/owner/repo@lists/endpoints.json",
                "https://raw.githubusercontent.com/owner/repo/lists/endpoints.json",
            ),
            harness.requested,
        )
        assertEquals(listOf("https://img.example.com"), list.entries.first())
    }

    @Test
    fun `skips a source whose content holds none of the lists`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts()
        harness.bodies = { url ->
            when {
                "testingcf" in url -> "<html>404</html>"
                "gcore" in url -> """{"bangumi-mirrors": {"mirrors": ["x.com"]}}"""
                else -> """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}}"""
            }
        }
        list.refreshIfStale()
        assertEquals(3, harness.requested.size)
        assertEquals(listOf("https://img.example.com"), list.entries.first())
    }

    @Test
    fun `moves on when a source hangs`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts()
        harness.hanging = { "testingcf" in it }
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}}""" }
        list.refreshIfStale()
        assertEquals(2, harness.requested.size)
        assertEquals(listOf("https://img.example.com"), list.entries.first())
    }

    @Test
    fun `keeps the stored list when every source is down`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts(RepoHostedListCache(listOf("https://img.example.com"), updatedAt = 1))
        list.refreshIfStale()
        assertEquals(4, harness.requested.size)
        assertEquals(listOf("https://img.example.com"), list.entries.first())
    }

    @Test
    fun `does not fetch while the stored list is fresh`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts(RepoHostedListCache(listOf("https://img.example.com"), updatedAt = currentTimeMillis(), stamp = fresh()))
        list.refreshIfStale()
        assertTrue(harness.requested.isEmpty())
    }

    @Test
    fun `a file that did not change confirms its lists without a download`() = runTest {
        val harness = Harness(testScheduler)
        harness.version = "c1"
        val list = harness.hosts(RepoHostedListCache(listOf("https://img.example.com"), updatedAt = 1, stamp = RepoFileStamp(commit = "c1", checkedAt = 1)))
        list.refreshIfStale()
        assertTrue(harness.requested.isEmpty())
        assertEquals(listOf("https://img.example.com"), list.entries.first())
        assertNotNull(list.state().confirmedAt)
    }

    @Test
    fun `a new version of the file is taken by its commit`() = runTest {
        val harness = Harness(testScheduler)
        harness.version = "c2"
        val list = harness.hosts(RepoHostedListCache(listOf("https://old.example.com"), updatedAt = 1, stamp = RepoFileStamp(commit = "c1", checkedAt = 1)))
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}}""" }
        list.refreshIfStale()
        assertEquals(listOf("https://testingcf.jsdelivr.net/gh/owner/repo@c2/endpoints.json"), harness.requested)
        assertEquals(listOf("https://img.example.com"), list.entries.first())
    }

    @Test
    fun `a list created after an unchanged file was confirmed still gets its section`() = runTest {
        val harness = Harness(testScheduler, scope = backgroundScope)
        harness.version = "c1"
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}, "github-download-mirrors": {"mirrors": ["gh.example.com"]}}""" }
        harness.hosts(RepoHostedListCache(listOf("https://img.example.com"), updatedAt = 1, stamp = RepoFileStamp(commit = "c1", checkedAt = 1)))
        runCurrent()
        assertTrue(harness.requested.isEmpty())

        val (mirrors, _) = harness.list("github-download-mirrors", "mirrors", emptyList())
        runCurrent()
        assertEquals(1, harness.requested.size)
        assertEquals(listOf("https://gh.example.com"), mirrors.entries.first())
    }

    @Test
    fun `fetches when the stored list has no entries however new it is`() = runTest {
        // 旧格式的缓存解出来就是这样: 条目字段名对不上, 只剩时间
        val harness = Harness(testScheduler)
        val list = harness.hosts(RepoHostedListCache(emptyList(), updatedAt = currentTimeMillis()))
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}}""" }
        list.refreshIfStale()
        assertEquals(listOf("https://img.example.com"), list.entries.first())
    }

    @Test
    fun `one fetch of the file serves every list in it`() = runTest {
        val harness = Harness(testScheduler)
        val (hosts, _) = harness.list("tmdb-image-hosts", "hosts", hostsBundled)
        val (mirrors, _) = harness.list("github-download-mirrors", "mirrors", emptyList())
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}, "github-download-mirrors": {"mirrors": ["gh.example.com"]}}""" }
        hosts.refreshIfStale()
        assertEquals(1, harness.requested.size)
        assertEquals(listOf("https://img.example.com"), hosts.entries.first())
        assertEquals(listOf("https://gh.example.com"), mirrors.entries.first())
        // 两份都存下了, 不用再取
        mirrors.refreshIfStale()
        assertEquals(1, harness.requested.size)
    }

    @Test
    fun `a list missing from the file keeps what it had while the others update`() = runTest {
        val harness = Harness(testScheduler)
        val (hosts, _) = harness.list("tmdb-image-hosts", "hosts", hostsBundled, RepoHostedListCache(listOf("https://old.example.com"), updatedAt = 1))
        val (mirrors, _) = harness.list("github-download-mirrors", "mirrors", emptyList(), RepoHostedListCache(listOf("https://gh-old.example.com"), updatedAt = 1))
        harness.bodies = { """{"github-download-mirrors": {"mirrors": ["gh.example.com"]}}""" }
        assertFalse(hosts.refreshNow())
        assertEquals(listOf("https://old.example.com"), hosts.entries.first())
        assertEquals(listOf("https://gh.example.com"), mirrors.entries.first())
    }

    @Test
    fun `a list created after the file was fetched gets its section without another request`() = runTest {
        val harness = Harness(testScheduler, scope = backgroundScope)
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}, "github-download-mirrors": {"mirrors": ["gh.example.com"]}}""" }
        val (hosts, _) = harness.list("tmdb-image-hosts", "hosts", hostsBundled)
        runCurrent()
        assertEquals(listOf("https://img.example.com"), hosts.entries.first())
        val requests = harness.requested.size

        val (mirrors, _) = harness.list("github-download-mirrors", "mirrors", emptyList())
        runCurrent()
        assertEquals(listOf("https://gh.example.com"), mirrors.entries.first())
        assertEquals(requests, harness.requested.size)
    }

    @Test
    fun `lists stored from different versions of the file are fetched together again`() = runTest {
        val harness = Harness(testScheduler)
        harness.version = "c2"
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}, "github-download-mirrors": {"mirrors": ["gh.example.com"]}}""" }
        val (hosts, _) = harness.list("tmdb-image-hosts", "hosts", hostsBundled, RepoHostedListCache(listOf("https://img.example.com"), updatedAt = 1, stamp = RepoFileStamp(commit = "c2", checkedAt = 1)))
        val (mirrors, _) = harness.list("github-download-mirrors", "mirrors", emptyList(), RepoHostedListCache(listOf("https://old.example.com"), updatedAt = 1, stamp = RepoFileStamp(commit = "c1", checkedAt = 1)))
        hosts.refreshIfStale()
        assertEquals(1, harness.requested.size)
        assertEquals(listOf("https://gh.example.com"), mirrors.entries.first())
    }

    @Test
    fun `refreshNow fetches even when the list is fresh and the state tells it was accepted`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts(RepoHostedListCache(listOf("https://old.example.com"), updatedAt = currentTimeMillis(), stamp = fresh()))
        harness.bodies = { """{"tmdb-image-hosts": {"hosts": ["img.example.com"]}}""" }
        list.refreshIfStale()
        assertEquals(emptyList(), harness.requested)
        assertNull(list.state().confirmedAt)

        assertTrue(list.refreshNow())
        assertEquals(listOf("https://img.example.com"), list.entries.first())
        val state = list.state()
        assertEquals("tmdb-image-hosts", state.name)
        assertEquals(1, state.entries)
        assertFalse(state.bundled)
        assertNotNull(state.confirmedAt)
    }

    @Test
    fun `refreshNow returns false when every source is down and the state shows the bundled list`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts()
        assertFalse(list.refreshNow())
        val state = list.state()
        assertTrue(state.bundled)
        assertEquals(hostsBundled.size, state.entries)
        assertNull(state.updatedAgoMillis)
        assertNull(state.confirmedAt)
    }

    @Test
    fun `a file that is not sectioned is a single list`() = runTest {
        val harness = Harness(testScheduler, sectioned = false)
        val (list, _) = harness.list("report-endpoints", "endpoints", emptyList())
        harness.bodies = { """{"endpoints": ["https://report.example.com/"]}""" }
        list.refreshIfStale()
        assertEquals("https://testingcf.jsdelivr.net/gh/owner/repo@main/report-endpoints.json", harness.requested.first())
        assertEquals(listOf("https://report.example.com"), list.entries.first())
    }

    @Test
    fun `created lists are registered for the network check`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.hosts()
        assertTrue(RepoHostedList.created.any { it === list })
    }
}
