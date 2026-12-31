/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class PhoneFormFactorTest {
    private fun isPhone(
        shortestDp: Int,
        touchscreen: Boolean = true,
        television: Boolean = false,
        windowShortestDp: Int = shortestDp,
        foldable: Boolean = false,
        naturallyPortrait: Boolean = true,
    ) = PhoneFormFactor.isPhone(touchscreen, television, windowShortestDp, shortestDp.toFloat(), foldable, naturallyPortrait)

    @Test
    fun `a phone is a phone`() = assertEquals(true, isPhone(411))

    @Test
    fun `a TV box that claims a touchscreen and not a TV is not a phone`() =
        assertEquals(false, isPhone(540, naturallyPortrait = false))

    @Test
    fun `a TV is not a phone`() {
        assertEquals(false, isPhone(540, television = true, naturallyPortrait = false))
        assertEquals(false, isPhone(540, touchscreen = false, naturallyPortrait = false))
    }

    @Test
    fun `a tablet is not a phone even in a narrow split window`() {
        assertEquals(false, isPhone(800))
        assertEquals(false, isPhone(800, windowShortestDp = 400))
    }

    @Test
    fun `a closed foldable with a square outer screen is a phone and an open one is not`() {
        assertEquals(true, isPhone(360, foldable = true, naturallyPortrait = false))
        assertEquals(false, isPhone(700, foldable = true))
    }
}
