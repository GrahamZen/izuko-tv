/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import io.ktor.client.plugins.RedirectResponseException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.datetime.toInstant
import me.him188.ani.app.domain.foundation.DeviceBrowserUserAgentHolder
import me.him188.ani.app.domain.foundation.overrideUserAgent
import me.him188.ani.app.domain.rss.RssParser_parseTime
import me.him188.ani.utils.ktor.ScopedHttpClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 各源的全站最新列表 ([QueryWhat.Latest]): 一个请求看到全站最近发布的资源 (源给出地址, 见 SiteWideFeedMediaSource).
 * 第一次拉给出全部标题, 之后只给新出的 (另给此刻列表上的全部标题); 没变 (条件请求 304) 时不给新的, 也不清掉已有的列表.
 * 标题怎么对上哪一部、隔多久拉, 是订阅规则的事, 不在这里.
 *
 * 只存内存: 进程重启后下一次拉算第一次, 多查几部而已.
 *
 * @param fetchPage 取一个页面, 带条件请求; 出错时抛异常
 */
internal class LatestFeeds(
    private val fetchPage: suspend (url: String, etag: String?, lastModified: String?) -> FeedPage,
) {
    private class Snapshot(val titles: Set<String>, val coverage: Duration?, val etag: String?, val lastModified: String?)

    private val lock = Mutex()
    private val snapshots = HashMap<String, Snapshot>()

    /** 拉源 [sourceId] 的列表 [url], 给出这次新出的标题 */
    suspend fun poll(sourceId: String, url: String): QueryResult.Feed = lock.withLock {
        val previous = snapshots[sourceId]
        val page = fetchPage(url, previous?.etag, previous?.lastModified)
        val body = page.body ?: return QueryResult.Feed(emptyList(), previous?.coverage, previous?.titles?.toList().orEmpty())
        val items = SiteWideFeedParser.itemsOf(body)
        val coverage = SiteWideFeedParser.coverageOf(items)
        val new = items.filter { previous == null || it.title !in previous.titles }
        snapshots[sourceId] = Snapshot(items.mapTo(HashSet()) { it.title }, coverage, page.etag, page.lastModified)
        QueryResult.Feed(new, coverage, items.map { it.title })
    }
}

/** 取到的页面: [body] 为 null 表示没变 (304) */
internal class FeedPage(val body: String?, val etag: String?, val lastModified: String?)

private const val MAX_PAGE_CHARS = 2_000_000

/**
 * 取一个页面, 带条件请求; 304 没变时 [FeedPage.body] 为 null, 其余错误抛异常.
 * 客户端开着 expectSuccess (应用里的都是, 见 HttpClientProvider): 非 2xx 都抛出来, 304 也在内.
 * 用本机浏览器的 UA, 同搜索 (见 DefaultRssMediaSourceEngine): client 自带的老版本 Chromium 有的站一律回 403, 整个站会跟着冷却, 搜索也停了.
 */
internal suspend fun ScopedHttpClient.fetchPageConditionally(url: String, etag: String?, lastModified: String?): FeedPage = try {
    val userAgent = DeviceBrowserUserAgentHolder.current()
    use {
        val response = get(url) {
            overrideUserAgent(userAgent)
            etag?.let { value -> header(HttpHeaders.IfNoneMatch, value) }
            lastModified?.let { value -> header(HttpHeaders.IfModifiedSince, value) }
        }
        FeedPage(response.bodyAsText().take(MAX_PAGE_CHARS), response.headers[HttpHeaders.ETag], response.headers[HttpHeaders.LastModified])
    }
} catch (e: RedirectResponseException) {
    if (e.response.status != HttpStatusCode.NotModified) throw e
    FeedPage(null, etag, lastModified)
}

/**
 * 从全站 RSS 或 Atom 里取标题和发布时间. 列表可达几 MB, 又只要这两个字段, 所以直接按标签找, 不解析整份 XML.
 */
internal object SiteWideFeedParser {
    fun itemsOf(xml: String): List<FeedTitle> {
        val items = ArrayList<FeedTitle>()
        var from = 0
        while (true) {
            val itemStart = xml.indexOf("<item", from).takeIf { it >= 0 }
            val entryStart = xml.indexOf("<entry", from).takeIf { it >= 0 }
            val start = listOfNotNull(itemStart, entryStart).minOrNull() ?: break
            val closing = if (start == itemStart) "</item>" else "</entry>"
            val end = xml.indexOf(closing, start).takeIf { it >= 0 } ?: break
            val body = xml.substring(start, end)
            from = end + closing.length
            val title = textOf(body, "title")?.takeIf { it.isNotBlank() } ?: continue
            val published = DATE_TAGS.firstNotNullOfOrNull { textOf(body, it) }?.let(::parseDateMillis)
            items += FeedTitle(title, published)
        }
        return items
    }

    /** 这份列表覆盖多长时间; 带日期的不到两条时为 null */
    fun coverageOf(items: List<FeedTitle>): Duration? {
        val dates = items.mapNotNull { it.publishedMillis }
        if (dates.size < 2) return null
        return (dates.max() - dates.min()).milliseconds
    }

    private fun textOf(body: String, tag: String): String? {
        val open = body.indexOf("<$tag").takeIf { it >= 0 } ?: return null
        val contentStart = body.indexOf('>', open).takeIf { it >= 0 }?.plus(1) ?: return null
        val close = body.indexOf("</$tag>", contentStart).takeIf { it >= 0 } ?: return null
        return unescape(body.substring(contentStart, close).trim())
    }

    private fun unescape(text: String): String {
        val cdata = text.removePrefix("<![CDATA[").removeSuffix("]]>")
        if (cdata.length != text.length || '&' !in text) return cdata.trim()
        return text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&").trim()
    }

    /**
     * RSS 的 RFC 1123 (`Sat, 31 Oct 2026 12:00:00 +0800`) 或 Atom 的 ISO 8601 (`2026-10-31T12:00:00.123+08:00`);
     * ISO 8601 没写时区的 (有的站在 RSS 扩展字段里这么写) 算 UTC. 认不出为 null.
     */
    internal fun parseDateMillis(text: String): Long? {
        val trimmed = text.trim()
        RssParser_parseTime(trimmed)?.let { return it.toEpochMilliseconds() }
        DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET.parseOrNull(trimmed)?.let { components ->
            runCatching { components.toInstantUsingOffset() }.getOrNull()?.let { return it.toEpochMilliseconds() }
        }
        return LocalDateTime.Formats.ISO.parseOrNull(trimmed)?.toInstant(TimeZone.UTC)?.toEpochMilliseconds()
    }

    private val DATE_TAGS = listOf("pubDate", "published", "updated")
}
