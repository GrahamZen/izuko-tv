/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.resolveEpisodeAirTime
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 订阅动态里出哪几集 (见 [touchFeedItems])、一部的下一集写什么 (见 [touchSubscriptionLine]). 没有每周钟点, 到那天 (东京时间) 过完才算播出. */
class TouchSubscriptionFeedTest {
    private fun dayStart(year: Int, month: Int, day: Int): Long =
        resolveEpisodeAirTime(PackedDate(year, month, day), null)!!.instant.toEpochMilliseconds()

    private fun episode(id: Int, sort: Int, day: Int, watched: Boolean = false) = EpisodeCollectionInfo(
        episodeInfo = EpisodeInfo(
            episodeId = id,
            type = EpisodeType.MainStory,
            nameCn = "第${sort}集的名字",
            airDate = PackedDate(2026, 12, day),
            sort = EpisodeSort(sort),
        ),
        collectionType = if (watched) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
    )

    private fun subject(id: Int, vararg episodes: EpisodeCollectionInfo, total: Int = 0): SubjectCollectionInfo {
        val info = createTestSubjectCollection(id, episodes.toList(), UnifiedCollectionType.DOING)
        return info.copy(subjectInfo = info.subjectInfo.copy(totalEpisodes = total))
    }

    private val now = dayStart(2026, 12, 20)

    @Test
    fun `aired episodes not yet watched show newest first however long ago they aired`() {
        val info = subject(
            1,
            episode(11, 1, day = 1),
            episode(12, 2, day = 2),
            episode(13, 3, day = 9),
            episode(14, 4, day = 16, watched = true),
            episode(15, 5, day = 23),
        )
        val feed = touchFeedItems(listOf(info), setOf(1), now)
        // 第 4 集看过, 第 5 集还没播; 第 1 集播得早也照出
        assertEquals(listOf(13, 12, 11), feed.map { it.episodeId })
        assertEquals("3", feed.first().sort)
        assertEquals("第3集的名字", feed.first().episodeName)
    }

    @Test
    fun `an episode with only a date shows once that day is over in Tokyo`() {
        val info = subject(1, episode(11, 1, day = 19), episode(12, 2, day = 20))
        assertEquals(listOf(11), touchFeedItems(listOf(info), setOf(1), now).map { it.episodeId })
        assertTrue(touchFeedItems(listOf(info), setOf(1), now - 1).isEmpty())
        assertEquals("2", touchSubscriptionLine(info, now).next?.sort)
    }

    @Test
    fun `next episodes released together are written as a range`() {
        val info = subject(1, episode(11, 1, day = 9), episode(12, 2, day = 23), episode(13, 3, day = 23), episode(14, 4, day = 30))
        val next = touchSubscriptionLine(info, now).next!!
        assertEquals("2–3", next.sort)
        assertEquals(dayStart(2026, 12, 23), next.airTime?.instant?.toEpochMilliseconds())
        assertEquals(dayStart(2026, 12, 24), next.releaseMillis)
    }

    @Test
    fun `a subject is finished only when every listed episode has aired`() {
        val info = subject(1, episode(11, 1, day = 9), episode(12, 2, day = 19), total = 2)
        assertEquals(false, touchSubscriptionLine(info, now - 1).finished)
        val done = touchSubscriptionLine(info, now)
        assertEquals(true, done.finished)
        assertEquals(null, done.next)
        // 分集表还没列满: 不算完结, 也不知道下一集
        val partial = touchSubscriptionLine(info.copy(subjectInfo = info.subjectInfo.copy(totalEpisodes = 12)), now)
        assertEquals(false, partial.finished)
        assertEquals(null, partial.next)
    }

    @Test
    fun `a subject whose total counts specials is finished a month after its last episode`() {
        // Bangumi 写 3 话, 其中 1 话是特别篇: 正片只列得出 2 集. 第 2 集 (19 日, 只有日期) 到 20 日 0 点算播出
        val info = subject(1, episode(11, 1, day = 9), episode(12, 2, day = 19), total = 3)
        assertEquals(false, touchSubscriptionLine(info, dayStart(2027, 1, 19)).finished)
        val done = touchSubscriptionLine(info, dayStart(2027, 1, 20))
        assertEquals(true, done.finished)
        assertEquals(2, done.mainCount)
        assertEquals(null, done.next)
    }

    @Test
    fun `a subject without any episode dates is finished by its premiere date`() {
        fun undated(id: Int, sort: Int) = episode(id, sort, day = 1).let { it.copy(episodeInfo = it.episodeInfo.copy(airDate = PackedDate.Invalid)) }
        val info = subject(1, undated(11, 1), undated(12, 2), total = 2)
        fun premiered(date: PackedDate) = info.copy(subjectInfo = info.subjectInfo.copy(airDate = date))
        val old = touchSubscriptionLine(premiered(PackedDate(2010, 4, 1)), now)
        assertEquals(true, old.finished)
        assertEquals(null, old.next)
        assertEquals(false, touchSubscriptionLine(premiered(PackedDate(2027, 4, 1)), now).finished)
    }

    @Test
    fun `marking an episode watched removes it`() {
        val before = touchFeedItems(listOf(subject(1, episode(12, 2, day = 9))), setOf(1), now)
        val after = touchFeedItems(listOf(subject(1, episode(12, 2, day = 9, watched = true))), setOf(1), now)
        assertEquals(listOf(12), before.map { it.episodeId })
        assertTrue(after.isEmpty())
    }

    @Test
    fun `the last episode of a fully listed subject is final`() {
        val info = subject(1, episode(11, 1, day = 2), episode(12, 2, day = 9), total = 2)
        val feed = touchFeedItems(listOf(info), setOf(1), now)
        assertEquals(mapOf(12 to true, 11 to false), feed.associate { it.episodeId to it.final })
    }

    @Test
    fun `subjects that are not subscribed and episodes of several subjects`() {
        val a = subject(1, episode(11, 1, day = 9))
        val b = subject(2, episode(21, 1, day = 16))
        val c = subject(3, episode(31, 1, day = 16))
        val feed = touchFeedItems(listOf(a, b, c), setOf(1, 2), now)
        assertEquals(listOf(21, 11), feed.map { it.episodeId })
    }

    @Test
    fun `subjects row is ordered by latest aired episode with unaired last and counts unwatched`() {
        // 第 1 部最近一集 12-09 播出; 第 2 部 12-16 播出 (看过了); 第 3 部 12-23 才开播
        val a = subject(1, episode(11, 1, day = 2), episode(12, 2, day = 9))
        val b = subject(2, episode(21, 1, day = 16, watched = true))
        val c = subject(3, episode(31, 1, day = 23))
        val subscribed = listOf(3, 1, 2)
        val feed = touchFeedItems(listOf(a, b, c), subscribed.toSet(), now)
        val row = touchFeedSubjects(listOf(a, b, c), subscribed, feed, now)
        assertEquals(listOf(2, 1, 3), row.map { it.subjectId })
        assertEquals(mapOf(2 to 0, 1 to 2, 3 to 0), row.associate { it.subjectId to it.unwatched })
        assertEquals(null, row.last().latestAiredMillis)
    }

    @Test
    fun `blank lines in a summary are dropped and paragraphs stay apart`() {
        assertEquals("One\nTwo", feedSummaryOf("\r\nOne\r\n\r\n  \r\nTwo\n"))
        assertEquals("", feedSummaryOf(" \n"))
    }

    @Test
    fun `subjects row skips subjects that have not been read`() {
        val a = subject(1, episode(11, 1, day = 9))
        val row = touchFeedSubjects(listOf(a), listOf(2, 1), touchFeedItems(listOf(a), setOf(1, 2), now), now)
        assertEquals(listOf(1), row.map { it.subjectId })
    }
}
