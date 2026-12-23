/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.rule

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
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.repository.media.SelectorMediaSourceEpisodeCacheRepository
import me.him188.ani.app.domain.mediasource.web.InMemoryWebSearchSessionCacheDao
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours

/**
 * 规则源: 只有原名的一部, 站点只给中文译名的页先开一页, 按条目页标题认 (见 TranslatedPages).
 */
class RuleMediaSourceTranslatedPageTest {
    private val request = MediaFetchRequest(
        subjectId = "90783",
        episodeId = "1",
        subjectNames = listOf("椎葉さんのウラの顔 with イモートリップ"),
        episodeSort = EpisodeSort(1),
        episodeName = "",
    )

    /** 搜索结果一条中文译名; 条目页的标题是 [title], 列出一集 */
    private fun site(title: String) = MockEngine { request ->
        val path = request.url.encodedPath
        when {
            path.startsWith("/search/") -> respond(
                """<div class="result"><a href="/anime/1">椎葉小姐的另一面。</a></div>""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()),
            )

            path == "/anime/1" -> respond(
                """<html><head><title>$title</title></head><body><ul class="list"><li><a href="/play/1-1.html">01</a></li></ul></body></html>""",
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()),
            )

            else -> respondError(HttpStatusCode.NotFound)
        }
    }

    private suspend fun fetch(title: String): List<Pair<String, String?>> {
        val sessionScope = CoroutineScope(SupervisorJob())
        try {
            val source = createTestRuleMediaSource(
                site(title), SelectorMediaSourceEpisodeCacheRepository(InMemoryWebSearchSessionCacheDao(), flowOf(1.hours)), sessionScope,
            )
            return source.fetch(request).results.toList().map { it.media.originalUrl to it.media.properties.subjectName }
        } finally {
            sessionScope.cancel()
        }
    }

    @Test
    fun `the translated page whose title names the subject gives media under the name of the subject`() = runTest {
        assertEquals(
            listOf("https://example.com/play/1-1.html" to "椎葉さんのウラの顔 with イモートリップ"),
            fetch("椎葉さんのウラの顔。 with イモートリップ [中文字幕] - 站名"),
        )
    }

    @Test
    fun `the translated page whose title names something else gives nothing`() = runTest {
        assertEquals(emptyList(), fetch("另一部作品 - 站名"))
    }
}
