/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvSubscribeCarouselTest {
    @Test
    fun `a new press steps to the neighbor`() {
        assertEquals(2, tvCarouselTarget(index = 1, count = 4, delta = 1, held = false))
        assertEquals(0, tvCarouselTarget(index = 1, count = 4, delta = -1, held = false))
    }

    @Test
    fun `a new press at either end wraps around`() {
        assertEquals(0, tvCarouselTarget(index = 3, count = 4, delta = 1, held = false))
        assertEquals(3, tvCarouselTarget(index = 0, count = 4, delta = -1, held = false))
    }

    @Test
    fun `holding keeps stepping and stops at either end`() {
        assertEquals(3, tvCarouselTarget(index = 2, count = 4, delta = 1, held = true))
        assertNull(tvCarouselTarget(index = 3, count = 4, delta = 1, held = true))
        assertNull(tvCarouselTarget(index = 0, count = 4, delta = -1, held = true))
    }

    @Test
    fun `a jump by several stays inside`() {
        assertEquals(3, tvCarouselTarget(index = 0, count = 4, delta = 3, held = false))
    }

    @Test
    fun `nothing to step with one item or an unknown index`() {
        assertNull(tvCarouselTarget(index = 0, count = 1, delta = 1, held = false))
        assertNull(tvCarouselTarget(index = -1, count = 4, delta = 1, held = false))
        assertNull(tvCarouselTarget(index = 2, count = 4, delta = 0, held = false))
    }
}
