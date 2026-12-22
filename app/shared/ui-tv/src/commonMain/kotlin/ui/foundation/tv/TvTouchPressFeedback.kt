/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer

/**
 * 触屏上 (手机与平板, [LocalTvTouchInputEnabled]) 卡片的按下态: 手指按住时缩到 [TV_TOUCH_PRESS_SCALE]、盖一层 [TV_TOUCH_PRESS_DIM] 的暗,
 * 松手或开始滑动时弹回 (同 iOS 上卡片的按下). 卡片在触屏上不画聚焦的放大与投影, 没有这个的话按下去一点反应都没有.
 *
 * 按下由 [interactionSource] 报 (卡片的 clickable 用同一个): 可点的组件在能滚的列表里时, Compose 等一小会儿没滑才报按下, 一滑就不报,
 * 所以滑动列表时卡片不闪. 只改绘制 (缩放、压暗), 不动布局; 压暗那层的形状是 [shape] (同封面圆角). 电视上 (没有触摸) 原样返回.
 */
@Composable
fun Modifier.tvTouchPressFeedback(interactionSource: InteractionSource, shape: Shape): Modifier {
    if (!LocalTvTouchInputEnabled.current) return this
    val pressed by interactionSource.collectIsPressedAsState()
    // 动画值在绘制里读: 按着、弹回时只重画, 不重组
    val progress = animateFloatAsState(if (pressed) 1f else 0f, spring(stiffness = TV_TOUCH_PRESS_STIFFNESS), label = "touchPress")
    return graphicsLayer {
        val scale = 1f - (1f - TV_TOUCH_PRESS_SCALE) * progress.value
        scaleX = scale
        scaleY = scale
    }.drawWithContent {
        drawContent()
        val p = progress.value
        if (p > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), Color.Black, alpha = TV_TOUCH_PRESS_DIM * p)
    }
}

/** 按住时缩到原来的这么大. */
const val TV_TOUCH_PRESS_SCALE = 0.96f

/** 按住时盖的那层暗 (黑色的不透明度). */
const val TV_TOUCH_PRESS_DIM = 0.12f

/** 按下与弹回的弹簧 (偏快: 手指一按就有反应, 松手很快回原样). */
private const val TV_TOUCH_PRESS_STIFFNESS = 1500f
