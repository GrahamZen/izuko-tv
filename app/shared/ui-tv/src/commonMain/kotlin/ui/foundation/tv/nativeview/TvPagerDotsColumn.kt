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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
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
 * 竖着一排的翻页圆点 (上下键换一部的弹窗用, 如简介弹窗右边那一排): 同 [TvPagerDotsRow] 转个方向 —— 尺寸、排法、配色同一份
 * ([TvPagerDotsDefaults]、[tvPagerDotsLayout], 横排的「从左到右」这里是「从上到下」, 当前那个是竖着的长条), 多于
 * [TvPanelPagerDotsDefaults.COUNTER_ABOVE] 个时下面接「第几 / 共几」. 只是指示, 遥控器上不能聚焦 (换部由宿主照上下键换). 不到两个不画.
 * 读屏的描述是「第几 / 共几」. 触屏上点别的点报 [onPage] (第几个).
 */
@Composable
internal fun TvPagerDotsColumn(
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
    val length = with(density) { geometry.width(count).toDp() }
    val thickness = if (touch) max(TvPagerDotsDefaults.DotSize, TvPanelPagerDotsDefaults.TouchHeight) else TvPagerDotsDefaults.DotSize
    val counter = tvPagerDotsCounter(count, current)
    Column(
        modifier.clearAndSetSemantics { contentDescription = "${current + 1} / $count" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(
            Modifier.size(thickness, length).then(
                if (touch) {
                    Modifier.pointerInput(dots, current) {
                        detectTapGestures { offset ->
                            // 点了别的那个: 跳过去 (点当前那个不做事)
                            val index = tvPagerDotAt(dots, offset.y)
                            if (index != null && index != current) currentPage(index)
                        }
                    }
                } else {
                    Modifier
                },
            ),
        ) {
            val centerX = size.width / 2f
            for (dot in dots) {
                val color = when {
                    dot.index in marked -> markedColor
                    dot.current -> fg
                    else -> fg.copy(alpha = fg.alpha * TvPagerDotsDefaults.INACTIVE_ALPHA)
                }
                // 排法里的横向 (x、width) 在这里是竖向
                drawRoundRect(
                    color,
                    topLeft = Offset(centerX - dot.height / 2f, dot.x),
                    size = Size(dot.height, dot.width),
                    cornerRadius = CornerRadius(dot.height / 2f),
                )
            }
        }
        if (counter != null) {
            Spacer(Modifier.height(TvPanelPagerDotsDefaults.CounterGap))
            Text(
                counter,
                style = TextStyle(fontSize = TvPanelPagerDotsDefaults.CounterSize),
                color = fg.copy(alpha = fg.alpha * TvPanelPagerDotsDefaults.COUNTER_ALPHA),
                maxLines = 1,
            )
        }
    }
}
