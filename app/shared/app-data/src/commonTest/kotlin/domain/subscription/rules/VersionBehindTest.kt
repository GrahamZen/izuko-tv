/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.data.models.subject.TestSubjectCollections
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.LineageResolution
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.MediaSelectorContext
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize.Companion.gigaBytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

/**
 * 订在最新一集播出以后、字幕组还没发它时挑版本: 上一集有、这一集还没发的版本也算 ([me.him188.ani.app.domain.media.selection.Version.behind]),
 * 先照偏好挑, 一样好时有这一集的先; 一路平常晚多久照它最近几集的发布时刻算 (中位数, 早的按 0).
 * 第 3 集是最新播出的, 第 2 集是上一集; 都是 1080P 简中 BT.
 */
class VersionBehindTest {
    private val context = MediaSelectorContext.EmptyForPreview.copy(
        subjectInfo = SubjectInfo.Empty.copy(name = "孤独摇滚", nameCn = "孤独摇滚"),
        sourceCategories = mapOf("dmhy" to SourceCategory.BT),
    )
    private val bundle = TestSubjectCollections.first().let { subject ->
        SubjectEpisodeInfoBundle(
            subjectId = subject.subjectInfo.subjectId,
            episodeId = subject.episodes.first().episodeInfo.episodeId,
            subjectCollectionInfo = subject,
            episodeCollectionInfo = subject.episodes.first(),
            seriesInfo = SubjectSeriesInfo.Fallback,
            subjectCompleted = false,
        )
    }

    private fun request(episode: Int) =
        MediaFetchRequest(subjectId = "1", episodeId = "$episode", subjectNames = listOf("孤独摇滚"), episodeSort = EpisodeSort(episode), episodeName = "")

    private var counter = 0
    private fun media(alliance: String, episode: Int, publishedTime: Long = 0): Media {
        val id = "dmhy-${counter++}"
        return createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = "dmhy",
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
            originalTitle = "[$alliance] 孤独摇滚 - ${episode.toString().padStart(2, '0')} [1080P]",
            publishedTime = publishedTime,
            properties = createTestMediaProperties(alliance = alliance, resolution = "1080P", size = 1.gigaBytes, subtitleLanguageIds = listOf("CHS")),
            episodeRange = EpisodeRange.single(EpisodeSort(episode)),
            location = MediaSourceLocation.Online,
            kind = MediaSourceKind.BitTorrent,
        )
    }

    /** 同一个字幕组、分辨率、字幕语言的算一条线索 */
    private object Continuation : EpisodeContinuation {
        private fun lineageFor(media: Media): PlaybackLineage =
            TorrentLineage(media.mediaSourceId, null, media.properties.alliance, media.properties.resolution, media.properties.subtitleLanguageIds)

        override fun owns(media: Media) = true
        override suspend fun lineageOf(media: Media): PlaybackLineage = lineageFor(media)
        override fun continues(lineage: PlaybackLineage, candidate: Media) = lineageFor(candidate) == lineage
        override suspend fun resolve(lineage: PlaybackLineage, request: MediaFetchRequest) = LineageResolution.NotFound
    }

    /** 选源器的上下文照查的那一集 */
    private fun TestScope.service() = SourceSelectionService(
        contexts = { _, requests ->
            requests.map { r -> context.copy(episodeInfo = EpisodeInfo(r.episodeId.toInt(), EpisodeType.MainStory, sort = r.episodeSort, ep = r.episodeSort)) }
        },
        continuation = Continuation,
        sourceNames = { emptyMap() },
        computeContext = coroutineContext[ContinuationInterceptor]!!,
    )

    /** 连载中的那一套: 字幕组那一列写 [groups], 也可以排除 [excluded] */
    private fun airing(vararg groups: String, excluded: List<String> = emptyList()) = SelectionPreferences(
        subject = MediaPreference.Empty,
        default = MediaPreference.PlatformDefault.copy(alliancePatterns = groups.toList().ifEmpty { null }, excludedAlliancePatterns = excluded.ifEmpty { null }),
        settings = MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.BT)),
    )

    private fun latest(vararg media: Media) = SelectionInput(bundle, media.toList(), request(3))
    private fun previous(vararg media: Media) = SelectionInput(bundle, media.toList(), request(2))

    @Test
    fun `a preferred group still to release the newest episode is picked over one outside the preference`() = runTest {
        val results = arrayOf(media("LoliHouse", 2), media("Nix-Raws", 2), media("Nix-Raws", 3))
        val prefs = airing("豌豆字幕组", "LoliHouse")
        val service = service()
        // 只看最新一集时只有 Nix-Raws
        assertEquals("Nix-Raws", assertNotNull(service.preferred(latest(*results), prefs)).best.properties.alliance)
        // 连同上一集: 偏好里的 LoliHouse 先, 它还没发第 3 集
        val chosen = assertNotNull(service.preferred(latest(*results), prefs, previous = previous(*results)))
        assertEquals("LoliHouse", chosen.best.properties.alliance)
        assertTrue(chosen.behind)
        val versions = assertNotNull(service.versions(latest(*results), prefs, previous(*results)))
        assertEquals(mapOf("Nix-Raws" to false, "LoliHouse" to true), versions.associate { it.best.properties.alliance to it.behind })
        assertEquals("LoliHouse", VersionRules.pick(chosen, versions, airing = true, mainEpisodes = 3) { 0L }.best.properties.alliance)
    }

    @Test
    fun `equally preferred groups go to the one with the newest episode`() = runTest {
        val results = arrayOf(media("LoliHouse", 2), media("Nix-Raws", 2), media("Nix-Raws", 3))
        val service = service()
        val chosen = assertNotNull(service.preferred(latest(*results), airing(), previous = previous(*results)))
        assertEquals("Nix-Raws", chosen.best.properties.alliance)
        assertFalse(chosen.behind)
        val versions = assertNotNull(service.versions(latest(*results), airing(), previous(*results)))
        // 同一档里有最新一集的在前, 还没发的出得再快也在后
        assertEquals("Nix-Raws", VersionRules.pick(chosen, versions, airing = true, mainEpisodes = 3) { if (it.behind) 0L else 5 * hour }.best.properties.alliance)
    }

    @Test
    fun `with nobody on the newest episode yet the groups of the previous one are picked from`() = runTest {
        val results = arrayOf(media("LoliHouse", 2), media("豌豆字幕组", 2))
        val prefs = airing("豌豆字幕组", "LoliHouse")
        val service = service()
        assertNull(service.preferred(latest(*results), prefs))
        val chosen = assertNotNull(service.preferred(latest(*results), prefs, previous = previous(*results)))
        assertEquals("豌豆字幕组", chosen.best.properties.alliance)
        assertTrue(chosen.behind)
        assertEquals(VersionStanding.PREFERRED, chosen.standing)
    }

    @Test
    fun `a group with the newest episode in any form is not behind`() = runTest {
        // LoliHouse 的第 3 集被排除了, 也算发了: 只列一次, 照第 3 集
        val results = arrayOf(media("LoliHouse", 2), media("LoliHouse", 3), media("Nix-Raws", 3))
        val versions = assertNotNull(service().versions(latest(*results), airing(excluded = listOf("LoliHouse")), previous(*results)))
        val loli = versions.single { it.best.properties.alliance == "LoliHouse" }
        assertFalse(loli.behind)
        assertEquals(VersionStanding.EXCLUDED, loli.standing)
        assertEquals(2, versions.size)
    }

    /** 播到第 6 集的一部: 第 [episode] 集的输入 */
    private fun ofSix(episode: Int, results: List<Media>): SelectionInput {
        val episodes = (1..6).map {
            EpisodeCollectionInfo(EpisodeInfo(it, EpisodeType.MainStory, sort = EpisodeSort(it), ep = EpisodeSort(it)), UnifiedCollectionType.WISH)
        }
        val subject = bundle.subjectCollectionInfo.copy(episodes = episodes)
        return SelectionInput(
            bundle.copy(episodeId = episode, subjectCollectionInfo = subject, episodeCollectionInfo = episodes[episode - 1]), results, request(episode),
        )
    }

    @Test
    fun `A217 with every group several episodes behind the newest released one is gone by`() = runTest {
        // 播到第 6 集, 各组最多发到第 4 集; 猎户停在第 2 集
        val results = listOf(media("LoliHouse", 2), media("LoliHouse", 3), media("豌豆字幕组", 3), media("豌豆字幕组", 4), media("猎户", 1), media("猎户", 2))
        val prefs = airing("LoliHouse", "豌豆字幕组")
        val service = service()
        val versions = assertNotNull(service.versions(ofSix(6, results), prefs, ofSix(5, results)))
        assertEquals(mapOf("豌豆字幕组" to 4, "LoliHouse" to 3), versions.associate { it.best.properties.alliance to it.latestEpisode?.number?.toInt() })
        assertTrue(versions.all { it.behind })
        assertEquals("LoliHouse", assertNotNull(service.preferred(ofSix(6, results), prefs, previous = ofSix(5, results))).best.properties.alliance)
    }

    @Test
    fun `A217 only releases nobody can use on the newest episodes do not stop the walk back`() = runTest {
        val results = listOf(media("生肉组", 5), media("生肉组", 6), media("LoliHouse", 3))
        val prefs = airing(excluded = listOf("生肉组"))
        val versions = assertNotNull(service().versions(ofSix(6, results), prefs, ofSix(5, results)))
        assertEquals(
            listOf("LoliHouse" to VersionStanding.PREFERRED, "生肉组" to VersionStanding.EXCLUDED),
            versions.map { it.best.properties.alliance to it.standing },
        )
    }

    @Test
    fun `A217 releases outside the preference on the newest episodes do not stop the walk back`() = runTest {
        // 外语字幕的组每集都最早发, 不满足偏好; 中文字幕的组慢三集
        fun english(episode: Int) = media("SubsPlease", episode).let { it as DefaultMedia }
            .let { it.copy(properties = it.properties.copy(subtitleLanguageIds = listOf("ENG"))) }
        val results = listOf(english(5), english(6), media("LoliHouse", 3))
        val prefs = airing().let { it.copy(default = it.default.copy(showWithoutSubtitle = true, fallbackSubtitleLanguageIds = listOf("CHS"))) }
        val versions = assertNotNull(service().versions(ofSix(6, results), prefs, ofSix(5, results)))
        assertEquals(listOf("LoliHouse"), versions.filter { it.standing == VersionStanding.PREFERRED }.map { it.best.properties.alliance })
        assertEquals(setOf("LoliHouse", "SubsPlease"), versions.mapTo(HashSet()) { it.best.properties.alliance })
    }

    @Test
    fun `A217 a group that stopped is not listed while another follows the broadcast`() = runTest {
        val results = listOf(media("LoliHouse", 5), media("猎户", 3), media("猎户", 2))
        val versions = assertNotNull(service().versions(ofSix(6, results), airing(), ofSix(5, results)))
        assertEquals(listOf("LoliHouse"), versions.map { it.best.properties.alliance })
    }

    @Test
    fun `the usual delay is the median of the latest episodes with early ones counted as on time`() = runTest {
        // 第 1 集晚 30 小时 (只看最近 4 集, 不算); 第 2–5 集晚 2 小时、4 小时、早一天 (先行配信, 按 0)、晚 3 天半 (慢也照算)
        val results = arrayOf(
            media("LoliHouse", 1, publishedTime = airOf(1) + 30 * hour),
            media("LoliHouse", 2, publishedTime = airOf(2) + 2 * hour),
            media("LoliHouse", 3, publishedTime = airOf(3) + 4 * hour),
            media("LoliHouse", 4, publishedTime = airOf(4) - 24 * hour),
            media("LoliHouse", 5, publishedTime = airOf(5) + 84 * hour),
        )
        val version = assertNotNull(service().versions(latest(*results), airing())).single()
        val airMillisOf = { sort: EpisodeSort -> sort.number?.toInt()?.let(::airOf) }
        assertEquals(listOf(2, 4, 0, 84).map { it * hour }, VersionRules.recentLagsOf(version, airMillisOf), "最近 4 集, 旧的在前")
        assertEquals(3 * hour, LookTimes.usualLagOf(VersionRules.recentLagsOf(version, airMillisOf)), "0、2、4、84 小时的中位数")
        // 慢的组: 照实算, 不当成不知道
        val slow = assertNotNull(service().versions(latest(media("猎户", 2, airOf(2) + 80 * hour), media("猎户", 3, airOf(3) + 90 * hour)), airing())).single()
        assertEquals(85 * hour, LookTimes.usualLagOf(VersionRules.recentLagsOf(slow, airMillisOf)))
        // 不知道播出时刻、没有发布时刻的算不出
        assertEquals(emptyList(), VersionRules.recentLagsOf(version) { null })
        assertEquals(emptyList(), VersionRules.recentLagsOf(version.copy(releasedAt = emptyMap()), airMillisOf))
    }

    @Test
    fun `only an airing show with both episodes aired counts the previous one`() {
        val at = airOf(3) + hour
        val episodes = (1..4).map { episode(it, at = at) }
        val (latest, previous) = assertNotNull(input(episodes = episodes).latestAndPrevious(1003))
        assertEquals(1003, latest.episodeId)
        assertEquals(1002, previous.episodeId)
        assertNull(input(episodes = episodes, airing = AiringState.FINISHED).latestAndPrevious(1003))
        assertNull(input(episodes = episodes).latestAndPrevious(1001), "第 1 集前面没有")
        // 平台比电视早两周: 平台上线了的上一集还没在电视播出也算 (同版本列表)
        val early = (1..4).map { episode(it, at = airOf(1) + hour, lead = 14.days) }
        assertEquals(1002, assertNotNull(input(episodes = early).latestAndPrevious(1003)).second.episodeId)
    }
}
