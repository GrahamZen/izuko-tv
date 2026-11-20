/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.animation.core.FloatDecayAnimationSpec
import androidx.compose.animation.core.FloatSpringSpec
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sign

/**
 * 平板模式 (安卓平板装了 TV 包, 见 [LocalTvTouchInputEnabled]) 的触屏滚动手感, 与 iPad 上的 Compose 列表 (Compose Multiplatform 的 iOS 实现:
 * CupertinoFlingBehavior、CupertinoScrollDecayAnimationSpec、CupertinoOverscrollEffect) 用同一套数:
 * - **甩出去** ([flingDecay]): 速度每毫秒乘 [IOS_DECELERATION_RATE] (UIScrollView 的 normal 减速), 剩下的路不到半像素就停.
 *   松手速度不到 [MIN_FLING_VELOCITY_DP] 不甩, 当场停住.
 * - **拉过头**: 橡皮筋 ([rubberBand]) —— 手指拉过头 x, 画面只挪 (1 − 1 / (x·c / d + 1))·d (c = [RUBBER_BAND_COEFFICIENT], d = 视口长),
 *   越拉越沉, 最多挪一个视口. 往回拖时先收拉出去的那截, 收完再滚内容.
 * - **弹回** ([spring]): 临界阻尼弹簧, 推的是「手指拉过头多少」, 画面照橡皮筋跟着. 拉着松手、速度朝里或不动: [RELEASE_STIFFNESS],
 *   越过边界就停下, 剩下的速度接着甩内容. 甩到头、往外甩着松手: [BOUNCE_STIFFNESS], 带着那一刻的速度先冲出去再回来.
 *
 * 原生列表 (ui-tv 的 TvNativeTouchScroll) 与 Compose 列表 ([tvTouchFlingBehavior]、TV 根部给的 [tvTouchScroll]) 共用这里的数.
 * 电视上不用 (没有手指拖动与甩动); iPad 上 Compose 本来就是这一套, 也不用.
 */
object TvTouchScrollPhysics {
    /** UIScrollView.DecelerationRate.normal: 每过一毫秒速度乘这么多. */
    const val IOS_DECELERATION_RATE: Float = 0.998f

    /**
     * 松手速度 (dp/s) 不到它就不甩. iOS 实现按 500 px/s 算 (iPad 两倍屏), 这里换成 dp, 各种密度的平板手指同样快慢时一样.
     */
    const val MIN_FLING_VELOCITY_DP: Float = 250f

    /** 甩出去的减速曲线: v(t) = v0·[IOS_DECELERATION_RATE]^(1000·t), 一共滚 v0 / k (k = −1000·ln 0.998 ≈ 2.0 /秒). */
    val flingDecay: FloatDecayAnimationSpec = IosScrollDecay

    /** 以 [velocity] (px/s, 带符号) 甩出去, 停下前一共滚多远 (px, 带符号). */
    fun flingDistance(velocity: Float): Float = flingDecay.getTargetValue(0f, velocity)

    /** 以 [velocity] 甩出去, 滚到剩下的路不到半像素要多久 (纳秒). */
    fun flingNanos(velocity: Float): Long = flingDecay.getDurationNanos(0f, velocity)

    /** 甩出去 [nanos] 时已经滚了多远 (px, 带符号). */
    fun flingTravelled(velocity: Float, nanos: Long): Float = flingDecay.getValueFromNanos(nanos, 0f, velocity)

    /** 甩出去 [nanos] 时的速度 (px/s, 带符号). */
    fun flingVelocityAt(velocity: Float, nanos: Long): Float = flingDecay.getVelocityFromNanos(nanos, 0f, velocity)

    /** UIScrollView 的橡皮筋系数. */
    const val RUBBER_BAND_COEFFICIENT: Float = 0.55f

    /** 手指拉过头 [overscroll] (px, 带符号) 时画面挪多少 (px, 带符号); [dimension] = 视口在拉的方向上的长度. */
    fun rubberBand(overscroll: Float, dimension: Float): Float {
        if (dimension <= 0f) return 0f
        val x = abs(overscroll)
        return sign(overscroll) * (1f - 1f / (x * RUBBER_BAND_COEFFICIENT / dimension + 1f)) * dimension
    }

    /** [rubberBand] 反过来: 画面挪了 [offset] (px, 带符号, 不到 [dimension]) 时手指拉过头了多少. */
    fun rubberBandInverse(offset: Float, dimension: Float): Float {
        if (dimension <= 0f) return 0f
        val y = abs(offset).coerceAtMost(dimension * 0.999f)
        return sign(offset) * (1f / (1f - y / dimension) - 1f) * dimension / RUBBER_BAND_COEFFICIENT
    }

    /**
     * 起点那头有一档停靠位 [detent] (px, 内容挪的量; 0 = 没有) 时, 手指拉过头 [overscroll] (px, 带符号) 内容挪多少: 停靠位以内跟手 (1:1),
     * 过了停靠位接着拉得动、照橡皮筋越拉越沉 (松手落在停靠位, 见 [detentSettle]); 终点那头 (负) 照常是橡皮筋.
     * 常见于能拉出来停住的头部 (iOS 18 照片的图库网格).
     */
    fun detentOffset(overscroll: Float, detent: Float, dimension: Float): Float = when {
        detent <= 0f || overscroll <= 0f -> rubberBand(overscroll, dimension)
        overscroll <= detent -> overscroll
        else -> detent + rubberBand(overscroll - detent, dimension)
    }

    /** [detentOffset] 反过来: 内容挪了 [offset] (起点那头, ≥ 0) 时手指拉过头了多少. */
    fun detentOverscroll(offset: Float, detent: Float, dimension: Float): Float = when {
        detent <= 0f || offset <= 0f -> rubberBandInverse(offset, dimension)
        offset <= detent -> offset
        else -> detent + rubberBandInverse(offset - detent, dimension)
    }

    /**
     * 有停靠位 [detent] 时松手停在哪: 内容挪了 [offset] (px)、速度 [velocity] (px/s, 往外拉的方向为正), 按 iOS 的落点预估
     * (位置 + 照甩出去的减速还会走的路, 同 UIScrollView) 过了停靠位的一半就停在停靠位, 否则回 0.
     */
    fun detentSettle(offset: Float, velocity: Float, detent: Float): Float =
        if (detent > 0f && offset + flingDistance(velocity) >= detent / 2f) detent else 0f

    /** 拉着松手 (速度朝里或不动) 的弹簧刚度 (质量 1, ω = √300 ≈ 17 /秒, 从静止约半秒落定); 吸到停靠位也用它. */
    const val RELEASE_STIFFNESS: Float = 300f

    /** 甩到头冲出去、往外甩着松手的弹簧刚度 (ω = √120 ≈ 11 /秒; 以速度 v 起步最远冲出 v / (ω·e)). */
    const val BOUNCE_STIFFNESS: Float = 120f

    /** 弹簧在离边不到它 (px)、速度也小到同一量级时算落定. */
    const val SPRING_VISIBILITY_THRESHOLD: Float = 0.5f

    /** 刚度 [stiffness] 的临界阻尼弹簧. */
    fun spring(stiffness: Float): FloatSpringSpec =
        FloatSpringSpec(dampingRatio = 1f, stiffness = stiffness, visibilityThreshold = SPRING_VISIBILITY_THRESHOLD)
}

/** UIScrollView 的减速 (同 Compose Multiplatform 的 CupertinoScrollDecayAnimationSpec): 剩下的路不到半像素就停. */
private object IosScrollDecay : FloatDecayAnimationSpec {
    private val rate = TvTouchScrollPhysics.IOS_DECELERATION_RATE

    /** 1000·ln(rate), 负数. */
    private val coefficient = 1000f * ln(rate)

    override val absVelocityThreshold: Float = 0.5f

    override fun getTargetValue(initialValue: Float, initialVelocity: Float): Float =
        initialValue - initialVelocity / coefficient

    override fun getValueFromNanos(playTimeNanos: Long, initialValue: Float, initialVelocity: Float): Float {
        val seconds = playTimeNanos / 1e9f
        return initialValue + (rate.pow(1000f * seconds) - 1f) / coefficient * initialVelocity
    }

    override fun getDurationNanos(initialValue: Float, initialVelocity: Float): Long {
        val speed = abs(initialVelocity)
        if (speed < absVelocityThreshold) return 0
        val seconds = ln(-coefficient * absVelocityThreshold / speed) / coefficient
        return (seconds * 1e9f).toLong().coerceAtLeast(0)
    }

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: Float, initialVelocity: Float): Float =
        initialVelocity * rate.pow(1000f * (playTimeNanos / 1e9f))
}
