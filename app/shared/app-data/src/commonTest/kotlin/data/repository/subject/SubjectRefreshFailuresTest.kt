/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.domain.foundation.LoadError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** 缓存已经显示出来之后的刷新: 失败不抛、记下来给页面提示, 刚失败过不立刻重试. */
class SubjectRefreshFailuresTest {
    private var now = START
    private val failures = SubjectRefreshFailures(retryAfter = 1.minutes, clock = { now })

    @Test
    fun `a failed refresh is recorded instead of thrown`() = runTest {
        failures.refreshShown(SUBJECT) { throw IOException("timeout") }

        val failure = assertNotNull(failures.flow(SUBJECT).first())
        assertIs<LoadError.NetworkError>(failure.error)
        assertEquals(START, failure.at)
        assertNull(failures.flow(OTHER).first())
    }

    @Test
    fun `a successful refresh leaves no record`() = runTest {
        failures.refreshShown(SUBJECT) {}
        assertNull(failures.flow(SUBJECT).first())
    }

    @Test
    fun `no retry within the cool down - retried and cleared after it`() = runTest {
        var calls = 0
        failures.refreshShown(SUBJECT) { calls++; throw IOException() }

        now += 30_000
        failures.refreshShown(SUBJECT) { calls++ }
        assertEquals(1, calls)
        assertEquals(START, failures.flow(SUBJECT).first()?.at)

        now += 30_000
        failures.refreshShown(SUBJECT) { calls++ }
        assertEquals(2, calls)
        assertNull(failures.flow(SUBJECT).first())
    }

    @Test
    fun `the old record is dropped while retrying`() = runTest {
        failures.refreshShown(SUBJECT) { throw IOException() }
        now += 2.minutes.inWholeMilliseconds
        val retrying = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val job = launch { failures.refreshShown(SUBJECT) { retrying.complete(Unit); release.await() } }
        retrying.await()
        // 正在重试: 页面不该再按上一次的失败提示
        assertNull(failures.flow(SUBJECT).first())
        release.complete(Unit)
        job.join()
    }

    @Test
    fun `a cancellation raised by the fetch task counts as a failure`() = runTest {
        failures.refreshShown(SUBJECT) { throw CancellationException("timed out inside the fetch task") }
        assertNotNull(failures.flow(SUBJECT).first())
    }

    @Test
    fun `cancelling the caller cancels the refresh and records nothing`() = runTest {
        val started = CompletableDeferred<Unit>()
        val job = launch {
            failures.refreshShown(SUBJECT) {
                started.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
        }
        started.await()
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled)
        assertNull(failures.flow(SUBJECT).first())
    }

    private companion object {
        const val START = 1_000_000L
        const val SUBJECT = 100
        const val OTHER = 200
    }
}
