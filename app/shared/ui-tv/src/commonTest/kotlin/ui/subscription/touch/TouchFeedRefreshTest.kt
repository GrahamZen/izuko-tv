/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** 刷新动态: 先取没播完的, 刚取过的不再取, 转圈至多一秒 */
class TouchFeedRefreshTest {
    private val requested = mutableListOf<Int>()
    private val fetchedAt = mutableMapOf<Int, Long>()
    private var running = 0
    private var most = 0

    private fun TestScope.refresh(takes: Long = 200, succeeds: (Int) -> Boolean = { true }) = TouchFeedRefresh(
        fetchedAt = { fetchedAt[it] },
        fetch = {
            requested += it
            running++
            most = maxOf(most, running)
            delay(takes)
            running--
            succeeds(it)
        },
        now = { NOW + currentTime },
    )

    @Test
    fun `airing titles go first and do not wait for finished ones`() = runTest {
        val airingDone = CompletableDeferred<Unit>()
        val finished = (1..16).toSet()
        val done = async { refresh().run((1..20).toList(), finished, airingDone) }
        runCurrent()
        assertEquals(listOf(17, 18, 19, 20, 1, 2, 3, 4), requested)
        advanceTimeBy(201)
        assertTrue(airingDone.isCompleted)
        assertFalse(done.isCompleted)
        assertEquals(20, done.await())
        assertEquals(REFRESH_PARALLELISM, most)
        assertEquals(20, requested.toSet().size)
    }

    @Test
    fun `with nothing airing all of them count`() = runTest {
        val airingDone = CompletableDeferred<Unit>()
        async { refresh().run((1..10).toList(), (1..10).toSet(), airingDone) }
        advanceTimeBy(201)
        assertFalse(airingDone.isCompleted)
        advanceTimeBy(201)
        assertTrue(airingDone.isCompleted)
    }

    @Test
    fun `just fetched titles are not fetched again`() = runTest {
        val fresh = REFRESH_FRESH_FOR.inWholeMilliseconds
        fetchedAt += mapOf(1 to NOW - 2_000, 2 to NOW - fresh, 3 to 0, 4 to NOW + 60_000)
        val done = refresh(succeeds = { it != 5 }).run(listOf(1, 2, 3, 4, 5), emptySet(), CompletableDeferred())
        // 时刻在将来的 (改过系统时间) 照取; 刚取过的算取成, 没取成的不算
        assertEquals(listOf(2, 3, 4, 5), requested)
        assertEquals(4, done)
    }

    @Test
    fun `the spinner stops with the airing titles and after a second at the latest`() = runTest {
        val quick = CompletableDeferred<Unit>()
        val stopped = async { awaitFeedRefreshSpin(quick); currentTime }
        delay(500)
        quick.complete(Unit)
        assertEquals(500, stopped.await())
        val start = currentTime
        awaitFeedRefreshSpin(CompletableDeferred())
        assertEquals(1.seconds.inWholeMilliseconds, currentTime - start)
        // 当场就取完的也转一小会儿, 界面才看得到转过
        val again = currentTime
        awaitFeedRefreshSpin(CompletableDeferred(Unit))
        assertEquals(300, currentTime - again)
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}
