/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import me.him188.ani.app.domain.subscription.schedule.BasicReminder
import me.him188.ani.app.domain.subscription.schedule.BasicReminderPlan
import me.him188.ani.app.domain.subscription.schedule.basicReminderKey
import me.him188.ani.app.platform.ShownSystemNotification
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 基础订阅的提醒照计划跟系统对一遍 (见 [touchReminderActions]): 排哪些、撤哪些、从通知栏里拿掉哪些.
 */
class TouchReminderActionsTest {
    private fun reminder(subjectId: Int, episodeId: Int, at: Long) =
        BasicReminder(subjectId, listOf(episodeId), listOf("$episodeId"), at, final = false)

    private fun shown(subjectId: Int, episodeId: Int, at: Long) =
        ShownSystemNotification(basicReminderKey(subjectId, episodeId), TouchReminderKeys.slotOf(subjectId), at)

    @Test
    fun `schedules the nearest reminders up to the limit`() {
        val plan = BasicReminderPlan(
            upcoming = listOf(reminder(1, 11, 300), reminder(1, 12, 900), reminder(2, 21, 100), reminder(2, 22, 700)),
            watched = emptySet(),
        )
        val actions = touchReminderActions(plan, setOf(1, 2), pending = emptySet(), shown = emptyList(), limit = 3)
        assertEquals(listOf(21, 11, 22), actions.schedule.map { it.episodeIds.first() })
    }

    @Test
    fun `cancels pending reminders that are not in the plan`() {
        val plan = BasicReminderPlan(upcoming = listOf(reminder(1, 12, 900)), watched = emptySet())
        val pending = setOf(
            basicReminderKey(1, 11), // 看过了或改期了
            basicReminderKey(1, 12),
            basicReminderKey(3, 31), // 不订了
        )
        val actions = touchReminderActions(plan, setOf(1), pending, shown = emptyList())
        assertEquals(setOf(basicReminderKey(1, 11), basicReminderKey(3, 31)), actions.cancel)
    }

    @Test
    fun `clears shown reminders that are watched unsubscribed or superseded`() {
        val plan = BasicReminderPlan(upcoming = emptyList(), watched = setOf(basicReminderKey(1, 11)))
        val shown = listOf(
            shown(1, 11, 100), // 那几集看过了
            shown(2, 21, 100), // 同一部里旧的那条
            shown(2, 22, 200),
            shown(3, 31, 100), // 不订了
        )
        val actions = touchReminderActions(plan, setOf(1, 2), pending = emptySet(), shown = shown)
        assertEquals(
            setOf(basicReminderKey(1, 11), basicReminderKey(2, 21), basicReminderKey(3, 31)),
            actions.removeShown.map { it.id }.toSet(),
        )
    }

    @Test
    fun `reminder keys give back the subject`() {
        assertEquals(12, TouchReminderKeys.subjectOf(basicReminderKey(12, 345)))
        assertNull(TouchReminderKeys.subjectOf("notice:12"))
        assertNull(TouchReminderKeys.subjectOf(TouchReminderKeys.slotOf(12)))
    }

    @Test
    fun `episodes released together are written as a range`() {
        assertEquals("5", reminderSorts(reminder(1, 5, 100)))
        assertEquals("5–6", reminderSorts(BasicReminder(1, listOf(5, 6), listOf("5", "6"), 100, final = false)))
    }
}
