/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** iPad 订阅页两栏的宽 (见 [padFeedColumns]) */
class PadFeedColumnsTest {
    @Test
    fun `wide windows cap both columns and portrait keeps the left one readable`() {
        val landscape = padFeedColumns(1190.dp)!!
        assertEquals(912f, landscape.total.value, 0.01f)
        assertEquals(228f, landscape.left.value, 0.01f)
        val portrait = padFeedColumns(744.dp - 48.dp)!!
        assertEquals(200f, portrait.left.value, 0.01f)
        assertEquals(744f - 48f - 24f, portrait.total.value, 0.01f)
    }

    @Test
    fun `a narrow split view has no room for two columns`() {
        assertNull(padFeedColumns(320.dp))
        assertNull(padFeedColumns(507.dp - 48.dp))
    }

    @Test
    fun `the block is centered on the screen and only gives way to the sidebar`() {
        // 12.9 寸横屏, 界面缩放 1.2: 侧边栏收起 58, 展开 211, 两种都放得下居中的 912
        assertEquals(227f, padFeedStart(1366.dp, 58.dp, 912.dp).value, 0.01f)
        assertEquals(227f, padFeedStart(1366.dp, 211.dp, 912.dp).value, 0.01f)
        // 11 寸横屏: 展开时居中会压到侧边栏, 挨着它
        assertEquals(141f, padFeedStart(1194.dp, 48.dp, 912.dp).value, 0.01f)
        assertEquals(188f, padFeedStart(1194.dp, 176.dp, 912.dp).value, 0.01f)
    }

    @Test
    fun `widths change continuously while the sidebar opens`() {
        var last = padFeedColumns(1000.dp)!!
        for (step in 1..300) {
            val next = padFeedColumns((1000 - step).dp)!!
            assertTrue(abs(next.left.value - last.left.value) <= 1f && abs(next.right.value - last.right.value) <= 1f)
            last = next
        }
    }
}
