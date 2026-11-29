/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent

import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.torrent.service.TorrentServiceKeepAlive
import me.him188.ani.app.domain.torrent.service.TorrentServiceStopMark
import me.him188.ani.app.domain.torrent.service.TorrentTasks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class TorrentServiceKeepAliveTest {
    private companion object {
        val NONE = TorrentTasks(unfinished = false, downloading = false)
        val DOWNLOADING = TorrentTasks(unfinished = true, downloading = true)
        val PAUSED_ONLY = TorrentTasks(unfinished = true, downloading = false)
    }

    private class Mark(var marked: Boolean = false) : TorrentServiceStopMark {
        override fun isMarked(): Boolean = marked
        override fun clear() {
            marked = false
        }
    }

    private class Case(marked: Boolean = false) {
        val mark = Mark(marked)
        var now = 0L
        val keepAlive = TorrentServiceKeepAlive(mark) { now }
        val tasks = MutableStateFlow(TorrentTasks(unfinished = false, downloading = false))
        val requested = MutableStateFlow(false)
        val process = MutableStateFlow(Lifecycle.State.RESUMED)

        suspend fun decision() = keepAlive.decisions(tasks, requested, process).first()
        suspend fun state() = decision().state
    }

    @Test
    fun `in the foreground the service is connected while it is wanted`() = runTest {
        val case = Case()
        assertEquals(Lifecycle.State.STARTED, case.state())
        case.requested.value = true
        assertEquals(Lifecycle.State.RESUMED, case.state())
        case.requested.value = false
        case.tasks.value = DOWNLOADING
        assertEquals(Lifecycle.State.RESUMED, case.state())
    }

    @Test
    fun `in the background an ordinary request does not start the service`() = runTest {
        val case = Case()
        case.process.value = Lifecycle.State.CREATED
        case.requested.value = true
        case.decision().let {
            assertEquals(Lifecycle.State.CREATED, it.state)
            assertTrue(it.useEngine)
            assertFalse(it.keepsInBackground)
        }
    }

    @Test
    fun `unfinished downloads and background requests keep the service connected in the background`() = runTest {
        val case = Case()
        case.process.value = Lifecycle.State.CREATED
        case.tasks.value = DOWNLOADING
        case.decision().let {
            assertEquals(Lifecycle.State.RESUMED, it.state)
            assertTrue(it.keepsInBackground)
        }
        case.tasks.value = NONE
        case.keepAlive.requestInBackground("console", true)
        assertEquals(Lifecycle.State.RESUMED, case.state())
        case.keepAlive.requestInBackground("console", true)
        case.keepAlive.requestInBackground("console", false)
        assertEquals(Lifecycle.State.CREATED, case.state())
    }

    @Test
    fun `paused downloads keep the service in the foreground but not in the background`() = runTest {
        val case = Case()
        case.tasks.value = PAUSED_ONLY
        assertEquals(Lifecycle.State.RESUMED, case.state())
        case.process.value = Lifecycle.State.CREATED
        case.decision().let {
            assertEquals(Lifecycle.State.CREATED, it.state)
            // 不用服务: 在跑的停掉
            assertFalse(it.useEngine)
            assertFalse(it.keepsInBackground)
        }
        assertNull(case.keepAlive.onDisconnected(Lifecycle.State.CREATED))
        assertEquals(Lifecycle.State.CREATED, case.state())
    }

    @Test
    fun `a service killed by the system in the background is reconnected`() = runTest {
        val case = Case()
        case.process.value = Lifecycle.State.CREATED
        case.tasks.value = DOWNLOADING
        case.state()
        assertNull(case.keepAlive.onDisconnected(Lifecycle.State.CREATED))
        assertEquals(Lifecycle.State.RESUMED, case.state())
    }

    @Test
    fun `stopping the service from the notification holds it until the app comes to the foreground`() = runTest {
        val case = Case()
        case.process.value = Lifecycle.State.CREATED
        case.tasks.value = DOWNLOADING
        case.state()
        case.mark.marked = true
        assertEquals(Lifecycle.State.CREATED, case.keepAlive.onDisconnected(Lifecycle.State.CREATED))
        case.decision().let {
            assertEquals(Lifecycle.State.CREATED, it.state)
            assertFalse(it.keepsInBackground)
        }
        assertFalse(case.keepAlive.connectsInBackground.value)

        case.process.value = Lifecycle.State.RESUMED
        assertEquals(Lifecycle.State.RESUMED, case.state())
        assertFalse(case.mark.marked)
        case.process.value = Lifecycle.State.CREATED
        assertEquals(Lifecycle.State.RESUMED, case.state())
    }

    @Test
    fun `a stop pressed while the app was not running is remembered`() = runTest {
        val case = Case(marked = true)
        case.process.value = Lifecycle.State.CREATED
        case.tasks.value = DOWNLOADING
        assertEquals(Lifecycle.State.CREATED, case.state())
    }

    @Test
    fun `three losses within the window hold the service until the foreground`() = runTest {
        val case = Case()
        case.process.value = Lifecycle.State.CREATED
        case.tasks.value = DOWNLOADING
        case.state()
        assertNull(case.keepAlive.onDisconnected(Lifecycle.State.CREATED))
        case.now += 5.minutes.inWholeMilliseconds
        case.keepAlive.onStartFailed(Lifecycle.State.CREATED)
        assertEquals(Lifecycle.State.RESUMED, case.state())
        case.now += 5.minutes.inWholeMilliseconds
        assertEquals(Lifecycle.State.CREATED, case.keepAlive.onDisconnected(Lifecycle.State.CREATED))
        assertEquals(Lifecycle.State.CREATED, case.state())

        case.process.value = Lifecycle.State.RESUMED
        case.state()
        case.process.value = Lifecycle.State.CREATED
        assertEquals(Lifecycle.State.RESUMED, case.state())
    }

    @Test
    fun `losses spread out over longer than the window do not hold the service`() = runTest {
        val case = Case()
        case.process.value = Lifecycle.State.CREATED
        case.tasks.value = DOWNLOADING
        case.state()
        repeat(TorrentServiceKeepAlive.MAX_LOSSES + 2) {
            assertNull(case.keepAlive.onDisconnected(Lifecycle.State.CREATED))
            case.now += TorrentServiceKeepAlive.LOSS_WINDOW.inWholeMilliseconds / 2 + 1
        }
        assertEquals(Lifecycle.State.RESUMED, case.state())
    }

    @Test
    fun `failures in the foreground are not counted`() = runTest {
        val case = Case()
        case.tasks.value = DOWNLOADING
        case.state()
        repeat(TorrentServiceKeepAlive.MAX_LOSSES + 1) {
            assertNull(case.keepAlive.onDisconnected(Lifecycle.State.RESUMED))
            case.keepAlive.onStartFailed(Lifecycle.State.RESUMED)
        }
        case.process.value = Lifecycle.State.CREATED
        assertEquals(Lifecycle.State.RESUMED, case.state())
    }

    @Test
    fun `the background time limit holds the service until the foreground`() = runTest {
        val case = Case()
        case.process.value = Lifecycle.State.CREATED
        case.tasks.value = DOWNLOADING
        case.state()
        assertEquals(Lifecycle.State.CREATED, case.keepAlive.onTimeLimit(Lifecycle.State.CREATED))
        assertEquals(Lifecycle.State.CREATED, case.state())
        assertNull(case.keepAlive.onTimeLimit(Lifecycle.State.RESUMED))
    }

    @Test
    fun `a failed start is counted through watchStart`() = runTest {
        val case = Case()
        case.process.value = Lifecycle.State.CREATED
        case.tasks.value = DOWNLOADING
        case.state()
        repeat(TorrentServiceKeepAlive.MAX_LOSSES) {
            runCatching { case.keepAlive.watchStart<String>({ Lifecycle.State.CREATED }) { throw IllegalStateException("not allowed") } }
        }
        assertEquals(Lifecycle.State.CREATED, case.state())
    }
}
