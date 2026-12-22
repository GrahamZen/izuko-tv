/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.datasources.dmhy.impl.protocol

import me.him188.ani.datasources.api.topic.FileSize.Companion.Unspecified
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.dmhy.impl.cache.CacheImpl
import me.him188.ani.shaded.jsoup.Jsoup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 列表页「大小」一栏 ([dmhySizeOf]): 认得出的照单位换算, 认不出的这一条大小未知, 整页照常 */
class DmhySizesTest {
    @Test
    fun `usual sizes are read with their units`() {
        assertEquals((430.1 * 1024 * 1024).toLong().bytes, dmhySizeOf("430.1MB"))
        assertEquals((1.2 * 1024 * 1024 * 1024).toLong().bytes, dmhySizeOf("1.2GB"))
        assertEquals((0.5 * 1024 * 1024 * 1024 * 1024).toLong().bytes, dmhySizeOf("0.5TB"))
        assertEquals((12 * 1024).toLong().bytes, dmhySizeOf("12KB"))
        assertEquals((2L * 1024 * 1024 * 1024).bytes, dmhySizeOf(" 2 GiB "))
        assertEquals((3 * 1024 * 1024).toLong().bytes, dmhySizeOf("3mb"))
    }

    @Test
    fun `byte counts are read`() {
        assertEquals(166L.bytes, dmhySizeOf("166Bytes"))
        assertEquals(1L.bytes, dmhySizeOf("1Byte"))
        assertEquals(0L.bytes, dmhySizeOf("0B"))
        assertEquals(512L.bytes, dmhySizeOf("512 B"))
    }

    @Test
    fun `an unreadable size is unknown`() {
        assertEquals(Unspecified, dmhySizeOf(""))
        assertEquals(Unspecified, dmhySizeOf("-"))
        assertEquals(Unspecified, dmhySizeOf("未知"))
        assertEquals(Unspecified, dmhySizeOf("1.2.3GB"))
    }

    @Test
    fun `a row with an odd size does not drop the page`() {
        val page = Jsoup.parse(
            buildString {
                append("<html><body><table class=\"tablesorter\"><tbody>")
                for ((id, size) in listOf(1 to "1.0GB", 2 to "166Bytes", 3 to "unknown")) {
                    append(
                        """
                        <tr>
                          <td><span>2026/12/12 18:57</span></td>
                          <td><a href="/topics/list/sort_id/2">動畫</a></td>
                          <td><a href="/topics/view/${id}_test.html">[Group] Test - 0$id [1080p]</a></td>
                          <td><a href="magnet:?xt=urn:btih:$id">magnet</a></td>
                          <td>$size</td>
                          <td><a href="/topics/list/user_id/1">author</a></td>
                        </tr>
                        """,
                    )
                }
                append("</tbody></table></body></html>")
            },
        )
        val topics = ListParser.parseList(CacheImpl(), page).orEmpty()
        assertEquals(listOf("1_test.html", "2_test.html", "3_test.html"), topics.map { it.id })
        assertEquals(166L.bytes, topics[1].size)
        assertTrue(topics[2].size.isUnspecified)
    }
}
