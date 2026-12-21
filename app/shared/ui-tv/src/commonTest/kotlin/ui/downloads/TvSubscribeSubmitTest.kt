/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.subscription.SubscribeResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 订阅弹窗按下主按钮以后办事 ([tvSubscribeSubmit]): 不用联网的 (取消订阅、新作通知) 先办, 再整批交出要订的 (要取资料);
 * 提示要的几样 ([TvSubscribeSubmitted]) 照旧.
 */
class TvSubscribeSubmitTest {
    /** 记下调了什么; 订阅那一步等 [gate] (取资料), [failSubscribe] 时写不进 */
    private class Ops(
        private val gate: CompletableDeferred<Unit> = CompletableDeferred(Unit),
        private val failSubscribe: Boolean = false,
        private val undeletable: Set<MediaCacheKey> = emptySet(),
    ) : TvSubscribeSubmitOps {
        val calls = mutableListOf<String>()

        override suspend fun subscribeAll(subjectIds: List<Int>): Map<Int, SubscribeResult> {
            calls += "subscribe $subjectIds"
            gate.await()
            if (failSubscribe) throw IllegalStateException("store not writable")
            return subjectIds.associateWith { SubscribeResult(subscribed = true, finished = it == 15) }
        }

        override suspend fun unsubscribe(subjectId: Int): Boolean {
            calls += "unsubscribe $subjectId"
            return true
        }

        override suspend fun deleteCopies(keys: Collection<MediaCacheKey>): Set<MediaCacheKey> {
            calls += "delete ${keys.size}"
            return keys.filterTo(HashSet()) { it in undeletable }
        }

        override fun subscribedNow(subjectId: Int): Boolean? = false

        override suspend fun turnOnNewWorks(subjectId: Int, fallbackName: String): Any? {
            calls += "new works on $subjectId"
            return Unit
        }

        override suspend fun turnOffNewWorks(seriesId: Int): Boolean {
            calls += "new works off $seriesId"
            return true
        }
    }

    private val series = TvNewWorksSeries(existing = 30, subjectId = 10, name = "s")

    /** 新增 5 部、去勾已订的 20、关这个系列的新作通知 */
    private val mixed = TvSubscribeOutcome(subscribesSelf = false, added = listOf(11, 12, 13, 14, 15), removed = listOf(20), newWorks = TvNewWorksChange.TURN_OFF)

    @Test
    fun `unsubscribing and the new works notice are done before the new works are looked up`() = runTest {
        // 审查第 34 条: 新增还在取资料时切档 (弹窗办事那一段的作用域没了): 去勾的已经取消、新作通知已经关了
        val gate = CompletableDeferred<Unit>()
        val ops = Ops(gate)
        val job = launch { tvSubscribeSubmit(ops, 10, mixed, series, TvUnsubscribePlan(listOf(20))) }
        runCurrent()
        job.cancel()
        assertEquals(listOf("unsubscribe 20", "new works off 30", "subscribe [11, 12, 13, 14, 15]"), ops.calls)
    }

    @Test
    fun `what the toast needs is the same for added and removed together`() = runTest {
        val key = MediaCacheKey("m", "20", "201")
        val plan = TvUnsubscribePlan(listOf(20), deletable = mapOf(20 to mapOf(201 to setOf(key))), delete = true)
        val done = tvSubscribeSubmit(Ops(), 10, mixed, series, plan)
        assertEquals(listOf(11, 12, 13, 14, 15), done.subscribed.keys.toList())
        assertTrue(done.subscribed.getValue(15), "属于已完结那一类的照命令给的")
        assertEquals(listOf(20), done.removed)
        assertEquals(1, done.deleted)
        assertTrue(done.newWorksDone)
        assertFalse(done.failed)
    }

    /** 勾了删除的, 取消成了以后当场删 (同缓存页): 删不成的照数记下, 提示里说 */
    @Test
    fun `copies that could not be deleted after unsubscribing are counted for the toast`() = runTest {
        val first = MediaCacheKey("m1", "20", "201")
        val second = MediaCacheKey("m2", "20", "202")
        val plan = TvUnsubscribePlan(listOf(20), deletable = mapOf(20 to mapOf(201 to setOf(first), 202 to setOf(second))), delete = true)
        val ops = Ops(undeletable = setOf(second))
        val done = tvSubscribeSubmit(ops, 10, mixed.copy(added = emptyList(), newWorks = TvNewWorksChange.NONE), series, plan)
        assertEquals(listOf("unsubscribe 20", "delete 2"), ops.calls)
        assertEquals(1, done.deleted)
        assertEquals(1, done.notDeleted)
    }

    @Test
    fun `only removing works or a write failure is reported the same as before`() = runTest {
        // 只去勾: 没有要订的, 不交订阅
        val onlyRemoved = Ops()
        val removedOnly = tvSubscribeSubmit(onlyRemoved, 10, mixed.copy(added = emptyList(), newWorks = TvNewWorksChange.NONE), series, TvUnsubscribePlan(listOf(20)))
        assertEquals(emptyMap(), removedOnly.subscribed)
        assertEquals(listOf(20), removedOnly.removed)
        assertEquals(null, removedOnly.deleted)
        assertFalse(removedOnly.newWorksDone)
        assertEquals(listOf("unsubscribe 20"), onlyRemoved.calls)
        // 订阅写不进: 记成失败, 去勾的照样取消、新作通知照样关
        val failing = Ops(failSubscribe = true)
        val failed = tvSubscribeSubmit(failing, 10, mixed, series, TvUnsubscribePlan(listOf(20)))
        assertTrue(failed.failed)
        assertEquals(emptyMap(), failed.subscribed)
        assertEquals(listOf(20), failed.removed)
        assertTrue(failed.newWorksDone)
    }
}
