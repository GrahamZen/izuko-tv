/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_COLUMN_SPACING
import me.him188.ani.app.ui.foundation.tv.TvFocusRing
import me.him188.ani.app.ui.foundation.tv.tvPosterWallCardWidth
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 继续观看横版卡 ([tvExploreWideCardSize]): 一排的张数是竖海报列数 ÷ 1.5 取最近的整数, 卡宽正好铺满竖海报那一排,
 * 卡格减去四边的聚焦框空隙后剧照是 16:9 (同详情页选集卡).
 */
class TvExploreWideCardSizeTest {
    @Test
    fun `six poster columns fit four wide cards`() {
        assertEquals(4, tvExploreWideColumns(6))
        assertEquals(5, tvExploreWideColumns(7))
        assertEquals(3, tvExploreWideColumns(5))
        assertEquals(5, tvExploreWideColumns(8))
        assertEquals(1, tvExploreWideColumns(1))
    }

    @Test
    fun `wide cards fill the poster row exactly`() {
        // 1080p 电视 960dp 宽: 卡片区 848dp
        val content = 848.dp
        for (columns in 1..10) {
            val poster = tvPosterWallCardWidth(content, columns)
            val wide = tvExploreWideCardSize(poster, columns, GAP)
            val wideColumns = tvExploreWideColumns(columns)
            val filled = wide.width * wideColumns + TV_POSTER_WALL_COLUMN_SPACING * (wideColumns - 1)
            assertEquals(content.value, filled.value, 0.01f, "竖海报 $columns 列")
        }
    }

    @Test
    fun `wide card still is 16 to 9 like the episode cards once the focus gap is taken off`() {
        for (scale in listOf(0.8f, 1f, 1.2f)) {
            val gap = GAP * scale
            for (columns in 1..10) {
                val wide = tvExploreWideCardSize(tvPosterWallCardWidth(848.dp, columns), columns, gap)
                val still = (wide.width - gap * 2) / (wide.height - gap * 2)
                assertEquals(16f / 9f, still, 0.001f, "竖海报 $columns 列, 海报墙大小 $scale")
            }
        }
    }

    @Test
    fun `wide card at the default six columns is a little wider than one and a half posters`() {
        val poster = tvPosterWallCardWidth(848.dp, 6)
        val wide = tvExploreWideCardSize(poster, 6, GAP)
        // 竖海报 (848 − 5 × 20) / 6 ≈ 124.7dp, 横版 (848 − 3 × 20) / 4 = 197dp
        assertEquals(197f, wide.width.value, 0.01f)
        assertEquals(1.58f, wide.width / poster, 0.01f)
        // 剧照 193 × 108.6dp, 卡格高再加上下两道 2dp 空隙
        assertEquals(112.56f, wide.height.value, 0.01f)
    }

    private companion object {
        val GAP = TvFocusRing.Gap
    }
}
