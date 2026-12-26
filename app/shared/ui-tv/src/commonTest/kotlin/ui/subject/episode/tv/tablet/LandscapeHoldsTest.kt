/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LandscapeHoldsTest {
    @Test
    fun `switching between two full screen players stays in landscape until the last one leaves`() {
        val holds = LandscapeHolds()
        assertTrue(holds.acquire())
        // 新的播放页先要, 旧的后放
        assertFalse(holds.acquire())
        assertFalse(holds.release())
        assertTrue(holds.held)
        assertTrue(holds.release())
        assertFalse(holds.held)
        // 再进全屏照样转过去
        assertTrue(holds.acquire())
    }
}
