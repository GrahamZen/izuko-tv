/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.torrent.service.TorrentServiceStartGate
import me.him188.ani.app.domain.torrent.service.TorrentServiceStartupRetry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 验收 A140: BT 服务起了等不到「起来了」的广播时再起, 越隔越长, 起满不再起; 广播来了、被取消 (用户停了) 都不再起 */
class TorrentServiceStartupRetryTest {
    private fun TestScope.retry(gate: TorrentServiceStartGate = TorrentServiceStartGate()) =
        TorrentServiceStartupRetry(gate = gate, clock = { testScheduler.currentTime })

    /** 记下每次起的时刻 (虚拟时间, 毫秒) */
    private class Starts(private val scope: TestScope) {
        val at = mutableListOf<Long>()
        val start: () -> Unit = { at += scope.testScheduler.currentTime }
    }

    @Test
    fun `without the startup broadcast the service is started again at longer and longer waits up to the limit`() = runTest {
        val starts = Starts(this)
        val started = CompletableDeferred<Boolean>()
        val waiting = async { retry().startAndAwait(starts.start, started) }
        runCurrent()
        advanceTimeBy(60.minutes)
        runCurrent()
        // 起: 一开始, 等 30 秒, 再等 1、2、5 分钟以后各再起一次; 之后不再起
        assertEquals(listOf(0.seconds, 30.seconds, 90.seconds, 210.seconds, 510.seconds).map { it.inWholeMilliseconds }, starts.at)
        assertFalse(waiting.isCompleted)
        // 起满了也照旧等着: 广播来了照常连上
        started.complete(true)
        runCurrent()
        assertTrue(waiting.await())
    }

    @Test
    fun `the broadcast arriving after a restart ends the waiting and nothing is started again`() = runTest {
        val starts = Starts(this)
        val started = CompletableDeferred<Boolean>()
        val waiting = async { retry().startAndAwait(starts.start, started) }
        runCurrent()
        advanceTimeBy(40.seconds)
        runCurrent()
        assertEquals(2, starts.at.size)
        started.complete(true)
        runCurrent()
        assertTrue(waiting.await())
        advanceTimeBy(30.minutes)
        assertEquals(2, starts.at.size)
    }

    @Test
    fun `a stop by the user cancels the waiting and nothing is started again`() = runTest {
        val starts = Starts(this)
        val waiting = async { retry().startAndAwait(starts.start, CompletableDeferred()) }
        runCurrent()
        advanceTimeBy(10.seconds)
        // 连接那边停下 (用户在通知里停了、系统给的时长到了): 外面的协程被取消
        waiting.cancel()
        advanceTimeBy(30.minutes)
        runCurrent()
        assertEquals(1, starts.at.size)
    }

    @Test
    fun `a start made elsewhere just before is not repeated`() = runTest {
        val gate = TorrentServiceStartGate()
        val starts = Starts(this)
        val waiting = async { retry(gate).startAndAwait(starts.start, CompletableDeferred()) }
        runCurrent()
        // 订阅的再起在第 25 秒起过一次: 第 30 秒到点时不叠着起
        advanceTimeBy(25.seconds)
        assertTrue(gate.tryClaim(testScheduler.currentTime))
        advanceTimeBy(6.seconds)
        runCurrent()
        assertEquals(1, starts.at.size)
        // 下一段 (1 分钟) 到点时离那次早过了 20 秒: 照常再起
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(2, starts.at.size)
        waiting.cancel()
    }
}
