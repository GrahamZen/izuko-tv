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
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SelectionScope
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selection.VersionsAndPreferred
import me.him188.ani.app.domain.subscription.coordinator.CoordinatorBench
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 订阅不看选源设置里的「隐藏完结作品的单集」(它只管播放, J0): 完结作品只有单集 BT 的一路照常列、照覆盖比、挑得到, 缺的集照实算;
 * 「完结作品优先整季」照旧把整季包排在前面; 单集选在播放端认为完结了时也一样. 设置开着、关着结果一样
 */
class HideSingleEpisodeIgnoredTest {
    private fun magnet(digit: Char) = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + digit.toString().repeat(40))

    private val base = CoordinatorBench.info
    private val subjectInfo = base.subjectInfo.copy(name = "约会大作战", nameCn = "约会大作战")
    private val series = SubjectSeriesInfo.Fallback.copy(seasonSort = 1)
    private val info = base.copy(subjectInfo = subjectInfo)
    private val episode2 = info.episodes.first { it.episodeInfo.sort == EpisodeSort(2) }
    private val episode3 = info.episodes.first { it.episodeInfo.sort == EpisodeSort(3) }

    /** 播放端也认为完结了 (单集选照这个上下文); 整部选的完结照 [SelectionScope.WholeSubject.finished] */
    private val context = CoordinatorBench.context.copy(subjectInfo = subjectInfo, subjectSeriesInfo = series, subjectFinished = true, episodeInfo = episode3.episodeInfo)
    private val service = SourceSelectionService(
        contexts = { bundle, _ -> flowOf(context.copy(episodeInfo = bundle.episodeCollectionInfo.episodeInfo)) },
        continuation = TorrentContinuation(flowOf(emptyList())),
        sourceNames = { emptyMap() },
    )

    private fun bundleOf(episode: EpisodeCollectionInfo) = SubjectEpisodeInfoBundle(1, episode.episodeInfo.episodeId, info, episode, series, subjectCompleted = true)

    private fun preferences(hide: Boolean) = CoordinatorBench.btOnly.let {
        SelectionPreferences(it.subject, it.default, it.settings.copy(hideSingleEpisodeForCompleted = hide))
    }

    private fun single(id: String, alliance: String, episode: Int, digit: Char) =
        (media(id, alliance = alliance, episode = episode) as DefaultMedia).copy(
            download = magnet(digit), originalTitle = "[$alliance] 约会大作战 S01E0$episode [1080P]", publishedTime = airOf(episode),
        )

    /** 喵萌每集都有 (共 3 集), 桜都只有第 1、2 集 */
    private val meow = listOf(single("a1", "喵萌", 1, '1'), single("a2", "喵萌", 2, '2'), single("a3", "喵萌", 3, '3'))
    private val sakura = listOf(single("b1", "桜都", 1, '4'), single("b2", "桜都", 2, '5'))
    private val pack = (media("pack", alliance = "LoliHouse", episode = 1) as DefaultMedia).copy(
        download = magnet('9'), originalTitle = "[LoliHouse] 约会大作战 第一季 全集 [1080P]", episodeRange = EpisodeRange.Season(1),
        properties = (media("pack", alliance = "LoliHouse") as DefaultMedia).properties.copy(size = (1L shl 30).bytes),
    )

    /** 完结作品的整部选 (订阅挑版本、整部的版本列表、预览都是这样) */
    private suspend fun whole(results: List<DefaultMedia>, hide: Boolean): VersionsAndPreferred {
        val input = SelectionInput(bundleOf(episode3), results, QueryCenterFixture.request(1, 3), SelectionScope.WholeSubject(finished = true))
        return service.versionsAndPreferred(input, preferences(hide))!!
    }

    /** 照协调器的挑法定下的那一个版本 */
    private fun VersionsAndPreferred.chosen(): Version? = preferred?.let { VersionRules.pick(it, versions, airing = false, mainEpisodes = 3) { null } }

    private fun List<Version>.of(mediaId: String): Version = single { version -> version.media.any { it.mediaId == mediaId } }

    // 验收 A189
    @Test
    fun `A189 a finished show with only single episodes each available has a version and picks it`() = runTest {
        for (hide in listOf(true, false)) {
            val answer = whole(meow + sakura, hide)
            val meowVersion = answer.versions.of("a1")
            assertEquals(VersionStanding.PREFERRED, meowVersion.standing, "hide=$hide")
            assertEquals(3, meowVersion.episodesCovered, "hide=$hide")
            assertEquals(2, answer.versions.of("b1").episodesCovered, "缺的那一集照实算, hide=$hide")
            assertEquals(meowVersion.key, answer.chosen()?.key, "每集都有的那一路挑上, hide=$hide")
        }
    }

    @Test
    fun `A189 a season pack still comes first for a finished show and the single episodes stay listed`() = runTest {
        for (hide in listOf(true, false)) {
            val answer = whole(meow + pack, hide)
            assertEquals("pack", answer.chosen()?.best?.mediaId, "完结作品优先整季, hide=$hide")
            assertEquals(VersionStanding.PREFERRED, answer.versions.of("a1").standing, "单集那一路照常列, hide=$hide")
        }
    }

    @Test
    fun `A189 one episode of a show the player treats as finished lists its single episodes`() = runTest {
        for (hide in listOf(true, false)) {
            val input = SelectionInput(bundleOf(episode2), meow + sakura, QueryCenterFixture.request(1, 2), SelectionScope.Episode)
            val versions = service.versions(input, preferences(hide))!!
            assertEquals(setOf("a2", "b2"), versions.filter { it.standing == VersionStanding.PREFERRED }.mapTo(HashSet()) { it.best.mediaId }, "hide=$hide")
            assertEquals(true, service.preferred(input, preferences(hide))?.best?.mediaId in setOf("a2", "b2"), "hide=$hide")
        }
    }
}
