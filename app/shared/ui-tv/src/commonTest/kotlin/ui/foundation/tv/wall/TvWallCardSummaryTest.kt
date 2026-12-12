/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import kotlin.test.Test
import kotlin.test.assertEquals

class TvWallCardSummaryTest {
    @Test
    fun `line breaks and whitespace runs collapse to one space`() {
        assertEquals("第一段 第二段 第三段", cardSummary("  第一段\r\n\r\n第二段\t\t 第三段\n"))
    }

    @Test
    fun `blank summary stays empty`() {
        assertEquals("", cardSummary(" \r\n "))
    }

    @Test
    fun `long summary is cut to the limit`() {
        val summary = cardSummary("字".repeat(CARD_SUMMARY_MAX_CHARS + 50))
        assertEquals(CARD_SUMMARY_MAX_CHARS, summary.length)
    }
}
