/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TvDetailsBodyRiseTest {
    private val steps = (0..20).map { it / 20f }

    @Test
    fun `starts invisible below and ends opaque in place`() {
        assertEquals(0f, tvDetailsBodyRiseAlpha(0f))
        assertEquals(1f, tvDetailsBodyRiseRemaining(0f))
        assertEquals(1f, tvDetailsBodyRiseAlpha(1f))
        assertEquals(0f, tvDetailsBodyRiseRemaining(1f), 1e-4f)
    }

    @Test
    fun `only moves up and never overshoots`() {
        steps.map(::tvDetailsBodyRiseRemaining).zipWithNext().forEach { (a, b) -> assertTrue(b <= a, "$a -> $b") }
        assertTrue(steps.all { tvDetailsBodyRiseRemaining(it) >= -1e-4f })
    }

    @Test
    fun `is fully opaque before it settles`() {
        assertTrue(steps.any { tvDetailsBodyRiseAlpha(it) == 1f && it < 1f })
    }

    @Test
    fun `needs no animation when it is shown from the start`() {
        val rise = TvDetailsBodyRise(shown = true)
        assertTrue(rise.done)
        assertEquals(1f, rise.alpha)
        assertEquals(0f, rise.remaining, 1e-4f)
    }
}
