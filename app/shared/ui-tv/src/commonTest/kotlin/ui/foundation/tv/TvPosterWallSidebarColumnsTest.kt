/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** iPad 上展开侧边栏 (内容区少 128dp): 网格页一排的张数照收起时的宽定, 卡片连续缩窄 (见 [tvPosterWallGrid] 的 columnsWidth). */
class TvPosterWallSidebarColumnsTest {
    private val density = Density(2f)

    @Test
    fun `columns stay while the sidebar opens and cards shrink smoothly`() {
        with(density) {
            // iPad 13 寸横屏、11 寸横屏与竖屏的内容宽
            for (collapsed in listOf(1270.dp, 1090.dp, 740.dp)) {
                val start = tvPosterWallGrid(collapsed, 1f)
                var last = start.cardWidth
                for (step in 0..128) {
                    val grid = tvPosterWallGrid(collapsed - step.dp, 1f, columnsWidth = collapsed)
                    assertEquals(start.columns, grid.columns)
                    assertTrue(abs(grid.cardWidth.value - last.value) < 1f)
                    last = grid.cardWidth
                }
            }
        }
    }
}
