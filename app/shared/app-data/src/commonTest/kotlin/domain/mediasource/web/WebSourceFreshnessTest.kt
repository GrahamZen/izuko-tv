/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.web

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.repository.media.SelectorMediaSourceEpisodeCacheRepository
import me.him188.ani.app.domain.mediasource.jsonapi.SampleSite
import me.him188.ani.app.domain.mediasource.jsonapi.createTestJsonApiMediaSource
import me.him188.ani.app.domain.mediasource.jsonapi.respondJson
import me.him188.ani.app.domain.mediasource.rule.createTestRuleMediaSource
import me.him188.ani.app.domain.mediasource.web.format.SelectorChannelFormatNoChannel
import me.him188.ani.app.domain.mediasource.web.format.SelectorSubjectFormatA
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSource
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * 请求要某一刻之后取的结果 ([MediaFetchRequest.fetchedAfter]) 时, 网页抓取源、规则源与 JSON 接口源对早于那一刻的搜索缓存
 * 只重开记着的条目页, 不重新搜索; 缓存比那一刻新、或没要求时照旧从缓存出, 不发请求.
 */
class WebSourceFreshnessTest {
    /** 条目页上这一集现在的播放地址: 站点换了地址, 只有重开这一页才看得到 */
    private var episodeHref = "/play/1-1.html"
    private val requests = mutableListOf<String>()

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        requests += path
        val html = when {
            path.startsWith("/search") ->
                """<html><body><div class="result"><a href="/subject/1.html" title="铃芽之旅">铃芽之旅</a></div></body></html>"""

            path == "/subject/1.html" ->
                """<html><body><ul class="list"><li><a href="$episodeHref">第1集</a></li></ul></body></html>"""

            else -> return@MockEngine respondError(HttpStatusCode.NotFound)
        }
        respond(html, headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))
    }

    private val selectorConfig = SelectorSearchConfig(
        searchUrl = "https://example.com/search?wd={keyword}",
        requestInterval = Duration.ZERO,
        subjectFormatId = SelectorSubjectFormatA.id,
        selectorSubjectFormatA = SelectorSubjectFormatA.Config(selectLists = "div.result > a"),
        channelFormatId = SelectorChannelFormatNoChannel.id,
        selectorChannelFormatNoChannel = SelectorChannelFormatNoChannel.Config(selectEpisodes = ".list a"),
    )

    private fun request(fetchedAfter: Long?) = MediaFetchRequest(
        subjectId = "8546",
        episodeId = "1",
        subjectNames = listOf("铃芽之旅"),
        episodeSort = EpisodeSort(1),
        episodeName = "",
        fetchedAfter = fetchedAfter,
    )

    private suspend fun MediaSource.playUrls(fetchedAfter: Long?): Set<String> =
        fetch(request(fetchedAfter)).results.toList().mapTo(HashSet()) { it.media.originalUrl }

    /** 先搜一轮写下缓存, 站点随后换了这一集的地址; [then] 拿到这一轮之前的时刻 */
    private suspend fun MediaSource.afterFirstRound(then: suspend MediaSource.(before: Long) -> Unit) {
        val before = currentTimeMillis()
        assertEquals(setOf("https://example.com/play/1-1.html"), playUrls(fetchedAfter = null))
        episodeHref = "/play/1-1-new.html"
        requests.clear()
        then(before)
    }

    private fun TestScope.selectorSource() =
        createTestSelectorMediaSource(selectorConfig, engine, cacheDao = InMemoryWebSearchSessionCacheDao(), cacheTtl = 1.hours)

    private suspend fun withRuleSource(block: suspend MediaSource.() -> Unit) {
        val sessionScope = CoroutineScope(SupervisorJob())
        try {
            val repository = SelectorMediaSourceEpisodeCacheRepository(InMemoryWebSearchSessionCacheDao(), flowOf(1.hours))
            createTestRuleMediaSource(engine, repository, sessionScope).block()
        } finally {
            sessionScope.cancel()
        }
    }

    /** 接口站点上这一集的剧集 id: 站点换了 id, 只有重新取剧集列表才看得到 */
    private var jsonEpisodeId = 47463

    private val jsonEngine = MockEngine { request ->
        requests += request.url.encodedPath
        when (request.url.encodedPath) {
            "/search" -> respondJson("""[{"id": 3252, "title": "${SampleSite.SUBJECT_NAME}", "aliases": [], "total_episodes": 10}]""")
            "/episodes" -> respondJson("""[{"id": $jsonEpisodeId, "episode_number": 1.0, "title": "那我们走吧", "kind": "main"}]""")
            else -> respondError(HttpStatusCode.NotFound)
        }
    }

    private fun TestScope.jsonSource() = createTestJsonApiMediaSource(
        SampleSite.config.copy(requestInterval = Duration.ZERO), jsonEngine,
        cacheDao = InMemoryWebSearchSessionCacheDao(), cacheTtl = 1.hours,
    )

    /** JSON 接口源这一集的资源是哪个剧集 id 的 (资源 id 的最后一段) */
    private suspend fun MediaSource.jsonEpisodeIds(fetchedAfter: Long?): Set<String> =
        fetch(request(fetchedAfter).copy(subjectNames = listOf(SampleSite.SUBJECT_NAME))).results.toList()
            .mapTo(HashSet()) { it.media.mediaId.substringAfterLast('-') }

    @Test
    fun `json api source fetches the episodes of a cached subject older than fetchedAfter again without searching`() = runTest {
        val source = jsonSource()
        val before = currentTimeMillis()
        assertEquals(setOf("47463"), source.jsonEpisodeIds(fetchedAfter = null))
        jsonEpisodeId = 57463
        requests.clear()

        assertEquals(setOf("47463"), source.jsonEpisodeIds(fetchedAfter = before))
        assertEquals(emptyList(), requests)
        assertEquals(setOf("57463"), source.jsonEpisodeIds(fetchedAfter = currentTimeMillis() + 1))
        assertEquals(listOf("/episodes"), requests)
    }

    @Test
    fun `selector source reopens a cached page older than fetchedAfter without searching`() = runTest {
        selectorSource().afterFirstRound {
            assertEquals(setOf("https://example.com/play/1-1-new.html"), playUrls(fetchedAfter = currentTimeMillis() + 1))
            assertEquals(listOf("/subject/1.html"), requests)
        }
    }

    @Test
    fun `selector source answers from a cache newer than fetchedAfter without requests`() = runTest {
        selectorSource().afterFirstRound { before ->
            assertEquals(setOf("https://example.com/play/1-1.html"), playUrls(fetchedAfter = before))
            assertEquals(emptyList(), requests)
        }
    }

    @Test
    fun `selector source answers from the cache without requests when fetchedAfter is absent`() = runTest {
        selectorSource().afterFirstRound {
            assertEquals(setOf("https://example.com/play/1-1.html"), playUrls(fetchedAfter = null))
            assertEquals(emptyList(), requests)
        }
    }

    @Test
    fun `rule source reopens a cached page older than fetchedAfter without searching`() = runTest {
        withRuleSource {
            afterFirstRound {
                assertEquals(setOf("https://example.com/play/1-1-new.html"), playUrls(fetchedAfter = currentTimeMillis() + 1))
                assertEquals(listOf("/subject/1.html"), requests)
            }
        }
    }

    @Test
    fun `rule source answers from a cache newer than fetchedAfter without requests`() = runTest {
        withRuleSource {
            afterFirstRound { before ->
                assertEquals(setOf("https://example.com/play/1-1.html"), playUrls(fetchedAfter = before))
                assertEquals(emptyList(), requests)
            }
        }
    }

    @Test
    fun `rule source answers from the cache without requests when fetchedAfter is absent`() = runTest {
        withRuleSource {
            afterFirstRound {
                assertEquals(setOf("https://example.com/play/1-1.html"), playUrls(fetchedAfter = null))
                assertEquals(emptyList(), requests)
            }
        }
    }
}
