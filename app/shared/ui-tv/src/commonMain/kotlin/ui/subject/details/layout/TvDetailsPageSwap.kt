/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing

/**
 * 详情页换页 (方向键 / 返回键翻到另一页) 途中每一页画在哪、多透明. 只做计算, 由 TvDetailsPager 在绘制里读.
 *
 * 滚动量在换页的第一帧就跳到目标, 画面由各页的图层补出来. 相邻两页分成上下两张:
 * - **下面那一页及其以下的各页滑动, 全程不透明**: 往下翻时从屏幕底部滑到位, 往上翻时原路滑出屏幕底部. 走的就是正常滚动的那段路,
 *   所以上一页底下露着的那一截是接着动的.
 * - **上面那一页原地淡**: 往下翻时在滑上来的页盖住它之前淡掉, 往上翻时在滑走的页让开之后淡入, 只带一点上下方向的位移.
 *
 * 滑的页不能带透明度: 页的背景是透明的, 整页半透明要先画进一张整屏的离屏图层, 某一页第一次这么画时渲染线程要停几十毫秒,
 * 而那时上一页正好淡没了, 看着就是翻到一半顿住. 不透明地滑, 每帧只多画露出来的那一条.
 *
 * 曲线与时长照 Prime Video 的详情页 (Shield 录屏逐帧: 约 300ms, 50%@50~70ms / 90%@170~200ms).
 */
internal class TvDetailsPageSwap(private val pageCount: Int) {
    /** 正在往下翻. */
    var forward: Boolean = true
        private set

    /** 序号从它起的页滑动, 之前的原地淡. */
    private var boundary = 0
    private var target = 0f
    private var rise = 0f

    /** 各页起步那一刻按哪个滚动量画着: 静止时都等于滚动量, 上一次换页没走完时各不相同. */
    private val from = FloatArray(pageCount)

    /** 滑动的页要走多远. */
    private val travel = FloatArray(pageCount)
    private val alphaFrom = FloatArray(pageCount) { 1f }

    /**
     * 开始一次换页: 从第 [fromPage] 页到第 [toPage] 页, 滚动量从 [scroll] 到 [target].
     *
     * [interruptedAt] = 上一次换页走到哪被这一次打断, null = 从静止开始. 打断时各页从此刻画着的位置与透明度接着走.
     * 跳过好几页时最多只滑一屏 ([viewport]): 中间的页不从屏幕上掠过.
     * [stillPage] 这一页不滑, 一直停在它自己当前页时的位置 (它的内容自己动, 见 [TvDetailsEpisodesPeek]).
     */
    fun begin(
        fromPage: Int,
        toPage: Int,
        scroll: Int,
        target: Int,
        viewport: Int,
        rise: Float,
        interruptedAt: Float? = null,
        stillPage: Int? = null,
    ) {
        val scrollNow = FloatArray(pageCount) { if (interruptedAt == null) scroll.toFloat() else scrollOf(it, interruptedAt) }
        val alphaNow = FloatArray(pageCount) { if (interruptedAt == null) 1f else alphaOf(it, interruptedAt) }
        // 被打断的那一次是往下翻: 它上面的页正在屏幕上淡出, 折返时从剩下的透明度接着淡入. 别的情形里要淡入的页都还在屏外, 从 0 起
        val fadingOutUntil = if (interruptedAt != null && forward) boundary else 0

        forward = target > scroll
        boundary = when {
            forward -> toPage
            fromPage > toPage -> fromPage
            else -> toPage + 1
        }
        this.target = target.toFloat()
        this.rise = rise
        for (page in 0 until pageCount) {
            from[page] = scrollNow[page]
            val distance = if (forward) target - scrollNow[page] else scrollNow[page] - target
            travel[page] = if (page == stillPage) 0f else distance.coerceIn(0f, viewport.toFloat())
            alphaFrom[page] = if (slides(page) || forward || page < fadingOutUntil) alphaNow[page] else 0f
        }
    }

    /** 目标滚动量在途中变了 (上方内容长高、页内露出晚到一拍): 按目标摆的页跟着变, 与滚动量同时改就等于画面不动. */
    fun retarget(target: Int) {
        this.target = target.toFloat()
    }

    /** 第 [page] 页滑动 (不透明); false = 原地淡. */
    fun slides(page: Int): Boolean = page >= boundary

    /** 时间进度 [progress] (线性 0..1) 时第 [page] 页按哪个滚动量画: 图层的纵向位移 = 实际滚动量 - 它. */
    fun scrollOf(page: Int, progress: Float): Float {
        val moved = TvDetailsScrollEasing.transform(progress)
        return when {
            slides(page) -> if (forward) target - travel[page] * (1f - moved) else from[page] - travel[page] * moved
            forward -> from[page] + rise * moved
            else -> target + rise * (1f - moved)
        }
    }

    /** 原地淡的页不计 [rise] 那点位移时按哪个滚动量画 (判断它露在屏上多少用). */
    fun restScrollOf(page: Int): Float = if (forward) from[page] else target

    /** 时间进度 [progress] 时第 [page] 页的不透明度. */
    fun alphaOf(page: Int, progress: Float): Float {
        val start = alphaFrom[page]
        return when {
            slides(page) -> start + (1f - start) * segment(progress, 0f, FADE_OUT_END)
            forward -> start * (1f - segment(progress, 0f, FADE_OUT_END))
            else -> start + (1f - start) * segment(progress, FADE_IN_START, FADE_IN_END)
        }
    }

    private fun segment(progress: Float, start: Float, end: Float): Float =
        FastOutSlowInEasing.transform(((progress - start) / (end - start)).coerceIn(0f, 1f))

    private companion object {
        /** 往下翻时上一页淡没的时刻: 滑上来的页这时已走过大半屏. */
        const val FADE_OUT_END = 0.4f

        /** 往上翻时上一页从何时淡入、何时完全显出来. */
        const val FADE_IN_START = 0.2f
        const val FADE_IN_END = 0.8f
    }
}

/** 换页与页内滚动共用的曲线, 拟合自 Prime Video 详情页往下翻的逐帧位移 (均方根误差 0.8%). */
internal val TvDetailsScrollEasing = CubicBezierEasing(0.30f, 0.20f, 0.00f, 0.80f)

/** 一次换页的时长. */
internal const val TV_DETAILS_SWAP_MILLIS = 300

/**
 * 换页之后这么久才接受下一次换页: 长按的连发约 50ms 一次, 不设闸时中间几页一帧都露不出来, 看着像直接跳到最后一页.
 * 取值让长按约每秒翻 3.7 页, 且上一次换页已基本到位.
 */
internal const val TV_DETAILS_SWAP_STEP_MILLIS = 270

/**
 * 从首屏往下翻时背景过多久才开始变: 选集卡这时已走过大半 (头几帧要重画的只有卡片), 又赶在选集页的文字显出来之前 ——
 * 文字的颜色按变过之后的背景配, 浅色主题下是黑字, 背后还是原图时看不清.
 */
internal const val TV_DETAILS_BACKDROP_DIM_DELAY_MILLIS = 90L

/** 背景变暗 (离开首屏) 的时长; 翻回首屏时变亮与换页同时走完. */
internal const val TV_DETAILS_BACKDROP_DIM_MILLIS = 250
