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
import me.him188.ani.app.domain.media.continuation.TorrentContinuation
import me.him188.ani.app.domain.media.query.QueryCenterFixture
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionPreferences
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
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * J0 选整部与为第 N 集选分开 (审查第八轮 #1 #6 #7 #8): 整部的完结照订阅的播出状态, 档位照整季的有效候选定;
 * 「是不是这一季」跟偏好里的排除分开核对; 第 N 集只列覆盖它的, 每一路交出覆盖它的那一条.
 */
class SelectionScopeTest {
    private fun magnet(digit: Char) = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + digit.toString().repeat(40))

    private val base = CoordinatorBench.info
    private val subjectInfo = base.subjectInfo.copy(name = "约会大作战", nameCn = "约会大作战")
    private val series = SubjectSeriesInfo.Fallback.copy(seasonSort = 1, sequelSubjectNames = setOf("约会大作战 第五季"))
    private val info = base.copy(subjectInfo = subjectInfo)
    private val episode1 = info.episodes.first { it.episodeInfo.sort == EpisodeSort(1) }
    private val episode2 = info.episodes.first { it.episodeInfo.sort == EpisodeSort(2) }
    private val episode12 = episode2.copy(episodeInfo = episode2.episodeInfo.copy(sort = EpisodeSort(12), ep = EpisodeSort(12)))
    private val continuation = TorrentContinuation(flowOf(emptyList()))

    /** 播放端都当作还没完结 (完结满一年才算); 订阅照自己的播出状态由调用方说 */
    private val context = CoordinatorBench.context.copy(subjectInfo = subjectInfo, subjectSeriesInfo = series, subjectFinished = false, episodeInfo = episode2.episodeInfo)
    private val service = SourceSelectionService(
        contexts = { bundle, _ -> flowOf(context.copy(episodeInfo = bundle.episodeCollectionInfo.episodeInfo)) },
        continuation = continuation,
        sourceNames = { emptyMap() },
    )

    private fun bundleOf(episode: me.him188.ani.app.data.models.episode.EpisodeCollectionInfo, playbackCompleted: Boolean = false) =
        SubjectEpisodeInfoBundle(1, episode.episodeInfo.episodeId, info, episode, series, subjectCompleted = playbackCompleted)

    private val s1e2 = (media("s1e2") as DefaultMedia).copy(download = magnet('1'), originalTitle = "[喵萌] 约会大作战 S01E02 [1080P]")

    private fun pack(id: String, digit: Char, title: String, range: EpisodeRange, resolution: String = "1080P") = s1e2.copy(
        mediaId = id, download = magnet(digit), originalTitle = title, episodeRange = range,
        properties = s1e2.properties.copy(resolution = resolution, size = (1L shl 30).bytes),
    )

    private val head = pack("ep1-11", '7', "[喵萌] 约会大作战 第一季 01-11 [1080P]", EpisodeRange.range(EpisodeSort(1), EpisodeSort(11)))
    private val tail720 = pack("ep11-12", '3', "[喵萌] 约会大作战 第一季 11-12 [720P]", EpisodeRange.range(EpisodeSort(11), EpisodeSort(12)), resolution = "720P")

    /** 选整部 (完结照 [finished]) 照协调器的挑法定下的那一个 */
    private suspend fun wholeChosen(finished: Boolean, results: List<DefaultMedia>): String? {
        val input = SelectionInput(bundleOf(episode12), results, QueryCenterFixture.request(1, 12), SelectionScope.WholeSubject(finished))
        val answer = service.versionsAndPreferred(input, CoordinatorBench.btOnly)!!
        return answer.preferred?.let { VersionRules.pick(it, answer.versions, airing = !finished, mainEpisodes = 12) { null } }?.best?.mediaId
    }

    @Test
    fun `A79 a show finished within a year is compared as finished by the subscription`() = runTest {
        assertEquals("ep1-11", wholeChosen(finished = true, listOf(head)), "只有第 1–11 集的合集也挑得到")
        assertNull(wholeChosen(finished = false, listOf(head)), "照连载比时要最新一集")
    }

    @Test
    fun `A80 the preference tier is decided on the whole season before coverage`() = runTest {
        assertEquals("ep1-11", wholeChosen(finished = true, listOf(head, tail720)))
        assertEquals("ep1-11", wholeChosen(finished = true, listOf(tail720, head)), "换结果的先后也一样")
    }

    @Test
    fun `A81 another season excluded by a title word does not crowd out this season`() = runTest {
        val s1e1 = s1e2.copy(
            mediaId = "s1e1", download = magnet('2'), originalTitle = "[喵萌] 约会大作战 S01E01 [1080P]",
            episodeRange = EpisodeRange.single(EpisodeSort(1)), publishedTime = airOf(1),
        )
        val s5e2 = s1e2.copy(mediaId = "s5e2", download = magnet('5'), originalTitle = "[喵萌] 约会大作战 S05E02 HDR [1080P]", publishedTime = airOf(2))
        val noHdr = SelectionPreferences(
            CoordinatorBench.btOnly.subject, CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("HDR")), CoordinatorBench.btOnly.settings,
        )
        val results = listOf(s1e1, s5e2)
        val current = SelectionInput(bundleOf(episode2), results, QueryCenterFixture.request(1, 2), SelectionScope.WholeSubject(finished = false))
        val previous = SelectionInput(bundleOf(episode1), results, QueryCenterFixture.request(1, 1))
        val answer = service.versionsAndPreferred(current, noHdr, previous)!!
        val preferred = answer.preferred!!
        assertEquals("s1e1", preferred.best.mediaId)
        assertEquals(EpisodeSort(1), preferred.latestEpisode)
        assertEquals(1, preferred.episodesCovered)
        // 别的季的那一路照样列在已排除里, 原因写别的季
        val other = answer.versions.single { it.media.any { m -> m.mediaId == "s5e2" } }
        assertEquals(VersionStanding.EXCLUDED, other.standing)
        assertFalse(other.pinnable, "照季核对就不是这一季的不能指定")
    }

    @Test
    fun `J1_4 a version excluded only by a preference can still be pinned`() = runTest {
        val hdr = s1e2.copy(mediaId = "s1e2hdr", originalTitle = "[喵萌] 约会大作战 S01E02 HDR [1080P]")
        val noHdr = SelectionPreferences(
            CoordinatorBench.btOnly.subject, CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("HDR")), CoordinatorBench.btOnly.settings,
        )
        val version = service.versions(SelectionInput(bundleOf(episode2), listOf(hdr), QueryCenterFixture.request(1, 2)), noHdr)!!.single()
        assertEquals(VersionStanding.EXCLUDED, version.standing)
        assertTrue(version.pinnable)
    }

    @Test
    fun `A82 replacing one episode lists only what covers it and each version gives its own copy of the episode`() = runTest {
        val a1 = s1e2.copy(mediaId = "a01", download = magnet('a'), originalTitle = "[喵萌] 约会大作战 S01E01 [1080P]", episodeRange = EpisodeRange.single(EpisodeSort(1)))
        val a2 = s1e2.copy(mediaId = "a02", download = magnet('b'))
        val b2 = (media("b02", alliance = "LoliHouse") as DefaultMedia).copy(download = magnet('c'), originalTitle = "[LoliHouse] 约会大作战 S01E02 [1080P]")
        val onlyFirst = (media("c01", alliance = "桜都", episode = 1) as DefaultMedia).copy(download = magnet('d'), originalTitle = "[桜都] 约会大作战 S01E01 [1080P]")
        // 播放端认为完结了也一样: 单集一律核对集号
        val input = SelectionInput(bundleOf(episode2, playbackCompleted = true), listOf(a1, a2, b2, onlyFirst), QueryCenterFixture.request(1, 2), SelectionScope.Episode)
        val versions = service.versions(input, CoordinatorBench.btOnly)!!
        assertEquals(setOf("a02", "b02"), versions.mapTo(HashSet()) { it.best.mediaId })
        assertTrue(versions.none { version -> version.media.any { it.mediaId == "a01" || it.mediaId == "c01" } }, "只有第 1 集的那一路不列")

        val settings = CoordinatorBench.btOnly.settings
        assertEquals(true, service.coversEpisode(input, settings, a2))
        assertEquals(false, service.coversEpisode(input, settings, a1), "保存时选的那条不覆盖第 2 集")
        assertEquals(true, service.coversEpisode(input, settings, head), "合集覆盖第 2 集")
    }
}
