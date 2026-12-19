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
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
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
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.selection.PreferenceRank
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.MediaSelectorContext
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.schedule.downloadPreferenceOf
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize.Companion.gigaBytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours

/**
 * 订阅定下哪个版本 (选源服务只按偏好挑一个, 再照附加规则 [VersionRules.pick]), 照字幕组偏好的各种写法、连载中 / 已完结、那一类下载 / 只看更新.
 * 连载中的用播放的那一套, 下不下载不改它 (下不下载只管定下以后下不下, 见 JudgeTest); 已完结的照那一类下不下载定类别先后.
 *
 * 第 2 集四个 BT 版本, 都是 1080P: 喵萌奶茶屋 (简中日语) 播出就出, 北宇治字幕组晚 1 小时, LoliHouse 晚 2 小时, 豌豆字幕组晚 4 小时 (都简中).
 */
class VersionPickTest {
    private val context = MediaSelectorContext.EmptyForPreview.copy(
        subjectInfo = SubjectInfo.Empty.copy(name = "孤独摇滚", nameCn = "孤独摇滚"),
        episodeInfo = EpisodeInfo(2, EpisodeType.MainStory, sort = EpisodeSort(2), ep = EpisodeSort(2)),
        sourceCategories = mapOf("dmhy" to SourceCategory.BT, "web" to SourceCategory.WEB),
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
    private val request = MediaFetchRequest(subjectId = "1", episodeId = "2", subjectNames = listOf("孤独摇滚"), episodeSort = EpisodeSort(2), episodeName = "")

    /** 播放的选源设置: 类别先后在线、BT、网盘 */
    private val playbackSettings = MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.WEB, SourceCategory.BT, SourceCategory.DRIVE))

    /** 字幕组 → 平常晚几小时 */
    private val lagHours = mapOf("喵萌奶茶屋" to 0, "北宇治字幕组" to 1, "LoliHouse" to 2, "豌豆字幕组" to 4)

    private var counter = 0
    private fun media(
        alliance: String,
        languages: List<String> = listOf("CHS"),
        resolution: String = "1080P",
        episodes: EpisodeRange = EpisodeRange.single(EpisodeSort(2)),
        sourceId: String = "dmhy",
        kind: MediaSourceKind = MediaSourceKind.BitTorrent,
        title: String = "[$alliance] 孤独摇滚 [$resolution]",
    ): Media {
        val id = "$sourceId-${counter++}"
        return createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = sourceId,
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
            originalTitle = title,
            publishedTime = 0,
            properties = createTestMediaProperties(alliance = alliance, resolution = resolution, size = 1.gigaBytes, subtitleLanguageIds = languages),
            episodeRange = episodes,
            location = MediaSourceLocation.Online,
            kind = kind,
        )
    }

    private fun episode2() = arrayOf(
        media("喵萌奶茶屋", languages = listOf("CHS", "JPN")),
        media("北宇治字幕组"),
        media("LoliHouse"),
        media("豌豆字幕组"),
    )

    /** 同一个字幕组、分辨率、字幕语言的算一条线索; 在线源按线路 */
    private object Continuation : EpisodeContinuation {
        private fun lineageFor(media: Media): PlaybackLineage =
            if (media.kind == MediaSourceKind.WEB) {
                WebSourceLineage(media.mediaSourceId, "孤独摇滚", media.properties.alliance)
            } else {
                TorrentLineage(media.mediaSourceId, null, media.properties.alliance, media.properties.resolution, media.properties.subtitleLanguageIds)
            }

        override fun owns(media: Media) = true
        override suspend fun lineageOf(media: Media): PlaybackLineage = lineageFor(media)
        override fun continues(lineage: PlaybackLineage, candidate: Media) = lineageFor(candidate) == lineage
        override suspend fun resolve(lineage: PlaybackLineage, request: MediaFetchRequest) = LineageResolution.NotFound
    }

    /** 播放那一套: 设置里的偏好, 字幕组那一列写 [groups] */
    private fun playback(vararg groups: String) = SelectionPreferences(
        subject = MediaPreference.Empty,
        default = MediaPreference.PlatformDefault.copy(alliancePatterns = groups.toList().ifEmpty { null }),
        settings = playbackSettings,
    )

    /** 下载那一套 (没改过: 同播放那套, 类别先后 BT、网盘、在线) */
    private fun download(vararg groups: String): SelectionPreferences {
        val set = downloadPreferenceOf(null, MediaPreference.PlatformDefault.copy(alliancePatterns = groups.toList().ifEmpty { null }), playbackSettings)
        return SelectionPreferences(MediaPreference.Empty, set.preference, set.settings)
    }

    /**
     * 订阅照 [preferences] 定下的版本的字幕组 (在线的是线路): 连载中 [airing] 照 [lagHours] 比出得快, 已完结的比集数; 这部作品在看的那一路
     * [followed] (播放线索, 没有为 null) 在一样好的里就挑它.
     * 顺带核对: 选源服务只按偏好挑中的, 在同类别、偏好内的版本里档最小 (档的算法与选源器的先后对得上).
     */
    private suspend fun TestScope.picked(
        preferences: SelectionPreferences,
        vararg media: Media,
        airing: Boolean = true,
        context: MediaSelectorContext = this@VersionPickTest.context,
        request: MediaFetchRequest = this@VersionPickTest.request,
        followed: PlaybackLineage? = null,
    ): String {
        val service = service(context)
        val input = SelectionInput(bundle, media.toList(), request)
        val versions = assertNotNull(service.versions(input, preferences))
        val chosen = assertNotNull(service.preferred(input, preferences))
        val ranks = versions.filter { it.standing == VersionStanding.PREFERRED && it.category == chosen.category }.map { assertNotNull(it.preferenceRank) }
        assertEquals(ranks.minWith(RANK_ORDER), chosen.preferenceRank)
        val hour = 1.hours.inWholeMilliseconds
        val watched = followed?.let { service.versionOn(versions, it) }
        return VersionRules.pick(chosen, versions, airing, mainEpisodes = 12, watched) { v -> lagHours[v.best.properties.alliance]?.let { it * hour } }.best.properties.alliance
    }

    private fun TestScope.service(context: MediaSelectorContext = this@VersionPickTest.context) = SourceSelectionService(
        contexts = { _, _ -> flowOf(context) },
        continuation = Continuation,
        sourceNames = { emptyMap() },
        computeContext = coroutineContext[ContinuationInterceptor]!!,
    )

    @Test
    fun `with no subtitle group set the fastest version is picked`() = runTest {
        assertEquals("喵萌奶茶屋", picked(playback(), *episode2()))
    }

    @Test
    fun `one subtitle group set is picked however slow it is`() = runTest {
        assertEquals("豌豆字幕组", picked(playback("豌豆字幕组"), *episode2()))
        assertEquals("北宇治字幕组", picked(playback("北宇治字幕组"), *episode2()))
    }

    @Test
    fun `a set group missing this episode leaves the others tied and the fastest is picked`() = runTest {
        assertEquals("喵萌奶茶屋", picked(playback("ANi"), *episode2()))
    }

    @Test
    fun `several subtitle groups go by their order and the first one present wins`() = runTest {
        assertEquals("豌豆字幕组", picked(playback("豌豆字幕组", "北宇治字幕组", "LoliHouse", "喵萌奶茶屋"), *episode2()))
        assertEquals("北宇治字幕组", picked(playback("ANi", "北宇治字幕组", "豌豆字幕组"), *episode2()))
        assertEquals("LoliHouse", picked(playback("LoliHouse", "喵萌奶茶屋"), *episode2()))
    }

    @Test
    fun `groups matched by one pattern are one tier and the faster of them is picked`() = runTest {
        // 「字幕组」对上北宇治与豌豆: 同一档里北宇治快; 喵萌更快但对不上, 在最后一档
        assertEquals("北宇治字幕组", picked(playback("字幕组"), *episode2()))
    }

    @Test
    fun `a group writing the episode number within the season is not taken as behind`() = runTest {
        // 第二季第 2 集 (这部作品的第 14 集): LoliHouse 写季内集号 02, 豌豆写 14; 一条规则对上两个, 同一档里 LoliHouse 出得快
        val context = context.copy(episodeInfo = EpisodeInfo(2, EpisodeType.MainStory, sort = EpisodeSort(14), ep = EpisodeSort(2)))
        val request = request.copy(episodeSort = EpisodeSort(14), episodeEp = EpisodeSort(2))
        val works = arrayOf(media("LoliHouse"), media("豌豆字幕组", episodes = EpisodeRange.single(EpisodeSort(14))))
        val versions = assertNotNull(service(context).versions(SelectionInput(bundle, works.toList(), request), playback()))
        assertEquals(setOf(EpisodeSort(14)), versions.mapNotNull { it.latestEpisode }.toSet())
        assertEquals("LoliHouse", picked(playback("LoliHouse|豌豆字幕组"), *works, context = context, request = request))
    }

    /** [media] 那一路的播放线索 (同 [Continuation] 认的) */
    private fun lineageOf(media: Media): PlaybackLineage =
        TorrentLineage(media.mediaSourceId, null, media.properties.alliance, media.properties.resolution, media.properties.subtitleLanguageIds)

    @Test
    fun `the line already being watched is picked among equally good ones`() = runTest {
        // 没设字幕组, 四个一样好: 平常出得快的是喵萌, 这部作品在看豌豆 (播放线索) 就挑豌豆
        assertEquals("豌豆字幕组", picked(playback(), *episode2(), followed = lineageOf(episode2()[3])))
        // 「字幕组」对上北宇治与豌豆是同一档: 在看的豌豆比北宇治慢也挑它
        assertEquals("豌豆字幕组", picked(playback("字幕组"), *episode2(), followed = lineageOf(episode2()[3])))
    }

    @Test
    fun `a watched line outside the best tier is not given way to`() = runTest {
        // 字幕组那一列北宇治在前: 在看的豌豆低一档, 照常挑北宇治
        assertEquals("北宇治字幕组", picked(playback("北宇治字幕组", "豌豆字幕组"), *episode2(), followed = lineageOf(episode2()[3])))
        // 下载那套 BT 在前: 在看的是在线那一路, 类别排在后面, 照常挑 BT
        val web = media("线路1", sourceId = "web", kind = MediaSourceKind.WEB, title = "孤独摇滚 02")
        val watchingWeb = WebSourceLineage("web", "孤独摇滚", "线路1")
        assertEquals("豌豆字幕组", picked(download("豌豆字幕组"), web, media("豌豆字幕组"), airing = false, followed = watchingWeb))
        assertEquals("线路1", picked(playback("豌豆字幕组"), web, media("豌豆字幕组"), airing = false, followed = watchingWeb))
    }

    @Test
    fun `a faster version in a later subtitle language or a lower resolution is not picked`() = runTest {
        // 字幕语言先简中后繁中: 繁中的出得再快也在后一档
        assertEquals("豌豆字幕组", picked(playback(), media("繁中组", languages = listOf("CHT")), media("豌豆字幕组")))
        // 分辨率先 2160P: 1080P 的出得再快也在后一档
        assertEquals("豌豆字幕组", picked(playback(), media("喵萌奶茶屋"), media("豌豆字幕组", resolution = "2160P")))
    }

    @Test
    fun `a finished work goes by the group order before the episode count`() = runTest {
        // 喵萌有 1 到 12 集的合集, 豌豆只有这一集; 两套都一样
        fun works() = arrayOf(media("喵萌奶茶屋", episodes = EpisodeRange.range(1, 12)), media("豌豆字幕组"))
        for ((name, set) in listOf("download" to ::download, "playback" to ::playback)) {
            assertEquals("喵萌奶茶屋", picked(set(arrayOf()), *works(), airing = false), name)
            assertEquals("豌豆字幕组", picked(set(arrayOf("豌豆字幕组")), *works(), airing = false), name)
        }
    }

    @Test
    fun `the download set picks BT before web and the playback set picks web first`() = runTest {
        fun works() = arrayOf(media("线路1", sourceId = "web", kind = MediaSourceKind.WEB, title = "孤独摇滚 02"), media("豌豆字幕组"), media("喵萌奶茶屋"))
        // 下载那套: 类别先后 BT、网盘、在线; 字幕组照那一列
        assertEquals("豌豆字幕组", picked(download("豌豆字幕组"), *works(), airing = false))
        // 播放那套: 在线在前; 类别比字幕组先
        assertEquals("线路1", picked(playback("豌豆字幕组"), *works(), airing = false))
    }

    private companion object {
        val RANK_ORDER = compareBy<PreferenceRank>({ it.resolution }, { it.language }, { it.alliance })
    }
}
