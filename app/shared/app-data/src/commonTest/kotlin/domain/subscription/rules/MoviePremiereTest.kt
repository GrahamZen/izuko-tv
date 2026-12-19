/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.Tag
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

/** 剧场版只有一条没写日期的正片占位、条目写了首播日期: 首播那天 (日本时间) 过完算播出, 照这一刻查、补查、自动下载 */
class MoviePremiereTest {
    @Suppress("DEPRECATION")
    private val movie: SubjectCollectionInfo = createTestSubjectCollection(
        1,
        listOf(EpisodeCollectionInfo(EpisodeInfo(1001, EpisodeType.MainStory, airDate = PackedDate.Invalid, sort = EpisodeSort(1)), UnifiedCollectionType.NOT_COLLECTED)),
        UnifiedCollectionType.WISH,
    ).copy(subjectInfo = SubjectInfo.Empty.copy(subjectId = 1, airDate = PackedDate(2026, 11, 20), totalEpisodes = 1, tags = listOf(Tag("剧场版", 10))))

    /** 日本时间 11 月 21 日 0 点: 首播那天过完 */
    private val dayOver = Instant.parse("2026-11-20T15:00:00Z")

    /** 日本时间首播当天 21 点 */
    private val evening = Instant.parse("2026-11-20T12:00:00Z")

    // 验收 A164
    @Test
    fun `A164 T2 J2_5 a movie with only an undated placeholder airs once its premiere day is over in Japan and is downloaded`() {
        assertEquals(AiringState.NOT_AIRED, movie.airing(evening, LocalDate(2026, 11, 20)).state, "首播当天还没过完")
        assertEquals(AiringState.FINISHED, movie.airing(dayOver, LocalDate(2026, 11, 21)).state)
        val before = scheduledEpisodesOf(movie, sinceMillis = 0, now = evening).single()
        assertFalse(before.aired)
        assertEquals(dayOver.toEpochMilliseconds(), before.airMillis, "查、补查照首播那天过完那一刻排")
        val after = scheduledEpisodesOf(movie, sinceMillis = 0, now = dayOver, finished = true).single()
        assertTrue(after.aired)
        // 首播前打开的自动下载: 这一集在打开以后播出, 照 J2.5 要下
        val openedBefore = DownloadSwitch(on = true, onAtMillis = Instant.parse("2026-11-01T00:00:00Z").toEpochMilliseconds())
        assertEquals(Want.AFTER_ON, wantOf(null, after, openedBefore, hasFinishedCopy = false))
    }
}
