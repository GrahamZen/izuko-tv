/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BufferStallClockTest {
    /** 等着数据轮询 [polls] 次 (每次 250 毫秒), 每次缓冲长 [step] 秒; 返回请求了几次重开 */
    private fun BufferStallClock.waitWhileGrowing(polls: Int, step: Double, start: Double = 10.0): Int {
        var loaded = start
        var requests = 0
        repeat(polls) {
            loaded += step
            if (check(loaded, waiting = true, pollMillis = 250)) requests++
        }
        return requests
    }

    @Test
    fun `slow but steady buffering is not a stall`() {
        val clock = BufferStallClock()
        // 每次只长 0.04 秒, 40 次共长 1.6 秒 (10 秒)
        assertEquals(0, clock.waitWhileGrowing(polls = 40, step = 0.04))
    }

    @Test
    fun `buffering that does not grow at all asks for a reopen after 8 seconds`() {
        val clock = BufferStallClock()
        assertFalse(clock.check(10.0, waiting = true, pollMillis = 250))
        assertEquals(1, clock.waitWhileGrowing(polls = 32, step = 0.0))
        assertEquals(8_000L, clock.stalledFor)
    }

    @Test
    fun `growth well under the threshold per poll still adds up`() {
        val clock = BufferStallClock()
        // 0.01 秒一次: 6 次才攒够 0.05 秒, 远不到 8 秒的 32 次
        assertEquals(0, clock.waitWhileGrowing(polls = 64, step = 0.01))
    }

    @Test
    fun `a drop in buffered data counts as a change`() {
        val clock = BufferStallClock()
        clock.waitWhileGrowing(polls = 20, step = 0.0)
        // 拖动后旧的缓冲被丢掉: 从这里重新算, 不接着之前的 5 秒
        assertFalse(clock.check(2.0, waiting = true, pollMillis = 250))
        assertEquals(0, clock.waitWhileGrowing(polls = 20, step = 0.0, start = 2.0))
        assertTrue(clock.waitWhileGrowing(polls = 12, step = 0.0, start = 2.0) == 1)
    }
}
