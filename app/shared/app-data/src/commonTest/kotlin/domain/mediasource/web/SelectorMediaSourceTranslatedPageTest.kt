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
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.mediasource.web.format.SelectorChannelFormatNoChannel
import me.him188.ani.app.domain.mediasource.web.format.SelectorSubjectFormatA
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * 网页选择器源: 只有原名的一部, 站点只给中文译名的页先开一页, 按条目页标题认 (见 TranslatedPages).
 */
class SelectorMediaSourceTranslatedPageTest {
    private val requests = mutableListOf<String>()

    /** 搜索结果两条中文译名; 条目页 1 的标题带原名 ([firstTitle]), 条目页 2 是别的作品 */
    private fun site(firstTitle: String) = MockEngine { request ->
        val url = request.url.toString()
        requests += url
        val html = when {
            url.startsWith("https://example.com/search") -> """
                <html><body>
                <div class="result"><a href="/subject/1.html">椎葉小姐的另一面。</a></div>
                <div class="result"><a href="/subject/2.html">另一部作品</a></div>
                </body></html>
            """.trimIndent()

            url == "https://example.com/subject/1.html" -> """
                <html><head><title>$firstTitle</title></head>
                <body><div class="list"><a href="/play/1-1.html">第1集</a></div></body></html>
            """.trimIndent()

            url == "https://example.com/subject/2.html" -> """
                <html><head><title>另一部作品 - 站名</title></head>
                <body><div class="list"><a href="/play/2-1.html">第1集</a></div></body></html>
            """.trimIndent()

            else -> return@MockEngine respondError(HttpStatusCode.NotFound)
        }
        respond(html, headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString()))
    }

    private val config = SelectorSearchConfig(
        searchUrl = "https://example.com/search?wd={keyword}",
        requestInterval = Duration.ZERO,
        subjectFormatId = SelectorSubjectFormatA.id,
        selectorSubjectFormatA = SelectorSubjectFormatA.Config(selectLists = "div.result > a"),
        channelFormatId = SelectorChannelFormatNoChannel.id,
        selectorChannelFormatNoChannel = SelectorChannelFormatNoChannel.Config(selectEpisodes = ".list > a"),
    )

    private fun request(names: List<String>) = MediaFetchRequest(
        subjectId = "90783",
        episodeId = "1",
        subjectNames = names,
        episodeSort = EpisodeSort(1),
        episodeName = "",
    )

    private suspend fun TestScope.fetch(firstTitle: String, names: List<String>): List<Pair<String, String?>> =
        createTestSelectorMediaSource(config, site(firstTitle)).fetch(request(names)).results.toList()
            .map { it.media.originalUrl to it.media.properties.subjectName }

    @Test
    fun `the translated page whose title names the subject gives media under the name of the subject`() = runTest {
        val media = fetch("椎葉さんのウラの顔。 with イモートリップ [中文字幕] - 站名", listOf("椎葉さんのウラの顔 with イモートリップ"))

        assertEquals(listOf("https://example.com/play/1-1.html" to "椎葉さんのウラの顔 with イモートリップ"), media)
        // 只多开第一个译名页, 第二个不开
        assertTrue("https://example.com/subject/2.html" !in requests)
    }

    @Test
    fun `the translated page whose title names something else gives nothing`() = runTest {
        val media = fetch("又一部作品 - 站名", listOf("椎葉さんのウラの顔 with イモートリップ"))

        assertEquals(emptyList(), media)
        assertTrue("https://example.com/subject/1.html" in requests)
    }

    @Test
    fun `a subject with a chinese name opens no translated page`() = runTest {
        val media = fetch("椎葉さんのウラの顔。 with イモートリップ - 站名", listOf("间谍过家家"))

        assertEquals(emptyList(), media)
        assertTrue(requests.none { it.startsWith("https://example.com/subject/") })
    }
}
