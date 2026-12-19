/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import me.him188.ani.app.data.models.preference.TvPlayNextAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 主屏「接下来播放」的对账 (detectPlayNextChanges): 写这一行的用户自己来对账时认出移除与手动添加;
 * 换了用户 (这一行是别人写的) 什么都不认; 两张以上一下子全没了当成外部重置; 读不出这一行时什么都不认.
 */
class TvPlayNextRecordTest {
    private fun row(id: Long, subjectId: Int, manuallyAdded: Boolean = false) = TvPlayNextRow(id, manuallyAdded, subjectId)

    @Test
    fun `the writer sees removed rows and manually added cards`() {
        val record = TvPlayNextRecord(writerProfileId = 2, rows = mapOf(10L to 100, 11L to 101, 12L to 102))

        val detection = detectPlayNextChanges(
            record,
            currentProfileId = 2,
            existing = listOf(row(10, 100), row(12, 102), row(20, 200, manuallyAdded = true)),
        )

        assertFalse(detection.changes.foreign)
        assertEquals(setOf(101), detection.changes.removed)
        assertEquals(mapOf(20L to 200), detection.changes.added)
        assertEquals(mapOf(10L to 100, 12L to 102), detection.remainingRows)
    }

    @Test
    fun `another users row is not applied to the current user`() {
        val record = TvPlayNextRecord(writerProfileId = 1, rows = mapOf(10L to 100, 11L to 101))

        val detection = detectPlayNextChanges(
            record,
            currentProfileId = 2,
            existing = listOf(row(10, 100), row(20, 200, manuallyAdded = true)),
        )

        assertTrue(detection.changes.foreign)
        assertTrue(detection.changes.isEmpty)
        assertNull(detection.remainingRows)
    }

    @Test
    fun `a record without a writer counts as the primary user`() {
        val record = TvPlayNextRecord(writerProfileId = null, rows = mapOf(10L to 100, 11L to 101))

        val primary = detectPlayNextChanges(record, currentProfileId = 1, existing = listOf(row(10, 100)))
        assertEquals(setOf(101), primary.changes.removed)

        val other = detectPlayNextChanges(record, currentProfileId = 2, existing = listOf(row(10, 100)))
        assertTrue(other.changes.foreign)
    }

    @Test
    fun `all recorded rows gone at once is an external reset`() {
        val record = TvPlayNextRecord(writerProfileId = 1, rows = mapOf(10L to 100, 11L to 101))

        val detection = detectPlayNextChanges(record, currentProfileId = 1, existing = emptyList())

        assertTrue(detection.externalReset)
        assertTrue(detection.changes.removed.isEmpty())
        assertEquals(emptyMap(), detection.remainingRows)
    }

    @Test
    fun `a row that cannot be read changes nothing while an empty row still counts as removal`() {
        // 上次只写了一张卡
        val record = TvPlayNextRecord(writerProfileId = 1, rows = mapOf(10L to 100))

        // 读不出这一行 (系统查询没给结果): 不算用户移除, 记录不动, 下次再对
        val unread = detectPlayNextChanges(record, currentProfileId = 1, existing = null)
        assertTrue(unread.changes.isEmpty)
        assertFalse(unread.changes.foreign)
        assertFalse(unread.externalReset)
        assertNull(unread.remainingRows)

        // 真读到空表: 那一张照常算用户在主屏上移除了
        val empty = detectPlayNextChanges(record, currentProfileId = 1, existing = emptyList())
        assertEquals(setOf(100), empty.changes.removed)
        assertFalse(empty.externalReset)
        assertEquals(emptyMap(), empty.remainingRows)
    }

    @Test
    fun `cards already handled are not added again`() {
        val record = TvPlayNextRecord(writerProfileId = 1, rows = emptyMap())

        val detection = detectPlayNextChanges(
            record,
            currentProfileId = 1,
            existing = listOf(row(20, 200, manuallyAdded = true), row(21, 201, manuallyAdded = true)),
        ) { it == 20L }

        assertEquals(mapOf(21L to 201), detection.changes.added)
    }

    @Test
    fun `removing a card with the subscribe action unsubscribes only the show on the card`() {
        // 第二季 (2) 是看完的第一季 (1) 接上来的: 只取消第二季, 第一季照样订阅着
        assertEquals(TvPlayNextRemoval.Unsubscribe(2), tvPlayNextRemoval(2, TvPlayNextAction.Subscribe))
        assertEquals(TvPlayNextRemoval.Unsubscribe(5), tvPlayNextRemoval(5, TvPlayNextAction.Subscribe))
    }

    @Test
    fun `removing a card with the collection action puts it on hold`() {
        assertEquals(TvPlayNextRemoval.Hold(2), tvPlayNextRemoval(2, TvPlayNextAction.Doing))
        assertEquals(TvPlayNextRemoval.Hold(7), tvPlayNextRemoval(7, TvPlayNextAction.Doing))
    }

    @Test
    fun `home screen actions change the collection while subscriptions are off`() {
        assertEquals(TvPlayNextAction.Subscribe, tvPlayNextAction(TvPlayNextAction.Subscribe, subscriptionsOn = true))
        assertEquals(TvPlayNextAction.Doing, tvPlayNextAction(TvPlayNextAction.Subscribe, subscriptionsOn = false))
        assertEquals(TvPlayNextAction.Doing, tvPlayNextAction(TvPlayNextAction.Doing, subscriptionsOn = true))
    }

    @Test
    fun `a removed card stays hidden until it shows another episode or leaves the row`() {
        // 移除时: 1 停在分集 11, 2 是进详情页的卡, 3 停在分集 31
        val dismissed = mapOf(1 to 11, 2 to 0, 3 to 31)
        // 这一轮: 1 还是那一集 (取消订阅了还在看), 2 有了接着看的一集, 3 不在这一行里了
        val cards = mapOf(1 to 11, 2 to 21, 4 to 41)
        assertEquals(mapOf(1 to 11), tvPlayNextStillDismissed(dismissed, cards))
        assertEquals(emptyMap(), tvPlayNextStillDismissed(emptyMap(), cards))
    }
}
