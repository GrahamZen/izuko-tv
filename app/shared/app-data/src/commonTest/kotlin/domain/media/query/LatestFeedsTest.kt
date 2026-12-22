/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.foundation.DeviceBrowserUserAgentHolder
import me.him188.ani.app.domain.foundation.RequestUserAgentAttribute
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

class LatestFeedsTest {
    private fun rss(vararg titles: String) = buildString {
        append("<rss><channel><title>全站</title>")
        titles.forEachIndexed { index, title ->
            append("<item><title><![CDATA[$title]]></title><pubDate>Sat, 28 Nov 2026 ${10 + index}:00:00 +0800</pubDate></item>")
        }
        append("</channel></rss>")
    }

    /** 站点现在的列表; 请求带着上次的 ETag 且列表没变时回 304 */
    private var feed = rss("[字幕组] 某番 - 01", "[字幕组] 另一部 - 05")
    private val conditionalHeaders = mutableListOf<String?>()
    private val userAgents = mutableListOf<String?>()

    private val client = HttpClient(MockEngine { request ->
        val tag = "\"${feed.hashCode()}\""
        val sent = request.headers[HttpHeaders.IfNoneMatch]
        conditionalHeaders += sent
        userAgents += request.attributes.getOrNull(RequestUserAgentAttribute)
        if (sent == tag) {
            respond("", HttpStatusCode.NotModified, headersOf(HttpHeaders.ETag, tag))
        } else {
            respond(feed, headers = headersOf(HttpHeaders.ETag, tag))
        }
    }) { expectSuccess = true }.asScopedHttpClient()

    private val feeds = LatestFeeds(client::fetchPageConditionally)

    private suspend fun poll() = feeds.poll("dmhy", "https://example.com/rss.xml").newTitles.map { it.title }

    @Test
    fun `first poll gives every title and later polls only the new ones`() = runTest {
        assertEquals(listOf("[字幕组] 某番 - 01", "[字幕组] 另一部 - 05"), poll())

        feed = rss("[字幕组] 某番 - 02", "[字幕组] 某番 - 01", "[字幕组] 另一部 - 05")
        assertEquals(listOf("[字幕组] 某番 - 02"), poll())
    }

    @Test
    fun `an unchanged list answers 304 with nothing new and keeps what was seen`() = runTest {
        poll()
        assertEquals(emptyList(), poll())
        assertEquals(listOf(null, "\"${feed.hashCode()}\""), conditionalHeaders)

        feed = rss("[字幕组] 另一部 - 06", "[字幕组] 某番 - 01", "[字幕组] 另一部 - 05")
        assertEquals(listOf("[字幕组] 另一部 - 06"), poll())
    }

    @Test
    fun `a 304 still reports the coverage of the list seen before`() = runTest {
        val first = feeds.poll("dmhy", "https://example.com/rss.xml")
        val unchanged = feeds.poll("dmhy", "https://example.com/rss.xml")
        assertEquals(1.hours, first.coverage)
        assertEquals(1.hours, unchanged.coverage)
    }

    @Test
    fun `every poll gives the whole list with publish times`() = runTest {
        val first = feeds.poll("dmhy", "https://example.com/rss.xml").titles
        assertEquals(listOf("[字幕组] 某番 - 01", "[字幕组] 另一部 - 05"), first.map { it.title })
        assertTrue(first.all { it.publishedMillis != null })
        assertEquals(first, feeds.poll("dmhy", "https://example.com/rss.xml").titles, "没变 (304) 时照上一次的")
    }

    @Test
    fun `the list is asked for as the browser of this device`() = runTest {
        DeviceBrowserUserAgentHolder.install { "TV browser" }
        try {
            poll()
            assertEquals(listOf<String?>("TV browser"), userAgents)
        } finally {
            DeviceBrowserUserAgentHolder.install { null }
        }
    }

    @Test
    fun `server errors are thrown`() = runTest {
        val failing = HttpClient(MockEngine { respond("", HttpStatusCode.ServiceUnavailable) }) { expectSuccess = true }
            .asScopedHttpClient()
        assertFailsWith<Exception> { LatestFeeds(failing::fetchPageConditionally).poll("dmhy", "https://example.com/rss.xml") }
    }

    @Test
    fun `rss items are read with cdata entities and dates`() {
        val items = SiteWideFeedParser.itemsOf(
            """
            <rss><channel><title>频道名不算</title>
            <item><title><![CDATA[[组] A & B - 01]]></title><pubDate>Sat, 28 Nov 2026 12:00:00 +0800</pubDate></item>
            <item><title>[组] C &amp; D - 02</title><pubDate>Sat, 28 Nov 2026 04:00:00 GMT</pubDate></item>
            <item><title></title></item>
            </channel></rss>
            """.trimIndent(),
        )
        assertEquals(listOf("[组] A & B - 01", "[组] C & D - 02"), items.map { it.title })
        assertEquals(listOf(1795838400000, 1795838400000), items.map { it.publishedMillis })
    }

    @Test
    fun `atom entries are read with their published time`() {
        val items = SiteWideFeedParser.itemsOf(
            """
            <feed><title>站名</title>
            <entry><title type="html">[组] E - 03</title><updated>2026-11-28T13:00:00+08:00</updated></entry>
            <entry><title>[组] F - 04</title><published>2026-11-28T04:00:00Z</published></entry>
            </feed>
            """.trimIndent(),
        )
        assertEquals(listOf("[组] E - 03", "[组] F - 04"), items.map { it.title })
        assertEquals(listOf(1795842000000, 1795838400000), items.map { it.publishedMillis })
        assertEquals(1.hours, SiteWideFeedParser.coverageOf(items))
    }

    @Test
    fun `dates without a zone are Beijing time and unreadable dates are absent`() {
        assertEquals(1795838400880, SiteWideFeedParser.parseDateMillis("2026-11-28T12:00:00.88"))
        assertNull(SiteWideFeedParser.parseDateMillis("昨天"))
        assertNull(SiteWideFeedParser.coverageOf(SiteWideFeedParser.itemsOf("<item><title>只有一条</title><pubDate>Sat, 28 Nov 2026 12:00:00 +0800</pubDate></item>")))
    }
}
