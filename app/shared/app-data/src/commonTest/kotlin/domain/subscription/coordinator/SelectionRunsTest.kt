/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.SelectionQueue
import me.him188.ani.app.domain.subscription.rules.SelectionRun
import me.him188.ani.app.domain.subscription.rules.SelectionWant
import me.him188.ani.app.domain.subscription.rules.SubjectMemory
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 选版本一次一部时读不到输入的那一部不堵别的 */
class SelectionRunsTest {
    private val now = 1_000_000_000L

    private fun running(startedAt: Long, requestedAt: Long = 0) =
        SubjectMemory(selection = SelectionRun(startedAt, SelectionKind.NEW, false, 1001, 0, setOf("dmhy"), requestedAtMillis = requestedAt))

    @Test
    fun `a selection of a show without details does not block the others and is reclaimed after the timeout`() {
        // A (1) 正在选、这一轮条目读不出 (不在输入里); B (2) 想选
        val stored = CoordinatorMemoryState(subjects = mapOf(1 to running(now - 1_000), 2 to SubjectMemory()))
        assertFalse(SelectionRuns.running(stored, inputs = setOf(2)), "读不到输入的不算正在选")
        assertTrue(SelectionRuns.running(stored, inputs = setOf(1, 2)))
        val clock = SelectionClock()
        assertEquals(emptySet(), SelectionRuns.stale(stored, setOf(2), clock, now), "没超时先留着")
        val late = now + SelectionQueue.TIMEOUT.inWholeMilliseconds
        assertEquals(setOf(1), SelectionRuns.stale(stored, setOf(2), clock, late))
        val reclaimed = SelectionRuns.reclaimed(stored.subjects.getValue(1), late)
        assertNull(reclaimed.selection)
        // 单独往后推, 读得到以后再来
        assertEquals(late + SelectionQueue.RETRY.inWholeMilliseconds, reclaimed.selectionRetryAt)
        assertEquals(0, reclaimed.selectionRetryFor)
        // 你按的那一次收回: 记下是为哪一次请求定的, 只挡那一次
        val asked = SelectionRuns.reclaimed(running(now - 1_000, requestedAt = now - 5_000), late)
        assertEquals(now - 5_000, asked.selectionRetryFor)
    }

    @Test
    fun `J3_3 time without network does not count towards the selection timeout`() {
        val minute = 60_000L
        val timeout = SelectionQueue.TIMEOUT.inWholeMilliseconds
        val clock = SelectionClock()
        clock.update(offline = false, now)
        assertEquals(now + timeout, clock.deadlineOf(now), "一直有网: 从开始选那一刻算")
        assertTrue(clock.timedOut(now, now + timeout))
        // 选到第 5 分钟断网, 断了 25 分钟: 断着时不到头, 回来后重新算满
        clock.update(offline = true, now + 5 * minute)
        assertNull(clock.deadlineOf(now))
        assertFalse(clock.timedOut(now, now + 29 * minute))
        clock.update(offline = false, now + 30 * minute)
        assertEquals(now + 30 * minute + timeout, clock.deadlineOf(now))
        assertFalse(clock.timedOut(now, now + 30 * minute))
        assertTrue(clock.timedOut(now, now + 30 * minute + timeout))
        // 网络回来以后才开始选的照常从开始那一刻算
        assertEquals(now + 50 * minute + timeout, clock.deadlineOf(now + 50 * minute))
    }

    private fun want(subjectId: Int, userAsked: Boolean, retryAt: Long = 0, requestedAt: Long = 0) =
        SelectionWant(subjectId, "s$subjectId", SelectionKind.NEW, "new", userAsked, requestedAt, sinceMillis = 0, retryAtMillis = retryAt, episodeId = 1001, fetchedAfter = 0)

    // 验收 A159: 播放时后台在选 C (3); 你要的 B (2) 还在等再来时刻: 不让, C 接着选; B 到点了才让, 让出的 C 隔 30 分钟再来, 不被当场选回
    @Test
    fun `J3_3 a background selection gives way only to one asked for that can start now and then waits`() {
        val stored = CoordinatorMemoryState(subjects = mapOf(3 to running(now - 1_000), 2 to SubjectMemory()))
        val waiting = listOf(want(2, userAsked = true, retryAt = now + 30 * 60_000L, requestedAt = now - 60_000), want(3, userAsked = false))
        val inputs = mapOf(2 to input(), 3 to input())
        assertEquals(emptySet(), SelectionRuns.yielding(stored, inputs, waiting, now))
        val ready = listOf(want(2, userAsked = true, requestedAt = now - 60_000), want(3, userAsked = false))
        assertEquals(setOf(3), SelectionRuns.yielding(stored, inputs, ready, now))
        val yielded = SelectionRuns.reclaimed(stored.subjects.getValue(3), now)
        assertEquals(now + SelectionQueue.RETRY.inWholeMilliseconds, yielded.selectionRetryAt)
    }
}
