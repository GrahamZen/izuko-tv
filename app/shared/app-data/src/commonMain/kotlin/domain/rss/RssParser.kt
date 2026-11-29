/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.rss

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.DateTimeComponents
import kotlinx.datetime.format.FormatStringsInDatetimeFormats
import kotlinx.datetime.format.byUnicodePattern
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.utils.xml.Element
import kotlin.time.Instant

class RssParser(
    private val includeOrigin: Boolean,
) {
    companion object {
        private val parserWithOrigin = RssParser(true)
        private val parserWithoutOrigin = RssParser(true)

        /** @param timeZone [RssItem.pubDate] 是这个时区的时间 */
        fun parse(document: Element, includeOrigin: Boolean, timeZone: TimeZone = TimeZone.currentSystemDefault()): RssChannel? {
            val parser = if (includeOrigin) {
                parserWithOrigin
            } else {
                parserWithoutOrigin
            }
            return parser.parse(document, timeZone)
        }
    }

    /** @param timeZone [RssItem.pubDate] 是这个时区的时间: 发布时刻照 pubDate 自己写的时区 (`GMT`、`+0800`) 换算过来 */
    fun parse(document: Element, timeZone: TimeZone = TimeZone.currentSystemDefault()): RssChannel? {
        if (document.childNodeSize() == 0) {
            return null
        }
        if (document.tagName() == "#root") {
            document.getElementsByTag("channel").firstOrNull()?.let {
                return parseImpl(it, timeZone)
            }
        }
        if (document.tagName() == "channel") {
            return parseImpl(document, timeZone)
        }
        document.childNodes()
            .find { it is Element && it.tagName() == "channel" }
            ?.let {
                return parseImpl(it as Element, timeZone)
            }

        return null
    }

    private fun parseImpl(element: Element, timeZone: TimeZone): RssChannel {
        val children = element.childNodes().asSequence().filterIsInstance<Element>()
        return RssChannel(
            title = children.findTagText("title").orEmpty(),
            description = children.findTagText("description").orEmpty(),
            link = children.findTagText("link").orEmpty(),
            ttl = children.findTagText("ttl")?.toIntOrNull() ?: 0,
            items = children.filter { it.tagName() == "item" }.map { parseItem(it, timeZone) }.toList(),
            origin = if (includeOrigin) element else null,
        )
    }

    private fun parseItem(element: Element, timeZone: TimeZone): RssItem {
        val children = element.childNodes().asSequence().filterIsInstance<Element>()
        return RssItem(
            title = children.findTagText("title").orEmpty(),
            description = children.findTagText("description").orEmpty(),
            pubDate = children.findTagText("pubDate").orEmpty().let {
                // java.time.format.DateTimeParseException: Text 'Sun, 25 Feb 2024 08:32:16 -0800' could not be parsed at index 0
                RssParser_parseTime(it)?.toLocalDateTime(timeZone)
            },
            link = children.findTagText("link").orEmpty(),
            guid = children.findTagText("guid").orEmpty(),
            enclosure = children.find { it.tagName() == "enclosure" }?.let { parseEnclosure(it) },
            origin = if (includeOrigin) element else null,
        )
    }

    private fun parseEnclosure(element: Element): RssEnclosure {
        return RssEnclosure(
            url = element.attr("url"),
            type = element.attr("type"),
            length = element.attr("length").toLongOrNull() ?: 0,
        )
    }

    private fun Sequence<Element>.findTagText(name: String): String? {
        return find { it.tagName() == name }?.text()
    }
}

/** RFC 1123 的时刻 (`Sat, 18 Nov 2023 04:54:02 GMT`、`Sun, 25 Feb 2024 08:32:16 -0800`), 带着它写的时区; 认不出为 null */
@Suppress("FunctionName")
internal expect fun RssParser_parseTime(text: String): Instant?


@OptIn(FormatStringsInDatetimeFormats::class)
private val FORMATTER = LocalDateTime.Format { byUnicodePattern("dd MM yyyy HH:mm:ss") }

@Suppress("FunctionName")
internal fun RssParser_parseTimeUsingKtx(text: String): Instant? {
    DateTimeComponents.Formats.RFC_1123.parseOrNull(text)?.let { components ->
        runCatching { components.toInstantUsingOffset() }.getOrNull()?.let { return it }
    }
    // 不合格式的 (月份写法、少了星期): 去掉时区按 GMT 算 (RFC 1123 的时区多是 GMT)
    val text2 = text.substringAfter(", ").let {
        when {
            "Jan" in it -> it.replace("Jan", "01")
            "Feb" in it -> it.replace("Feb", "02")
            "Mar" in it -> it.replace("Mar", "03")
            "Apr" in it -> it.replace("Apr", "04")
            "May" in it -> it.replace("May", "05")
            "Jun" in it -> it.replace("Jun", "06")
            "Jul" in it -> it.replace("Jul", "07")
            "Aug" in it -> it.replace("Aug", "08")
            "Sep" in it -> it.replace("Sep", "09")
            "Oct" in it -> it.replace("Oct", "10")
            "Nov" in it -> it.replace("Nov", "11")
            "Dec" in it -> it.replace("Dec", "12")
            else -> it
        }
    }.substringBeforeLast(" ")

    FORMATTER.parseOrNull(text2)?.let { return it.toInstant(TimeZone.UTC) }
    return null // not supported
}