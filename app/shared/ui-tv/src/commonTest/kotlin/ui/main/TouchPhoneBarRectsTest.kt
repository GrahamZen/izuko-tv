/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.ui.unit.IntRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TouchPhoneBarRectsTest {
    private fun rects(progress: Float) = touchPhoneBarRects(
        width = 1000,
        side = 40,
        gap = 20,
        tabWidth = 600,
        tabHeight = 160,
        compact = 130,
        bottom = 60,
        progress = progress,
    )

    @Test
    fun `expanded centers the tab bar under a full width accessory`() {
        val r = rects(0f)
        assertEquals(60 + 160 + 20 + 130, r.height)
        assertEquals(IntRect(40, 0, 960, 130), r.accessory)
        assertEquals(IntRect(200, 150, 800, 310), r.tab)
        assertEquals(r.height - 60, r.tab.bottom)
    }

    @Test
    fun `collapsed puts round tab at the start and accessory on the same row`() {
        val r = rects(1f)
        assertEquals(IntRect(40, 180, 170, 310), r.tab)
        assertEquals(IntRect(190, 180, 960, 310), r.accessory)
        assertEquals(r.tab.top, r.accessory.top)
        assertEquals(r.tab.bottom, r.accessory.bottom)
    }

    @Test
    fun `spring overshoot never shrinks below the round button`() {
        val r = rects(1.1f)
        assertTrue(r.tab.width >= 130 && r.tab.height >= 130)
        assertTrue(r.accessory.width >= 130)
        assertEquals(r.height - 60, r.tab.bottom)
    }

    @Test
    fun `halfway keeps both pieces inside the side margins`() {
        val r = rects(0.5f)
        assertTrue(r.tab.left >= 40 && r.tab.right <= 960)
        assertTrue(r.accessory.left >= 40 && r.accessory.right <= 960)
        assertEquals(r.height - 60, r.tab.bottom)
    }
}
