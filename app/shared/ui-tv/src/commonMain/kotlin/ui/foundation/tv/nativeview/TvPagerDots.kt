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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.min

/*
 * 翻页圆点: 几张 (几页) 里看的是哪一个, 只是指示, 不能选中 (同 tvOS 的分页控件、Google TV 轮播的指示器: 焦点留在内容上, 换页靠内容上左右).
 * 翻页圆点都照这一份: 尺寸 [TvPagerDotsDefaults] (或调用方给的 [TvPagerDotsGeometry])、排法 [tvPagerDotsLayout]、画法 drawTvPagerDots (安卓, TvPagerDotsDraw.kt).
 * 探索页轮播的指示器 ([TvNativeCarouselDotsView]; TV 用默认尺寸, 平板用小一号的) 是这样画的.
 */

/** 翻页圆点的默认尺寸: 圆点边长、当前那个的胶囊宽、间距、非当前的不透明度 (乘在颜色上)、至多画几个 (多了只画当前附近的) */
internal object TvPagerDotsDefaults {
    val DotSize = 6.dp
    val SelectedWidth = 20.dp
    val Gap = 8.dp
    const val INACTIVE_ALPHA = 0.4f
    const val MAX_SHOWN = 20

    /** 宽不够时至少还画几个 (见 [tvPagerDotsFit]) */
    const val MIN_SHOWN = 5
}

/** 至多画 [TvPagerDotsGeometry.maxShown] 个时, 外面还有的那一头最外两个缩成多大 (最外那个、挨着它的那个; 乘在圆点边长上) */
private val TV_PAGER_DOTS_TAPER = floatArrayOf(0.4f, 0.7f)

/** 一排圆点的尺寸 (px): 圆点边长 [dot]、当前那个胶囊的宽 [selected]、间距 [gap]; 至多画 [maxShown] 个 */
@Immutable
data class TvPagerDotsGeometry(
    val dot: Float,
    val selected: Float,
    val gap: Float,
    val maxShown: Int = TvPagerDotsDefaults.MAX_SHOWN,
) {
    /** [count] 个时这一排画多宽: 照画得出的个数、都不缩时算 (换当前的、两头缩的时候宽不变); 少于 2 个不画, 为 0 */
    fun width(count: Int): Float {
        val n = min(count, maxShown)
        if (n <= 1) return 0f
        return selected + (n - 1) * (dot + gap)
    }

    companion object {
        /** 照 [TvPagerDotsDefaults] 的尺寸 */
        fun of(density: Density): TvPagerDotsGeometry = with(density) {
            TvPagerDotsGeometry(TvPagerDotsDefaults.DotSize.toPx(), TvPagerDotsDefaults.SelectedWidth.toPx(), TvPagerDotsDefaults.Gap.toPx())
        }
    }
}

/**
 * [available] 宽里 (连同右边另占的 [extra], 如「第几 / 共几」) 至多画得下几个圆点: 都画得下为 [TvPagerDotsGeometry.maxShown],
 * 再窄也留 [TvPagerDotsDefaults.MIN_SHOWN] 个. 照 [TvPagerDotsGeometry.width] 的算法 (当前那个算胶囊宽).
 */
internal fun tvPagerDotsFit(available: Float, extra: Float, g: TvPagerDotsGeometry): Int {
    val room = available - extra - g.selected
    if (room < 0f) return TvPagerDotsDefaults.MIN_SHOWN.coerceAtMost(g.maxShown)
    return ((room / (g.dot + g.gap)).toInt() + 1).coerceIn(TvPagerDotsDefaults.MIN_SHOWN.coerceAtMost(g.maxShown), g.maxShown)
}

/** 一排里画出来的一个点: 第 [index] 个 (从 0 数), 左边 [x] (从这一排的左边算), 宽 [width]、高 [height] (外面还有的那一头最外两个缩小); 是不是当前那个 [current] */
@Immutable
internal data class TvPagerDot(val index: Int, val x: Float, val width: Float, val height: Float, val current: Boolean)

/**
 * [count] 个、当前第 [current] 个 (从 0 数) 时画哪几个、画在哪: 不多于 [TvPagerDotsGeometry.maxShown] 个都画; 多了只画当前附近的那么多个
 * (当前的在中间, 到头时贴着那一头), 那一头外面还有的, 最外两个依次缩小 ([TV_PAGER_DOTS_TAPER]), 看得出后面还有. 在 [TvPagerDotsGeometry.width] 宽里居中.
 * 少于 2 个不画 (空).
 */
internal fun tvPagerDotsLayout(count: Int, current: Int, g: TvPagerDotsGeometry): List<TvPagerDot> {
    if (count <= 1) return emptyList()
    val shown = min(count, g.maxShown)
    val at = current.coerceIn(0, count - 1)
    val first = (at - shown / 2).coerceIn(0, count - shown)
    val last = first + shown - 1
    fun scaleOf(i: Int): Float {
        // 离那一头最外几个: 那一头外面还有才缩
        val start = if (first > 0) TV_PAGER_DOTS_TAPER.getOrNull(i - first) else null
        val end = if (last < count - 1) TV_PAGER_DOTS_TAPER.getOrNull(last - i) else null
        return min(start ?: 1f, end ?: 1f)
    }
    val sizes = (first..last).map { i -> if (i == at) g.selected to g.dot else (g.dot * scaleOf(i)).let { it to it } }
    val run = sizes.sumOf { it.first.toDouble() }.toFloat() + (shown - 1) * g.gap
    var x = (g.width(count) - run) / 2f
    return (first..last).mapIndexed { k, i ->
        val (w, h) = sizes[k]
        TvPagerDot(i, x, w, h, current = i == at).also { x += w + g.gap }
    }
}
