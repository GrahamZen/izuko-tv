/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.episode.EpisodeAirTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** 一集从哪一刻起顺着用的那一路看 (首次选版本、定时查同一个播出基准, T2 / J3.2) */
class LookFromTest {
    private val day = Instant.fromEpochMilliseconds(1_700_000_000_000)

    @Test
    fun `T2 J3_2 an episode with only a date is looked at once that day is over like when it counts as aired`() {
        val dateOnly = EpisodeAirTime(day, exact = false)
        assertEquals(dateOnly.startOfSearchMillis(), lookFromOf(dateOnly, streamLead = 0.hours))
        assertEquals((day + 24.hours).toEpochMilliseconds(), lookFromOf(dateOnly, streamLead = 0.hours))
    }

    @Test
    fun `T2 an episode with an exact time is looked at from that time`() {
        val exact = EpisodeAirTime(day, exact = true)
        assertEquals(day.toEpochMilliseconds(), lookFromOf(exact, streamLead = 0.hours))
    }

    @Test
    fun `J3_2 a known earlier stream is looked at that much earlier with the margin`() {
        val dateOnly = EpisodeAirTime(day, exact = false)
        assertEquals((day - 3.hours - LookTimes.LEAD_MARGIN).toEpochMilliseconds(), lookFromOf(dateOnly, streamLead = 3.hours))
    }
}
