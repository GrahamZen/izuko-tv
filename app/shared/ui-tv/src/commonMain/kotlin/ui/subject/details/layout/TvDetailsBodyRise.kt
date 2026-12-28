/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.TV_HERO_IN_PLACE_MILLIS
import me.him188.ani.app.ui.foundation.tv.TvHeroZoomEasing

/**
 * 详情页首屏信息带 (圆钮、播放按钮、标签、评分) 的出现: 淡入的同时从下面升到位. 从海报墙点开进来时用; 别的进法 (整页淡入、从播放器回来)
 * 一开始就到位 ([shown] = true).
 *
 * 搭首屏要占住主线程一百多毫秒, 所以先搭完、在画面不动时付掉, 再起步 ([run]): 上移途中只改图层属性, 不组合不排版. 首屏以下的区块等
 * [done] 之后才放 (每段一帧 30~90ms, 放在途中会让上移顿住). 升起途中按钮已经可以按.
 */
@Stable
internal class TvDetailsBodyRise(shown: Boolean) {
    private var linear by mutableFloatStateOf(if (shown) 1f else 0f)

    /** 已经到位 (或不需要出现动画). */
    var done: Boolean by mutableStateOf(shown)
        private set

    /** 此刻的不透明度, 绘制里读. */
    val alpha: Float get() = tvDetailsBodyRiseAlpha(linear)

    /** 离最终位置还差多少 (1 = 还在最下面, 0 = 到位), 绘制里读. */
    val remaining: Float get() = tvDetailsBodyRiseRemaining(linear)

    /** 按帧时间走, 不用动画 API: 遮罩与标题的归位也这么算 (TvHeroZoomHandoff.Session.progress), 电视系统把动画倍速调成别的值时两边仍然同步. */
    suspend fun run() {
        try {
            val start = withFrameNanos { it }
            while (linear < 1f) {
                linear = withFrameNanos { (it - start) / 1_000_000f / TV_HERO_IN_PLACE_MILLIS }.coerceIn(0f, 1f)
            }
        } finally {
            linear = 1f
            done = true
        }
    }
}

/** 线性进度 [linear] 处的不透明度: 比位移先到位, 停稳前的那一段字已经看得清. */
internal fun tvDetailsBodyRiseAlpha(linear: Float): Float = (linear / TV_DETAILS_BODY_RISE_FADE_SPAN).coerceIn(0f, 1f)

/** 线性进度 [linear] 处还差的位移比例. 与遮罩、标题的归位同一条缓动 (见 TvHeroZoomHandoff.Session.inPlace), 几样东西一起动、一起停. */
internal fun tvDetailsBodyRiseRemaining(linear: Float): Float = 1f - TvHeroZoomEasing.transform(linear.coerceIn(0f, 1f))

/**
 * 跟着 [rise] 淡入; [shift] = 同时上移 (标题下面那行副标题只淡入: 它挨着标题, 标题自己有归位的位移).
 *
 * 透明度乘到每一笔上, 不走离屏缓冲: 离屏缓冲只有本组件那么大, 圆钮聚焦时浮在上方的文字标签会被裁掉, 到位那一帧才冒出来.
 */
internal fun Modifier.tvDetailsBodyRise(rise: TvDetailsBodyRise, shift: Boolean = true): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.ModulateAlpha
    alpha = rise.alpha
    if (shift) translationY = rise.remaining * TV_DETAILS_BODY_RISE_DISTANCE.toPx()
}

/** 上移的距离. Prime Video 的详情页量到约 50dp (2026-12-28 Shield 录屏). */
private val TV_DETAILS_BODY_RISE_DISTANCE = 48.dp

/** 淡入占整段的比例. */
private const val TV_DETAILS_BODY_RISE_FADE_SPAN = 0.6f
