/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

/** 面板里的翻页圆点多出来的尺寸: 多于几部时右边接「第几 / 共几」、与圆点隔多远、字多大、多淡; 触屏上那一排至少多高 (手指点得着) */
internal object TvPanelPagerDotsDefaults {
    const val COUNTER_ABOVE = 10
    val CounterGap = 12.dp
    val CounterSize = 13.sp
    const val COUNTER_ALPHA = 0.62f
    val TouchHeight = 32.dp
}

/** 这个点的横向中心 (同 [tvPagerDotsLayout] 的坐标) */
internal val TvPagerDot.centerX: Float get() = x + width / 2f

/** 横着 [x] 处 (同 [tvPagerDotsLayout] 的坐标) 离得最近的那个点是第几个; 一个都没有为 null */
internal fun tvPagerDotAt(dots: List<TvPagerDot>, x: Float): Int? = dots.minByOrNull { abs(it.centerX - x) }?.index

/** 圆点右边接的「第几 / 共几」([current] 从 0 数); [count] 不多于 [TvPanelPagerDotsDefaults.COUNTER_ABOVE] 时不接, 为 null */
internal fun tvPagerDotsCounter(count: Int, current: Int): String? =
    if (count > TvPanelPagerDotsDefaults.COUNTER_ABOVE) "${current.coerceIn(0, count - 1) + 1} / $count" else null

/**
 * 一排翻页圆点交给视图的: [count] 个, 当前第 [current] 个 (从 0 数), [marked] 里的几个 (已保存的) 用主题色. [id]: 触屏点了别的那个报
 * [TvNativeDialogListener.onPage] 时带的.
 */
@Immutable
internal data class TvPagerDots(
    val id: String,
    val count: Int,
    val current: Int,
    val marked: Set<Int> = emptySet(),
)
