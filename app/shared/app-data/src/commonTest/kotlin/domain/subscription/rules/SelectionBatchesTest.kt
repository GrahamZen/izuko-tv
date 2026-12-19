/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 选版本的一批只算还订着、还要选或已经选完的; 全选完就没了 */
class SelectionBatchesTest {
    private fun want(id: Int, kind: SelectionKind = SelectionKind.NEW) = SelectionWant(id, "$id", kind, "", false, 0, 0, 0, 1000 + id, 0)

    private val NEW = SelectionKind.NEW

    @Test
    fun `a subject unsubscribed while it waits leaves the batch`() {
        val first = alignedBatches(emptyMap(), listOf(want(1), want(2), want(3)), emptyMap(), setOf(1, 2, 3))
        assertEquals(SelectionBatchState(setOf(1, 2, 3)), first[NEW])
        // 1 在选, 3 取消了: 这一批剩 1、2
        val next = alignedBatches(first, listOf(want(2)), mapOf(1 to NEW), setOf(1, 2))
        assertEquals(SelectionBatchState(setOf(1, 2)), next[NEW])
    }

    @Test
    fun `a batch is gone once every subject in it is done`() {
        val running = mapOf(NEW to SelectionBatchState(setOf(1, 2), done = setOf(1)))
        // 2 还排着: 1/2
        assertEquals(SelectionBatchState(setOf(1, 2), setOf(1)), alignedBatches(running, listOf(want(2)), emptyMap(), setOf(1, 2))[NEW])
        // 2 也选完了: 这一批没了
        val done = mapOf(NEW to SelectionBatchState(setOf(1, 2), done = setOf(1, 2)))
        assertTrue(alignedBatches(done, emptyList(), emptyMap(), setOf(1, 2)).isEmpty())
    }

    @Test
    fun `clearing the subscriptions or no longer wanting a version drops the subject`() {
        val batch = mapOf(NEW to SelectionBatchState(setOf(1, 2, 3), done = setOf(1)))
        // 订阅清空了
        assertTrue(alignedBatches(batch, emptyList(), emptyMap(), emptySet()).isEmpty())
        // 2 改成了指定的版本 (不用选了, 也没选完), 3 还排着: 这一批是 1、3
        assertEquals(SelectionBatchState(setOf(1, 3), setOf(1)), alignedBatches(batch, listOf(want(3)), emptyMap(), setOf(1, 2, 3))[NEW])
        // 换了原因的另成一批
        val relist = alignedBatches(batch, listOf(want(3), want(4, SelectionKind.RELIST)), emptyMap(), setOf(1, 2, 3, 4))
        assertEquals(SelectionBatchState(setOf(4)), relist[SelectionKind.RELIST])
    }
}
