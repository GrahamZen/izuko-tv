/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.domain.media.query.QueryCenterFixture.Companion.location
import me.him188.ani.app.domain.media.query.QueryCenterFixture.Companion.media
import me.him188.ani.app.domain.media.query.QueryCenterFixture.Companion.search
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class QueryLocationTest {
    private fun QueryState.found(): QueryResult.Found = assertIs<QueryResult.Found>(assertIs<QueryState.Done>(this).result)

    @Test
    fun `a good place is read without searching`() = runTest {
        val fixture = QueryCenterFixture(this)
        val state = fixture.center.submit(location())
        advanceUntilIdle()
        assertEquals(listOf(media(1), media(2)), state.value.found().media)
        assertEquals(false, state.value.found().relocated)
        assertEquals(1, fixture.locates)
        assertEquals(0, fixture.fetches)
    }

    @Test
    fun `a place with nothing on it is searched for at once`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.located = emptyList()
        fixture.results = listOf(media(1, id = "dmhy.found-again"))
        val state = fixture.center.submit(location())
        advanceUntilIdle()
        assertEquals(1, fixture.fetches)
        assertEquals(true, state.value.found().relocated)
        assertEquals(listOf(media(1, id = "dmhy.found-again")), state.value.found().media)
        // 重搜跟原查询同档, 日志写明换成了搜索
        assertTrue(fixture.center.log.entries().any { it.event == QueryLog.Event.Relocated })
        assertTrue(
            fixture.center.log.entries().any {
                it.event == QueryLog.Event.Submitted && it.key.text.startsWith("search") && it.urgency == Urgency.Periodic
            },
        )
    }

    @Test
    fun `a place the source cannot open is searched for at the same urgency without being counted`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.openable = false
        fixture.playing.value = true
        val state = fixture.center.submit(location(urgency = Urgency.Bulk))
        runCurrent()
        // 改成的搜索也是 Bulk: 播放页在眼前时照样挡着; 位置那一次没发、没记账、没排队
        assertEquals(QueryState.Held(QueryHold.Playing), fixture.center.stateOf(search().key)!!.value)
        assertEquals(0, fixture.locates)
        assertEquals(0, fixture.budget.usedOf("dmhy"))
        assertTrue(fixture.center.log.entries().none { it.key == location().key && it.event == QueryLog.Event.Sent })

        fixture.playing.value = false
        advanceUntilIdle()
        assertEquals(true, state.value.found().relocated)
        assertEquals(1, fixture.budget.usedOf("dmhy"))
    }

    @Test
    fun `a place that cannot be opened is searched for`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.locationError = IllegalStateException("redirected to the home page")
        val state = fixture.center.submit(location())
        advanceUntilIdle()
        assertEquals(1, fixture.fetches)
        assertEquals(true, state.value.found().relocated)
    }

    @Test
    fun `a place with fewer episodes than last time is searched for`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.center.submit(location())
        advanceUntilIdle()
        advanceTimeBy(1.minutes)
        fixture.located = listOf(media(1))
        val state = fixture.center.submit(location(fetchedAfter = currentTime))
        advanceUntilIdle()
        assertEquals(1, fixture.fetches)
        assertEquals(true, state.value.found().relocated)
    }

    @Test
    fun `an unreachable place is kept and not searched`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.locationError = IOException("connect timed out")
        val state = fixture.center.submit(location())
        advanceUntilIdle()
        assertEquals(FailureKind.Unreachable, assertIs<QueryState.Failed>(state.value).kind)
        assertEquals(0, fixture.fetches)
    }
}
