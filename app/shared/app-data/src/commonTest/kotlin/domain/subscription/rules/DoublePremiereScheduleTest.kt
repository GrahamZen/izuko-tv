/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.episode.SubjectTimeHints
import me.him188.ani.app.domain.subscription.schedule.basicRemindersOf
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** 首周连播两集、Bangumi 从第 2 集起晚记一周的作品: 订阅与定时提醒都照改正过的时刻 (验收 A266) */
class DoublePremiereScheduleTest {
    /** 每周一 22:30 (日本时间), 第 1 集 1 月 4 日; Bangumi 把第 2 集记在 1 月 11 日 */
    private val info = createTestSubjectCollection(
        id = 636,
        episodes = listOf(PackedDate(2027, 1, 4), PackedDate(2027, 1, 11), PackedDate(2027, 1, 18)).mapIndexed { index, date ->
            EpisodeCollectionInfo(
                EpisodeInfo(101 + index, EpisodeType.MainStory, airDate = date, sort = EpisodeSort(index + 1), ep = EpisodeSort(index + 1)),
                UnifiedCollectionType.WISH,
            )
        },
        collectionType = UnifiedCollectionType.DOING,
    ).copy(recurrence = SubjectRecurrence(Instant.parse("2027-01-04T22:30:00+09:00"), 7.days))
    private val before = Instant.parse("2026-12-30T00:00:00+09:00")
    private val premiere = Instant.parse("2027-01-04T22:30:00+09:00")

    private fun releases(hints: SubjectTimeHints) =
        scheduledEpisodesOf(info, sinceMillis = 0, now = before, hints = hints).map { Instant.fromEpochMilliseconds(it.releaseMillis) }

    @Test
    fun `the second episode is released with the first and the rest a week earlier than recorded`() {
        assertEquals(listOf(premiere, premiere, premiere + 7.days), releases(SubjectTimeHints(doublePremiere = true)))
        assertEquals(listOf(premiere, premiere + 7.days, premiere + 14.days), releases(SubjectTimeHints.None), "表里没有的照 Bangumi 写的")
    }

    @Test
    fun `both premiere episodes share one planned reminder`() {
        val episodes = scheduledEpisodesOf(info, sinceMillis = 0, now = before, hints = SubjectTimeHints(doublePremiere = true))
        val reminders = basicRemindersOf(636, episodes, ResourceTimes(episodes, emptyMap()), sinceMillis = 0, now = before.toEpochMilliseconds(), lastEpisodeId = null)
        assertEquals(listOf(listOf(101, 102), listOf(103)), reminders.map { it.episodeIds })
        assertEquals(premiere.toEpochMilliseconds(), reminders.first().atMillis)
    }
}
