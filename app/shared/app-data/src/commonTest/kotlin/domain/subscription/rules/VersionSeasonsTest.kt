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
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.media.continuation.PlaybackLineageSelection
import me.him188.ani.app.domain.media.continuation.TorrentContinuation
import me.him188.ani.app.domain.media.continuation.createTestLineageRepository
import me.him188.ani.app.domain.media.query.QueryCenterFixture
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionScope
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.VersionStanding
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
import kotlin.test.assertTrue

/** 版本只照这部这一季的资源分 (§6): 同组别的季、整季包 v1 / v2、已完结的整部选 */
class VersionSeasonsTest {
    private fun magnet(digit: Char) = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + digit.toString().repeat(40))

    private val base = CoordinatorBench.info
    private val subjectInfo = base.subjectInfo.copy(name = "约会大作战", nameCn = "约会大作战")
    private val series = SubjectSeriesInfo.Fallback.copy(seasonSort = 1, sequelSubjectNames = setOf("约会大作战 第五季"))
    private val info = base.copy(subjectInfo = subjectInfo)
    private val episode2 = info.episodes.first { it.episodeInfo.sort == EpisodeSort(2) }
    private val episode1 = info.episodes.first { it.episodeInfo.sort == EpisodeSort(1) }
    private val bundle2 = SubjectEpisodeInfoBundle(1, episode2.episodeInfo.episodeId, info, episode2, series, subjectCompleted = false)
    private val bundle1 = SubjectEpisodeInfoBundle(1, episode1.episodeInfo.episodeId, info, episode1, series, subjectCompleted = false)
    private val request2 = QueryCenterFixture.request(1, 2)
    private val continuation = TorrentContinuation(flowOf(emptyList()))
    private val context = CoordinatorBench.context.copy(subjectInfo = subjectInfo, subjectSeriesInfo = series, subjectFinished = false, episodeInfo = episode2.episodeInfo)
    private val service = SourceSelectionService(
        contexts = { bundle, _ -> flowOf(context.copy(episodeInfo = bundle.episodeCollectionInfo.episodeInfo)) },
        continuation = continuation,
        sourceNames = { emptyMap() },
    )

    private val s1e2 = (media("s1e2") as DefaultMedia).copy(download = magnet('1'), originalTitle = "[喵萌] 约会大作战 S01E02 [1080P]")
    private val s5e2 = s1e2.copy(mediaId = "s5e2", download = magnet('5'), originalTitle = "[喵萌] 约会大作战 S05E02 [1080P]")
    private val s1e1 = s1e2.copy(
        mediaId = "s1e1", download = magnet('3'), originalTitle = "[喵萌] 约会大作战 S01E01 [1080P]",
        episodeRange = EpisodeRange.single(EpisodeSort(1)), publishedTime = airOf(1),
    )

    @Test
    fun `J1_1 another season of the same group does not crowd out the version still behind on this episode`() = runTest {
        // 第一季第 2 集还没发、第 1 集有; 同组第五季的第 2 集不算这一路已经有了这一集
        for (results in listOf(listOf(s1e1), listOf(s1e1, s5e2))) {
            val current = SelectionInput(bundle2, results, request2)
            val previous = SelectionInput(bundle1, results, QueryCenterFixture.request(1, 1))
            val answer = service.versionsAndPreferred(current, CoordinatorBench.btOnly, previous)
            assertEquals("s1e1", answer?.preferred?.best?.mediaId, "results ${results.map { it.mediaId }}")
            assertEquals(listOf("s1e1"), answer?.versions?.filter { it.standing == VersionStanding.PREFERRED }?.map { it.best.mediaId })
        }
    }

    @Test
    fun `E16 another season of the same group is not counted in what the version covers`() = runTest {
        val s5e11 = s5e2.copy(mediaId = "s5e11", originalTitle = "[喵萌] 约会大作战 S05E11 [1080P]", episodeRange = EpisodeRange.single(EpisodeSort(11)), publishedTime = airOf(2))
        val answer = service.versionsAndPreferred(SelectionInput(bundle2, listOf(s1e2.copy(publishedTime = airOf(1)), s5e11), request2), CoordinatorBench.btOnly)
        val preferred = answer?.preferred!!
        assertEquals(EpisodeSort(2), preferred.latestEpisode)
        assertEquals(1, preferred.episodesCovered)
        assertEquals(setOf(EpisodeSort(2)), preferred.releasedAt.keys)
    }

    @Test
    fun `J1_1 the season pack watched is the version recognized and the one borrowed for playback when v1 and v2 are both there`() = runTest {
        val span = EpisodeRange.range(EpisodeSort(1), EpisodeSort(12))
        val v2 = s1e2.copy(mediaId = "v2", download = magnet('2'), episodeRange = span)
        val v1 = v2.copy(mediaId = "v1", download = magnet('1'))
        val lineage = continuation.lineageOf(v2)!!
        val packs = service.versionsAndPreferred(SelectionInput(bundle2, listOf(v1, v2), request2), CoordinatorBench.btOnly)!!.versions
        assertEquals("v2", service.versionOn(packs, lineage)?.best?.mediaId)
        val playback = PlaybackLineageSelection(createTestLineageRepository(), continuation)
        assertEquals("v2", playback.pick(lineage, listOf(v1, v2), withCaches = false)?.mediaId)
        assertEquals("v2", service.onPinned(SelectionInput(bundle2, listOf(v1, v2), request2), CoordinatorBench.btOnly.settings, lineage)?.mediaId)
    }

    @Test
    fun `J1_1 a finished show compares packs by how many episodes they cover even without the last one`() = runTest {
        val ep12 = episode2.copy(episodeInfo = episode2.episodeInfo.copy(sort = EpisodeSort(12), ep = EpisodeSort(12)))
        val last = SubjectEpisodeInfoBundle(1, ep12.episodeInfo.episodeId, info, ep12, series, subjectCompleted = true)
        val finished = SourceSelectionService(
            contexts = { _, _ -> flowOf(context.copy(subjectFinished = true, episodeInfo = ep12.episodeInfo)) },
            continuation = continuation,
            sourceNames = { emptyMap() },
        )
        val whole = s1e2.copy(episodeRange = EpisodeRange.Season(1), properties = s1e2.properties.copy(size = (1L shl 30).bytes))
        val full = whole.copy(mediaId = "fullpack", originalTitle = "[喵萌] 约会大作战 第一季 全集 [1080P]")
        val tail = whole.copy(
            mediaId = "partialpack", originalTitle = "[喵萌] 约会大作战 第一季 11-12 [1080P]", download = magnet('3'),
            episodeRange = EpisodeRange.range(EpisodeSort(11), EpisodeSort(12)), properties = whole.properties.copy(size = (500L shl 20).bytes),
        )
        val head = full.copy(
            mediaId = "ep1-11", originalTitle = "[喵萌] 约会大作战 第一季 01-11 [1080P]", download = magnet('7'),
            episodeRange = EpisodeRange.range(EpisodeSort(1), EpisodeSort(11)),
        )
        suspend fun chosen(vararg results: DefaultMedia): String? {
            val answer = finished.versionsAndPreferred(SelectionInput(last, results.toList(), QueryCenterFixture.request(1, 12), SelectionScope.WholeSubject(finished = true)), CoordinatorBench.btOnly)!!
            return answer.preferred?.let { VersionRules.pick(it, answer.versions, airing = false, mainEpisodes = 12) { null } }?.best?.mediaId
        }
        assertEquals("ep1-11", chosen(head), "缺最后一集的合集也列上、挑得到")
        assertEquals("ep1-11", chosen(head, tail), "覆盖 11 集的在只有最后两集的前面")
        assertEquals("fullpack", chosen(full, tail))
        assertTrue(finished.versionsAndPreferred(SelectionInput(last, listOf(head), QueryCenterFixture.request(1, 12), SelectionScope.WholeSubject(finished = true)), CoordinatorBench.btOnly)!!.versions.isNotEmpty())
    }
}
