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
import kotlin.test.assertTrue

/**
 * 平板模式的触屏滚动手感, 与 iPad 上的 Compose 列表 (Compose Multiplatform 的 iOS 实现) 同一套数: 甩出去按 UIScrollView 的减速,
 * 拉过头按橡皮筋, 弹回用两种刚度的临界阻尼弹簧.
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

    private companion object {
        const val MS = 1_000_000L
    }
}
