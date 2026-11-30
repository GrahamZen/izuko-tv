/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SiteQueueTest {
    /** 隔开以后再放下一个的那个任务挂在测试自己的 scope 上: advanceUntilIdle 不推 backgroundScope 里的 */
    private fun TestScope.queue() = SiteQueue(this, timeSource = testScheduler.timeSource)

    @Test
    fun `one at a time per site with a gap and the users query first`() = runTest {
        val queue = queue()
        val started = mutableListOf<Pair<String, Long>>()
        val firstDone = CompletableDeferred<Unit>()
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Periodic)) { started += "periodic-1" to currentTime; firstDone.await() } }
        runCurrent()
        // 第一个还在查时又来了两个: 一个定期的、一个用户按的
        val positions = mutableListOf<Int>()
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Periodic)) { started += "periodic-2" to currentTime } }
        runCurrent()
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Interactive), onPosition = { positions += it }) { started += "interactive" to currentTime } }
        runCurrent()
        assertEquals(1, positions.last())
        assertEquals(2, queue.waitingOf("dmhy.org"))

        firstDone.complete(Unit)
        advanceUntilIdle()
        // 用户按的插到前面, 每两个之间隔 3 秒
        assertEquals(listOf("periodic-1" to 0L, "interactive" to 3_000L, "periodic-2" to 6_000L), started)
    }

    @Test
    fun `a waiting query raised by the user moves ahead`() = runTest {
        val queue = queue()
        val started = mutableListOf<String>()
        val firstDone = CompletableDeferred<Unit>()
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Periodic)) { started += "first"; firstDone.await() } }
        runCurrent()
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Periodic)) { started += "periodic" } }
        val raised = MutableStateFlow(Urgency.Bulk)
        val positions = mutableListOf<Int>()
        launch { queue.run("dmhy.org", raised, onPosition = { positions += it }) { started += "raised" } }
        runCurrent()
        assertEquals(2, positions.last())

        raised.value = Urgency.Interactive
        runCurrent()
        assertEquals(1, positions.last())
        firstDone.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("first", "raised", "periodic"), started)
    }

    @Test
    fun `sites do not wait for each other`() = runTest {
        val queue = queue()
        val started = mutableListOf<Pair<String, Long>>()
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Bulk)) { started += "dmhy" to currentTime } }
        launch { queue.run("mikanani.me", MutableStateFlow(Urgency.Bulk)) { started += "mikan" to currentTime } }
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Bulk)) { started += "dmhy-2" to currentTime } }
        advanceUntilIdle()
        assertEquals(listOf("dmhy" to 0L, "mikan" to 0L, "dmhy-2" to 3_000L), started)
    }

    @Test
    fun `a withdrawn query gives its place up without a gap`() = runTest {
        val queue = queue()
        val started = mutableListOf<Pair<String, Long>>()
        val firstDone = CompletableDeferred<Unit>()
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Periodic)) { started += "first" to currentTime; firstDone.await() } }
        runCurrent()
        val withdrawn = launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Periodic)) { started += "withdrawn" to currentTime } }
        launch { queue.run("dmhy.org", MutableStateFlow(Urgency.Periodic)) { started += "second" to currentTime } }
        runCurrent()
        withdrawn.cancel()
        firstDone.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("first" to 0L, "second" to 3_000L), started)
    }
}
