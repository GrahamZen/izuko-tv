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
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.data.repository.RepositoryRateLimitedException
import me.him188.ani.app.domain.media.query.QueryCenterFixture.Companion.media
import me.him188.ani.app.domain.media.query.QueryCenterFixture.Companion.search
import me.him188.ani.app.domain.mediasource.MediaSourceTags
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class QueryCenterTest {
    private fun QueryState.done(): QueryState.Done = assertIs<QueryState.Done>(this)
    private fun QueryState.found(): QueryResult.Found = assertIs<QueryResult.Found>(done().result)

    @Test
    fun `fresh enough results are answered from the store without a request`() = runTest {
        val fixture = QueryCenterFixture(this)
        val first = fixture.center.submit(search(fetchedAfter = 0))
        advanceUntilIdle()
        assertEquals(true, first.value.done().sent)
        assertEquals(1, fixture.fetches)

        advanceTimeBy(10.minutes)
        val again = fixture.center.submit(search(fetchedAfter = 0, urgency = Urgency.Bulk))
        advanceUntilIdle()
        // 照存着的答: 不发请求, 写的是当初查的时刻
        assertEquals(false, again.value.done().sent)
        assertEquals(0L, again.value.done().fetchedAt)
        assertEquals(1, fixture.fetches)
        assertEquals(listOf(media(2)), again.value.found().media)
    }

    @Test
    fun `stored results older than the asked time do not count`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.center.submit(search(fetchedAfter = 0))
        advanceUntilIdle()
        advanceTimeBy(1.minutes)
        // 时刻表上的下一个点晚于存着的那份: 真查
        val next = fixture.center.submit(search(fetchedAfter = 30.seconds.inWholeMilliseconds))
        advanceUntilIdle()
        assertEquals(2, fixture.fetches)
        assertEquals(true, next.value.done().sent)
        assertTrue(next.value.done().fetchedAt >= 30.seconds.inWholeMilliseconds)
    }

    @Test
    fun `a stricter query merged while the store is read is not answered with the older result`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.center.submit(search(fetchedAfter = 0))
        advanceUntilIdle()
        advanceTimeBy(1.minutes)
        // 后台的那一次还在读存着的结果 (存着的够它用), 用户这时按了刷新: 要晚于此刻
        val readGate = CompletableDeferred<Unit>()
        fixture.files.readGate = readGate
        fixture.center.submit(search(fetchedAfter = 0, urgency = Urgency.Periodic))
        runCurrent()
        val refreshedAt = fixture.clock()
        val refresh = async { fixture.center.answer(search(fetchedAfter = refreshedAt, urgency = Urgency.Interactive)) }
        runCurrent()
        fixture.files.readGate = null
        readGate.complete(Unit)
        advanceUntilIdle()
        // 照并进来的里最严的判: 存着的那份不够新, 真查
        val done = refresh.await().done()
        assertEquals(true, done.sent)
        assertTrue(done.fetchedAt >= refreshedAt)
        assertEquals(2, fixture.fetches)
    }

    @Test
    fun `a stricter query merged into one held is carried into the source request`() = runTest {
        val fixture = QueryCenterFixture(this)
        advanceTimeBy(1.minutes)
        fixture.playing.value = true
        val state = fixture.center.submit(search(fetchedAfter = 0, urgency = Urgency.Bulk))
        runCurrent()
        assertEquals(QueryState.Held(QueryHold.Playing), state.value)
        // 用户按的并进来: 一起发, 源拿到的是更晚的那个时刻 (内容缓存早于它就重开)
        val refreshedAt = fixture.clock()
        fixture.center.submit(search(fetchedAfter = refreshedAt, urgency = Urgency.Interactive))
        runCurrent()
        assertEquals(1, fixture.fetches)
        assertEquals(refreshedAt, fixture.lastRequest?.fetchedAfter)
    }

    @Test
    fun `a user query merged into one waiting for the budget is sent at once`() = runTest {
        val fixture = QueryCenterFixture(this)
        // 这一小时只剩留给急的那两次
        repeat(SiteBudget.PER_HOUR - SiteBudget.RESERVE) { fixture.budget.recordSent("dmhy") }
        val state = fixture.center.submit(search(urgency = Urgency.Periodic))
        runCurrent()
        assertIs<QueryState.Held>(state.value)

        fixture.center.submit(search(urgency = Urgency.Interactive))
        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(1, fixture.fetches)
        assertEquals(true, state.value.done().sent)
    }

    @Test
    fun `a user query merged into one held for playing is sent at once`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.playing.value = true
        val state = fixture.center.submit(search(urgency = Urgency.Bulk))
        runCurrent()
        assertEquals(QueryState.Held(QueryHold.Playing), state.value)

        fixture.center.submit(search(urgency = Urgency.Interactive))
        runCurrent()
        assertEquals(1, fixture.fetches)
        assertEquals(true, state.value.done().sent)
    }

    @Test
    fun `a source taking no background queries answers at once and only the users is sent`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.tags = listOf(MediaSourceTags.NO_BACKGROUND_QUERY)
        // 源自己的属性, 不会自己放开: 到头, 不挂着等
        assertIs<QueryState.NotAllowed>(fixture.center.answer(search(urgency = Urgency.Periodic)))
        assertEquals(0, fixture.fetches)
        assertEquals(true, fixture.center.answer(search(urgency = Urgency.Interactive)).done().sent)
        assertEquals(1, fixture.fetches)
    }

    @Test
    fun `the answer of a query merged after an early run is the run after it`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.results = listOf(media(1), media(2))
        val gate = CompletableDeferred<Unit>()
        fixture.gate = gate
        fixture.center.submit(search(fetchedAfter = 0))
        runCurrent()
        advanceTimeBy(1.minutes)
        // 在查的那一次发得早于要的时刻: 等的是查完再查的那一次
        val answer = async { fixture.center.answer(search(fetchedAfter = 30.seconds.inWholeMilliseconds)) }
        runCurrent()
        fixture.gate = null
        gate.completeExceptionally(IllegalStateException("unparsable page"))
        advanceUntilIdle()
        // 前一次查不成, 不算这一次的
        val done = answer.await().done()
        assertTrue(done.fetchedAt >= 30.seconds.inWholeMilliseconds)
        assertEquals(2, fixture.fetches)
    }

    @Test
    fun `a query nobody waits for any more is withdrawn before it is sent`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.playing.value = true
        val waiting = launch { fixture.center.answer(search(urgency = Urgency.Bulk)) }
        runCurrent()
        assertEquals(QueryState.Held(QueryHold.Playing), fixture.center.stateOf(search().key)!!.value)
        waiting.cancel()
        runCurrent()
        fixture.playing.value = false
        advanceTimeBy(1.minutes)
        // 没人等了: 撤掉, 放开也不发
        assertEquals(QueryState.Idle, fixture.center.stateOf(search().key)!!.value)
        assertEquals(0, fixture.fetches)
    }

    @Test
    fun `a query asked again while the one nobody waits for is stopping runs anew`() = runTest {
        val fixture = QueryCenterFixture(this)
        val gate = CompletableDeferred<Unit>()
        fixture.gate = gate
        val leaving = launch { fixture.center.answer(search()) }
        runCurrent()
        // 订阅的需要变了 (到点去查的同时在全站列表里看到了): 撤旧的、交新的挨着来, 旧的那一次还没停完
        leaving.cancel()
        val again = async { fixture.center.answer(search()) }
        runCurrent()
        gate.complete(Unit)
        advanceTimeBy(1.minutes)
        assertEquals(true, again.await().done().sent)
        assertEquals(true, fixture.center.stateOf(search().key)!!.value.done().sent)
    }

    @Test
    fun `a query withdrawn and submitted again at once runs anew`() = runTest {
        val fixture = QueryCenterFixture(this)
        val gate = CompletableDeferred<Unit>()
        fixture.gate = gate
        fixture.center.submit(search())
        runCurrent()
        fixture.center.withdraw(search().key)
        val again = fixture.center.submit(search())
        gate.complete(Unit)
        advanceTimeBy(1.minutes)
        assertEquals(true, again.value.done().sent)
    }

    @Test
    fun `a query someone still waits for goes on when another gives up`() = runTest {
        val fixture = QueryCenterFixture(this)
        val gate = CompletableDeferred<Unit>()
        fixture.gate = gate
        val leaving = launch { fixture.center.answer(search()) }
        val staying = async { fixture.center.answer(search()) }
        runCurrent()
        leaving.cancel()
        runCurrent()
        gate.complete(Unit)
        advanceTimeBy(1.minutes)
        assertEquals(true, staying.await().done().sent)
    }

    @Test
    fun `a submitted query is not withdrawn when the answers waiting for it give up`() = runTest {
        val fixture = QueryCenterFixture(this)
        val gate = CompletableDeferred<Unit>()
        fixture.gate = gate
        val state = fixture.center.submit(search())
        val waiting = launch { fixture.center.answer(search()) }
        runCurrent()
        waiting.cancel()
        runCurrent()
        gate.complete(Unit)
        advanceTimeBy(1.minutes)
        assertEquals(true, state.value.done().sent)
    }

    @Test
    fun `a withdrawn query answers idle`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.gate = CompletableDeferred()
        val answer = async { fixture.center.answer(search()) }
        runCurrent()
        fixture.center.withdraw(search().key)
        assertEquals(QueryState.Idle, answer.await())
    }

    @Test
    fun `a new run does not show the previous result as its own`() = runTest {
        val fixture = QueryCenterFixture(this)
        val first = fixture.center.submit(search(fetchedAfter = 0))
        advanceUntilIdle()
        assertTrue(first.value.isSettled)

        advanceTimeBy(1.minutes)
        fixture.gate = CompletableDeferred()
        val again = fixture.center.submit(search(fetchedAfter = 30.seconds.inWholeMilliseconds))
        // 还没轮到看存着的结果: 不是上一次的那份
        assertEquals(QueryState.Submitted, again.value)
        fixture.gate!!.complete(Unit)
        advanceUntilIdle()
        assertTrue(again.value.done().fetchedAt >= 30.seconds.inWholeMilliseconds)
    }

    @Test
    fun `the same query asked twice while running is sent once`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.results = listOf(media(1), media(2))
        fixture.gate = CompletableDeferred()
        val fromForeground = fixture.center.submit(search(urgency = Urgency.Event))
        runCurrent()
        // 第一条已经交出来了: 边查边出
        assertEquals(QueryState.Running(listOf(media(1))), fromForeground.value)
        val fromDownload = fixture.center.submit(search(urgency = Urgency.Interactive))
        fixture.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, fixture.fetches)
        assertEquals(fromForeground.value, fromDownload.value)
        assertEquals(listOf(media(1), media(2)), fromDownload.value.found().media)
        assertTrue(fixture.center.log.entries().any { it.event == QueryLog.Event.Merged })
    }

    @Test
    fun `a user refresh ignores the store and cooling`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.center.submit(search())
        advanceUntilIdle()
        fixture.cooling.failed("dmhy", RepositoryRateLimitedException("429"))
        advanceTimeBy(1.minutes)

        // 定期的: 站在冷却, 不发
        val periodic = fixture.center.submit(search(fetchedAfter = currentTime))
        advanceUntilIdle()
        assertIs<QueryState.Cooling>(periodic.value)
        assertEquals(1, fixture.fetches)

        // 用户按刷新: 照查
        val refresh = fixture.center.submit(search(fetchedAfter = currentTime, urgency = Urgency.Interactive))
        advanceUntilIdle()
        assertEquals(2, fixture.fetches)
        assertEquals(true, refresh.value.done().sent)
    }

    @Test
    fun `fresh results survive a restart with their fetch time`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.center.submit(search())
        advanceUntilIdle()
        advanceTimeBy(5.minutes)

        val restarted = fixture.restarted()
        val state = restarted.submit(search(fetchedAfter = 0))
        advanceUntilIdle()
        assertEquals(false, state.value.done().sent)
        assertEquals(0L, state.value.done().fetchedAt)
        assertEquals(listOf(media(2)), state.value.found().media)
        assertEquals(1, fixture.fetches)
    }

    @Test
    fun `beyond the cap the least recently used results go first`() = runTest {
        val fixture = QueryCenterFixture(this, maxKeys = 2)
        for (subject in 1..2) fixture.center.submit(search(subjectId = subject))
        advanceUntilIdle()
        // 用过第 1 部存着的, 再存第 3 部: 丢的是最久没用的第 2 部
        fixture.center.submit(search(subjectId = 1))
        advanceUntilIdle()
        fixture.center.submit(search(subjectId = 3))
        advanceUntilIdle()
        assertEquals(3, fixture.fetches)

        assertEquals(false, fixture.center.submit(search(subjectId = 1)).also { advanceUntilIdle() }.value.done().sent)
        assertEquals(true, fixture.center.submit(search(subjectId = 2)).also { advanceUntilIdle() }.value.done().sent)
        assertEquals(4, fixture.fetches)
    }

    @Test
    fun `failures are not stored`() = runTest {
        val fixture = QueryCenterFixture(this)
        fixture.error = IllegalStateException("parse")
        assertIs<QueryState.Failed>(fixture.center.submit(search()).also { advanceUntilIdle() }.value)
        fixture.error = null
        fixture.center.submit(search())
        advanceUntilIdle()
        assertEquals(2, fixture.fetches)
    }

    @Test
    fun `the query carries its time into the source request`() = runTest {
        val fixture = QueryCenterFixture(this)
        advanceTimeBy(1.minutes)
        fixture.center.submit(search(fetchedAfter = 42))
        advanceUntilIdle()
        assertEquals(42L, fixture.lastRequest?.fetchedAfter)
    }
}
