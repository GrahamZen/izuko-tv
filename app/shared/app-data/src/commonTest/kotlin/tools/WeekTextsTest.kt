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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class WeekTextsTest {
    // 2024-08-20 是周二
    private val formatter = WeekFormatter(getTimeNow = { Instant.parse("2024-08-20T12:00:00Z") })

    private val english = WeekTexts(
        today = "today",
        tomorrow = "tomorrow",
        dayAfterTomorrow = "%1\$s",
        weekdays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
        nextWeek = "%1\$s %2\$d/%3\$d",
        monthDay = "%1\$d/%2\$d",
        yearMonthDay = "%2\$d/%3\$d/%1\$d",
    )
    private val traditional = WeekTexts.SimplifiedChinese.copy(
        dayAfterTomorrow = "後天",
        weekdays = listOf("週一", "週二", "週三", "週四", "週五", "週六", "週日"),
    )

    private val dates = listOf(
        LocalDate(2024, 8, 19), LocalDate(2024, 8, 20), LocalDate(2024, 8, 21), LocalDate(2024, 8, 22), LocalDate(2024, 8, 25),
        LocalDate(2024, 8, 26), LocalDate(2024, 9, 1), LocalDate(2024, 9, 2), LocalDate(2025, 1, 5), LocalDate(2023, 12, 25),
    )

    private fun written(texts: WeekTexts) = dates.map { formatter.format(it, TimeZone.UTC, texts) }

    @Test
    fun `days are written with the words of the language`() {
        assertEquals(
            listOf("Mon", "today", "tomorrow", "Thu", "Sun", "Mon 8/26", "Sun 9/1", "9/2", "1/5/2025", "12/25/2023"),
            written(english),
        )
        assertEquals(
            listOf("週一", "今天", "明天", "後天", "週日", "下週一", "下週日", "9 月 2 日", "2025 年 1 月 5 日", "2023 年 12 月 25 日"),
            written(traditional),
        )
    }

    @Test
    fun `without words given days are written in simplified Chinese`() {
        assertEquals(
            listOf("周一", "今天", "明天", "后天", "周日", "下周一", "下周日", "9 月 2 日", "2025 年 1 月 5 日", "2023 年 12 月 25 日"),
            dates.map { formatter.format(it, TimeZone.UTC) },
        )
        assertEquals(written(WeekTexts.SimplifiedChinese), dates.map { formatter.format(it, TimeZone.UTC) })
    }
}
