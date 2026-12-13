/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import me.him188.ani.app.ui.foundation.tv.nativeview.TvPagerDotsDefaults
import me.him188.ani.app.ui.foundation.tv.nativeview.TvPagerDotsGeometry
import me.him188.ani.app.ui.foundation.tv.nativeview.tvPagerDotsLayout

/**
 * Compose 海报墙的翻页圆点: 排法同原生的 ([tvPagerDotsLayout]: 多了只画当前附近的, 外面还有的那一头缩小), 尺寸 [geometry] (px);
 * 当前那个 [color], 其余乘 [TvPagerDotsDefaults.INACTIVE_ALPHA]. 宽 [TvPagerDotsGeometry.width]、高一个圆点; 少于 2 个不画.
 */
@Composable
internal fun TvWallPagerDots(count: Int, current: Int, geometry: TvPagerDotsGeometry, color: Color, modifier: Modifier = Modifier) {
    val dots = remember(count, current, geometry) { tvPagerDotsLayout(count, current, geometry) }
    if (dots.isEmpty()) return
    val size = with(LocalDensity.current) { Size(geometry.width(count), geometry.dot).let { it.width.toDp() to it.height.toDp() } }
    Canvas(modifier.size(size.first, size.second)) {
        val inactive = color.copy(alpha = color.alpha * TvPagerDotsDefaults.INACTIVE_ALPHA)
        val centerY = this.size.height / 2f
        for (dot in dots) {
            drawRoundRect(
                color = if (dot.current) color else inactive,
                topLeft = Offset(dot.x, centerY - dot.height / 2f),
                size = Size(dot.width, dot.height),
                cornerRadius = CornerRadius(dot.height / 2f),
            )
        }
    }
}
