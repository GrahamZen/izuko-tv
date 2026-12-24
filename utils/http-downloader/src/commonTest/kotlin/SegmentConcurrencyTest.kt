/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class SegmentConcurrencyTest {
    private val mib = 1024L * 1024
    private val window = 10.seconds

    /** 照 [rateOf] (路数 → 每秒多少 MiB) 跑 [windows] 个窗口, 回每个窗口之后的路数. */
    private fun SegmentConcurrency.run(windows: Int, rateOf: (Int) -> Double): List<Int> = List(windows) {
        record((rateOf(limit) * mib * window.inWholeSeconds).toLong())
        tick(window)
        limit
    }

    @Test
    fun `climbs while more connections keep adding speed and stops at the maximum`() {
        val c = SegmentConcurrency(initial = 4, max = 16)
        val limits = c.run(80) { it.toDouble() }
        assertEquals(16, c.settled, "settled at $limits")
        assertTrue(limits.indexOf(16) < 30, "reaches the maximum in a few minutes: $limits")
        assertTrue(limits.drop(30).count { it == 16 } > 40, "stays there apart from short probes: $limits")
    }

    @Test
    fun `doubles at first so that one episode is long enough to benefit`() {
        val c = SegmentConcurrency(initial = 4, max = 32)
        assertEquals(SegmentConcurrency.RAMP_WINDOW, c.window)
        val limits = c.run(6) { it.toDouble() }
        assertEquals(listOf(4, 8, 8, 16, 16, 32), limits) // 每个窗口 5 秒: 半分钟到 32 路
        c.run(2) { it.toDouble() }
        assertEquals(32, c.settled)
        assertFalse(c.ramping)
        assertEquals(SegmentConcurrency.WINDOW, c.window)
    }

    @Test
    fun `doubling past the top goes back at once and continues in small steps`() {
        // 设备到 10 路就满了, 再多还更慢
        val c = SegmentConcurrency(initial = 4, max = 32)
        val limits = c.run(20) { if (it <= 10) it.toDouble() else 9.0 }
        assertEquals(2, limits.count { it == 16 }, "one try of 16: $limits")
        assertTrue(limits.none { it > 16 }, "never beyond: $limits")
        assertEquals(10, c.settled, "small steps find the top: $limits")
    }

    @Test
    fun `does not try fewer connections right after more proved useful`() {
        val c = SegmentConcurrency(initial = 16, max = 32)
        val limits = c.run(11) { it.toDouble() }
        assertEquals(2, limits.indexOf(32) + 1, "one doubling: $limits")
        assertTrue(limits.drop(1).all { it == 32 }, "no step down for the first minute: $limits")
    }

    @Test
    fun `slow connections reach their maximum in half a minute`() {
        val c = SegmentConcurrency(initial = SLOW_CONNECTIONS_HINT, max = MAX_SLOW_SEGMENTS, slowConnections = true)
        val limits = c.run(6) { it / 32.0 } // 每条连接 32 KB/s
        assertEquals(listOf(16, 32, 32, 48, 48, 48), limits) // 每个窗口 5 秒
        assertEquals(48, c.settled)
        assertTrue(c.run(60) { it / 32.0 }.all { it == 48 }, "never tries fewer")
    }

    @Test
    fun `slow connections that slow down after a while still count as faster together`() {
        val c = SegmentConcurrency(initial = SLOW_CONNECTIONS_HINT, max = MAX_SLOW_SEGMENTS, slowConnections = true)
        var window = 0
        // 真机: 16 路 791 KiB/s, 开到 32 路时 957, 之后每条越来越慢
        val limits = c.run(6) { it * listOf(49, 49, 30, 30, 22, 20)[window++] / 1024.0 }
        assertEquals(48, limits.last(), "$limits")
    }

    @Test
    fun `slow connections go back when more are clearly slower and when they fail`() {
        val c = SegmentConcurrency(initial = SLOW_CONNECTIONS_HINT, max = MAX_SLOW_SEGMENTS, slowConnections = true)
        val limits = c.run(6) { if (it <= 20) 1.0 else 0.5 }
        assertEquals(listOf(16, 32), limits.take(2))
        assertTrue(limits.last() <= 20, "$limits")
        val atTop = SegmentConcurrency(initial = 48, max = MAX_SLOW_SEGMENTS, rampUp = false, slowConnections = true)
        atTop.run(3) { it / 32.0 }
        atTop.failed()
        assertEquals(36, atTop.run(1) { it / 32.0 }.single())
        assertTrue(48 in atTop.run(30) { it / 32.0 }, "climbs again later")
    }

    @Test
    fun `starts from a learned number without doubling`() {
        val c = SegmentConcurrency(initial = 10, max = 32, rampUp = false)
        val limits = c.run(4) { minOf(it, 10).toDouble() }
        assertTrue(limits.all { it in 10..12 }, "small steps only: $limits")
    }

    @Test
    fun `failures while doubling go back to the number before`() {
        val c = SegmentConcurrency(initial = 8, max = 32)
        c.run(2) { it.toDouble() }
        assertEquals(16, c.limit)
        c.record(80 * mib)
        c.failed()
        c.tick(window)
        assertEquals(8, c.limit)
        assertFalse(c.ramping)
        assertTrue(c.run(5) { it.toDouble() }.all { it == 8 }, "waits before trying again")
    }

    @Test
    fun `settles where the device tops out`() {
        // 设备到 10 路就满了 (CPU 或写盘): 再多开不涨
        val c = SegmentConcurrency(initial = 4, max = 16)
        val limits = c.run(120) { minOf(it, 10).toDouble() }
        assertEquals(10, c.settled, "settled at $limits")
        assertTrue(limits.drop(40).all { it in 8..12 }, "only short probes around the top: $limits")
    }

    @Test
    fun `uses fewer connections when fewer are just as fast`() {
        val c = SegmentConcurrency(initial = 16, max = 16)
        c.run(120) { minOf(it, 6).toDouble() }
        assertTrue(c.settled in 6..7, "settled at ${c.settled}")
    }

    @Test
    fun `backs off when segments fail`() {
        val c = SegmentConcurrency(initial = 8, max = 16)
        c.record(80 * mib)
        c.failed()
        val change = c.tick(window)
        assertEquals(6, c.limit)
        assertEquals(8, change?.from)
        // 出错之后先停一阵, 不马上又往上试
        assertTrue(c.run(5) { it.toDouble() }.all { it == 6 })
    }

    @Test
    fun `windows spent yielding to playback do not count`() {
        val c = SegmentConcurrency(initial = 8, max = 16)
        c.run(1) { it.toDouble() } // 起量的那个窗口
        repeat(10) {
            // 大半时间在等令牌 (给播放让路), 速度说明不了路数
            c.record(mib)
            c.gated(window * 8 * 0.5)
            assertNull(c.tick(window))
        }
        assertEquals(8, c.limit)
    }

    @Test
    fun `slots follow the limit both ways`() = runTest {
        val slots = SegmentSlots(initial = 2, max = 4)
        slots.acquire()
        slots.acquire()
        var third = false
        launch {
            slots.acquire()
            third = true
        }
        runCurrent()
        assertFalse(third, "two at a time")
        slots.setLimit(3)
        runCurrent()
        assertTrue(third, "a third one once the limit is raised")

        // 收紧时等正在下的段让出名额: 三段在下时收紧到两段, 让出的名额先给收紧用掉, 排着的第四段还进不来
        val lowering = launch { slots.setLimit(2) }
        runCurrent()
        assertFalse(lowering.isCompleted, "waits for a running segment to finish")
        var fourth = false
        launch {
            slots.acquire()
            fourth = true
        }
        runCurrent()
        slots.release()
        runCurrent()
        assertTrue(lowering.isCompleted)
        assertFalse(fourth)
        slots.release()
        runCurrent()
        assertTrue(fourth)
    }
}
