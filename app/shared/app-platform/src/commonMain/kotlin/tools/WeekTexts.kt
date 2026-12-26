/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.tools

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

/**
 * [WeekFormatter] 写日期用的字, 随界面语言. 界面上由 `rememberWeekTexts` 给, 不在 Compose 里的由 `loadWeekTexts` 给. 带参数的是模板.
 *
 * @property dayAfterTomorrow 后天; `%1$s` 是周几, 给没有「后天」这个词的语言用
 * @property weekdays 本周的日子, 周一到周日
 * @property nextWeek 下周的日子: `%1$s` 周几, `%2$d` 月, `%3$d` 日
 * @property monthDay 今年的其他日子: `%1$d` 月, `%2$d` 日
 * @property yearMonthDay 不在今年的日子: `%1$d` 年, `%2$d` 月, `%3$d` 日
 */
data class WeekTexts(
    val today: String,
    val tomorrow: String,
    val dayAfterTomorrow: String,
    val weekdays: List<String>,
    val nextWeek: String,
    val monthDay: String,
    val yearMonthDay: String,
) {
    /** [date] 照此刻写成「明天」「周五」「下周五」「1 月 15 日」这样. */
    fun format(date: LocalDate, timeZone: TimeZone = TimeZone.currentSystemDefault()): String =
        WeekFormatter.System.format(date, timeZone, this)

    internal fun fill(template: String, vararg args: Any): String = args.foldIndexed(template) { index, text, arg ->
        text.replace("%${index + 1}\$s", arg.toString()).replace("%${index + 1}\$d", arg.toString())
    }

    companion object {
        val SimplifiedChinese = WeekTexts(
            today = "今天",
            tomorrow = "明天",
            dayAfterTomorrow = "后天",
            weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日"),
            nextWeek = "下%1\$s",
            monthDay = "%1\$d 月 %2\$d 日",
            yearMonthDay = "%1\$d 年 %2\$d 月 %3\$d 日",
        )
    }
}
