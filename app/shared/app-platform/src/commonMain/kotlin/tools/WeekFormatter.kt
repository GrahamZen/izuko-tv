/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.tools

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

class WeekFormatter(
    private val getTimeNow: () -> Instant = { Clock.System.now() },
) {
    fun format(instance: Instant, timeZone: TimeZone = TimeZone.currentSystemDefault()): String {
        return format(instance.toLocalDateTime(timeZone).date)
    }

    /**
     * 如果是本周内, 则显示周几;
     * 如果是下周, 则显示 "下周几";
     * 其他情况, 包括任意过去时间, 都显示为 "年-月-日", 会尽量省略年份.
     *
     * @param texts 写日期用的字, 随界面语言
     */
    fun format(
        targetDate: LocalDate,
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
        texts: WeekTexts = WeekTexts.SimplifiedChinese,
    ): String {
        val now = getTimeNow().toLocalDateTime(timeZone).date

        val startOfThisWeek = now.minus(now.dayOfWeek.ordinal, DateTimeUnit.DAY)
        val startOfNextWeek = startOfThisWeek.plus(7, DateTimeUnit.DAY)

        return when {
            targetDate in startOfThisWeek..<startOfNextWeek -> {
                val dayOfWeek = targetDate.dayOfWeek
                when (dayOfWeek.ordinal - now.dayOfWeek.ordinal) {
                    0 -> texts.today
                    1 -> texts.tomorrow
                    2 -> texts.fill(texts.dayAfterTomorrow, texts.weekdays[dayOfWeek.ordinal])
                    else -> texts.weekdays[dayOfWeek.ordinal]
                }
            }

            targetDate >= startOfNextWeek && targetDate < startOfNextWeek.plus(7, DateTimeUnit.DAY) -> {
                texts.fill(texts.nextWeek, texts.weekdays[targetDate.dayOfWeek.ordinal], targetDate.month.number, targetDate.day)
            }

            else -> {
                if (targetDate.year == now.year) {
                    texts.fill(texts.monthDay, targetDate.month.number, targetDate.day)
                } else {
                    texts.fill(texts.yearMonthDay, targetDate.year, targetDate.month.number, targetDate.day)
                }
            }
        }
    }

    companion object {
        val System = WeekFormatter()
    }
}
