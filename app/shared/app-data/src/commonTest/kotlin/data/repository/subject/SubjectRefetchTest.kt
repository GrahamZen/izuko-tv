/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 重取一部作品时, 已经在取的接着等, 等不来要的才自己取 (见 [joinOrFetch]) */
class SubjectRefetchTest {
    private fun TestScope.fetcher() =
        StaleKeyedFetcher<Int>(CoroutineScope(SupervisorJob() + coroutineContext.minusKey(Job)))

    private var requests = 0
    private var arrived = false
    private val release = CompletableDeferred<Unit>()

    private suspend fun request(brings: Boolean = true): Boolean {
        requests++
        release.await()
        if (brings) arrived = true
        return brings
    }

    @Test
    fun `callers during one fetch wait for it`() = runTest {
        val fetcher = fetcher()
        val opening = async { fetcher.fetchIfStale(1, isFresh = { false }) { request() } }
        runCurrent()
        val refreshes = List(3) { async { fetcher.joinOrFetch(1, arrived = { arrived }) { request() } } }
        runCurrent()
        assertEquals(1, requests)
        release.complete(Unit)
        opening.await()
        assertEquals(listOf(true, true, true), refreshes.awaitAll())
        assertEquals(1, requests)
    }

    @Test
    fun `a fetch that did not bring the episodes is followed by one of its own`() = runTest {
        val fetcher = fetcher()
        val opening = async { fetcher.fetchIfStale(1, isFresh = { false }) { request(brings = false) } }
        runCurrent()
        val refreshes = List(3) { async { fetcher.joinOrFetch(1, arrived = { arrived }) { request() } } }
        release.complete(Unit)
        opening.await()
        assertEquals(listOf(true, true, true), refreshes.awaitAll())
        assertEquals(2, requests, "one more request for all of them")
    }

    @Test
    fun `a failed fetch of someone else is followed by one of its own`() = runTest {
        val fetcher = fetcher()
        val opening = async {
            runCatching {
                fetcher.fetchIfStale(1, isFresh = { false }) {
                    request(brings = false)
                    throw IOException("reset")
                }
            }
        }
        runCurrent()
        val refresh = async { fetcher.joinOrFetch(1, arrived = { arrived }) { request() } }
        runCurrent()
        release.complete(Unit)
        assertTrue(opening.await().isFailure)
        assertTrue(refresh.await())
        assertEquals(2, requests)
    }

    @Test
    fun `its own failure goes to the caller`() = runTest {
        release.complete(Unit)
        val fetcher = fetcher()
        assertFailsWith<IOException> { fetcher.joinOrFetch(1, arrived = { arrived }) { throw IOException("offline") } }
        assertFalse(fetcher.joinOrFetch(1, arrived = { arrived }) { request(brings = false) })
        assertTrue(fetcher.joinOrFetch(1, arrived = { arrived }) { request() })
        assertEquals(2, requests)
    }

    @Test
    fun `what counts as fetched again`() {
        val before = CollectionFetchedAt(subjectMillis = 100, episodesMillis = 100)
        assertFalse(before.renewedSince(before, withSubject = false))
        assertFalse(null.renewedSince(before, withSubject = false))
        // 只取了分集: 要连条目一起取的不算
        val episodesOnly = CollectionFetchedAt(subjectMillis = 100, episodesMillis = 200)
        assertTrue(episodesOnly.renewedSince(before, withSubject = false))
        assertFalse(episodesOnly.renewedSince(before, withSubject = true))
        // 只取了条目
        assertFalse(CollectionFetchedAt(subjectMillis = 200, episodesMillis = 100).renewedSince(before, withSubject = false))
        assertTrue(CollectionFetchedAt(subjectMillis = 200, episodesMillis = 200).renewedSince(before, withSubject = true))
        // 开始于登录以前的记 0; 还没有分集的
        assertFalse(CollectionFetchedAt(subjectMillis = 0, episodesMillis = 0).renewedSince(before, withSubject = false))
        assertFalse(CollectionFetchedAt(subjectMillis = 200, episodesMillis = null).renewedSince(before, withSubject = false))
        assertTrue(before.renewedSince(null, withSubject = true))
    }
}
