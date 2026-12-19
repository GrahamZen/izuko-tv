/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.subscription.rules.scheduledEpisodesOf
import me.him188.ani.app.domain.subscription.rules.subscribed
import me.him188.ani.app.domain.subscription.rules.without
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

/** R11 本机按用户档记没收藏作品的看过 */
class SubscriptionWatchedHereTest {
    private val files = TestRecordFiles()
    private var now = 1_000L

    // 验收 A165
    @Test
    fun `A165 R11 watched here is kept per profile and only for shows not collected`() = runTest {
        val a = SubscriptionWatchedHere(files.store(1) { now })
        val b = SubscriptionWatchedHere(files.store(2) { now })
        a.edited(7, listOf(701), UnifiedCollectionType.DONE, collected = false)
        assertEquals(mapOf(7 to setOf(701)), a.current())
        assertEquals(emptyMap(), b.current(), "each profile keeps its own")
        // 没收藏时撤销看过
        a.edited(7, listOf(702), UnifiedCollectionType.DONE, collected = false)
        a.edited(7, listOf(702), UnifiedCollectionType.WISH, collected = false)
        assertEquals(mapOf(7 to setOf(701)), a.current())
        // 已收藏的照常写 Bangumi, 这里不记; 收藏以后在应用里撤销, 这里记的也去掉
        a.edited(8, listOf(801), UnifiedCollectionType.DONE, collected = true)
        assertEquals(mapOf(7 to setOf(701)), a.current())
        a.edited(7, listOf(701), UnifiedCollectionType.WISH, collected = true)
        assertEquals(emptyMap(), a.current())
    }

    // 验收 A165: 取消订阅不清本机记的看过 (再订回来还认得)
    @Test
    fun `A165 R11 watched here stays after unsubscribing`() = runTest {
        val store = files.store(1) { now }
        val here = SubscriptionWatchedHere(store)
        store.write(SubscriptionOrigin.User) { state, at -> state.subscribed(listOf(7), emptyMap(), SubscriptionOrigin.User, at, profileId = 1) }
        here.edited(7, listOf(701), UnifiedCollectionType.DONE, collected = false)
        now += 1
        store.write(SubscriptionOrigin.User) { state, at -> state.without(7, at) }
        assertEquals(emptySet(), store.state().subjects.keys)
        assertEquals(mapOf(7 to setOf(701)), here.current())
    }

    // 验收 A165: 没收藏的作品看完第 1 集, 新剧集盯的那一批轮到第 2 集
    @Test
    fun `A165 R11 an episode watched here moves the tracked batch to the next episode`() {
        @Suppress("DEPRECATION")
        val info = createTestSubjectCollection(
            1,
            listOf(
                EpisodeCollectionInfo(EpisodeInfo(101, EpisodeType.MainStory, airDate = PackedDate(2026, 11, 1), sort = EpisodeSort(1)), UnifiedCollectionType.NOT_COLLECTED),
                EpisodeCollectionInfo(EpisodeInfo(102, EpisodeType.MainStory, airDate = PackedDate(2026, 11, 8), sort = EpisodeSort(2)), UnifiedCollectionType.NOT_COLLECTED),
            ),
            UnifiedCollectionType.NOT_COLLECTED,
        ).copy(subjectInfo = SubjectInfo.Empty.copy(subjectId = 1, airDate = PackedDate(2026, 11, 1), totalEpisodes = 12))
        val at = Instant.parse("2026-11-10T00:00:00Z")
        // 第 1 集没看、第 2 集也播了: 没追平, 不盯
        assertEquals(emptyList(), scheduledEpisodesOf(info, sinceMillis = 0, now = at).filter { it.tracked }.map { it.episodeId })
        val merged = scheduledEpisodesOf(info.withWatchedHere(setOf(101)), sinceMillis = 0, now = at)
        assertEquals(listOf(102), merged.filter { it.tracked }.map { it.episodeId })
        assertEquals(listOf(101), merged.filter { it.watched }.map { it.episodeId })
        // 「接着看哪一集」(播放键、订阅详情的「播放第 N 集」) 也照并好的算
        assertEquals(102, info.withWatchedHere(setOf(101), today = PackedDate(2026, 11, 10)).progressInfo.nextEpisodeIdToPlay)
    }
}
