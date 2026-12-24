/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ParsePlayerTimeTest {
    private fun at(hours: Long, minutes: Long, seconds: Long): Long = (hours * 3600 + minutes * 60 + seconds) * 1000

    @Test
    fun `minutes and seconds with any separator`() {
        for (text in listOf("21:30", "21：30", "21.30", "21,30", " 21 30 ", "21.30.")) assertEquals(at(0, 21, 30), parsePlayerTime(text), text)
    }

    @Test
    fun `hours minutes and seconds`() {
        assertEquals(at(1, 5, 10), parsePlayerTime("1:05:10"))
    }

    @Test
    fun `a single number is minutes`() {
        assertEquals(at(0, 21, 0), parsePlayerTime("21"))
        assertEquals(0, parsePlayerTime("0"))
    }

    @Test
    fun `not a time`() {
        for (text in listOf("", " ", ":", "abc", "-5", "1:2:3:4", "99999999999999999999")) assertNull(parsePlayerTime(text), text)
    }
}
