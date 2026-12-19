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
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.UTC9
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/** 侧边栏「订阅」上的数字 ([tvSubscribeRailCount]): 连载中那一格里能看而没看的集数; 要处理的事、自动下载暂停不在这里. */
class TvSubscribeRailBadgeTest {
    /** 2026-10-20 周二 20:15 (东京): 周一播的第 8 集 (只写了日期) 那天过完了, 算播出 */
    private val now = Instant.parse("2026-10-20T11:15:00Z")

    /** 2026-08-31 起每周一播、12 集: 此刻播到第 8 集; 前 [watched] 集看过. 分集 id = 100 + 集号 */
    private fun airing(watched: Int, nsfw: NsfwMode = NsfwMode.DISPLAY): SubjectCollectionInfo {
        val episodes = (1..12).map { n ->
            val date = LocalDate.fromEpochDays(LocalDate(2026, 8, 31).toEpochDays() + (n - 1) * 7)
            EpisodeCollectionInfo(
                EpisodeInfo(episodeId = 100 + n, type = EpisodeType.MainStory, airDate = PackedDate(date.year, date.month.ordinal + 1, date.day), sort = EpisodeSort(n)),
                if (n <= watched) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
            )
        }
        val info = createTestSubjectCollection(1, episodes, UnifiedCollectionType.DOING, nsfw)
        return if (nsfw == NsfwMode.DISPLAY) info else info.copy(subjectInfo = info.subjectInfo.copy(nsfw = true))
    }

    private fun count(
        info: SubjectCollectionInfo,
        stages: Map<Int, EpisodeStage> = emptyMap(),
        local: TvSubscribeLocal? = null,
        autoDownloadOff: Set<Int> = emptySet(),
    ): Int {
        // 不下载的那几部: 各集不要下 (只盯着新剧集); 能看的时刻同领域层 (T13): 自动下载的要下好了, 不下载的用的那一路上有了就算
        val downloading = 1 !in autoDownloadOff
        fun watchableAt(stage: EpisodeStage): Long? =
            if (downloading) testWatchableAt(stage, 0) else 0L.takeIf { stage !in TV_RAIL_NOT_FOUND_STAGES }
        val status = testStatus(
            testSubject(
                1,
                *stages.map { (id, stage) -> testEpisode(id, sort = "8", stage = stage, wanted = downloading, availableAtMillis = 0, watchableAtMillis = watchableAt(stage)) }.toTypedArray(),
            ),
        )
        val snapshot = TvSubscribeSnapshot(
            mapOf(1 to testSubscription(auto = testPicked("Group A"), downloading = downloading)), status,
            mapOf(1 to TvSubscribeSubject("title", null, info)),
        )
        return tvSubscribeRailCount(tvSubscribeCards(snapshot, local?.let { mapOf(1 to it) }.orEmpty(), now, UTC9))
    }

    @Test
    fun `nothing new draws no number`() {
        assertEquals(0, count(airing(watched = 8)))
    }

    @Test
    fun `aired episodes not watched yet are counted`() {
        // 没追平的: 播出了就算 (播到第 8 集, 看到第 5 集: 3 集)
        assertEquals(3, count(airing(watched = 5)))
        // 追平后出的那一集要等用的那一路上有了 (调度算着等待更新时不算)
        assertEquals(0, count(airing(watched = 7), stages = mapOf(108 to EpisodeStage.WAITING), autoDownloadOff = setOf(1)))
        assertEquals(1, count(airing(watched = 7), stages = mapOf(108 to EpisodeStage.AVAILABLE), autoDownloadOff = setOf(1)))
    }

    @Test
    fun `an episode still auto downloading is not counted until it is downloaded`() {
        assertEquals(0, count(airing(watched = 7), stages = mapOf(108 to EpisodeStage.DOWNLOADING), local = TvSubscribeLocal(downloading = setOf(108))))
        assertEquals(1, count(airing(watched = 7), stages = mapOf(108 to EpisodeStage.DOWNLOADED), local = TvSubscribeLocal(completed = setOf(108))))
        // 只订阅着的不等下载
        assertEquals(1, count(airing(watched = 7), stages = mapOf(108 to EpisodeStage.DOWNLOADING), autoDownloadOff = setOf(1)))
        // 也不只看播出时间: 用的那一路上还没有的不算
        assertEquals(0, count(airing(watched = 7), stages = mapOf(108 to EpisodeStage.WAITING), autoDownloadOff = setOf(1)))
    }

    @Test
    fun `something that needs the user is not counted on the rail`() {
        // 要处理的事是通知 (侧边栏「通知」上的数字)
        assertEquals(0, count(airing(watched = 8), stages = mapOf(108 to EpisodeStage.PROBLEM)))
    }

    @Test
    fun `only airing shows are counted and their numbers add up`() {
        fun card(tab: TvSubscribeTab, newCount: Int) = TvSubscribeCard(1, "t", null, tab, newCount = newCount)
        assertEquals(0, tvSubscribeRailCount(listOf(card(TvSubscribeTab.Airing, 0), card(TvSubscribeTab.Upcoming, 0), card(TvSubscribeTab.Finished, 3))))
        assertEquals(3, tvSubscribeRailCount(listOf(card(TvSubscribeTab.Finished, 3), card(TvSubscribeTab.Airing, 1), card(TvSubscribeTab.Airing, 2))))
    }

    @Test
    fun `a show hidden as NSFW is not counted`() {
        // NSFW 设为隐藏: 订阅页里没有这张卡, 侧边栏上也不该算它 (找不到是哪一部)
        assertEquals(0, count(airing(watched = 5, nsfw = NsfwMode.HIDE)))
    }
}

/** 用的那一路上还没有这一集的阶段 (还没播出、等更新、等版本) */
private val TV_RAIL_NOT_FOUND_STAGES = setOf(EpisodeStage.NOT_AIRED, EpisodeStage.WAITING, EpisodeStage.NO_VERSION)
