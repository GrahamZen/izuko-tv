/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.feedback

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals

class TouchFeedbackRecordingBarTest {
    private val bar = IntSize(355, 48)

    // 按数值比: 夹到 0 时可能是 -0.0, 与 0.0 打包后的位不同
    private fun assertOffset(expected: Offset, actual: Offset) {
        assertEquals(expected.x, actual.x, 0.001f)
        assertEquals(expected.y, actual.y, 0.001f)
    }

    @Test
    fun `a bar wider than the area stays centered instead of throwing`() {
        // 窗口刚变窄: 这块地方 320 宽, 条还是上一次量的 355
        assertOffset(Offset(0f, 0f), clampRecordingBarOffset(Offset(40f, 0f), areaWidth = 320, areaHeight = 600, bar = bar))
        assertOffset(Offset(0f, 0f), clampRecordingBarOffset(Offset(-40f, -10f), areaWidth = 320, areaHeight = 30, bar = bar))
    }

    @Test
    fun `a bar as wide as the area cannot move sideways`() {
        assertOffset(Offset(0f, 100f), clampRecordingBarOffset(Offset(25f, 100f), areaWidth = 355, areaHeight = 600, bar = bar))
    }

    @Test
    fun `a bar narrower than the area moves within it`() {
        // 左右各能挪 (455 - 355) / 2 = 50, 往下最多 600 - 48
        assertOffset(Offset(30f, 200f), clampRecordingBarOffset(Offset(30f, 200f), areaWidth = 455, areaHeight = 600, bar = bar))
        assertOffset(Offset(50f, 552f), clampRecordingBarOffset(Offset(80f, 900f), areaWidth = 455, areaHeight = 600, bar = bar))
        assertOffset(Offset(-50f, 0f), clampRecordingBarOffset(Offset(-80f, -5f), areaWidth = 455, areaHeight = 600, bar = bar))
    }
}
