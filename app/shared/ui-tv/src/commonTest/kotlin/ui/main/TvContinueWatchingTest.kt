/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectProgressInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.isKnownCompleted
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.mapAirDate
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/**
 * 「继续观看」放哪几部、按什么先后 ([tvContinueWatchingPicks]). 每部番一周一集, 第 n 集在 10 月 [firstDay] + 7 (n − 1) 日播出 (日本时间零点),
 * 此刻是 11 月 4 日中午. 接着看的那一集同 hero ([SubjectProgressInfo], 按标过的看过), 按此刻算好.
 */
class TvContinueWatchingTest {
    private val now = Instant.parse("2026-11-04T12:00:00Z")

    /** 番 [id]: [count] 集正片, 前 [watchedThrough] 集标了看过; 分集 id = id × 100 + 集号. */
    private fun subject(id: Int, count: Int, watchedThrough: Int, firstDay: Int): SubjectCollectionInfo =
        withProgressNow(
            createTestSubjectCollection(
                id,
                (1..count).map { sort ->
                    val day = firstDay + 7 * (sort - 1)
                    EpisodeCollectionInfo(
                        EpisodeInfo(
                            episodeId = id * 100 + sort,
                            type = EpisodeType.MainStory,
                            sort = EpisodeSort(sort),
                            ep = EpisodeSort(sort),
                            airDate = if (day <= 31) PackedDate(2026, 10, day) else PackedDate(2026, 11, day - 31),
                        ),
                        if (sort <= watchedThrough) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
                    )
                },
                UnifiedCollectionType.DOING,
            ),
        )

    /** 观看进度按 [now] 重算 (测试工厂按真实的今天算, 测试结果会随日子变) */
    private fun withProgressNow(info: SubjectCollectionInfo): SubjectCollectionInfo = info.copy(
        progressInfo = SubjectProgressInfo.compute(
            subjectStarted = false,
            episodes = info.episodes.map {
                SubjectProgressInfo.Episode(
                    it.episodeId, it.collectionType, it.episodeInfo.ep, it.episodeInfo.sort, it.episodeInfo.airDate,
                    isKnownCompleted = it.episodeInfo.isKnownCompleted(info.recurrence, now),
                )
            },
            subjectAirDate = info.subjectInfo.airDate,
        ),
    )

    /** 每张写成「番 id: 第几集」(追平了 / 全看完写「番 id: -」), 按排出来的先后. */
    private fun picks(vararg infos: SubjectCollectionInfo, onlyWatchable: Boolean, histories: List<EpisodeHistory> = emptyList()): List<String> =
        tvContinueWatchingPicks(infos.toList(), histories.associateBy { it.episodeId }, now, onlyWatchable)
            .map { "${it.info.subjectId}: ${it.episode?.let { episode -> episode.episodeId % 100 } ?: "-"}" }

    @Test
    fun `watching keeps every show and puts the newest aired next episode first`() {
        // 1: 看到第 3 集, 第 4 集 10-22 播出; 2: 看到第 1 集, 第 2 集 10-27 播出; 3: 追平, 第 5 集 11-05 才播, 最近播出的第 4 集是 10-29
        val old = subject(1, 12, watchedThrough = 3, firstDay = 1)
        val recent = subject(2, 12, watchedThrough = 1, firstDay = 20)
        val caughtUp = subject(3, 12, watchedThrough = 4, firstDay = 8)
        assertEquals(listOf("3: -", "2: 2", "1: 4"), picks(old, recent, caughtUp, onlyWatchable = false))
    }

    @Test
    fun `subscriptions leave out shows caught up or finished and keep ones not started`() {
        val caughtUp = subject(1, 12, watchedThrough = 4, firstDay = 8)
        val finished = subject(2, 3, watchedThrough = 3, firstDay = 1)
        val notStarted = subject(3, 12, watchedThrough = 0, firstDay = 15)
        val behind = subject(4, 12, watchedThrough = 2, firstDay = 15)
        // 没开始看的是第一集 (10-15), 落后的是第 3 集 (10-29)
        assertEquals(listOf("4: 3", "3: 1"), picks(caughtUp, finished, notStarted, behind, onlyWatchable = true))
    }

    @Test
    fun `a show hidden as NSFW is left out`() {
        // 订阅那两种直接读本地库里订了的番, 没有经过收藏列表去掉隐藏的那一步
        val hidden = subject(1, 12, watchedThrough = 2, firstDay = 15)
            .let { it.copy(subjectInfo = it.subjectInfo.copy(nsfw = true), nsfwMode = NsfwMode.HIDE) }
        val shown = subject(2, 12, watchedThrough = 2, firstDay = 15)
            .let { it.copy(subjectInfo = it.subjectInfo.copy(nsfw = true), nsfwMode = NsfwMode.BLUR) }
        assertEquals(listOf("2: 3"), picks(hidden, shown, onlyWatchable = true))
    }

    @Test
    fun `a show whose first episode has not aired is left out of subscriptions`() {
        val upcoming = subject(1, 12, watchedThrough = 0, firstDay = 40)
        assertEquals(emptyList(), picks(upcoming, onlyWatchable = true))
    }

    @Test
    fun `the card is the next episode after the marks and carries its half watched position`() {
        val info = subject(1, 12, watchedThrough = 2, firstDay = 1)
        val half = EpisodeHistory(episodeId = 103, positionMillis = 600_000, durationMillis = 1_440_000, updatedAtMillis = 10)
        val pick = tvContinueWatchingPicks(listOf(info), mapOf(103 to half), now, onlyWatchable = true).single()
        assertEquals(103, pick.episode?.episodeId)
        assertEquals(half, pick.resume)
    }

    @Test
    fun `a later episode played for a moment does not move the card off the one the hero shows`() {
        // 一集都没标看过, 第 5 集点开看了 20 秒: hero 写第 1 集, 卡也是第 1 集, 从头看
        val info = subject(1, 12, watchedThrough = 0, firstDay = 1)
        val peek = EpisodeHistory(episodeId = 105, positionMillis = 20_000, durationMillis = 1_440_000, updatedAtMillis = 10)
        val pick = tvContinueWatchingPicks(listOf(info), mapOf(105 to peek), now, onlyWatchable = true).single()
        assertEquals(101, pick.episode?.episodeId)
        assertEquals(null, pick.resume)
    }

    /** 订阅的下一集那一种: 跨季接上 [next] (看完的那部 id → 下一季) */
    private fun nextEpisodes(vararg infos: SubjectCollectionInfo, next: Map<Int, SubjectCollectionInfo>): List<String> =
        tvContinueWatchingPicks(infos.toList(), emptyMap(), now, onlyWatchable = true, nextSeasonOf = next::get)
            .map { "${it.info.subjectId}: ${it.episode?.let { episode -> episode.episodeId % 100 } ?: "-"}" }

    // 第一季 3 集 (10-01 ~ 10-15) 全看完
    private val finished = subject(1, 3, watchedThrough = 3, firstDay = 1)

    @Test
    fun `a finished show is replaced by the first episode of its next season`() {
        val second = subject(2, 12, watchedThrough = 0, firstDay = 22)
        assertEquals(listOf("2: 1"), nextEpisodes(finished, next = mapOf(1 to second)))
        // 别的两种不跨季: 看完的照旧不放
        assertEquals(emptyList(), picks(finished, onlyWatchable = true))
    }

    @Test
    fun `a show marked watched as a whole moves on to its next season even when its episodes are not all marked`() {
        // 第一季只逐集标到第 2 集, 整部标了看过: 不停在它的第 3 集, 接第二季
        val marked = subject(1, 3, watchedThrough = 2, firstDay = 1).copy(collectionType = UnifiedCollectionType.DONE)
        val second = subject(2, 12, watchedThrough = 0, firstDay = 22)
        assertEquals(listOf("2: 1"), nextEpisodes(marked, next = mapOf(1 to second)))
        // 下一季还没有能看的集时照旧停在这一部没标的那一集
        val upcoming = subject(2, 12, watchedThrough = 0, firstDay = 40)
        assertEquals(listOf("1: 3"), nextEpisodes(marked, next = mapOf(1 to upcoming)))
    }

    @Test
    fun `a dropped or not yet aired next season is not offered`() {
        val dropped = subject(2, 12, watchedThrough = 0, firstDay = 22).copy(collectionType = UnifiedCollectionType.DROPPED)
        assertEquals(emptyList(), nextEpisodes(finished, next = mapOf(1 to dropped)))
        val upcoming = subject(2, 12, watchedThrough = 0, firstDay = 40)
        assertEquals(emptyList(), nextEpisodes(finished, next = mapOf(1 to upcoming)))
    }

    @Test
    fun `a watched next season is skipped to the one after`() {
        val second = subject(2, 3, watchedThrough = 3, firstDay = 1)
        val third = subject(3, 12, watchedThrough = 1, firstDay = 15)
        assertEquals(listOf("3: 2"), nextEpisodes(finished, next = mapOf(1 to second, 2 to third)))
    }

    @Test
    fun `a card brought by a finished show records that show as where it came from`() {
        val second = subject(2, 12, watchedThrough = 0, firstDay = 22)
        val picks = tvContinueWatchingPicks(listOf(finished), emptyMap(), now, onlyWatchable = true, nextSeasonOf = mapOf(1 to second)::get)
        assertEquals(setOf(1), picks.single().origins)
        // 第二季自己也订着: 一张卡, 两部都记着
        val both = tvContinueWatchingPicks(listOf(finished, second), emptyMap(), now, onlyWatchable = true, nextSeasonOf = mapOf(1 to second)::get)
        assertEquals(setOf(1, 2), both.single().origins)
    }

    @Test
    fun `a new episode that airs after the progress was read shows up without the library changing`() {
        // 追平了: 第 4 集 10-29 播出、看过, 第 5 集 11-05 才播 (进度是 11-04 读出来时算的)
        val caughtUp = subject(3, 12, watchedThrough = 4, firstDay = 8)
        assertEquals(emptyList(), picks(caughtUp, onlyWatchable = true))
        // 第 5 集播出以后再算一次: 库没变, 卡也跟着换到第 5 集
        val later = Instant.parse("2026-11-06T12:00:00Z")
        val picksLater = tvContinueWatchingPicks(listOf(caughtUp), emptyMap(), later, onlyWatchable = true)
        assertEquals(listOf(305), picksLater.map { it.episode?.episodeId })
        // 下一次该算的时刻就是第 5 集播出那一刻
        val fifth = caughtUp.episodes.first { it.episodeId == 305 }
        assertEquals(caughtUp.recurrence.mapAirDate(fifth.episodeInfo.airDate), tvNextAirAfter(listOf(caughtUp), now))
    }

    @Test
    fun `a next season already in the row appears once`() {
        val second = subject(2, 12, watchedThrough = 0, firstDay = 22)
        assertEquals(listOf("2: 1"), nextEpisodes(finished, second, next = mapOf(1 to second)))
    }

    @Test
    fun `a show caught up while airing does not jump to the next season`() {
        // 看到第 4 集, 第 5 集 11-05 才播: 没看完, 不接下一季
        val airing = subject(1, 12, watchedThrough = 4, firstDay = 8)
        val second = subject(2, 12, watchedThrough = 0, firstDay = 1)
        assertEquals(emptyList(), nextEpisodes(airing, next = mapOf(1 to second)))
    }

    @Test
    fun `shows without air dates go last in their original order`() {
        val dated = subject(1, 12, watchedThrough = 1, firstDay = 1)
        val undated = subject(9, 3, 0, 1).episodes.map { it.copy(episodeInfo = it.episodeInfo.copy(airDate = PackedDate.Invalid)) }
        val undatedA = withProgressNow(createTestSubjectCollection(2, undated, UnifiedCollectionType.DOING))
        val undatedB = withProgressNow(createTestSubjectCollection(3, undated, UnifiedCollectionType.DOING))
        // 没有播出日期的算还没开播 (同 hero): 在看那一种照放, 排最后
        assertEquals(listOf("1: 2", "2: -", "3: -"), picks(undatedA, dated, undatedB, onlyWatchable = false))
    }
}
