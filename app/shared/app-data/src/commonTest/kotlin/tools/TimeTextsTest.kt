/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.tools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class TimeTextsTest {
    private val now = Instant.parse("2020-01-01T10:00:00Z")

    private val english = TimeTexts(
        justNow = "just now",
        secondsAgo = "%1\$d s ago",
        minutesAgo = "%1\$d min ago",
        hoursAgo = "%1\$d h ago",
        daysAgo = "%1\$d d ago",
        inSeconds = "in %1\$d s",
        inMinutes = "in %1\$d min",
        inHours = "in %1\$d h",
        inDays = "in %1\$d d",
    )
    private val secondsAgo = listOf<Long>(0, 1, 59, 60, 3599, 3600, 86399, 86400, 172799, -1, -60, -61, -3600, -3601, -86400, -86401, -172800)

    private fun written(formatter: TimeFormatter) = secondsAgo.map { formatter.format(now - it.seconds) }

    @Test
    fun `how long ago is written with the words of the language`() {
        assertEquals(
            listOf(
                "just now", "just now", "59 s ago", "1 min ago", "59 min ago", "1 h ago", "23 h ago", "1 d ago", "1 d ago",
                "in 1 s", "in 60 s", "in 1 min", "in 60 min", "in 1 h", "in 24 h", "in 1 d", "in 2 d",
            ),
            written(TimeFormatter(texts = english, getTimeNow = { now })),
        )
    }

    @Test
    fun `without words given it is written in simplified Chinese`() {
        assertEquals(
            listOf(
                "刚刚", "刚刚", "59 秒前", "1 分钟前", "59 分钟前", "1 小时前", "23 小时前", "1 天前", "1 天前",
                "1 秒后", "60 秒后", "1 分钟后", "60 分钟后", "1 小时后", "24 小时后", "1 天后", "2 天后",
            ),
            written(TimeFormatter(getTimeNow = { now })),
        )
    }

    @Test
    fun `two days or more is left to a date`() {
        assertNull(english.relative(172800))
        assertNull(english.relative(-172801))
    }
}
