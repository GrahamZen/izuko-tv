/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.schedule.grid

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals

/** 手机时间表周条的分页 ([touchPhoneScheduleWeeks]) 与翻页后选哪天 ([touchPhoneScheduleWeekSwitchTarget]). */
class TouchPhoneScheduleWeekStripTest {
    /** 时间表的十五天: 2026-12-12 (周六) 前后各七天, 即 12-05 (周六, 下标 0) 到 12-19 (周六, 下标 14). */
    private val dates = (-7..7).map { LocalDate(2026, 12, 12).plus(it, DateTimeUnit.DAY) }

    @Test
    fun `weeks starting on Sunday cover the range with blank days before the first day`() {
        val weeks = touchPhoneScheduleWeeks(dates, DayOfWeek.SUNDAY)
        assertEquals(3, weeks.size)
        assertEquals(LocalDate(2026, 11, 29), weeks[0].dates.first())
        assertEquals(listOf(-1, -1, -1, -1, -1, -1, 0), weeks[0].indices)
        assertEquals((1..7).toList(), weeks[1].indices)
        assertEquals((8..14).toList(), weeks[2].indices)
    }

    @Test
    fun `weeks starting on Monday shift the columns and leave blanks at both ends`() {
        val weeks = touchPhoneScheduleWeeks(dates, DayOfWeek.MONDAY)
        assertEquals(3, weeks.size)
        assertEquals(LocalDate(2026, 11, 30), weeks[0].dates.first())
        assertEquals(listOf(-1, -1, -1, -1, -1, 0, 1), weeks[0].indices)
        assertEquals((2..8).toList(), weeks[1].indices)
        assertEquals(listOf(9, 10, 11, 12, 13, 14, -1), weeks[2].indices)
    }

    @Test
    fun `switching weeks keeps the weekday`() {
        val weeks = touchPhoneScheduleWeeks(dates, DayOfWeek.MONDAY)
        val today = 7 // 12-12 周六
        assertEquals(1, touchPhoneScheduleWeekOf(weeks, today))
        assertEquals(LocalDate(2026, 12, 5), dates[touchPhoneScheduleWeekSwitchTarget(weeks, today, 0)])
        assertEquals(LocalDate(2026, 12, 19), dates[touchPhoneScheduleWeekSwitchTarget(weeks, today, 2)])
    }

    @Test
    fun `switching to a week without that weekday picks the nearest day with data`() {
        val weeks = touchPhoneScheduleWeeks(dates, DayOfWeek.SUNDAY)
        // 选着 12-06 (周日, 第二页第一列) 往前翻: 上一周的周日 (11-29) 没有数据, 选这一页唯一有数据的 12-05
        assertEquals(0, touchPhoneScheduleWeekSwitchTarget(weeks, 1, 0))
        assertEquals(-1, touchPhoneScheduleWeekOf(weeks, -1))
    }

    @Test
    fun `sunday based weekday numbers map to iso days`() {
        assertEquals(DayOfWeek.SUNDAY, dayOfWeekFromSundayBased(1))
        assertEquals(DayOfWeek.MONDAY, dayOfWeekFromSundayBased(2))
        assertEquals(DayOfWeek.SATURDAY, dayOfWeekFromSundayBased(7))
        assertEquals(DayOfWeek.MONDAY, dayOfWeekFromSundayBased(0))
    }
}
