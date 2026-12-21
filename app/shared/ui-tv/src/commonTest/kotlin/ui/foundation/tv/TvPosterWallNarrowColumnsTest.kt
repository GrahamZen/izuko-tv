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
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [tvPosterWallColumns] 在窄屏 (手机竖屏) 上一排三张: iPhone 竖屏约 393pt 宽, 卡片区去掉两侧各 16dp 留白约 361dp;
 * 宽一些的安卓手机 (411dp) 约 379dp. 按电视的最小卡宽只排得下两张.
 */
class TvPosterWallNarrowColumnsTest {
    private val density = Density(3f)

    @Test
    fun `phone portrait widths get three columns`() {
        with(density) {
            assertEquals(3, tvPosterWallColumns(361.dp))
            assertEquals(3, tvPosterWallColumns(379.dp))
        }
    }

    @Test
    fun `tablet and tv widths keep the tv minimum card width`() {
        with(density) {
            // 平板竖屏 (卡片区约 768dp) 与 1080p 电视 (848dp) 照旧按 118dp 的最小卡宽
            assertEquals(5, tvPosterWallColumns(768.dp))
            assertEquals(6, tvPosterWallColumns(848.dp))
        }
    }
}
