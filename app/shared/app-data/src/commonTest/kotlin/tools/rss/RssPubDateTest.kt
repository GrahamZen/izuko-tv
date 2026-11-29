/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.tools.rss

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import me.him188.ani.app.domain.rss.RssParser
import me.him188.ani.app.domain.rss.RssParser_parseTime
import me.him188.ani.app.domain.rss.RssParser_parseTimeUsingKtx
import me.him188.ani.utils.xml.Xml
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/**
 * RSS 的发布时刻照 pubDate 自己写的时区算: 同一时刻写成 `GMT` 或 `+0800` 都是同一时刻, 换算到本机时区; 不能去掉时区当本机时间
 * (那样在 UTC-6 的电视上晚 6 小时, 在 UTC+8 的电视上早 8 小时).
 */
class RssPubDateTest {
    private val instant = Instant.parse("2026-11-25T18:06:04Z")
    private val sameInstant = listOf(
        "Wed, 25 Nov 2026 18:06:04 GMT",
        "Thu, 26 Nov 2026 02:06:04 +0800",
        "Wed, 25 Nov 2026 12:06:04 -0600",
    )

    @Test
    fun `pubDate is the instant written with its own offset`() {
        for (text in sameInstant) {
            assertEquals(instant, RssParser_parseTime(text), text)
            assertEquals(instant, RssParser_parseTimeUsingKtx(text), text)
        }
    }

    @Test
    fun `items are given in the asked time zone`() {
        val minus6 = UtcOffset(hours = -6).asTimeZone()
        val channel = RssParser.parse(
            Xml.parse(
                """
                    <rss version="2.0"><channel><title>t</title>
                    ${sameInstant.joinToString("") { "<item><title>a</title><pubDate>$it</pubDate></item>" }}
                    </channel></rss>
                """.trimIndent(),
            ),
            includeOrigin = false,
            timeZone = minus6,
        )!!
        assertEquals(List(3) { LocalDateTime.parse("2026-11-25T12:06:04") }, channel.items.map { it.pubDate })
    }
}
