/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import kotlin.math.E
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 平板模式的触屏滚动手感, 与 iPad 上的 Compose 列表 (Compose Multiplatform 的 iOS 实现) 同一套数: 甩出去按 UIScrollView 的减速,
 * 拉过头按橡皮筋, 弹回用两种刚度的临界阻尼弹簧; 横排卡片行松手按手速落到停位上.
 */
class TvTouchScrollPhysicsTest {
    @Test
    fun `fling slows down at the iOS rate`() {
        val v = 3000f
        // 每毫秒乘 0.998
        assertEquals(v * 0.998f, TvTouchScrollPhysics.flingVelocityAt(v, MS), 0.5f)
        assertEquals(-v * 0.998f, TvTouchScrollPhysics.flingVelocityAt(-v, MS), 0.5f)
    }

    @Test
    fun `fling stops when less than half a pixel is left`() {
        for (v in listOf(500f, 3000f, -8000f)) {
            val nanos = TvTouchScrollPhysics.flingNanos(v)
            val left = TvTouchScrollPhysics.flingDistance(v) - TvTouchScrollPhysics.flingTravelled(v, nanos)
            assertEquals(0.5f, abs(left), 0.01f)
        }
        // 一共滚「松手速度 / 2.002」
        assertEquals(1498.5f, TvTouchScrollPhysics.flingDistance(3000f), 1f)
        // 3000 px/s 松手要滚 4 秒才停稳
        assertEquals(4.0f, TvTouchScrollPhysics.flingNanos(3000f) / 1e9f, 0.01f)
    }

    @Test
    fun `rubber band gets heavier and never passes the viewport`() {
        val d = 1600f
        val small = TvTouchScrollPhysics.rubberBand(100f, d)
        val large = TvTouchScrollPhysics.rubberBand(1000f, d)
        assertTrue(small in 0f..100f)
        // 越拉越沉: 多拉的那段画面挪得比前一段少
        assertTrue(large - TvTouchScrollPhysics.rubberBand(900f, d) < small)
        assertTrue(TvTouchScrollPhysics.rubberBand(1_000_000f, d) < d)
        assertEquals(-small, TvTouchScrollPhysics.rubberBand(-100f, d))
    }

    @Test
    fun `a detent follows the finger up to it and pulls heavier past it`() {
        val d = 1600f
        val detent = 240f
        assertEquals(100f, TvTouchScrollPhysics.detentOffset(100f, detent, d))
        assertEquals(detent, TvTouchScrollPhysics.detentOffset(detent, detent, d))
        // 过了停靠位还拉得动, 照橡皮筋: 挪得比手指少
        val past = TvTouchScrollPhysics.detentOffset(detent + 200f, detent, d)
        assertTrue(past > detent && past < detent + 200f, "过了停靠位: $past")
        assertEquals(detent + TvTouchScrollPhysics.rubberBand(200f, d), past)
        // 终点那头、没有停靠位照常是橡皮筋
        assertEquals(TvTouchScrollPhysics.rubberBand(-100f, d), TvTouchScrollPhysics.detentOffset(-100f, detent, d))
        assertEquals(TvTouchScrollPhysics.rubberBand(100f, d), TvTouchScrollPhysics.detentOffset(100f, 0f, d))
    }

    @Test
    fun `the overscroll behind a shown offset maps back to it`() {
        val d = 1600f
        for (detent in listOf(0f, 240f)) {
            for (overscroll in listOf(-300f, 0f, 50f, 240f, 600f)) {
                val shown = TvTouchScrollPhysics.detentOffset(overscroll, detent, d)
                assertEquals(overscroll, TvTouchScrollPhysics.detentOverscroll(shown, detent, d), 0.5f, "停靠位 $detent, 拉了 $overscroll")
            }
        }
    }

    @Test
    fun `letting go settles on the detent past half of it or with a flick`() {
        val detent = 240f
        assertEquals(detent, TvTouchScrollPhysics.detentSettle(130f, 0f, detent))
        assertEquals(0f, TvTouchScrollPhysics.detentSettle(100f, 0f, detent))
        // 拉得不多但往外一甩: 落点过半
        assertEquals(detent, TvTouchScrollPhysics.detentSettle(40f, 400f, detent))
        // 拉到停靠位但往回一甩: 收回去
        assertEquals(0f, TvTouchScrollPhysics.detentSettle(detent, -600f, detent))
        assertEquals(0f, TvTouchScrollPhysics.detentSettle(200f, 0f, 0f))
    }

    @Test
    fun `release spring settles within half a second without overshooting`() {
        val spring = TvTouchScrollPhysics.spring(TvTouchScrollPhysics.RELEASE_STIFFNESS)
        val x0 = 200f
        val nanos = spring.getDurationNanos(x0, 0f, 0f)
        assertTrue(nanos / 1e9f in 0.3f..0.6f, "落定要 ${nanos / 1e9f} 秒")
        // 临界阻尼: 从拉开的地方静止松手, 一路回到边上, 不越过去
        var t = 0L
        while (t < nanos) {
            assertTrue(spring.getValueFromNanos(t, x0, 0f, 0f) >= -0.01f)
            t += 10 * MS
        }
    }

    @Test
    fun `a fling into the edge bounces out by v over omega e then comes back`() {
        val spring = TvTouchScrollPhysics.spring(TvTouchScrollPhysics.BOUNCE_STIFFNESS)
        val v = 3000f
        var peak = 0f
        var t = 0L
        while (t < 1_000 * MS) {
            peak = maxOf(peak, spring.getValueFromNanos(t, 0f, 0f, v))
            t += MS
        }
        assertEquals(v / (sqrt(TvTouchScrollPhysics.BOUNCE_STIFFNESS) * E.toFloat()), peak, 0.5f)
        val nanos = spring.getDurationNanos(0f, 0f, v)
        assertTrue(abs(spring.getValueFromNanos(nanos, 0f, 0f, v)) < 1f)
    }

    // 横排卡片行: 卡片相距 300, 此刻往前 100 就有一张贴着行首, 往回能滚 1900、往前能滚 2500
    private val stops = TvRowStops(phase = 100f, step = 300f, min = -1900f, max = 2500f)

    @Test
    fun `a row lands on the stop nearest to where the flick would carry it`() {
        // 落点预估 = 速度 × 0.3 秒
        assertEquals(1000f, TvTouchScrollPhysics.rowLanding(3000f, stops, minFlingVelocity = 500f)!!, 0.01f)
        assertEquals(-800f, TvTouchScrollPhysics.rowLanding(-3000f, stops, minFlingVelocity = 500f)!!, 0.01f)
        // 松手没速度: 最近的停位
        assertEquals(100f, TvTouchScrollPhysics.rowLanding(0f, stops, minFlingVelocity = 500f)!!, 0.01f)
        assertEquals(-50f, TvTouchScrollPhysics.rowLanding(0f, TvRowStops(-50f, 300f, -1900f, 2500f), minFlingVelocity = 500f)!!, 0.01f)
    }

    @Test
    fun `a row flicked past either end flings on and a slow one stops at the end`() {
        assertEquals(null, TvTouchScrollPhysics.rowLanding(9000f, stops, minFlingVelocity = 500f))
        assertEquals(null, TvTouchScrollPhysics.rowLanding(-7000f, stops, minFlingVelocity = 500f))
        // 贴着行首、往回慢慢松手: 停在行首
        val atStart = TvRowStops(phase = 0f, step = 300f, min = 0f, max = 2500f)
        assertEquals(0f, TvTouchScrollPhysics.rowLanding(-400f, atStart, minFlingVelocity = 500f)!!, 0.01f)
        // 尽头不在卡片停位上: 落点离尽头更近就停在尽头, 离卡片停位更近就停在卡片上
        val nearEnd = TvRowStops(phase = 100f, step = 300f, min = -1900f, max = 180f)
        assertEquals(180f, TvTouchScrollPhysics.rowLanding(480f, nearEnd, minFlingVelocity = 500f)!!, 0.01f)
        assertEquals(100f, TvTouchScrollPhysics.rowLanding(420f, nearEnd, minFlingVelocity = 500f)!!, 0.01f)
    }

    @Test
    fun `the landing starts at the finger speed and comes to rest on the stop within a second`() {
        val spec = TvTouchScrollPhysics.rowLandingSpec
        for ((distance, velocity) in listOf(1000f to 3000f, -800f to -3000f, 100f to 0f, -100f to 600f, 200f to 50f)) {
            val nanos = spec.getDurationNanos(0f, distance, velocity)
            assertTrue(nanos in 199 * MS..801 * MS, "时长 ${nanos / MS} ms ($distance, $velocity)")
            assertEquals(velocity, spec.getVelocityFromNanos(0L, 0f, distance, velocity), 0.01f)
            assertEquals(distance, spec.getValueFromNanos(nanos, 0f, distance, velocity), 0.01f)
            assertEquals(0f, spec.getVelocityFromNanos(nanos, 0f, distance, velocity), 0.01f)
        }
        // 顺着手的方向: 2 × 距离 / 速度, 不倒回来也不冲过头
        assertEquals(666L, spec.getDurationNanos(0f, 1000f, 3000f) / MS)
        var last = 0f
        for (ms in 0..666 step 6) {
            val x = spec.getValueFromNanos(ms * MS, 0f, 1000f, 3000f)
            assertTrue(x >= last && x <= 1000.01f, "$ms ms 时在 $x")
            last = x
        }
    }

    @Test
    fun `a tap goes through a slow scroll and only stops a fast one`() {
        val limit = TvTouchScrollPhysics.TAP_THROUGH_MAX_SPEED_DP
        assertTrue(TvTouchScrollPhysics.tapPassesScroll(0f))
        assertTrue(TvTouchScrollPhysics.tapPassesScroll(limit - 1f))
        assertTrue(TvTouchScrollPhysics.tapPassesScroll(-(limit - 1f)))
        assertFalse(TvTouchScrollPhysics.tapPassesScroll(limit))
        assertFalse(TvTouchScrollPhysics.tapPassesScroll(-2000f))
    }

    @Test
    fun `a tap goes through a bounce only when it is close to rest and slow`() {
        val near = TvTouchScrollPhysics.TAP_THROUGH_MAX_BOUNCE_DP - 1f
        assertTrue(TvTouchScrollPhysics.tapPassesBounce(near, -60f))
        assertTrue(TvTouchScrollPhysics.tapPassesBounce(-near, 60f))
        // 冲到最远那一刻速度为 0, 离得还远
        assertFalse(TvTouchScrollPhysics.tapPassesBounce(60f, 0f))
        // 刚冲出去: 离得近, 但快
        assertFalse(TvTouchScrollPhysics.tapPassesBounce(near, 2000f))
    }

    private companion object {
        const val MS = 1_000_000L
    }
}
