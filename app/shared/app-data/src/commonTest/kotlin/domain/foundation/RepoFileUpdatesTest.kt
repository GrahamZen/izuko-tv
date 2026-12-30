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
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** 仓库里的文件先问版本号再下 ([RepoFileUpdates], [RepoFileSync]). */
class RepoFileUpdatesTest {
    /** 假的 GitHub 与 CDN, 时钟由用例拨. */
    private class Harness(scheduler: TestCoroutineScheduler) {
        var now = 1_800_000_000_000L

        /** 仓库 → 最后推送的时间. */
        val pushes = mutableMapOf("owner/tables" to "p1", "owner/lists" to "p1")

        /** `仓库/分支/路径` → 最后一次改动的提交号. */
        val versions = mutableMapOf<String, String>()

        /** 应用到过几次前台. */
        var visits = 0

        /** 接口通不通. */
        var api = true

        /** 下载镜像 (清单的顺序) → 怎么代问接口: null = 连不上, 否则由它决定给什么. */
        val mirrors = linkedMapOf<String, ((answer: String) -> String)?>()
        val mirrorCalls = mutableListOf<String>()

        /** 按下载地址给内容; null = 连不上. */
        var contents: (url: String) -> String? = { "content of $it" }
        var etag: String? = null

        val apiCalls = mutableListOf<String>()
        val downloads = mutableListOf<String>()
        val etagsSent = mutableListOf<String?>()

        /** GitHub 接口的回应; null = 404. */
        private fun answer(url: Url): String? {
            if ("/search/" in url.encodedPath) {
                return """{"incomplete_results": false, "items": [${pushes.entries.joinToString { """{"full_name": "${it.key}", "pushed_at": "${it.value}", "size": 1}""" }}]}"""
            }
            val repository = url.encodedPath.removePrefix("/repos/").removeSuffix("/commits")
            return versions["$repository/${url.parameters["sha"]}/${url.parameters["path"]}"]?.let { """[{"sha": "$it", "commit": {}}]""" }
        }

        // 引擎跑在测试调度器上: 请求与超时走同一个虚拟时钟
        private val http = HttpClient(MockEngine) {
            engine {
                dispatcher = StandardTestDispatcher(scheduler)
                addHandler { request ->
                    val url = request.url.toString()
                    val mirror = mirrors.keys.firstOrNull { url.startsWith("$it/") }
                    if (mirror != null) {
                        mirrorCalls += url
                        val relay = mirrors[mirror] ?: throw IOException("blocked")
                        respond(relay(answer(Url(url.removePrefix("$mirror/"))) ?: "null"))
                    } else if (request.url.host == "api.github.com") {
                        apiCalls += url
                        if (!api) throw IOException("blocked")
                        val answer = answer(request.url)
                        if (answer == null) respond("""{"message": "Not Found"}""", HttpStatusCode.NotFound) else respond(answer)
                    } else {
                        downloads += url
                        etagsSent += request.headers[HttpHeaders.IfNoneMatch]
                        val content = contents(url) ?: throw IOException("blocked")
                        val tag = etag
                        if (tag != null && request.headers[HttpHeaders.IfNoneMatch] == tag) respond("", HttpStatusCode.NotModified)
                        else respond(content, HttpStatusCode.OK, if (tag != null) headersOf(HttpHeaders.ETag, tag) else headersOf())
                    }
                }
            }
        }

        val updates = RepoFileUpdates(listOf("owner/tables", "owner/lists"), { http.asScopedHttpClient() }, { url -> mirrors.keys.map { "$it/$url" } }, clock = { now }, foregroundVisits = { visits })

        fun advance(duration: Duration) {
            now += duration.inWholeMilliseconds
        }

        inner class File(repository: String, path: String, branch: String, var stamp: RepoFileStamp?, fallbackPath: String? = null, directEvery: Duration = 24.hours, viaMirrors: Boolean = true) {
            var content: String? = stamp?.let { "stored" }
            var writes = 0
            var accepts: (String) -> Boolean = { true }

            val sync = RepoFileSync(
                name = path,
                file = { RepoFile(repository, path, branch, viaMirrors) },
                updates = updates,
                // 已经取消的作用域: 建出来时的自动检查不会跑, 由用例自己触发
                scope = CoroutineScope(Job().apply { cancel() }),
                directEvery = directEvery,
                fallbackPath = fallbackPath,
                held = { stamp },
                accept = { candidate -> candidate.bytes.decodeToString().also { if (!accepts(it)) RemoteFetch.reject("bad") } },
                store = { value, newStamp ->
                    writes++
                    if (value != null) content = value
                    stamp = newStamp
                },
            )
        }

        fun known(commit: String, pushedAt: String = "p1") = RepoFileStamp(commit = commit, pushedAt = pushedAt, checkedAt = now)
    }

    @Test
    fun `while nothing was pushed one search answers for every file`() = runTest {
        val harness = Harness(testScheduler)
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        val list = harness.File("owner/lists", "b.json", "lists", harness.known("c2"))
        assertTrue(table.sync.refreshIfStale())
        assertTrue(list.sync.refreshIfStale())
        assertEquals(listOf("https://api.github.com/search/repositories?q=repo:owner/tables+repo:owner/lists+fork:true"), harness.apiCalls)
        assertEquals(emptyList(), harness.downloads)
        assertEquals(0, table.writes + list.writes)
    }

    @Test
    fun `asks again only after an hour`() = runTest {
        val harness = Harness(testScheduler)
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        assertTrue(table.sync.refreshIfStale())
        harness.advance(59.minutes)
        assertFalse(table.sync.refreshIfStale())
        assertEquals(1, harness.apiCalls.size)
        harness.advance(1.minutes)
        assertTrue(table.sync.refreshIfStale())
        assertEquals(2, harness.apiCalls.size)
    }

    @Test
    fun `a push that did not touch the file only asks for its version`() = runTest {
        val harness = Harness(testScheduler)
        val list = harness.File("owner/lists", "b.json", "lists", harness.known("c2"))
        harness.pushes["owner/lists"] = "p2"
        harness.versions["owner/lists/lists/b.json"] = "c2"
        harness.versions["owner/lists/main/b.json"] = "other"
        assertTrue(list.sync.refreshIfStale())
        assertEquals("https://api.github.com/repos/owner/lists/commits?sha=lists&path=b.json&per_page=1", harness.apiCalls.last())
        assertEquals(emptyList(), harness.downloads)
        assertEquals("stored", list.content)
        assertEquals(harness.known("c2", pushedAt = "p2"), list.stamp)
        // 记下了新的推送时间: 下次一个搜索请求就够
        harness.advance(1.hours)
        assertTrue(list.sync.refreshIfStale())
        assertEquals(3, harness.apiCalls.size)
    }

    @Test
    fun `a new version is downloaded by its commit`() = runTest {
        val harness = Harness(testScheduler)
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        harness.pushes["owner/tables"] = "p2"
        harness.versions["owner/tables/main/a.tsv"] = "c9"
        assertTrue(table.sync.refreshIfStale())
        assertEquals(listOf("https://testingcf.jsdelivr.net/gh/owner/tables@c9/a.tsv"), harness.downloads)
        assertEquals("content of https://testingcf.jsdelivr.net/gh/owner/tables@c9/a.tsv", table.content)
        assertEquals(harness.known("c9", pushedAt = "p2"), table.stamp)
    }

    @Test
    fun `without a local copy the version is asked right away and the file downloaded`() = runTest {
        val harness = Harness(testScheduler)
        val table = harness.File("owner/tables", "a.tsv", "main", stamp = null)
        harness.versions["owner/tables/main/a.tsv"] = "c1"
        assertTrue(table.sync.refreshIfStale())
        assertEquals(1, harness.apiCalls.size)
        assertEquals("c1", table.stamp?.commit)
        assertEquals(1, harness.downloads.size)
    }

    @Test
    fun `the version is asked once a day even without pushes`() = runTest {
        val harness = Harness(testScheduler)
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        harness.versions["owner/tables/main/a.tsv"] = "c2"
        harness.advance(23.hours)
        assertTrue(table.sync.refreshIfStale())
        assertEquals("c1", table.stamp?.commit)
        harness.advance(1.hours)
        assertTrue(table.sync.refreshIfStale())
        assertEquals("c2", table.stamp?.commit)
    }

    @Test
    fun `a repository missing from the search is asked for the file version`() = runTest {
        val harness = Harness(testScheduler)
        harness.pushes.remove("owner/tables")
        harness.versions["owner/tables/main/a.tsv"] = "c1"
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        assertTrue(table.sync.refreshIfStale())
        assertEquals(2, harness.apiCalls.size)
        assertEquals(emptyList(), harness.downloads)
    }

    @Test
    fun `without the API a copy from the branch address is asked again with its ETag once a day`() = runTest {
        val harness = Harness(testScheduler)
        harness.api = false
        harness.etag = "\"v1\""
        val source = "https://testingcf.jsdelivr.net/gh/owner/tables@main/a.tsv"
        val table = harness.File("owner/tables", "a.tsv", "main", RepoFileStamp(source = source, etag = "\"v1\"", checkedAt = harness.now))
        harness.advance(23.hours)
        assertFalse(table.sync.refreshIfStale())
        assertEquals(emptyList(), harness.downloads)
        harness.advance(1.hours)
        assertTrue(table.sync.refreshIfStale())
        assertEquals(listOf(source), harness.downloads)
        assertEquals(listOf<String?>("\"v1\""), harness.etagsSent)
        assertEquals("stored", table.content)
        assertEquals(harness.now, table.stamp?.checkedAt)
    }

    @Test
    fun `without the API a copy known by its version stays for a day even when refreshed by hand`() = runTest {
        val harness = Harness(testScheduler)
        harness.api = false
        val config = harness.File("owner/lists", "b.txt", "lists", harness.known("c1"), directEvery = 1.hours)
        harness.advance(2.hours)
        assertFalse(config.sync.refreshIfStale())
        assertFalse(config.sync.refreshNow())
        assertEquals(emptyList(), harness.downloads)
        harness.advance(22.hours)
        assertTrue(config.sync.refreshIfStale())
        assertEquals(listOf("https://testingcf.jsdelivr.net/gh/owner/lists@lists/b.txt"), harness.downloads)
        assertNull(config.stamp?.commit)
        // 之后按这份文件自己的间隔直接问
        harness.advance(1.hours)
        assertTrue(config.sync.refreshIfStale())
        assertEquals(2, harness.downloads.size)
    }

    @Test
    fun `after the API failed no file asks it for a while`() = runTest {
        val harness = Harness(testScheduler)
        harness.api = false
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        val list = harness.File("owner/lists", "b.json", "lists", harness.known("c2"))
        assertFalse(table.sync.refreshIfStale())
        assertFalse(list.sync.refreshIfStale())
        assertEquals(1, harness.apiCalls.size)
        harness.api = true
        harness.advance(20.minutes)
        assertTrue(table.sync.refreshIfStale())
        assertTrue(list.sync.refreshIfStale())
        assertEquals(2, harness.apiCalls.size)
    }

    @Test
    fun `without the API the mirrors are asked one by one`() = runTest {
        val harness = Harness(testScheduler)
        harness.api = false
        harness.mirrors["https://m1.test"] = null // 连不上
        harness.mirrors["https://m2.test"] = { "<html>are you a robot</html>" }
        harness.mirrors["https://m3.test"] = { it }
        harness.pushes["owner/tables"] = "p2"
        harness.versions["owner/tables/main/a.tsv"] = "c3"
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        assertTrue(table.sync.refreshIfStale())
        assertEquals("c3", table.stamp?.commit)
        assertTrue("c3/" in harness.downloads.single())
        // 查推送时三个都试了, 接着问版本号从刚才成的那个试起, 也没有再去直连
        assertEquals(listOf("m1.test", "m2.test", "m3.test", "m3.test"), harness.mirrorCalls.map { Url(it).host })
        assertEquals(1, harness.apiCalls.size)

        harness.advance(1.hours)
        harness.api = true
        assertTrue(table.sync.refreshIfStale())
        assertEquals(4, harness.mirrorCalls.size) // 直连通了就不经镜像
    }

    @Test
    fun `address lists do not take a version from a mirror`() = runTest {
        val harness = Harness(testScheduler)
        harness.api = false
        harness.mirrors["https://m1.test"] = { it }
        harness.pushes["owner/lists"] = "p2"
        harness.pushes["owner/tables"] = "p2"
        harness.versions["owner/lists/lists/b.json"] = "c4"
        harness.versions["owner/tables/main/a.tsv"] = "c3"
        val list = harness.File("owner/lists", "b.json", "lists", harness.known("c2"), viaMirrors = false)
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        assertFalse(list.sync.refreshIfStale())
        assertEquals("c2", list.stamp?.commit)
        assertTrue(table.sync.refreshIfStale())
        assertEquals("c3", table.stamp?.commit)
        assertTrue(harness.mirrorCalls.none { "b.json" in it })
    }

    @Test
    fun `a mirror answer that is no commit id is not used`() = runTest {
        val harness = Harness(testScheduler)
        harness.api = false
        harness.mirrors["https://m1.test"] = { it.replace("c3", "c3/../../../someone/else@main") }
        harness.pushes["owner/tables"] = "p2"
        harness.versions["owner/tables/main/a.tsv"] = "c3"
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        assertFalse(table.sync.refreshIfStale())
        assertEquals("c1", table.stamp?.commit)
        assertEquals(emptyList(), harness.downloads)
    }

    @Test
    fun `an older push time from the cache of a mirror counts as no push`() = runTest {
        val harness = Harness(testScheduler)
        harness.api = false
        harness.mirrors["https://m1.test"] = { it }
        harness.versions["owner/tables/main/a.tsv"] = "c1"
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c3", pushedAt = "p2"))
        assertTrue(table.sync.refreshIfStale())
        assertEquals("c3", table.stamp?.commit)
        assertEquals(1, harness.mirrorCalls.size)
    }

    @Test
    fun `without a local copy the branch address is used rather than waiting for the mirrors`() = runTest {
        val harness = Harness(testScheduler)
        harness.api = false
        harness.mirrors["https://m1.test"] = { it }
        harness.versions["owner/tables/main/a.tsv"] = "c3"
        val table = harness.File("owner/tables", "a.tsv", "main", null)
        assertTrue(table.sync.refreshIfStale())
        assertEquals(emptyList(), harness.mirrorCalls)
        assertTrue("@main/" in harness.downloads.single())

        harness.advance(1.hours) // 有了一份, 之后照常经镜像问, 换成有版本号的
        assertTrue(table.sync.refreshIfStale())
        assertEquals("c3", table.stamp?.commit)
    }

    @Test
    fun `coming to the foreground asks again even right after a failure`() = runTest {
        val harness = Harness(testScheduler)
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        val list = harness.File("owner/lists", "b.json", "lists", harness.known("c2"))
        harness.api = false // 休眠时被系统拉起来, 没有网
        assertFalse(table.sync.refreshIfStale())
        assertFalse(list.sync.refreshIfStale())
        assertEquals(1, harness.apiCalls.size)

        harness.visits++
        assertFalse(table.sync.refreshIfStale())
        assertFalse(list.sync.refreshIfStale())
        assertEquals(2, harness.apiCalls.size) // 还是没有网: 几份文件仍只问一次, 这次到前台期间不再问
        assertFalse(table.sync.refreshIfStale())
        assertEquals(2, harness.apiCalls.size)

        harness.visits++
        harness.api = true
        harness.pushes["owner/tables"] = "p2"
        harness.versions["owner/tables/main/a.tsv"] = "c3"
        assertTrue(table.sync.refreshIfStale())
        assertTrue(list.sync.refreshIfStale())
        assertEquals("c3", table.stamp?.commit)
    }

    @Test
    fun `a file removed from the repository does not stop the others from asking`() = runTest {
        val harness = Harness(testScheduler)
        harness.contents = { null }
        val removed = harness.File("owner/tables", "gone.tsv", "wiki", stamp = null)
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        assertFalse(removed.sync.refreshIfStale())
        assertTrue(table.sync.refreshIfStale())
        assertEquals(2, harness.apiCalls.size)
    }

    @Test
    fun `a failed download is tried again later and keeps the stored copy`() = runTest {
        val harness = Harness(testScheduler)
        harness.versions["owner/tables/main/a.tsv"] = "c2"
        harness.pushes["owner/tables"] = "p2"
        harness.contents = { null }
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        assertFalse(table.sync.refreshIfStale())
        assertEquals(4, harness.downloads.size)
        assertEquals("stored", table.content)
        harness.contents = { "new" }
        assertFalse(table.sync.refreshIfStale())
        assertEquals(4, harness.downloads.size)
        harness.advance(20.minutes)
        assertTrue(table.sync.refreshIfStale())
        assertEquals("new", table.content)
    }

    @Test
    fun `a version whose content is rejected is not downloaded again until a newer one`() = runTest {
        val harness = Harness(testScheduler)
        harness.versions["owner/tables/main/a.tsv"] = "c2"
        harness.pushes["owner/tables"] = "p2"
        val table = harness.File("owner/tables", "a.tsv", "main", harness.known("c1"))
        table.accepts = { "c2/" !in it }
        assertFalse(table.sync.refreshIfStale())
        assertEquals(4, harness.downloads.size)
        harness.advance(20.minutes)
        assertFalse(table.sync.refreshIfStale())
        assertEquals(4, harness.downloads.size)
        harness.versions["owner/tables/main/a.tsv"] = "c3"
        harness.advance(20.minutes)
        assertTrue(table.sync.refreshIfStale())
        assertEquals("c3", table.stamp?.commit)
    }

    @Test
    fun `the fallback file is kept without a version so the real one is taken when it changes`() = runTest {
        val harness = Harness(testScheduler)
        harness.versions["owner/tables/main/all.tsv"] = "c1"
        harness.contents = { if ("all.tsv" in it) null else "series only" }
        val table = harness.File("owner/tables", "all.tsv", "main", stamp = null, fallbackPath = "series.tsv")
        assertTrue(table.sync.refreshIfStale())
        assertEquals("series only", table.content)
        assertNull(table.stamp?.commit)
        val downloads = harness.downloads.size
        // 同一个提交不反复试
        harness.contents = { "all" }
        harness.advance(1.hours)
        assertFalse(table.sync.refreshIfStale())
        assertEquals(downloads, harness.downloads.size)
        harness.versions["owner/tables/main/all.tsv"] = "c2"
        harness.advance(20.minutes)
        assertTrue(table.sync.refreshIfStale())
        assertEquals("all", table.content)
        assertEquals("c2", table.stamp?.commit)
    }

    @Test
    fun `refreshing by hand asks for the version without the search`() = runTest {
        val harness = Harness(testScheduler)
        harness.versions["owner/lists/lists/b.json"] = "c2"
        val list = harness.File("owner/lists", "b.json", "lists", harness.known("c1"))
        assertTrue(list.sync.refreshIfStale())
        assertEquals("c1", list.stamp?.commit)
        assertTrue(list.sync.refreshNow())
        assertEquals("c2", list.stamp?.commit)
        assertEquals(1, harness.apiCalls.count { "/search/" in it })
        assertEquals(harness.now, list.sync.confirmed?.at)
    }
}
