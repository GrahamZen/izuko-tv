/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.torrent.service.TorrentServiceKeepAlive
import me.him188.ani.app.domain.torrent.service.TorrentServiceStopMark
import me.him188.ani.app.domain.torrent.service.TorrentTasks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 订阅要着 BT 服务却一直没连上时, 自己再起服务的退避 */
class SubscriptionBtReviveTest {
    private class Case(
        scope: TestScope,
        wanted: Boolean = true,
        connected: Boolean = false,
        private val allowed: Boolean = true,
        background: Flow<Boolean> = MutableStateFlow(true),
    ) {
        val wanted = MutableStateFlow(wanted)
        val connected = MutableStateFlow(connected)
        val tries = mutableListOf<Long>()

        init {
            val scheduler = scope.testScheduler
            scope.backgroundScope.launch {
                reviveBtWhileStuck(this@Case.wanted, this@Case.connected, background) {
                    tries += scheduler.currentTime
                    allowed
                }
            }
            scope.runCurrent()
        }
    }

    private class Mark(var marked: Boolean = false) : TorrentServiceStopMark {
        override fun isMarked(): Boolean = marked
        override fun clear() {
            marked = false
        }
    }

    /** BT 连接那边 (真的 [TorrentServiceKeepAlive]): 应用在后台, 有在下的 BT 任务 */
    private class Connection(scope: TestScope, marked: Boolean = false) {
        val mark = Mark(marked)
        val keepAlive = TorrentServiceKeepAlive(mark) { scope.testScheduler.currentTime }
        val process = MutableStateFlow(Lifecycle.State.CREATED)

        init {
            keepAlive.decisions(flowOf(TorrentTasks(unfinished = true, downloading = true)), flowOf(false), process).launchIn(scope.backgroundScope)
            scope.runCurrent()
        }
    }

    private fun TestScope.after(duration: Duration) {
        advanceTimeBy(duration)
        runCurrent()
    }

    private val Duration.at get() = inWholeMilliseconds

    @Test
    fun `the waits between tries grow to five minutes and stay there`() {
        assertEquals(listOf(1.minutes, 2.minutes, 5.minutes, 5.minutes, 5.minutes), (0..4).map { BtRevivePolicy.waitBefore(it) })
    }

    // 验收 A47
    @Test
    fun `a wanted service that does not connect is started again after one two and five minutes`() = runTest {
        val case = Case(this)
        after(59.seconds)
        assertEquals(emptyList(), case.tries, "不满 1 分钟不起")
        after(17.minutes + 1.seconds)
        assertEquals(listOf(1.minutes.at, 3.minutes.at, 8.minutes.at, 13.minutes.at, 18.minutes.at), case.tries)
    }

    @Test
    fun `tries the system refuses back off the same way`() = runTest {
        val case = Case(this, allowed = false)
        after(9.minutes)
        assertEquals(listOf(1.minutes.at, 3.minutes.at, 8.minutes.at), case.tries)
    }

    @Test
    fun `a connection or a service no longer wanted stops the tries and the next wait starts over`() = runTest {
        val case = Case(this)
        after(4.minutes)
        assertEquals(listOf(1.minutes.at, 3.minutes.at), case.tries)
        // 连上了: 不再起
        case.connected.value = true
        after(20.minutes)
        assertEquals(2, case.tries.size)
        // 又断了: 从 1 分钟重新算
        case.connected.value = false
        runCurrent()
        after(1.minutes)
        assertEquals(24.minutes.at + 1.minutes.at, case.tries.last())
        // 不要了 (没有在下的 BT、关了后台运行): 不再起
        case.wanted.value = false
        after(30.minutes)
        assertEquals(3, case.tries.size)
    }

    // 验收 A47
    @Test
    fun `a service the user stopped from the notification is not started again`() = runTest {
        val connection = Connection(this, marked = true)
        assertFalse(connection.keepAlive.connectsInBackground.value)
        val case = Case(this, background = connection.keepAlive.connectsInBackground)
        after(30.minutes)
        assertEquals(emptyList(), case.tries)
    }

    @Test
    fun `a service the connection gave up on after losing it again and again is not started again`() = runTest {
        val connection = Connection(this)
        assertTrue(connection.keepAlive.connectsInBackground.value)
        val case = Case(this, background = connection.keepAlive.connectsInBackground)
        repeat(TorrentServiceKeepAlive.MAX_LOSSES) { connection.keepAlive.onStartFailed(Lifecycle.State.CREATED) }
        runCurrent()
        assertFalse(connection.keepAlive.connectsInBackground.value)
        after(30.minutes)
        assertEquals(emptyList(), case.tries)
    }

    @Test
    fun `the tries start over from one minute once the connection lets the service go again`() = runTest {
        val connection = Connection(this, marked = true)
        val case = Case(this, background = connection.keepAlive.connectsInBackground)
        after(10.minutes)
        assertEquals(emptyList(), case.tries)
        // 回到前台 (停止的记号去掉, 前台照应用自己的规矩连), 又进了后台: 连接那边放开, 从 1 分钟重新算
        connection.process.value = Lifecycle.State.RESUMED
        runCurrent()
        connection.process.value = Lifecycle.State.CREATED
        runCurrent()
        assertTrue(connection.keepAlive.connectsInBackground.value)
        after(1.minutes)
        assertEquals(listOf(11.minutes.at), case.tries)
    }

    @Test
    fun `nothing is started while the subscription does not want the service`() = runTest {
        val case = Case(this, wanted = false)
        after(1.hours)
        assertEquals(emptyList(), case.tries)
    }
}
