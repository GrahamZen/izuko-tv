/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class SegmentPaceTest {
    private val mib = 1024L * 1024
    private val time = TestTimeSource()
    private val pace = SegmentPace(timeSource = time)

    private fun running(bytes: Long, seconds: Int) = pace.start().apply { update(bytes, seconds.seconds) }

    @Test
    fun `a connection far slower than the other segments crawls`() {
        running(4 * mib, 4)
        running(5 * mib, 4)
        val slow = running(60 * 1024, 4) // 15 KiB/s, 别的约 1.1 MiB/s
        assertEquals(5 * mib / 4, pace.crawlingAgainst(slow), "the upper median of the other segments")
        assertNull(pace.crawlingAgainst(running(3 * mib, 4)), "a connection at the usual speed")
    }

    @Test
    fun `a connection is not judged before it has run for a while`() {
        running(4 * mib, 4)
        running(4 * mib, 4)
        assertNull(pace.crawlingAgainst(running(0, 2)))
        assertNotNull(pace.crawlingAgainst(running(0, 3)))
    }

    @Test
    fun `nothing crawls without two other segments to compare with`() {
        running(4 * mib, 4)
        assertNull(pace.crawlingAgainst(running(0, 10)))
    }

    @Test
    fun `connections that are all slow are left alone`() {
        // 非会员每路几十 KB/s, 或者网络本身变差: 别的段此刻一样慢, 不算被压慢
        running(150 * 1024, 4)
        running(120 * 1024, 4)
        assertNull(pace.crawlingAgainst(running(100 * 1024, 4)))
    }

    @Test
    fun `segments that finished lately count and old ones do not`() {
        repeat(2) { pace.finish(running(5 * mib, 5), completed = true) }
        val slow = running(30 * 1024, 4)
        assertNotNull(pace.crawlingAgainst(slow))
        time += 11.seconds
        assertNull(pace.crawlingAgainst(slow), "fast segments from before the network got worse are not compared with")
    }

    @Test
    fun `data that piled up while nothing was read does not make the other segments look fast`() {
        // 给播放让路停了几秒, 数据已经收进内存, 放开后 0.1 秒就读完: 真实速度约 1 MiB/s
        val finished = List(3) { pace.start() }
        val stillRunning = pace.start()
        val normal = pace.start()
        time += 5.seconds
        finished.forEach { it.update(5 * mib, 100.milliseconds); pace.finish(it, completed = true) }
        stillRunning.update(5 * mib, 3.seconds)
        normal.update(700 * 1024, 4.seconds) // 175 KiB/s
        assertNull(pace.crawlingAgainst(normal), "slower than the others but not crawling")
        normal.update(60 * 1024, 4.seconds) // 15 KiB/s
        assertEquals(mib, pace.crawlingAgainst(normal))
    }

    @Test
    fun `small or unfinished segments do not count`() {
        // 开头几十 KB 常一下就到, 不代表限速后的速度; 没下完的 (重下、取消) 也不算
        repeat(2) { pace.finish(pace.start().apply { update(64 * 1024, 10.milliseconds) }, completed = true) }
        repeat(2) { pace.finish(running(5 * mib, 5), completed = false) }
        assertNull(pace.crawlingAgainst(running(0, 10)))
    }
}
