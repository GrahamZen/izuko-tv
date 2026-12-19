/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.view

import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 选版本进度以「部」为单位: 第几个、一共几部、正在查几个源、停着的原因 */
class PickingViewTest {
    private fun item(id: Int, kind: SelectionKind = SelectionKind.NEW, userAsked: Boolean = false, checked: Int = 0, total: Int = 0, retryAt: Long = 0) =
        SelectionItem(id, "Work $id", kind, userAsked = userAsked, sourcesChecked = checked, sourcesTotal = total, retryAtMillis = retryAt)

    /** 后台排着 3 部, 第 1 部正在查 23 个源 */
    private val three = SelectionProgress(current = listOf(item(1, checked = 12, total = 23)), queued = listOf(item(2), item(3)))

    @Test
    fun `each subject tells whether it is being checked or where it waits`() {
        val view = pickingViewOf(three)
        assertEquals(listOf(1, 2, 3), view.subjects.keys.toList())
        val checking = assertIs<SubjectPicking.Checking>(view.subjects[1])
        assertEquals(12, checking.sourcesChecked)
        assertEquals(23, checking.sourcesTotal)
        assertEquals(SubjectPicking.Queued(SelectionKind.NEW, false, position = 2, total = 3), view.subjects[2])
        assertEquals(SubjectPicking.Queued(SelectionKind.NEW, false, position = 3, total = 3), view.subjects[3])
        assertNull(view.pausedBy)
        assertEquals(three, view.progress)
    }

    @Test
    fun `while playing every background subject is paused with the hold as reason`() {
        val view = pickingViewOf(three.copy(pausedBy = QueryHold.Playing))
        assertEquals(QueryHold.Playing, view.pausedBy)
        assertTrue(view.subjects.values.all { it.pausedBy == QueryHold.Playing })
        // 停了播放接着走: 同一份进度没有挡了就都不停
        assertTrue(pickingViewOf(three).subjects.values.all { it.pausedBy == null })
    }

    @Test
    fun `a subject the user asked for keeps going while playing`() {
        val progress = SelectionProgress(current = listOf(item(9, userAsked = true, checked = 1, total = 5)), queued = listOf(item(2)), pausedBy = QueryHold.Playing)
        val view = pickingViewOf(progress)
        assertNull(view.subjects[9]?.pausedBy, "用户按的那部照查")
        assertEquals(QueryHold.Playing, view.subjects[2]?.pausedBy)
    }

    @Test
    fun `without network or low on memory even the subject the user asked for is paused`() {
        for (hold in listOf(QueryHold.Offline, QueryHold.LowMemory)) {
            val progress = SelectionProgress(current = listOf(item(9, userAsked = true)), queued = listOf(item(2)), pausedBy = hold)
            val view = pickingViewOf(progress)
            assertEquals(hold, view.pausedBy)
            assertEquals(hold, view.subjects[9]?.pausedBy)
            assertEquals(hold, view.subjects[2]?.pausedBy)
        }
    }

    @Test
    fun `a hold on some sources only does not pause the batch`() {
        for (hold in listOf(QueryHold.DriveLogin("drive"), QueryHold.Budget(untilMillis = 99))) {
            val view = pickingViewOf(three.copy(pausedBy = hold))
            assertNull(view.pausedBy, "按源的挡不算整批停着: $hold")
            assertTrue(view.subjects.values.all { it.pausedBy == null })
        }
    }

    @Test
    fun `a subject waiting to retry keeps its retry time and kind`() {
        val progress = SelectionProgress(queued = listOf(item(1), item(2, SelectionKind.RELIST, retryAt = 500)))
        val waiting = assertIs<SubjectPicking.Queued>(pickingViewOf(progress).subjects[2])
        assertEquals(SelectionKind.RELIST, waiting.kind)
        assertEquals(500, waiting.retryAtMillis)
        assertEquals(2, waiting.position)
        assertEquals(2, waiting.total)
    }

    @Test
    fun `nothing checked or queued gives an empty view`() {
        assertTrue(pickingViewOf(SelectionProgress()).subjects.isEmpty())
    }
}
