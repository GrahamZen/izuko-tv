/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.ui.downloads.TvCountText
import me.him188.ani.app.domain.subscription.schedule.SelectionBatch
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import me.him188.ani.app.domain.subscription.view.pickingViewOf

/** 动作面板「正在为订阅查找版本」那一条的小字与进度 ([tvSubscribeVersionsTaskView]) */
class TvBackgroundTaskSubscribeVersionsTest {
    private val texts = TvSubscribeVersionsTaskTexts(
        work = "「%1\$s」",
        sources = TvCountText("已查 %1\$d/%2\$d 个数据源"),
        queued = "另有 %1\$d 部排队",
        requeued = "另有 %1\$d 部重新查找",
        next = "下一部 %1\$s 开始",
        hold = "数据源暂时无法查询，%1\$s 后继续",
        playing = "播放时暂停查找",
        offline = "联网后继续",
        lowMemory = "内存不足，稍后继续",
    )
    private val zone = TimeZone.UTC

    private fun at(hour: Int, minute: Int, second: Int = 0): Long =
        LocalDateTime(2026, 11, 28, hour, minute, second).toInstant(zone).toEpochMilliseconds()

    private fun item(id: Int, kind: SelectionKind = SelectionKind.NEW, retryAt: Long = 0, userAsked: Boolean = false) =
        SelectionItem(id, "Work $id", kind, userAsked = userAsked, retryAtMillis = retryAt)

    private fun view(progress: SelectionProgress) = tvSubscribeVersionsTaskView(pickingViewOf(progress), texts, zone)

    @Test
    fun `nothing checked or queued shows no task`() {
        assertNull(view(SelectionProgress()))
        assertNull(view(SelectionProgress(pausedBy = QueryHold.Playing, batches = mapOf(SelectionKind.NEW to SelectionBatch(3, 3)))))
    }

    @Test
    fun `checking one writes its title sources and the rest by kind`() {
        val progress = SelectionProgress(
            current = listOf(item(1).copy(sourcesChecked = 5, sourcesTotal = 12)),
            queued = listOf(item(2), item(3), item(4, SelectionKind.RELIST), item(5, SelectionKind.RELIST)),
            batches = mapOf(SelectionKind.NEW to SelectionBatch(total = 4, done = 1), SelectionKind.RELIST to SelectionBatch(2, 0)),
        )
        val view = view(progress)!!
        assertEquals("「Work 1」 · 已查 5/12 个数据源 · 另有 2 部排队 · 另有 2 部重新查找", view.detail)
        assertEquals(1f / 6, view.progress)
    }

    @Test
    fun `before the source count is known only the title and the queue are written`() {
        val progress = SelectionProgress(current = listOf(item(1)), queued = listOf(item(2, SelectionKind.RELIST)))
        assertEquals("「Work 1」 · 另有 1 部重新查找", view(progress)!!.detail)
    }

    @Test
    fun `the background one is written before one the user asked for`() {
        val progress = SelectionProgress(current = listOf(item(9, userAsked = true), item(1)))
        assertEquals("「Work 1」", view(progress)!!.detail)
        val asked = SelectionProgress(current = listOf(item(9, userAsked = true)), pausedBy = QueryHold.Playing)
        assertEquals("「Work 9」", view(asked)!!.detail, "后台停着时用户按的照查, 写它")
    }

    @Test
    fun `paused background writes the reason`() {
        val queued = listOf(item(1), item(2))
        assertEquals("播放时暂停查找", view(SelectionProgress(queued = queued, pausedBy = QueryHold.Playing))!!.detail)
        assertEquals("联网后继续", view(SelectionProgress(queued = queued, pausedBy = QueryHold.Offline))!!.detail)
        assertEquals("内存不足，稍后继续", view(SelectionProgress(queued = queued, pausedBy = QueryHold.LowMemory))!!.detail)
    }

    @Test
    fun `a hold on some sources only is not written as the whole batch paused`() {
        val queued = listOf(item(1), item(2))
        // 网盘登录过期、站点额度只挡那几个源: 照排着的写, 不写停着
        assertEquals("「Work 1」 · 另有 1 部排队", view(SelectionProgress(queued = queued, pausedBy = QueryHold.DriveLogin("drive")))!!.detail)
        assertEquals("「Work 1」 · 另有 1 部排队", view(SelectionProgress(queued = queued, pausedBy = QueryHold.Budget(untilMillis = 0)))!!.detail)
    }

    @Test
    fun `all held by the sites writes when the earliest one retries rounded up to the minute`() {
        val progress = SelectionProgress(queued = listOf(item(1, retryAt = at(15, 39, 20)), item(2, retryAt = at(16, 10))))
        assertEquals("数据源暂时无法查询，15:40 后继续", view(progress)!!.detail)
    }

    @Test
    fun `waiting for the budget writes when the next one starts and how many follow`() {
        val progress = SelectionProgress(
            queued = listOf(item(1), item(2), item(3, retryAt = at(18, 0))),
            nextStartAtMillis = at(14, 20),
            batches = mapOf(SelectionKind.NEW to SelectionBatch(total = 5, done = 2)),
        )
        val view = view(progress)!!
        assertEquals("下一部 14:20 开始 · 另有 2 部排队", view.detail)
        assertEquals(0.4f, view.progress)
        assertEquals("下一部 14:20 开始", view(SelectionProgress(queued = listOf(item(1)), nextStartAtMillis = at(14, 20)))!!.detail)
    }

    @Test
    fun `between two the next one is written as if checking`() {
        val progress = SelectionProgress(queued = listOf(item(1), item(2)))
        assertEquals("「Work 1」 · 另有 1 部排队", view(progress)!!.detail)
    }

    @Test
    fun `finished batches leave the progress out`() {
        val progress = SelectionProgress(
            current = listOf(item(1, SelectionKind.RELIST)),
            batches = mapOf(SelectionKind.NEW to SelectionBatch(total = 5, done = 5), SelectionKind.RELIST to SelectionBatch(total = 2, done = 1)),
        )
        assertEquals(0.5f, view(progress)!!.progress)
        val askedOnly = SelectionProgress(
            current = listOf(item(9, userAsked = true)),
            batches = mapOf(SelectionKind.NEW to SelectionBatch(total = 5, done = 5)),
        )
        assertNull(view(askedOnly)!!.progress, "只剩用户按的: 不定式地走")
    }
}
