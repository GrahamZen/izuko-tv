/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/** 订阅页按播到哪分格与格内先后 ([tvSubscribeCards], 产品设计「订阅页」). */
class TvSubscribeTabsTest {
    /** 2026-10-19 周一 20:15 (东京), 上海 19:15. */
    private val now = Instant.parse("2026-10-19T11:15:00Z")
    private val timeZone = TimeZone.of("Asia/Shanghai")

    /** 每周一 23:00 (东京) 播, 第一集 2026-09-07. */
    private val mondayNight = SubjectRecurrence(Instant.parse("2026-09-07T14:00:00Z"), 7.days)

    /** [count] 集, 第一集 [first], 每周一集; 前 [watched] 集看过. 分集 id = 番 id × 100 + 集号 */
    private fun weekly(
        id: Int,
        first: LocalDate,
        count: Int,
        watched: Int,
        recurrence: SubjectRecurrence? = null,
        type: UnifiedCollectionType = UnifiedCollectionType.DOING,
    ): SubjectCollectionInfo {
        val episodes = (1..count).map { n ->
            val date = LocalDate.fromEpochDays(first.toEpochDays() + (n - 1) * 7)
            EpisodeCollectionInfo(
                EpisodeInfo(episodeId = id * 100 + n, type = EpisodeType.MainStory, airDate = PackedDate(date.year, date.month.ordinal + 1, date.day), sort = EpisodeSort(n)),
                if (n <= watched) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
            )
        }
        return createTestSubjectCollection(id, episodes, type).copy(recurrence = recurrence)
    }

    /** 没有分集的一部, 开播日期 [airDate] */
    private fun noEpisodes(id: Int, airDate: PackedDate = PackedDate.Invalid): SubjectCollectionInfo {
        val base = createTestSubjectCollection(id, emptyList(), UnifiedCollectionType.WISH)
        return base.copy(subjectInfo = base.subjectInfo.copy(airDate = airDate))
    }

    private fun cards(
        infos: List<SubjectCollectionInfo>,
        prep: SubscriptionStatus = SubscriptionStatus(),
        missing: List<Int> = emptyList(),
        subscribedAt: Map<Int, Long> = emptyMap(),
        locals: Map<Int, TvSubscribeLocal> = emptyMap(),
        picked: Set<Int> = emptySet(),
    ): List<TvSubscribeCard> {
        val subjects = infos.associate { it.subjectId to TvSubscribeSubject("t${it.subjectId}", "img${it.subjectId}", info = it) }
        // [picked] 里的版本是用户指定的, 别的自动选择
        val pinned = testPicked("V")
        val subscriptions = (infos.map { it.subjectId } + missing).associateWith {
            val at = subscribedAt[it] ?: 0L
            if (it in picked) testSubscription(mode = VersionMode.PINNED, pinned = pinned, subscribedAtMillis = at) else testSubscription(subscribedAtMillis = at)
        }
        return tvSubscribeCards(TvSubscribeSnapshot(subscriptions, prep, subjects), locals, now, timeZone)
    }

    private fun List<TvSubscribeCard>.tabOf(id: Int): TvSubscribeTab? = firstOrNull { it.subjectId == id }?.tab

    @Test
    fun `subscriptions go into tabs by how far they have aired in tab order`() {
        val c = cards(
            listOf(
                // 有新集: 看了 5 集, 播到第 7 集 (第 8 集今天播, 只写了日期: 今天过完才算播出)
                weekly(1, LocalDate(2026, 8, 31), 12, watched = 5),
                // 追平了, 下一集今晚 / 周四; 10 和 3 一样而用户选的版本断更了 (要处理的照样在连载中)
                weekly(2, LocalDate(2026, 9, 7), 12, watched = 6, recurrence = mondayNight),
                weekly(3, LocalDate(2026, 9, 17), 12, watched = 5),
                weekly(10, LocalDate(2026, 9, 17), 12, watched = 5),
                // 半年后才开播的
                weekly(4, LocalDate(2027, 4, 5), 12, watched = 0, type = UnifiedCollectionType.WISH),
                // 半年前播完还差几集没看、看完了的: 已完结
                weekly(5, LocalDate(2026, 1, 5), 12, watched = 3),
                weekly(6, LocalDate(2026, 1, 5), 12, watched = 12, type = UnifiedCollectionType.DONE),
            ),
            prep = testStatus(testSubject(10, testProblemEpisode(10_001, testProblem(TroubleKind.LATE), sort = "9"))),
            subscribedAt = (1..10).associateWith { it * 1000L },
            picked = setOf(10),
        )
        assertEquals(
            listOf(
                TvSubscribeTab.Airing,
                TvSubscribeTab.Airing, TvSubscribeTab.Airing, TvSubscribeTab.Airing,
                TvSubscribeTab.Upcoming,
                TvSubscribeTab.Finished, TvSubscribeTab.Finished,
            ),
            c.map { it.tab },
        )
        // 连载中: 有新集的在前; 看完了的在后, 今晚的排在周四的前面, 同一刻的后订的在前. 已完结: 同一天完结的后订的在前
        assertEquals(listOf(1, 2, 10, 3, 4, 6, 5), c.map { it.subjectId })
        assertEquals(TvSubscribeCardLine.Attention(TvSubscribePendingReason.LATE), c.single { it.subjectId == 10 }.line)
        // 能看而没看的集数画在封面右上角; 已完结的也照算
        assertEquals(2, c.single { it.subjectId == 1 }.badgeCount)
        assertNull(c.single { it.subjectId == 2 }.badgeCount)
        assertEquals(9, c.single { it.subjectId == 5 }.badgeCount)
    }

    @Test
    fun `a show that just finished with episodes left stays airing for two weeks`() {
        val c = cards(
            listOf(
                // 最后一集 10-14 播完, 还差两集没看: 照旧在连载中
                weekly(7, LocalDate(2026, 7, 29), 12, watched = 10),
                // 最后一集 9-16 播完 (过了两周), 还差两集没看: 已完结
                weekly(8, LocalDate(2026, 7, 1), 12, watched = 10),
                // 最后一集 10-14 播完, 都看完了: 已完结
                weekly(9, LocalDate(2026, 7, 29), 12, watched = 12),
                // 只有一集的 (剧场版这类), 10-12 播出没看: 已完结
                weekly(11, LocalDate(2026, 10, 12), 1, watched = 0),
            ),
        )
        assertEquals(TvSubscribeTab.Airing, c.tabOf(7))
        assertEquals(2, c.single { it.subjectId == 7 }.badgeCount)
        assertEquals(TvSubscribeTab.Finished, c.tabOf(8))
        assertEquals(TvSubscribeTab.Finished, c.tabOf(9))
        assertEquals(TvSubscribeTab.Finished, c.tabOf(11))
    }

    @Test
    fun `airing puts shows with new episodes first by the newest and then the next episode soonest`() {
        // 14: 最新一集 10-15 没看; 7: 10-14 完结还差两集; 15: 最新一集 10-13 没看; 2: 追平了, 下一集今晚; 3: 追平了, 下一集周四
        val c = cards(
            listOf(
                weekly(3, LocalDate(2026, 9, 17), 12, watched = 5),
                weekly(15, LocalDate(2026, 9, 1), 12, watched = 3),
                weekly(2, LocalDate(2026, 9, 7), 12, watched = 6, recurrence = mondayNight),
                weekly(7, LocalDate(2026, 7, 29), 12, watched = 10),
                weekly(14, LocalDate(2026, 8, 27), 12, watched = 3),
            ),
        )
        assertEquals(listOf(14, 7, 15, 2, 3), c.map { it.subjectId })
        assertEquals(setOf(TvSubscribeTab.Airing), c.map { it.tab }.toSet())
    }

    @Test
    fun `new episodes put the show whose latest episode became watchable last first`() {
        // 14: 每周四, 最新一集 10-15; 15: 每周二, 最新一集 10-13; 16: 同 15, 自动下载的那一集今天上午才下好
        val doneAt = Instant.parse("2026-10-19T02:00:00Z").toEpochMilliseconds()
        // 用的那一路上找到它的时刻 (下好以后照它与播出时刻取晚的)
        val downloaded = testSubject(
            16, testEpisode(1607, "7", EpisodeStage.DOWNLOADED, download = testDownload("m", progress = 1f, finished = true), availableAtMillis = doneAt),
        )
        val c = cards(
            listOf(weekly(14, LocalDate(2026, 8, 27), 12, watched = 3), weekly(15, LocalDate(2026, 9, 1), 12, watched = 3), weekly(16, LocalDate(2026, 9, 1), 12, watched = 6)),
            prep = testStatus(downloaded),
            locals = mapOf(16 to TvSubscribeLocal(completed = setOf(1607))),
        )
        assertEquals(listOf(16, 14, 15), c.map { it.subjectId })
        assertEquals(setOf(TvSubscribeTab.Airing), c.map { it.tab }.toSet())
    }

    @Test
    fun `caught up shows put the next episode first and unknown dates last`() {
        val undatedNext = createTestSubjectCollection(
            20,
            listOf(
                EpisodeCollectionInfo(EpisodeInfo(episodeId = 2001, type = EpisodeType.MainStory, airDate = PackedDate(2026, 10, 5), sort = EpisodeSort(1)), UnifiedCollectionType.DONE),
                EpisodeCollectionInfo(EpisodeInfo(episodeId = 2002, type = EpisodeType.MainStory, airDate = PackedDate(2026, 10, 12), sort = EpisodeSort(2)), UnifiedCollectionType.DONE),
                EpisodeCollectionInfo(EpisodeInfo(episodeId = 2003, type = EpisodeType.MainStory, sort = EpisodeSort(3)), UnifiedCollectionType.NOT_COLLECTED),
            ),
            UnifiedCollectionType.DOING,
        )
        val c = cards(listOf(undatedNext, weekly(3, LocalDate(2026, 9, 17), 12, watched = 5), weekly(2, LocalDate(2026, 9, 7), 12, watched = 6, recurrence = mondayNight)))
        assertEquals(listOf(2, 3, 20), c.map { it.subjectId })
        assertEquals(setOf(TvSubscribeTab.Airing), c.map { it.tab }.toSet())
        assertEquals(TvSubscribeCardLine.Airing("2", null), c.single { it.subjectId == 20 }.line)
    }

    @Test
    fun `upcoming puts the earliest premiere first and undated ones last`() {
        val c = cards(listOf(noEpisodes(31), noEpisodes(32, PackedDate(2027, 1, 10)), noEpisodes(33, PackedDate(2026, 11, 2))))
        assertEquals(listOf(33, 32, 31), c.map { it.subjectId })
        assertEquals(setOf(TvSubscribeTab.Upcoming), c.map { it.tab }.toSet())
    }

    @Test
    fun `finished puts the show that entered the tab last first`() {
        // 41: 1 月就播完了, 而昨天才订上; 42: 3 月播完, 早就订着
        val c = cards(
            listOf(weekly(42, LocalDate(2026, 1, 5), 12, watched = 0), weekly(41, LocalDate(2025, 10, 6), 12, watched = 0)),
            subscribedAt = mapOf(41 to (now - 1.days).toEpochMilliseconds(), 42 to 0L),
        )
        assertEquals(listOf(41, 42), c.map { it.subjectId })
    }

    @Test
    fun `shows not in the local library still show up`() {
        val c = tvSubscribeCards(
            TvSubscribeSnapshot(
                mapOf(9 to testSubscription(), 8 to testSubscription()),
                SubscriptionStatus(),
                mapOf(9 to TvSubscribeSubject("t9", null, info = noEpisodes(9, PackedDate(2026, 11, 2)))),
            ),
            emptyMap(), now, timeZone,
        )
        // 没分集、还没开播: 按条目的开播日期算未开播
        assertEquals(TvSubscribeTab.Upcoming, c.tabOf(9))
        // 本地还没有这部番: 名字等读出来, 没有封面, 放在连载中
        val missing = c.single { it.subjectId == 8 }
        assertEquals(TvSubscribeTab.Airing, missing.tab)
        assertEquals("", missing.title)
        assertNull(missing.imageUrl)
        assertEquals(TvSubscribeCardLine.Unknown, missing.line)
    }

    @Test
    fun `a show without episodes is upcoming until its premiere date has passed`() {
        // 公布了还没定档的续作: 没有分集, 也没写开播日期
        assertEquals(TvSubscribeTab.Upcoming, cards(listOf(noEpisodes(9))).tabOf(9))
        // 开播日期已过而分集还没取到: 照条目推算还在连载, 没有能看的, 放在连载中
        assertEquals(TvSubscribeTab.Airing, cards(listOf(noEpisodes(9, PackedDate(2026, 9, 7)))).tabOf(9))
    }

    @Test
    fun `hidden nsfw shows are left out and blurred ones stay`() {
        fun nsfw(id: Int, mode: NsfwMode): SubjectCollectionInfo {
            val base = weekly(id, LocalDate(2026, 8, 31), 12, watched = 5)
            return base.copy(subjectInfo = base.subjectInfo.copy(nsfw = true), nsfwMode = mode)
        }
        val c = cards(listOf(nsfw(1, NsfwMode.HIDE), nsfw(2, NsfwMode.BLUR)))
        assertNull(c.tabOf(1))
        assertEquals(TvSubscribeTab.Airing, c.tabOf(2))
    }

    @Test
    fun `the page lands on the first tab`() {
        assertEquals(TvSubscribeTab.Airing, TvSubscribeTab.entries.first())
    }
}
