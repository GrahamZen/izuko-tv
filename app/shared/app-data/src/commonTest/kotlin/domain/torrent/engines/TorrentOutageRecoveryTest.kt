/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.engines

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.torrent.engines.TorrentOutageRecovery.BtActivity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class TorrentOutageRecoveryTest {
    private class Harness(private val scope: TestScope) {
        var activity = BtActivity(waiting = false, receiving = false)
        var reachable = true
        var supported = true
        val system = MutableSharedFlow<Unit>()
        val probes = mutableListOf<Long>()
        val reconnects = mutableListOf<String>()

        val recovery = TorrentOutageRecovery(
            activity = { activity },
            systemRecoveries = system,
            internetReachable = {
                probes += scope.testScheduler.currentTime
                reachable
            },
            reconnect = {
                reconnects += it
                supported
            },
            timeSource = scope.testScheduler.timeSource,
        )

        fun start(): Job = scope.backgroundScope.launch { recovery.run() }.also { scope.runCurrent() }

        fun advance(duration: Duration) {
            scope.advanceTimeBy(duration)
            scope.runCurrent()
        }

        fun stalled() {
            activity = BtActivity(waiting = true, receiving = false)
        }

        fun receiving() {
            activity = BtActivity(waiting = true, receiving = true)
        }
    }

    @Test
    fun `reconnects when the system network comes back`() = runTest {
        val h = Harness(this)
        h.start()
        h.system.emit(Unit)
        h.advance(1.seconds)
        assertEquals(listOf("the system network is back"), h.reconnects)
    }

    @Test
    fun `probes the internet once torrents have received nothing for a minute`() = runTest {
        val h = Harness(this)
        h.stalled()
        h.start()
        h.advance(65.seconds)
        assertEquals(emptyList(), h.probes)
        h.advance(15.seconds)
        assertEquals(1, h.probes.size)
    }

    @Test
    fun `a stall while the internet answers is not an outage`() = runTest {
        val h = Harness(this)
        h.stalled()
        h.start()
        h.advance(10.minutes)
        assertEquals(1, h.probes.size)
        assertEquals(emptyList(), h.reconnects)
    }

    @Test
    fun `reconnects once the internet answers again after an outage`() = runTest {
        val h = Harness(this)
        h.reachable = false
        h.stalled()
        h.start()
        h.advance(80.seconds)
        assertEquals(1, h.probes.size)
        h.advance(65.seconds)
        assertEquals(3, h.probes.size)
        assertEquals(emptyList(), h.reconnects)

        h.reachable = true
        h.advance(40.seconds)
        assertEquals(listOf("the internet answers again"), h.reconnects)

        // 重新连过了还收不到: 是没人做种, 不再探
        val probesAfterRecovery = h.probes.size
        h.advance(10.minutes)
        assertEquals(probesAfterRecovery, h.probes.size)
        assertEquals(1, h.reconnects.size)
    }

    @Test
    fun `reconnects when data arrives again during an outage`() = runTest {
        val h = Harness(this)
        h.reachable = false
        h.stalled()
        h.start()
        h.advance(80.seconds)
        h.receiving()
        h.advance(15.seconds)
        assertEquals(listOf("data is arriving again"), h.reconnects)
    }

    @Test
    fun `does not probe while nothing waits for data`() = runTest {
        val h = Harness(this)
        h.start()
        h.advance(10.minutes)
        assertEquals(emptyList(), h.probes)
    }

    @Test
    fun `a new stall after data flowed again is checked again`() = runTest {
        val h = Harness(this)
        h.stalled()
        h.start()
        h.advance(80.seconds)
        assertEquals(1, h.probes.size)
        h.receiving()
        h.advance(20.seconds)
        h.stalled()
        h.advance(80.seconds)
        assertEquals(2, h.probes.size)
    }

    @Test
    fun `an outage seen while nothing waits is probed again once something waits`() = runTest {
        val h = Harness(this)
        h.reachable = false
        h.stalled()
        h.start()
        h.advance(80.seconds)
        h.activity = BtActivity(waiting = false, receiving = false)
        h.advance(5.minutes)
        assertEquals(1, h.probes.size)
        h.reachable = true
        h.stalled()
        h.advance(15.seconds)
        assertEquals(2, h.probes.size)
        assertEquals(listOf("the internet answers again"), h.reconnects)
    }

    @Test
    fun `reconnects at most once in thirty seconds`() = runTest {
        val h = Harness(this)
        h.start()
        h.system.emit(Unit)
        h.advance(5.seconds)
        h.system.emit(Unit)
        h.advance(5.seconds)
        assertEquals(1, h.reconnects.size)
        h.advance(40.seconds)
        h.system.emit(Unit)
        h.advance(1.seconds)
        assertEquals(2, h.reconnects.size)
    }

    @Test
    fun `stops watching when the native library cannot reconnect`() = runTest {
        val h = Harness(this)
        h.supported = false
        val job = h.start()
        h.system.emit(Unit)
        h.advance(1.seconds)
        assertEquals(1, h.reconnects.size)
        assertTrue(job.isCompleted)
    }
}
