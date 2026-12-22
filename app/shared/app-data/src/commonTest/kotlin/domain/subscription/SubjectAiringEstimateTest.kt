/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.Tag
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.episode.SubjectTimeHints
import me.him188.ani.app.domain.episode.airedAt
import me.him188.ani.app.domain.episode.airingProgress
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
import kotlin.time.Instant

class SubjectAiringEstimateTest {
    private val today = LocalDate(2026, 11, 7)
    private val now = Instant.parse("2026-11-07T12:00:00Z")

    private fun SubjectCollectionInfo.finished(): Boolean = airing(now, today).state == AiringState.FINISHED

    @Test
    fun `a series airs one episode a week and stays airing one more week`() {
        val start = LocalDate(2026, 10, 1)
        // 12 集: 推到 12 月 24 日, 那天还算在播, 之后算完结
        assertEquals(AiringState.AIRING, estimateAiring(start, 12, format = SeriesWorkFormat.TV, today = LocalDate(2026, 12, 24)))
        assertEquals(AiringState.FINISHED, estimateAiring(start, 12, format = SeriesWorkFormat.TV, today = LocalDate(2026, 12, 25)))
        // 不知道集数的按一季 (13 集)
        assertEquals(AiringState.AIRING, estimateAiring(start, null, format = SeriesWorkFormat.TV, today = LocalDate(2026, 12, 31)))
        assertEquals(AiringState.FINISHED, estimateAiring(start, null, format = SeriesWorkFormat.TV, today = LocalDate(2027, 1, 1)))
    }

    @Test
    fun `no start date or a future start is not aired and a movie is finished once released`() {
        assertEquals(AiringState.NOT_AIRED, estimateAiring(null, 12, format = SeriesWorkFormat.TV, today = today))
        assertEquals(AiringState.NOT_AIRED, estimateAiring(LocalDate(2027, 1, 5), 12, format = SeriesWorkFormat.TV, today = today))
        assertEquals(AiringState.FINISHED, estimateAiring(today, 1, format = SeriesWorkFormat.MOVIE, today = today))
    }

    @Test
    fun `the format comes from the theatrical flag and the most tagged category`() {
        val started = subjectInfo(PackedDate(2026, 11, 1), episodes = 12)
        assertEquals(AiringState.AIRING, started.estimateAiring(today))
        assertEquals(AiringState.FINISHED, started.copy(theatrical = true).estimateAiring(today))
        // 形态标签取标得最多的那个: OVA 播了就算完结, TV 照集数推
        assertEquals(AiringState.FINISHED, started.copy(tags = listOf(Tag("TV", 3), Tag("OVA", 40))).estimateAiring(today))
        assertEquals(AiringState.AIRING, started.copy(tags = listOf(Tag("TV", 40), Tag("OVA", 3))).estimateAiring(today))
    }

    @Test
    fun `a collected show without episodes is judged from its subject info`() {
        // 收藏列表里看过的老番: 本地没有分集, 首播在几年前
        val old = collection(subjectInfo(PackedDate(2019, 4, 6), episodes = 12), episodes = emptyList())
        assertTrue(old.finished())
        val airing = collection(subjectInfo(PackedDate(2026, 10, 3), episodes = 12), episodes = emptyList())
        assertFalse(airing.finished())
    }

    @Test
    fun `dated episodes decide and undated ones fall back to the subject info`() {
        val info = subjectInfo(PackedDate(2026, 10, 3), episodes = 2)
        // 两集都播了: 照分集算完结, 尽管按首播日期推还在播
        val bothAired = listOf(episode(1, PackedDate(2026, 10, 3)), episode(2, PackedDate(2026, 10, 4)))
        assertTrue(collection(info, bothAired).finished())
        // 第二集还没播
        val oneLeft = listOf(episode(1, PackedDate(2026, 10, 3)), episode(2, PackedDate(2027, 1, 1)))
        assertFalse(collection(info, oneLeft).finished())
        // 正片都没写日期 (剧场版常见): 照条目信息推, 首播多年前的算完结
        val undated = listOf(episode(1, PackedDate.Invalid))
        assertTrue(collection(subjectInfo(PackedDate(2005, 8, 20), episodes = 1), undated).finished())
    }

    @Test
    fun `a show is not aired airing or finished by its dated episodes or else by its subject info`() {
        val info = subjectInfo(PackedDate(2026, 10, 3), episodes = 2)
        // 有写了日期的正片: 一集都没播是未开播 (尽管按首播日期推已经在播), 播了一部分是在播, 都播了是完结
        val future = listOf(episode(1, PackedDate(2027, 1, 1)), episode(2, PackedDate(2027, 1, 8)))
        assertEquals(AiringState.NOT_AIRED, collection(info, future).airing(now, today).state)
        val oneLeft = listOf(episode(1, PackedDate(2026, 10, 3)), episode(2, PackedDate(2027, 1, 1)))
        assertEquals(AiringState.AIRING, collection(info, oneLeft).airing(now, today).state)
        val bothAired = listOf(episode(1, PackedDate(2026, 10, 3)), episode(2, PackedDate(2026, 10, 4)))
        assertEquals(AiringState.FINISHED, collection(info, bothAired).airing(now, today).state)
        // 没有分集: 照条目信息推
        assertEquals(AiringState.NOT_AIRED, collection(subjectInfo(PackedDate(2027, 1, 5), episodes = 12), emptyList()).airing(now, today).state)
        assertEquals(AiringState.AIRING, collection(subjectInfo(PackedDate(2026, 10, 3), episodes = 12), emptyList()).airing(now, today).state)
        assertEquals(AiringState.FINISHED, collection(subjectInfo(PackedDate(2019, 4, 6), episodes = 12), emptyList()).airing(now, today).state)
        // 公布了还没定档的续作: 没写首播日期, 没有分集或分集都没写日期, 都是未开播
        val undated = subjectInfo(PackedDate.Invalid, episodes = 0)
        assertEquals(AiringState.NOT_AIRED, collection(undated, emptyList()).airing(now, today).state)
        assertEquals(AiringState.NOT_AIRED, collection(undated, listOf(episode(1, PackedDate.Invalid))).airing(now, today).state)
    }

    @Test
    fun `a date only last episode airs at the end of its day in Japan`() {
        // 此刻是日本时间 11 月 7 日 21:00; 第二集 (最后一集) 只知道是 11 月 7 日, 当天还没过完: 还在播
        val info = subjectInfo(PackedDate(2026, 10, 31), episodes = 2)
        val lastToday = listOf(episode(1, PackedDate(2026, 10, 31)), episode(2, PackedDate(2026, 11, 7)))
        val airing = collection(info, lastToday).airing(now, today)
        assertEquals(AiringState.AIRING, airing.state)
        assertEquals(1, airing.aired)
        // 过了那一天就完结了
        assertTrue(collection(info, lastToday).airing(Instant.parse("2026-11-07T15:00:00Z"), today).state == AiringState.FINISHED)
    }

    @Test
    fun `a date only episode counts as aired at the end of its day in Japan`() {
        // 日本时间 11 月 7 日 21:00: 第二集只知道是 11 月 7 日, 还没播出
        val info = subjectInfo(PackedDate(2026, 10, 31), episodes = 3)
        val episodes = listOf(episode(1, PackedDate(2026, 10, 31)), episode(2, PackedDate(2026, 11, 7)), episode(3, PackedDate(2026, 11, 14)))
        val collection = collection(info, episodes)
        assertEquals(0, collection.airingProgress(now)?.airedIndex)
        val progress = collection.subscriptionProgress(now)
        assertEquals(0, progress?.airedIndex)
        assertEquals(collection.airingProgress(now)?.watchedIndex, progress?.watchedIndex)
        assertEquals(1, collection.subscriptionProgress(Instant.parse("2026-11-07T15:00:00Z"))?.airedIndex)
        // 播出的那一刻: 只知道日期的是日本时间那天结束
        assertEquals(Instant.parse("2026-11-07T15:00:00Z"), progress?.airTimes?.get(1)?.airedAt())
        assertNull(collection(info, emptyList()).subscriptionProgress(now))
    }

    @Test
    fun `A272 T2 episodes out on a platform before TV count as aired`() {
        // 11 月 7 日 21:00 (日本): 平台比电视早一周, 第 3 集 (电视 11 月 14 日) 的平台上线时刻是 11 月 7 日 0 点
        val info = subjectInfo(PackedDate(2026, 10, 31), episodes = 3)
        val episodes = listOf(episode(1, PackedDate(2026, 10, 31)), episode(2, PackedDate(2026, 11, 7)), episode(3, PackedDate(2026, 11, 14)))
        val collection = collection(info, episodes)
        val progress = collection.subscriptionProgress(now, SubjectTimeHints(streamLead = 7.days))
        assertEquals(true, progress?.allAired, "都首发了: 已完结")
        assertEquals(0, progress?.subscriptionAiredIndex(now), "电视只播了第 1 集, 断更照它")
        assertEquals(false, collection.subscriptionProgress(now, SubjectTimeHints.None)?.allAired)
    }

    @Suppress("DEPRECATION")
    private fun subjectInfo(airDate: PackedDate, episodes: Int): SubjectInfo =
        SubjectInfo.Empty.copy(subjectId = 1, airDate = airDate, totalEpisodes = episodes, tags = listOf(Tag("TV", 10)))

    private fun episode(sort: Int, airDate: PackedDate): EpisodeCollectionInfo =
        EpisodeCollectionInfo(EpisodeInfo(sort, EpisodeType.MainStory, airDate = airDate, sort = EpisodeSort(sort)), UnifiedCollectionType.NOT_COLLECTED)

    private fun collection(info: SubjectInfo, episodes: List<EpisodeCollectionInfo>): SubjectCollectionInfo =
        createTestSubjectCollection(info.subjectId, episodes, UnifiedCollectionType.DONE).copy(subjectInfo = info)
}
