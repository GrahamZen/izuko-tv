/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class TvCarouselTouchHoldTest {
    private val time = TestTimeSource()
    private val returns = mutableListOf<Int>()
    private val hold = TvCarouselTouchHold(time).apply { onReturn = { returns += it } }

    @Test
    fun `pressing before the new picture is half shown goes back to the one on screen`() {
        hold.onAutoAdvanced(from = 2)
        time += 299.milliseconds
        hold.press(HALFWAY)
        assertTrue(hold.pressed)
        assertTrue(hold.returned)
        assertEquals(listOf(2), returns)
    }

    @Test
    fun `pressing after the new picture is half shown stays on it`() {
        hold.onAutoAdvanced(from = 2)
        time += 300.milliseconds
        hold.press(HALFWAY)
        assertTrue(hold.pressed)
        assertFalse(hold.returned)
        assertEquals(emptyList(), returns)
    }

    @Test
    fun `what the user switched to is kept`() {
        hold.onAutoAdvanced(from = 2)
        hold.onSwitched()
        hold.press(HALFWAY)
        assertEquals(emptyList(), returns)
    }

    @Test
    fun `one advance goes back at most once`() {
        hold.onAutoAdvanced(from = 0)
        hold.press(HALFWAY)
        hold.release()
        assertFalse(hold.pressed)
        hold.press(HALFWAY)
        assertEquals(listOf(0), returns)
    }

    @Test
    fun `the next change after going back is animated again`() {
        hold.onAutoAdvanced(from = 0)
        hold.press(HALFWAY)
        hold.onAutoAdvanced(from = 0)
        assertFalse(hold.returned)
        hold.press(HALFWAY)
        hold.onSwitched()
        assertFalse(hold.returned)
    }

    private companion object {
        val HALFWAY = 300.milliseconds
    }
}
