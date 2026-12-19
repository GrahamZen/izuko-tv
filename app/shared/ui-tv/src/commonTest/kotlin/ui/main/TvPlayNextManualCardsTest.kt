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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 主屏「接下来播放」里「主屏操作」是订阅时手动加进来、订上了的卡 ([TvPlayNextManualCards]): 认出添加时先登记 (行号、作品、用户档) 再去订,
 * 没订成的拿掉; 之后移除它同移除我们写的卡一样取消订阅; 系统读不到这一行时不当成移除; 我们重写时自己删掉的不算;
 * 同一部还有卡在这一行里的不算移除.
 */
class TvPlayNextManualCardsTest {
    private fun row(id: Long, subjectId: Int, manuallyAdded: Boolean = false) = TvPlayNextRow(id, manuallyAdded, subjectId)

    /** 2 号用户写的这一行: 我们写的第 10 行 (作品 100) */
    private val record = TvPlayNextRecord(writerProfileId = 2, rows = mapOf(10L to 100))

    @Test
    fun `a manual card is registered for its profile as soon as it is recognized`() {
        val manual = TvPlayNextManualCards().adding(profileId = 2, rows = mapOf(20L to 200))
        assertEquals(mapOf(20L to 200), manual.of(2))
        assertEquals(emptyMap(), manual.of(1), "别的用户档没有")
    }

    @Test
    fun `a manual card that was not subscribed is taken out of the register`() {
        // 没订成 (下次再认时重新登记) 或这会儿改的是在看: 拿掉; 订上了 (或本来订着) 的留着
        val manual = TvPlayNextManualCards().adding(2, mapOf(20L to 200, 21L to 201))
        assertEquals(mapOf(21L to 201), manual.settled(listOf(20L), subscribed = false).of(2))
        assertEquals(manual, manual.settled(listOf(20L), subscribed = true))
    }

    @Test
    fun `a manual card replaced by our card of the same show stays subscribed when the subscription finishes late`() {
        // 审查第 13 条: 认出手动卡 31 (作品 1) 去订; 这部正好也进了要写的卡, 重写把 31 换成我们的 32; 订阅稍后才办完
        var manual = TvPlayNextManualCards().adding(2, mapOf(31L to 1))
        manual = manual.without(listOf(31L))
        manual = manual.settled(listOf(31L), subscribed = true)
        assertEquals(emptyMap(), manual.of(2), "办完了不把已经删掉的那行登记回去")
        val after = TvPlayNextRecord(writerProfileId = 2, rows = mapOf(32L to 1))
        val detection = detectPlayNextChangesWithManual(after, manual.of(2), currentProfileId = 2, existing = listOf(row(32, 1)))
        assertTrue(detection.changes.isEmpty)
        assertEquals(emptySet(), detection.removedManual)
    }

    @Test
    fun `a stale manual card of a show that still has a card is not a removal`() {
        // 审查第 13 条的输入: 登记里还留着已经换掉的 31, 这一行里作品 1 还有我们写的 32
        val detection = detectPlayNextChangesWithManual(
            TvPlayNextRecord(writerProfileId = 2, rows = mapOf(32L to 1)), mapOf(31L to 1), currentProfileId = 2,
            existing = listOf(row(32, 1)),
        )
        assertEquals(emptySet(), detection.changes.removed)
        assertEquals(emptySet(), detection.removedManual)
        assertEquals(emptyMap(), detection.remainingManual, "失效的那行从登记里拿掉")
        assertNull(detection.remainingRows)
    }

    @Test
    fun `our card gone while the show still has a manual card is not a removal`() {
        val detection = detectPlayNextChangesWithManual(
            record, emptyMap(), currentProfileId = 2,
            existing = listOf(row(20, 100, manuallyAdded = true)),
        )
        assertEquals(emptySet(), detection.changes.removed)
        assertEquals(mapOf(20L to 100), detection.changes.added)
        assertEquals(emptyMap(), detection.remainingRows, "不在了的那行照样从记录里拿掉")
    }

    @Test
    fun `adding a card subscribes it and removing it unsubscribes as tested on the device`() {
        // 12-13 上机那条 (继续观看 = 在看, 主屏操作 = 订阅): 加卡 9700 (作品 513878) 订上并登记, 移除它走手动卡那条取消订阅
        val added = detectPlayNextChangesWithManual(
            record, emptyMap(), currentProfileId = 2, existing = listOf(row(10, 100), row(9700, 513878, manuallyAdded = true)),
        )
        assertEquals(mapOf(9700L to 513878), added.changes.added)
        val manual = TvPlayNextManualCards().adding(2, added.changes.added).settled(listOf(9700L), subscribed = true)
        assertEquals(mapOf(9700L to 513878), manual.of(2))
        // 认过以后还在: 不再算添加, 也不算移除
        val kept = detectPlayNextChangesWithManual(
            record, manual.of(2), currentProfileId = 2, existing = listOf(row(10, 100), row(9700, 513878, manuallyAdded = true)),
        ) { it == 9700L }
        assertTrue(kept.changes.isEmpty)
        val removed = detectPlayNextChangesWithManual(record, manual.of(2), currentProfileId = 2, existing = listOf(row(10, 100)))
        assertEquals(setOf(513878), removed.removedManual)
        assertEquals(TvPlayNextRemoval.Unsubscribe(513878), tvPlayNextManualRemoval(513878, TvPlayNextAction.Subscribe))
        assertEquals(emptyMap(), removed.remainingManual)
    }

    @Test
    fun `a registered manual card not yet handled is recognized as added again`() {
        // 登记了还没办完进程就没了 (没记成认过): 下次再认一遍去订
        val detection = detectPlayNextChangesWithManual(
            record, mapOf(20L to 200), currentProfileId = 2, existing = listOf(row(10, 100), row(20, 200, manuallyAdded = true)),
        )
        assertEquals(mapOf(20L to 200), detection.changes.added)
    }

    @Test
    fun `removing a registered manual card unsubscribes like removing our own card`() {
        val manual = TvPlayNextManualCards().adding(2, mapOf(20L to 200))
        val detection = detectPlayNextChangesWithManual(record, manual.of(2), currentProfileId = 2, existing = listOf(row(10, 100)))
        assertEquals(setOf(200), detection.changes.removed)
        assertEquals(setOf(200), detection.removedManual)
        assertEquals(TvPlayNextRemoval.Unsubscribe(200), tvPlayNextManualRemoval(200, TvPlayNextAction.Subscribe))
        // 认过一次就从登记里去掉 (只认一次); 我们写的行没变
        assertEquals(emptyMap(), detection.remainingManual)
        assertNull(detection.remainingRows)
    }

    @Test
    fun `removing a manual card while the action is doing changes nothing`() {
        // 「主屏操作」改成在看以后再移除登记的手动卡: 什么都不做 (不因为主屏读得不准误改收藏); 我们写的卡照旧标搁置
        assertNull(tvPlayNextManualRemoval(200, TvPlayNextAction.Doing))
        assertEquals(TvPlayNextRemoval.Hold(100), tvPlayNextRemoval(100, TvPlayNextAction.Doing))
    }

    @Test
    fun `a show removed both as our card and as a manual card follows our card`() {
        // 同一部既有我们写的卡又有登记的手动卡, 两张都被移除: 照我们写的卡办, 不算只是手动卡
        val detection = detectPlayNextChangesWithManual(
            TvPlayNextRecord(writerProfileId = 2, rows = mapOf(10L to 100, 11L to 101)), mapOf(20L to 100), currentProfileId = 2,
            existing = listOf(row(11, 101)),
        )
        assertEquals(setOf(100), detection.changes.removed)
        assertEquals(emptySet(), detection.removedManual)
    }

    @Test
    fun `a manual card still on the home screen is neither removed nor added again`() {
        val detection = detectPlayNextChangesWithManual(
            record, mapOf(20L to 200), currentProfileId = 2,
            existing = listOf(row(10, 100), row(20, 200, manuallyAdded = true)),
        ) { it == 20L }
        assertTrue(detection.changes.isEmpty)
        assertNull(detection.remainingManual)
    }

    @Test
    fun `nothing is removed while the home screen row cannot be read`() {
        val detection = detectPlayNextChangesWithManual(record, mapOf(20L to 200), currentProfileId = 2, existing = null)
        assertTrue(detection.changes.isEmpty)
        assertNull(detection.remainingManual, "登记留着, 下次读得出再对")
    }

    @Test
    fun `another users row applies nothing to the registered manual cards`() {
        val detection = detectPlayNextChangesWithManual(
            TvPlayNextRecord(writerProfileId = 1, rows = mapOf(10L to 100)), mapOf(20L to 200), currentProfileId = 2, existing = emptyList(),
        )
        assertTrue(detection.changes.isEmpty)
        assertNull(detection.remainingManual)
    }

    @Test
    fun `a manual card we deleted ourselves while rewriting is not a removal`() {
        // 这部进了要写的卡, 重写时我们把手动卡换成按集画的那张: 先从登记里拿掉
        val manual = TvPlayNextManualCards().adding(2, mapOf(20L to 200)).without(listOf(20L))
        val detection = detectPlayNextChangesWithManual(record, manual.of(2), currentProfileId = 2, existing = listOf(row(10, 100)))
        assertTrue(detection.changes.isEmpty)
    }

    @Test
    fun `our rows and the manual cards all gone at once count as an external reset`() {
        val detection = detectPlayNextChangesWithManual(record, mapOf(20L to 200), currentProfileId = 2, existing = emptyList())
        assertTrue(detection.externalReset)
        assertTrue(detection.changes.removed.isEmpty())
    }
}
