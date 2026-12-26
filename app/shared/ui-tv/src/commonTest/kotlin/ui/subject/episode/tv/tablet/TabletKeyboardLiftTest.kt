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

/** 发弹幕时底下那一排抬多高 ([tabletKeyboardLiftOf]). */
class TabletKeyboardLiftTest {
    @Test
    fun `nothing moves without a keyboard`() {
        assertEquals(0, tabletKeyboardLiftOf(keyboardHeight = 0, windowHeight = 1600, contentBottom = 1600))
        // 正在往下收的页面下沿可以在窗口外面
        assertEquals(0, tabletKeyboardLiftOf(keyboardHeight = 0, windowHeight = 1600, contentBottom = 1700))
    }

    @Test
    fun `full screen controls rise by the whole keyboard`() {
        assertEquals(750, tabletKeyboardLiftOf(keyboardHeight = 750, windowHeight = 1600, contentBottom = 1600))
    }

    @Test
    fun `controls above the bottom of the window rise only by what is covered`() {
        assertEquals(85, tabletKeyboardLiftOf(keyboardHeight = 750, windowHeight = 1600, contentBottom = 935))
        assertEquals(0, tabletKeyboardLiftOf(keyboardHeight = 750, windowHeight = 1600, contentBottom = 800))
    }
}
