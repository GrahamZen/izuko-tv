/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.media.continuation.TorrentContinuation
import me.him188.ani.app.domain.media.query.QueryCenterFixture
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionScope
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.subscription.coordinator.CoordinatorBench
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 完结作品整部选 (审查第九轮 #7): 不要求含最后一集, 但只有特典、看不出几集的分卷与特典、开播几年前发的不能当正片挑 (列在已排除写原因);
 * 别的季的那一路照 J1.4 留在已排除、不能指定; 看不出几集的不算明确覆盖第 N 集.
 * 标题是审查复现用的形状 (作品 2026 年 1 月开播).
 */
class WholeSubjectCoverageTest {
    private fun magnet(digit: Char) = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + digit.toString().repeat(40))

    private val base = CoordinatorBench.info
    private val subjectInfo = base.subjectInfo.copy(name = "约会大作战", nameCn = "约会大作战")
    private val series = SubjectSeriesInfo.Fallback.copy(seasonSort = 1, sequelSubjectNames = setOf("约会大作战 第五季"))
    private val info = base.copy(
        subjectInfo = subjectInfo,
        episodes = base.episodes.mapIndexed { index, episode -> episode.copy(episodeInfo = episode.episodeInfo.copy(airDate = PackedDate(2026, 1, 3 + index * 7))) },
    )
    private val episode2: EpisodeCollectionInfo = info.episodes.first { it.episodeInfo.sort == EpisodeSort(2) }
    private val context = CoordinatorBench.context.copy(subjectInfo = subjectInfo, subjectSeriesInfo = series, subjectFinished = false, episodeInfo = episode2.episodeInfo)
    private val service = SourceSelectionService(
        contexts = { bundle, _ -> flowOf(context.copy(episodeInfo = bundle.episodeCollectionInfo.episodeInfo)) },
        continuation = TorrentContinuation(flowOf(emptyList())),
        sourceNames = { emptyMap() },
    )
    private val bundle = SubjectEpisodeInfoBundle(1, episode2.episodeInfo.episodeId, info, episode2, series, subjectCompleted = false)
    private val first = (media("s1e2") as DefaultMedia).copy(download = magnet('1'), originalTitle = "[喵萌] 约会大作战 S01E02 [1080P]")

    private fun titled(id: String, digit: Char, label: String) = first.copy(
        mediaId = id, download = magnet(digit), originalTitle = "[喵萌] 约会大作战 $label",
        episodeRange = RawTitleParser.getDefault().parse("[喵萌] 约会大作战 $label").episodeRange,
    )

    private fun whole(vararg media: DefaultMedia) =
        SelectionInput(bundle, media.toList(), QueryCenterFixture.request(1, 2), SelectionScope.WholeSubject(finished = true))

    @Test
    fun `a bonus or an unknown volume is not picked for a finished whole subject`() = runTest {
        for ((media, reason) in listOf(
            titled("ex01", 'a', "[EX01] [BDRip 1080P]") to MediaExclusionReason.EpisodeMismatch::class,
            titled("bonus", 'b', "[特典] [BD]") to MediaExclusionReason.UnknownVolumeEpisodes::class,
            titled("vol3", 'c', "Vol.3 [BDRip 1080P]") to MediaExclusionReason.UnknownVolumeEpisodes::class,
        )) {
            val answer = service.versionsAndPreferred(whole(media), CoordinatorBench.btOnly)!!
            assertNull(answer.preferred, media.originalTitle)
            val row = answer.versions.single()
            assertEquals(VersionStanding.EXCLUDED, row.standing, media.originalTitle)
            assertEquals(reason, row.excludedBy!!::class, media.originalTitle)
        }
    }

    @Test
    fun `a pack published years before the premiere is not picked or pinned`() = runTest {
        // 2021 年发的同名合集, 作品 2026 年开播
        val stale = first.copy(
            mediaId = "stale", download = magnet('d'), originalTitle = "[喵萌] 约会大作战 [02-03] [1080p]",
            publishedTime = 1_609_459_200_000L, episodeRange = EpisodeRange.range(EpisodeSort(2), EpisodeSort(3)),
        )
        val answer = service.versionsAndPreferred(whole(stale), CoordinatorBench.btOnly)!!
        assertNull(answer.preferred)
        val row = answer.versions.single()
        assertEquals(MediaExclusionReason.PublishedBeforeAiring, row.excludedBy)
        assertFalse(row.pinnable)
    }

    @Test
    fun `a pack without the last episode is still picked for a finished whole subject`() = runTest {
        val head = titled("ep1-2", 'e', "第一季 01-02 [1080P]")
        assertEquals("ep1-2", service.versionsAndPreferred(whole(head), CoordinatorBench.btOnly)!!.preferred?.best?.mediaId)
    }

    @Test
    fun `another season stays listed as excluded in a finished whole subject`() = runTest {
        val s5 = first.copy(mediaId = "s5e2", download = magnet('f'), originalTitle = "[桜都] 约会大作战 S05E02 [1080P]", properties = first.properties.copy(alliance = "桜都"))
        val answer = service.versionsAndPreferred(whole(first, s5), CoordinatorBench.btOnly)!!
        assertEquals("s1e2", answer.preferred?.best?.mediaId)
        val other = answer.versions.single { version -> version.media.any { it.mediaId == "s5e2" } }
        assertEquals(VersionStanding.EXCLUDED, other.standing)
        assertFalse(other.pinnable, "别的季的不能指定")
    }

    @Test
    fun `an unknown volume does not count as covering an episode`() = runTest {
        val vol = titled("vol3", 'c', "Vol.3 [BDRip 1080P]")
        val bonus = titled("bonus", 'b', "[特典] [BD]")
        val single = SelectionInput(bundle, listOf(vol, bonus, first), QueryCenterFixture.request(1, 2), SelectionScope.Episode)
        val settings = CoordinatorBench.btOnly.settings
        assertEquals(false, service.coversEpisode(single, settings, vol))
        assertEquals(false, service.coversEpisode(single, settings, bonus))
        assertEquals(true, service.coversEpisode(single, settings, first))
    }

    // 审查第十轮 #11: 同一条资源先得出是不是这一季、覆盖哪几集, 列表、统计、上一集候选、保存都照它

    private val episode1: EpisodeCollectionInfo = info.episodes.first { it.episodeInfo.sort == EpisodeSort(1) }

    /** 2026 年开播后发的第 1 集, 与 2021 年发的同组同规格同名第 2 集 */
    private val fresh1 = first.copy(
        mediaId = "fresh1", download = magnet('1'), originalTitle = "[喵萌] 约会大作战 - 01 [1080P]",
        publishedTime = 1_767_484_800_000L, episodeRange = EpisodeRange.single(EpisodeSort(1)),
    )
    private val old2 = first.copy(
        mediaId = "old2", download = magnet('2'), originalTitle = "[喵萌] 约会大作战 - 02 [1080P]",
        publishedTime = 1_609_459_200_000L, episodeRange = EpisodeRange.single(EpisodeSort(2)),
    )

    @Test
    fun `an old release of the same group does not hide the previous episode while airing`() = runTest {
        val airing = SelectionScope.WholeSubject(finished = false)
        val latest = SelectionInput(bundle, listOf(fresh1, old2), QueryCenterFixture.request(1, 2), airing)
        val previous = SelectionInput(
            SubjectEpisodeInfoBundle(1, episode1.episodeInfo.episodeId, info, episode1, series, subjectCompleted = false),
            listOf(fresh1, old2), QueryCenterFixture.request(1, 1), airing,
        )
        val answer = service.versionsAndPreferred(latest, CoordinatorBench.btOnly, previous)!!
        assertEquals("fresh1", answer.preferred?.best?.mediaId, "开播几年前的第 2 集不算这一路已经有了第 2 集")
        // 旧第 2 集照样列在已排除里写原因 (同 A81 别的季的那一路)
        val stale = answer.versions.single { version -> version.media.any { it.mediaId == "old2" } }
        assertEquals(MediaExclusionReason.PublishedBeforeAiring, stale.excludedBy)
        assertFalse(stale.pinnable)
    }

    @Test
    fun `an old release of the same group is not counted for a finished whole subject`() = runTest {
        val answer = service.versionsAndPreferred(whole(fresh1, old2), CoordinatorBench.btOnly)!!
        assertEquals("fresh1", answer.preferred?.best?.mediaId)
        val row = answer.versions.single { version -> version.media.any { it.mediaId == "fresh1" } }
        assertEquals(EpisodeSort(1), row.latestEpisode)
        assertEquals(1, row.episodesCovered)
        assertEquals(setOf(EpisodeSort(1)), row.coveredEpisodes)
        assertEquals(setOf(EpisodeSort(1)), row.releasedAt.keys)
    }

    @Test
    fun `the single episode list shows only what saving it would accept`() = runTest {
        val vol = titled("vol3", 'c', "Vol.3 [BDRip 1080P]")
        val bonus = titled("bonus", 'b', "[特典] [BD]")
        val settings = CoordinatorBench.btOnly.settings
        for (media in listOf(vol, bonus)) {
            val single = SelectionInput(bundle, listOf(media), QueryCenterFixture.request(1, 2), SelectionScope.Episode)
            assertEquals(emptyList(), service.versions(single, CoordinatorBench.btOnly)!!.map { it.key }, media.originalTitle)
            assertEquals(false, service.coversEpisode(single, settings, media), media.originalTitle)
        }
        // 别的组开播几年前发的第 2 集: 列着写原因、不能指定, 保存也不认
        val old = old2.copy(mediaId = "old2b", download = magnet('3'), originalTitle = "[桜都] 约会大作战 - 02 [1080P]", properties = old2.properties.copy(alliance = "桜都"))
        val single = SelectionInput(bundle, listOf(old, first), QueryCenterFixture.request(1, 2), SelectionScope.Episode)
        val rows = service.versions(single, CoordinatorBench.btOnly)!!
        val stale = rows.single { version -> version.media.any { it.mediaId == "old2b" } }
        assertEquals(MediaExclusionReason.PublishedBeforeAiring, stale.excludedBy)
        assertFalse(stale.pinnable)
        assertEquals(false, service.coversEpisode(single, settings, old))
        assertTrue(rows.any { version -> version.media.any { it.mediaId == "s1e2" } && version.pinnable })
    }
}
