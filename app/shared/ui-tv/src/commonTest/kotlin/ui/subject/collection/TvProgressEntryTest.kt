/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** 放送进度的档 ([tvProgressEntryOf]) 与它在卡片上的说法 (订阅页的卡下小字、继续观看的卡片). */
class TvProgressEntryTest {
    /** 2026-10-19 周一 20:15 (东京), 上海 19:15. */
    private val now = Instant.parse("2026-10-19T11:15:00Z")
    private val timeZone = TimeZone.of("Asia/Shanghai")

    /** 每周一 23:00 (东京) 播, 第一集 2026-09-07. */
    private val mondayNight = SubjectRecurrence(Instant.parse("2026-09-07T14:00:00Z"), 7.days)

    private val strings = TvProgressStrings(
        updatesDay = "%1\$s更新",
        updatesAt = "%1\$s %2\$s 更新",
        finaleDay = "%1\$s完结",
        finaleAt = "%1\$s %2\$s 完结",
        completed = "全 %1\$s 话已完结",
        next = "%1\$s · 第 %2\$s 话",
        nextUnknown = "下一集日期未定",
        premiere = "%1\$s 开播",
        premiereUnknown = "开播日期未定",
        resume = "第 %1\$s / %2\$s 话",
    )
    private val dayLabel: (LocalDate) -> String = { "${it.month.ordinal + 1}-${it.day}" }

    private fun episode(id: Int, sort: Int, airDate: PackedDate, watched: Boolean, type: EpisodeType = EpisodeType.MainStory) =
        EpisodeCollectionInfo(
            EpisodeInfo(episodeId = id, type = type, airDate = airDate, sort = EpisodeSort(sort)),
            if (watched) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
        )

    /** 在看, [count] 集, 第一集 [first], 每周一集; 前 [watched] 集看过. */
    private fun weekly(
        id: Int,
        first: LocalDate,
        count: Int,
        watched: Int,
        recurrence: SubjectRecurrence? = null,
    ): SubjectCollectionInfo {
        val episodes = (1..count).map { n ->
            val date = LocalDate.fromEpochDays(first.toEpochDays() + (n - 1) * 7)
            episode(id * 100 + n, n, PackedDate(date.year, date.month.ordinal + 1, date.day), watched = n <= watched)
        }
        return createTestSubjectCollection(id, episodes, UnifiedCollectionType.DOING).copy(recurrence = recurrence)
    }

    private fun entryOf(info: SubjectCollectionInfo): TvProgressEntry? = tvProgressEntryOf(info, now, timeZone)

    private fun entry(info: SubjectCollectionInfo): TvProgressEntry = entryOf(info)!!

    @Test
    fun `behind on an airing show is new episodes`() {
        // 8 月 31 日起每周一集, 10-19 那集只知道日期, 那天 (东京) 过完才算播: 播了 7 集, 看了 5 集
        val e = entry(weekly(1, LocalDate(2026, 8, 31), 12, watched = 5))
        assertEquals(TvProgressGroup.NewEpisodes, e.group)
        assertEquals(2, e.unwatched)
        assertEquals(7, e.airedCount)
        assertEquals(EpisodeSort(7), e.latestSort)
        assertEquals(EpisodeSort(8), e.nextSort)
    }

    @Test
    fun `an episode with only a date stays today until that day ends`() {
        val info = weekly(1, LocalDate(2026, 8, 31), 12, watched = 7)
        val e = entry(info)
        assertEquals(TvProgressGroup.Today, e.group)
        assertEquals("10-19 · 第 8 话", e.cardSubtitle(strings, now, timeZone, dayLabel))
        val dayEnd = Instant.parse("2026-10-19T15:00:00Z")
        assertEquals(TvProgressGroup.Today, tvProgressEntryOf(info, dayEnd - 1.seconds, timeZone)?.group)
        assertEquals(TvProgressGroup.NewEpisodes, tvProgressEntryOf(info, dayEnd, timeZone)?.group)
    }

    @Test
    fun `only hidden nsfw shows count as hidden`() {
        fun nsfw(mode: NsfwMode): SubjectCollectionInfo {
            val base = weekly(1, LocalDate(2026, 8, 31), 12, watched = 5)
            return base.copy(subjectInfo = base.subjectInfo.copy(nsfw = true), nsfwMode = mode)
        }
        assertTrue(nsfw(NsfwMode.HIDE).isHiddenNsfw())
        assertFalse(nsfw(NsfwMode.BLUR).isHiddenNsfw())
        assertFalse(weekly(2, LocalDate(2026, 8, 31), 12, watched = 5).isHiddenNsfw())
    }

    @Test
    fun `caught up and next episode airs tonight is today`() {
        val e = entry(weekly(2, LocalDate(2026, 9, 7), 12, watched = 6, recurrence = mondayNight))
        assertEquals(TvProgressGroup.Today, e.group)
        assertEquals(0, e.unwatched)
        assertEquals(EpisodeSort(7), e.nextSort)
        assertEquals(Instant.parse("2026-10-19T14:00:00Z"), e.nextAirTime?.instant)
        assertTrue(e.nextAirTime!!.exact)
    }

    @Test
    fun `caught up and next episode within a week is this week`() {
        // 每周四播, 看到最新
        assertEquals(TvProgressGroup.ThisWeek, entry(weekly(3, LocalDate(2026, 9, 17), 12, watched = 5)).group)
    }

    @Test
    fun `caught up with unknown next date is caught up while recent`() {
        val episodes = listOf(
            episode(401, 1, PackedDate(2026, 10, 7), watched = true),
            episode(402, 2, PackedDate(2026, 10, 14), watched = true),
            episode(403, 3, PackedDate.Invalid, watched = false),
        )
        val e = entry(createTestSubjectCollection(4, episodes, UnifiedCollectionType.DOING))
        assertEquals(TvProgressGroup.CaughtUp, e.group)
        assertNull(e.nextAirTime)
    }

    @Test
    fun `undated next episode after a long pause is not airing`() {
        val episodes = listOf(
            episode(501, 1, PackedDate(2026, 6, 1), watched = true),
            episode(502, 2, PackedDate.Invalid, watched = false),
        )
        assertNull(entryOf(createTestSubjectCollection(5, episodes, UnifiedCollectionType.DOING)))
    }

    @Test
    fun `completed long ago is not airing`() {
        assertNull(entryOf(weekly(6, LocalDate(2026, 1, 5), 12, watched = 3)))
    }

    @Test
    fun `just completed with episodes left still counts as new episodes`() {
        // 最后一集 10-14 播完, 还差两集没看
        val e = entry(weekly(7, LocalDate(2026, 7, 29), 12, watched = 10))
        assertEquals(TvProgressGroup.NewEpisodes, e.group)
        assertEquals(2, e.unwatched)
        assertNull(e.nextSort)
    }

    @Test
    fun `without episodes only a premiere within a month counts`() {
        val base = createTestSubjectCollection(9, emptyList(), UnifiedCollectionType.DOING)
        val soon = entry(base.copy(subjectInfo = base.subjectInfo.copy(airDate = PackedDate(2026, 10, 29))))
        assertEquals(TvProgressGroup.Upcoming, soon.group)
        // 已经开播的等分集补齐, 开播还远的不算
        assertNull(entryOf(base.copy(subjectInfo = base.subjectInfo.copy(airDate = PackedDate(2026, 10, 2)))))
        assertNull(entryOf(base.copy(subjectInfo = base.subjectInfo.copy(airDate = PackedDate(2027, 1, 7)))))
    }

    @Test
    fun `premiere within a month is upcoming and further ones are left out`() {
        val soon = entry(weekly(10, LocalDate(2026, 10, 29), 12, watched = 0))
        assertEquals(TvProgressGroup.Upcoming, soon.group)
        assertEquals(EpisodeSort(1), soon.nextSort)
        assertNull(entryOf(weekly(11, LocalDate(2027, 1, 7), 12, watched = 0)))
    }

    @Test
    fun `specials are not counted as aired episodes`() {
        val episodes = listOf(
            episode(1301, 1, PackedDate(2026, 10, 5), watched = true),
            episode(1302, 2, PackedDate(2026, 10, 26), watched = false),
            episode(1303, 1, PackedDate(2026, 10, 12), watched = false, type = EpisodeType.SP),
        )
        val e = entry(createTestSubjectCollection(13, episodes, UnifiedCollectionType.DOING))
        assertEquals(0, e.unwatched)
        assertEquals(1, e.airedCount)
    }

    @Test
    fun `card subtitles`() {
        fun subtitle(info: SubjectCollectionInfo) = entry(info).cardSubtitle(strings, now, timeZone, dayLabel)

        // 有新集: 角标是没看几集, 小字是下一集什么时候
        val behind = weekly(20, LocalDate(2026, 8, 25), 12, watched = 5)
        assertEquals(3, entry(behind).badgeCount)
        assertEquals("10-20更新", subtitle(behind))
        assertEquals("10-19 22:00 更新", subtitle(weekly(26, LocalDate(2026, 9, 7), 12, watched = 5, recurrence = mondayNight)))
        // 下一集是最后一集 / 已经播完
        assertEquals("10-20完结", subtitle(weekly(27, LocalDate(2026, 8, 4), 12, watched = 10)))
        assertEquals("10-19 22:00 完结", subtitle(weekly(28, LocalDate(2026, 9, 7), 7, watched = 5, recurrence = mondayNight)))
        assertEquals("全 12 话已完结", subtitle(weekly(29, LocalDate(2026, 7, 29), 12, watched = 10)))
        // 追平了: 不画角标, 小字照旧
        val tonight = weekly(21, LocalDate(2026, 9, 7), 12, watched = 6, recurrence = mondayNight)
        assertNull(entry(tonight).badgeCount)
        assertEquals("22:00 · 第 7 话", subtitle(tonight))
        assertEquals("10-22 · 第 6 话", subtitle(weekly(22, LocalDate(2026, 9, 17), 12, watched = 5)))
        assertEquals("10-29 开播", subtitle(weekly(24, LocalDate(2026, 10, 29), 12, watched = 0)))
        // 还没开播、也不知道哪天开播
        val undated = TvProgressEntry(weekly(25, LocalDate(2026, 10, 29), 12, watched = 0), TvProgressGroup.Upcoming, 0, 0, null, null, null, null)
        assertEquals("开播日期未定", undated.cardSubtitle(strings, now, timeZone, dayLabel))
        // 播完了写正片的集数: 集号接着上一季排的第 13~24 话是 12 集
        val secondCour = (13..24).map { n ->
            val date = LocalDate.fromEpochDays(LocalDate(2026, 7, 29).toEpochDays() + (n - 13) * 7)
            episode(4100 + n, n, PackedDate(date.year, date.month.ordinal + 1, date.day), watched = n <= 22)
        }
        assertEquals("全 12 话已完结", subtitle(createTestSubjectCollection(41, secondCour, UnifiedCollectionType.DOING)))
    }

    @Test
    fun `a day at the start of the line is capitalized`() {
        val english = strings.copy(updatesDay = "Next %1\$s", next = "%1\$s · Ep %2\$s", premiere = "Premieres %1\$s")
        fun subtitle(info: SubjectCollectionInfo, day: String) = entry(info).cardSubtitle(english, now, timeZone) { day }

        assertEquals("Today · Ep 8", subtitle(weekly(1, LocalDate(2026, 8, 31), 12, watched = 7), "today"))
        assertEquals("Tomorrow · Ep 6", subtitle(weekly(22, LocalDate(2026, 9, 15), 12, watched = 5), "tomorrow"))
        assertEquals("Next tomorrow", subtitle(weekly(20, LocalDate(2026, 8, 25), 12, watched = 5), "tomorrow"))
        assertEquals("Premieres Thu 10/29", subtitle(weekly(24, LocalDate(2026, 10, 29), 12, watched = 0), "Thu 10/29"))
    }

    @Test
    fun `continue watching card lines`() {
        fun line(info: SubjectCollectionInfo) = tvProgressCardLine(info, strings, now, timeZone, dayLabel)

        // 在播的按放送进度写: 有新集画角标, 追平的不画
        assertEquals(TvProgressCardLine("10-20更新", 3), line(weekly(30, LocalDate(2026, 8, 25), 12, watched = 5)))
        assertEquals(
            TvProgressCardLine("22:00 · 第 7 话", null),
            line(weekly(31, LocalDate(2026, 9, 7), 12, watched = 6, recurrence = mondayNight)),
        )
        assertEquals(TvProgressCardLine("10-29 开播", null), line(weekly(32, LocalDate(2026, 10, 29), 12, watched = 0)))
        // 补番: 接下来看的那一话 / 最后一话; 看完了写已完结
        assertEquals(TvProgressCardLine("第 4 / 12 话", null), line(weekly(33, LocalDate(2026, 1, 5), 12, watched = 3)))
        assertEquals(TvProgressCardLine("全 12 话已完结", null), line(weekly(34, LocalDate(2026, 1, 5), 12, watched = 12)))
        // 播完超过两周还没看完的不算在播, 照补番写
        assertEquals(TvProgressCardLine("第 11 / 12 话", null), line(weekly(35, LocalDate(2026, 7, 13), 12, watched = 10)))
        // 一个多月后才开播的放送进度不收, 这里写开播日期
        assertEquals(TvProgressCardLine("1-8 开播", null), line(weekly(36, LocalDate(2027, 1, 8), 12, watched = 0)))
        // 分割季的序号照 bgm 写, 不从 1 起
        val secondCour = (13..24).map { n ->
            val date = LocalDate.fromEpochDays(LocalDate(2026, 1, 5).toEpochDays() + (n - 13) * 7)
            episode(3700 + n, n, PackedDate(date.year, date.month.ordinal + 1, date.day), watched = n <= 14)
        }
        assertEquals(TvProgressCardLine("第 15 / 24 话", null), line(createTestSubjectCollection(37, secondCour, UnifiedCollectionType.DOING)))
        // 看完了写的是正片的集数: 第 13~24 话是 12 集
        val secondCourWatched = secondCour.map { it.copy(collectionType = UnifiedCollectionType.DONE) }
        assertEquals(TvProgressCardLine("全 12 话已完结", null), line(createTestSubjectCollection(39, secondCourWatched, UnifiedCollectionType.DOING)))
        // 没有分集不写
        assertEquals(TvProgressCardLine(null, null), line(createTestSubjectCollection(38, emptyList(), UnifiedCollectionType.DOING)))
    }
}
