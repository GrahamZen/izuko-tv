/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.max
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled

/**
 * 底部正中那一排翻页圆点 (Compose 画的弹窗用, 如简介弹窗; 原生弹窗用 [TvNativePagerDotsView], 尺寸、排法、配色同一份: [TvPagerDotsDefaults]、
 * [tvPagerDotsLayout]): [count] 个、当前第 [current] 个 (从 0 数), [marked] 里的几个用主题色; 多于 [TvPanelPagerDotsDefaults.COUNTER_ABOVE] 个时
 * 右边接「第几 / 共几」([tvPagerDotsCounter]). 只是指示, 遥控器上不能聚焦 (换部由宿主照「左右到头」换). 宽照画得出的最多个数定, 不到两个不画.
 * 读屏的描述是「第几 / 共几」. 触屏上点别的点报 [onPage] (第几个).
 */
@Composable
internal fun TvPagerDotsRow(
    count: Int,
    current: Int,
    onPage: (index: Int) -> Unit,
    modifier: Modifier = Modifier,
    marked: Set<Int> = emptySet(),
) {
    if (count < 2) return
    val density = LocalDensity.current
    val geometry = remember(density) { TvPagerDotsGeometry.of(density) }
    val dots = remember(count, current, geometry) { tvPagerDotsLayout(count, current, geometry) }
    val touch = LocalTvTouchInputEnabled.current
    val fg = LocalContentColor.current
    val markedColor = MaterialTheme.colorScheme.primary
    val currentPage by rememberUpdatedState(onPage)
    val width = with(density) { geometry.width(count).toDp() }
    val height = if (touch) max(TvPagerDotsDefaults.DotSize, TvPanelPagerDotsDefaults.TouchHeight) else TvPagerDotsDefaults.DotSize
    val counter = tvPagerDotsCounter(count, current)
    Row(
        modifier.clearAndSetSemantics { contentDescription = "${current + 1} / $count" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(
            Modifier.size(width, height).then(
                if (touch) {
                    Modifier.pointerInput(dots, current) {
                        detectTapGestures { offset ->
                            // 点了别的那个: 跳过去 (点当前那个不做事)
                            val index = tvPagerDotAt(dots, offset.x)
                            if (index != null && index != current) currentPage(index)
                        }
                    }
                } else {
                    Modifier
                },
            ),
        ) {
            val centerY = size.height / 2f
            for (dot in dots) {
                val color = when {
                    dot.index in marked -> markedColor
                    dot.current -> fg
                    else -> fg.copy(alpha = fg.alpha * TvPagerDotsDefaults.INACTIVE_ALPHA)
                }
                drawRoundRect(
                    color,
                    topLeft = Offset(dot.x, centerY - dot.height / 2f),
                    size = Size(dot.width, dot.height),
                    cornerRadius = CornerRadius(dot.height / 2f),
                )
            }
        }
        if (counter != null) {
            Spacer(Modifier.width(TvPanelPagerDotsDefaults.CounterGap))
            Text(
                counter,
                style = TextStyle(fontSize = TvPanelPagerDotsDefaults.CounterSize),
                color = fg.copy(alpha = fg.alpha * TvPanelPagerDotsDefaults.COUNTER_ALPHA),
                maxLines = 1,
            )
        }
    }
}
