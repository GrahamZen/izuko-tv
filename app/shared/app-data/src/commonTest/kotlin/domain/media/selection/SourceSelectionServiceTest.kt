/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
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
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.LineageResolution
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.selector.DefaultMediaSelector
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.MediaSelectorContext
import me.him188.ani.app.domain.media.selector.MediaSelectorContextFlowProducer
import me.him188.ani.app.domain.media.selector.MediaSelectorSourceTiers
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareLocation
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize.Companion.gigaBytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.assertNull

class SourceSelectionServiceTest {
    private val context = MediaSelectorContext.EmptyForPreview.copy(
        subjectInfo = SubjectInfo.Empty.copy(name = "孤独摇滚", nameCn = "孤独摇滚"),
        episodeInfo = EpisodeInfo(2, EpisodeType.MainStory, sort = EpisodeSort(2), ep = EpisodeSort(2)),
        sourceCategories = mapOf("dmhy" to SourceCategory.BT, "mikan" to SourceCategory.BT, "web" to SourceCategory.WEB),
    )

    /** 选源器的上下文照 [context]; 结果按第 2 集查的 */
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
    private val request = MediaFetchRequest(
        subjectId = "1",
        episodeId = "2",
        subjectNames = listOf("孤独摇滚"),
        episodeSort = EpisodeSort(2),
        episodeName = "",
    )

    private var counter = 0
    private fun media(
        alliance: String,
        episodes: EpisodeRange? = EpisodeRange.single(EpisodeSort(2)),
        resolution: String = "1080P",
        sourceId: String = "dmhy",
        size: Long = 1,
        mediaId: String = "$sourceId-${counter++}",
        title: String = "[$alliance] 孤独摇滚 [$resolution]",
        hash: String? = null,
        kind: MediaSourceKind = MediaSourceKind.BitTorrent,
        languages: List<String> = listOf("CHS", "CHT"),
    ): Media = createTestDefaultMedia(
        mediaId = mediaId,
        mediaSourceId = sourceId,
        originalUrl = "https://example.com/$mediaId",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:${hash ?: mediaId}"),
        originalTitle = title,
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = alliance, resolution = resolution, size = size.gigaBytes, subtitleLanguageIds = languages),
        episodeRange = episodes,
        location = MediaSourceLocation.Online,
        kind = kind,
    )

    /** 同一个字幕组、同分辨率的算一条线索 (BT 记在 dmhy 上, 一个种子里不止一集的是合集); 在线源按线路 */
    private fun lineageOf(media: Media): PlaybackLineage =
        if (media.kind == MediaSourceKind.WEB) {
            WebSourceLineage(media.mediaSourceId, "孤独摇滚", media.properties.alliance)
        } else {
            TorrentLineage(
                mediaSourceId = "dmhy",
                packMediaId = media.mediaId.takeIf { (media.episodeRange?.knownSorts?.count() ?: 1) > 1 },
                alliance = media.properties.alliance,
                resolution = media.properties.resolution,
                subtitleLanguageIds = media.properties.subtitleLanguageIds,
            )
        }

    /** 线索带着是哪个站: 同一个发布在两个站上各成一个版本 */
    private fun bySource(media: Media): PlaybackLineage =
        TorrentLineage(media.mediaSourceId, null, media.properties.alliance, media.properties.resolution, media.properties.subtitleLanguageIds)

    private class Continuation(private val lineage: (Media) -> PlaybackLineage) : EpisodeContinuation {
        override fun owns(media: Media) = true
        override suspend fun lineageOf(media: Media): PlaybackLineage = lineage(media)
        override fun continues(lineage: PlaybackLineage, candidate: Media) = lineage(candidate) == lineage
        override suspend fun resolve(lineage: PlaybackLineage, request: MediaFetchRequest) = LineageResolution.NotFound
    }

    /** 在测试的调度器上算 (在 Dispatchers.Default 上算时 runTest 的虚拟时间会让等上下文的超时马上到) */
    private fun TestScope.service(
        lineage: (Media) -> PlaybackLineage = ::lineageOf,
        context: MediaSelectorContext = this@SourceSelectionServiceTest.context,
    ) = SourceSelectionService(
        contexts = { _, _ -> flowOf(context) },
        continuation = Continuation(lineage),
        sourceNames = { mapOf("web" to "在线站") },
        computeContext = coroutineContext[ContinuationInterceptor]!!,
    )

    private fun input(vararg media: Media) = SelectionInput(bundle, media.toList(), request)

    private fun preferences(
        order: List<SourceCategory> = listOf(SourceCategory.BT),
        default: MediaPreference = MediaPreference.PlatformDefault,
        subject: MediaPreference = MediaPreference.Empty,
    ) = SelectionPreferences(subject, default, MediaSelectorSettings.AllVisible.withKindOrder(order))

    private suspend fun TestScope.versions(
        vararg media: Media,
        preferences: SelectionPreferences = preferences(),
        lineage: (Media) -> PlaybackLineage = ::lineageOf,
    ) =
        assertNotNull(service(lineage).versions(input(*media), preferences))

    // region versions

    @Test
    fun `media of one lineage are one version graded against the preference`() = runTest {
        val good = media("喵萌")
        val goodMirror = media("喵萌", sourceId = "mikan")
        val low = media("低清组", resolution = "480P")
        val excluded = media("不要组")
        val result = versions(low, excluded, good, goodMirror, preferences = preferences(default = MediaPreference.PlatformDefault.copy(excludedAlliancePatterns = listOf("不要组"))))

        // 名字: 字幕组、分辨率、字幕语言
        assertEquals(listOf("喵萌 1080P 简中繁中", "低清组 480P 简中繁中", "不要组 1080P 简中繁中"), result.map { it.name })
        val first = result[0]
        assertEquals(VersionStanding.PREFERRED, first.standing)
        assertEquals(2, first.occurrences)
        assertEquals(SourceCategory.BT, first.category)
        assertNull(first.excludedBy)
        assertEquals(VersionStanding.NOT_PREFERRED, result[1].standing)
        assertEquals(VersionStanding.EXCLUDED, result[2].standing)
        assertEquals(MediaExclusionReason.ExcludedAlliance, result[2].excludedBy)
    }

    @Test
    fun `a category left out of the order does not meet the preference`() = runTest {
        val result = versions(media("喵萌"), preferences = preferences(order = listOf(SourceCategory.WEB)))
        assertEquals(VersionStanding.NOT_PREFERRED, result.single().standing)
    }

    @Test
    fun `a version outside the category order is told apart from one missing only on resolution`() = runTest {
        val good = media("喵萌")
        val low = media("低清组", resolution = "480P")
        val web = media("线路1", sourceId = "web", kind = MediaSourceKind.WEB, title = "孤独摇滚 02")
        val result = versions(good, low, web, preferences = preferences(order = listOf(SourceCategory.BT))).associateBy { it.name }

        val preferred = assertNotNull(result["喵萌 1080P 简中繁中"])
        assertEquals(VersionStanding.PREFERRED, preferred.standing)
        assertEquals(true, preferred.kindListed)
        // 类别在先后里, 只是分辨率对不上
        val missing = assertNotNull(result["低清组 480P 简中繁中"])
        assertEquals(VersionStanding.NOT_PREFERRED, missing.standing)
        assertEquals(true, missing.kindListed)
        // 类别不在先后里
        val outside = assertNotNull(result["在线站 · 线路1"])
        assertEquals(VersionStanding.NOT_PREFERRED, outside.standing)
        assertEquals(false, outside.kindListed)
    }

    @Test
    fun `the categories of the sources are waited for before versions are graded`() = runTest {
        // 刚起来: 上下文里别的都有了, 各源的类别晚一会儿才读出来. 网盘的源照资源的 kind 是在线, 先拿没有类别的上下文判就成了「不在先后里」
        val drive = media("分享", sourceId = "drive", kind = MediaSourceKind.WEB, title = "孤独摇滚 02")
        val lateCategories = flow {
            delay(1.seconds)
            emit(mapOf("dmhy" to SourceCategory.BT, "drive" to SourceCategory.DRIVE))
        }
        val service = SourceSelectionService(
            contexts = { _, _ ->
                MediaSelectorContextFlowProducer(
                    subjectCompleted = flowOf(false),
                    mediaSourcePrecedence = flowOf(listOf("dmhy", "drive")),
                    subjectSeriesInfo = flowOf(SubjectSeriesInfo.Fallback),
                    subjectInfoFlow = flowOf(context.subjectInfo!!),
                    episodeInfoFlow = flowOf(context.episodeInfo!!),
                    mediaSourceTiersFlow = flowOf(MediaSelectorSourceTiers.Empty),
                    sourceCategories = lateCategories,
                ).flow
            },
            continuation = Continuation { DriveShareLineage(it.mediaSourceId, "孤独摇滚", DriveShareLocation("s", "", "分享", "孤独摇滚", listOf("孤独摇滚"))) },
            sourceNames = { mapOf("drive" to "网盘分享") },
            computeContext = coroutineContext[ContinuationInterceptor]!!,
        )
        val version = assertNotNull(service.versions(input(drive), preferences(order = listOf(SourceCategory.DRIVE)))).single()
        assertEquals(SourceCategory.DRIVE, version.category)
        assertEquals(true, version.kindListed)
        assertEquals(VersionStanding.PREFERRED, version.standing)
    }

    @Test
    fun `with no category order every version is listed`() = runTest {
        val web = media("线路1", sourceId = "web", kind = MediaSourceKind.WEB, title = "孤独摇滚 02")
        val result = versions(media("喵萌"), web, preferences = preferences(order = emptyList()))
        assertEquals(listOf(true, true), result.map { it.kindListed })
    }

    @Test
    fun `other episodes only tell how far a lineage has got`() = runTest {
        val ep2 = media("喵萌")
        val ep3 = media("喵萌", episodes = EpisodeRange.single(EpisodeSort(3)))
        val version = versions(ep2, ep3).single()
        assertEquals(listOf(ep2), version.media)
        assertEquals(EpisodeSort(3), version.latestEpisode)
    }

    @Test
    fun `a pack is sized per episode`() = runTest {
        val pack = versions(media("合集组", episodes = EpisodeRange.range(1, 12), size = 12)).single()
        assertEquals(true, pack.batch)
        assertEquals(1L.gigaBytes.inBytes, pack.episodeSizeBytes)
        val single = versions(media("单集组", size = 2)).single()
        assertEquals(false, single.batch)
        assertEquals(2L.gigaBytes.inBytes, single.episodeSizeBytes)
    }

    @Test
    fun `one torrent listed by two sites is one version kept as the site listed first`() = runTest {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        // 两个站认出的字幕组不一样, 标题也不一样, 种子是同一个 (一个写小写一个写大写)
        val onMikan = media("7³ACG", sourceId = "mikan", title = "[7³ACG] 孤独摇滚 S01 | 01-13 [简繁字幕]", hash = hash)
        val onDmhy = media("简繁字幕", sourceId = "dmhy", title = "[7³ACG] 孤独摇滚 S01 01-13 [简繁字幕] BDrip", hash = hash.uppercase())
        val merged = versions(onMikan, onDmhy, lineage = ::bySource).single()
        assertEquals(2, merged.occurrences)
        assertEquals(setOf(onMikan.mediaId, onDmhy.mediaId), merged.media.map { it.mediaId }.toSet())
        // 键、名字取先列出的那一个
        val first = versions(onMikan, lineage = ::bySource).single()
        val second = versions(onDmhy, lineage = ::bySource).single()
        assertEquals(first.key, mergeSameReleases(listOf(first, second)).single().key)
        assertEquals(second.name, mergeSameReleases(listOf(second, first)).single().name)
    }

    @Test
    fun `releases without a torrent hash are one version only when their titles match`() = runTest {
        val onMikan = media("喵萌", sourceId = "mikan", title = "[喵萌奶茶屋] 孤独摇滚 - 02 [1080p]")
        val onDmhy = media("喵萌", sourceId = "dmhy", title = "【喵萌奶茶屋】孤独摇滚 - 02 [1080P]")
        assertEquals(1, versions(onMikan, onDmhy, lineage = ::bySource).size)
        val other = media("喵萌", sourceId = "dmhy", title = "[喵萌奶茶屋] 孤独摇滚 - 02 [720p]")
        assertEquals(2, versions(onMikan, other, lineage = ::bySource).size)
    }

    @Test
    fun `a volume without episode numbers is an excluded version`() = runTest {
        // 标题解析认不出几集 (见 isVolumeTitle)
        val volume = media("组", episodes = null, title = "[组] 孤独摇滚 Vol.3 [BDRip 1080P]")
        val version = versions(volume).single()
        assertEquals(VersionStanding.EXCLUDED, version.standing)
        assertEquals(MediaExclusionReason.UnknownVolumeEpisodes, version.excludedBy)
    }

    @Test
    fun `a version excluded as a whole tells the reason closest to usable`() = runTest {
        // 动漫花园上 jibaketa 的芙莉莲: 第二季的单集与第一季的 BD 分卷是同一条线索 (字幕组、分辨率、字幕语言相同)
        val frieren = context.copy(
            subjectInfo = SubjectInfo.Empty.copy(nameCn = "葬送的芙莉莲", name = "葬送のフリーレン", aliases = listOf("Sousou no Frieren", "葬送的芙莉蓮")),
            episodeInfo = EpisodeInfo(1, EpisodeType.MainStory, sort = EpisodeSort(1), ep = EpisodeSort(1)),
            subjectFinished = true,
        )
        val parser = RawTitleParser.getDefault()
        fun jibaketa(title: String) = media("jibaketa合成", episodes = parser.parse(title).episodeRange, title = title, languages = listOf("CHT", "JPN"))
        val secondSeason = jibaketa("[jibaketa合成][代理商粤语]葬送的芙莉莲 第二季 / Sousou no Frieren 2nd Season - 01 [粤日双语+内封繁体中文字幕] (WEB 1920x1080 AVC AACx2 SRT)")
        val volume = jibaketa("[jibaketa合成&壓制][代理商粵語]葬送的芙莉蓮 / Sousou no Frieren - Vol.7 END [粵日雙語+內封繁體中文字幕](BD 1920x1080 x264 AACx2)")
        val version = assertNotNull(
            service(context = frieren).versions(
                input(secondSeason, volume),
                SelectionPreferences(MediaPreference.Empty, MediaPreference.PlatformDefault, MediaSelectorSettings.Default),
            ),
        ).single()
        assertEquals(VersionStanding.EXCLUDED, version.standing)
        // 排在前面的第二季单集不算: 分卷可能就有第 1 集, 写它
        assertEquals(MediaExclusionReason.UnknownVolumeEpisodes, version.excludedBy)
        assertEquals(volume, version.best)
    }

    @Test
    fun `web versions are named by their source and channel`() = runTest {
        val web = media("线路1", sourceId = "web", kind = MediaSourceKind.WEB, title = "孤独摇滚 02")
        assertEquals("在线站 · 线路1", versions(web, preferences = preferences(order = listOf(SourceCategory.WEB))).single().name)
    }

    @Test
    fun `drive versions in one share are named by their own release`() {
        val site = "黑暗召唤师在地下恋爱中 (2026) 1080P 更新至5集"
        // 发布名在文件夹名或文件名开头的方括号里, 分享的剧名补在后面
        assertEquals("Kirara Fantasia · $site", driveNameOf("$site / [Kirara Fantasia] 黑暗召唤师在地下恋爱中 / 05.mkv", site, "[Kirara Fantasia] 黑暗召唤师在地下恋爱中"))
        assertEquals("LoliHouse · $site", driveNameOf("$site / 黑暗召唤师 / [LoliHouse] 黑暗召唤师在地下恋爱中 - 05 [WebRip 1080p].mkv", site, "黑暗召唤师"))
        // 认不出发布名: 用所在文件夹的名字
        assertEquals("S1 · $site", driveNameOf("$site / S1 / 05.mkv", site, "S1"))
        assertEquals(site, driveNameOf("$site / 05.mkv", site, null))
        // 方括号里只是集数、分辨率、月份的不算
        assertEquals("", driveReleaseNameOf("[05][1080P] 番.mkv"))
        assertEquals("", driveReleaseNameOf("【10月新番】番 / 05.mkv"))
    }

    @Test
    fun `a bracket naming where the files are kept is not a release`() {
        // 分享标题开头写着存在哪个网盘: 用文件夹的名字
        val title = "[某某网盘]葬送的芙莉莲： / S01 / 01.mp4"
        assertEquals("", driveReleaseNameOf(title))
        assertEquals("S01 · [某某网盘]葬送的芙莉莲：", driveNameOf(title, "[某某网盘]葬送的芙莉莲：", "S01"))
        assertEquals("", driveReleaseNameOf("【某某網盤】番 / 01.mp4"))
        assertEquals("", driveReleaseNameOf("[某某云盘] 番 / 01.mp4"))
        assertEquals("", driveReleaseNameOf("[某某雲端硬碟] 番 / 01.mp4"))
    }

    @Test
    fun `a bracket followed by a colon is a field label not a release`() {
        // 盘搜上孤独摇滚的两个分享 (分享标题 / 文件夹 / 文件名)
        val labelled = "【标题】：孤独摇滚！ (2022) 1080P 全集 中字内嵌字幕 / 孤独摇滚！ (2022) 1080P / Bocchi.the.Rock!.S01E01.2022.1080p.BluRay.x265.10bit.FLAC.2.0-ZeroTV.mkv"
        assertEquals("", driveReleaseNameOf(labelled))
        assertEquals(
            "孤独摇滚！ (2022) 1080P · 【标题】：孤独摇滚！ (2022) 1080P 全集 中字内嵌字幕",
            driveNameOf(labelled, "【标题】：孤独摇滚！ (2022) 1080P 全集 中字内嵌字幕", "孤独摇滚！ (2022) 1080P"),
        )
        // 文件名开头的方括号是发布名, 分享标题里的栏目名不挡它
        val nekomoe = "【标题】：孤独摇滚！(2022) 1080P 日语中字 全12集 / 2022孤独摇滚！ ぼっち・ざ・ろっく! / [Nekomoe kissaten][Bocchi the Rock!][01][1080p][CHS].mp4"
        assertEquals("Nekomoe kissaten", driveReleaseNameOf(nekomoe))
    }

    // endregion

    // region preferred / best

    @Test
    fun `preferred picks a version only by the preference and skips excluded ones`() = runTest {
        val good = media("喵萌")
        val alsoGood = media("桜都")
        val low = media("低清组", resolution = "480P")
        val service = service()
        val all = input(low, good, alsoGood)
        val picked = assertNotNull(service.preferred(all, preferences()))
        assertEquals(VersionStanding.PREFERRED, picked.standing)
        // 排除那个版本 (换版本), 再排除剩下那条资源 (下不成): 只剩偏好外的, 没有
        val other = assertNotNull(service.preferred(all, preferences(), excludedKeys = setOf(picked.key)))
        assertEquals(setOf(good, alsoGood), setOf(picked.best, other.best))
        assertNull(service.preferred(all, preferences(), excludedKeys = setOf(picked.key), excludedMediaIds = setOf(other.best.mediaId)))
    }

    @Test
    fun `with nothing meeting the preference preferred is null but best still picks what playback picks`() = runTest {
        // 分辨率都不在偏好的那几档里
        val low = media("低清组", resolution = "480P")
        val lower = media("更低组", resolution = "360P")
        val prefs = preferences()
        val service = service()
        assertNull(service.preferred(input(low, lower), prefs))
        val best = assertNotNull(service.best(input(low, lower), prefs))

        // 播放的选源器在同样的输入上自动选的那一条
        val playback = DefaultMediaSelector(
            flowOf(context),
            flowOf(listOf(low, lower)),
            savedUserPreference = flowOf(prefs.subject),
            savedDefaultPreference = flowOf(prefs.default),
            mediaSelectorSettings = flowOf(prefs.settings),
            flowCoroutineContext = coroutineContext[ContinuationInterceptor]!!,
            enableCaching = false,
        )
        assertEquals(playback.trySelectDefault(), best)
        assertNull(service.best(input(low, lower), prefs, excludedMediaIds = setOf(low.mediaId, lower.mediaId)))
    }

    @Test
    fun `the playback set and the finished set pick from the same results differently`() = runTest {
        val web = media("线路1", sourceId = "web", kind = MediaSourceKind.WEB, title = "孤独摇滚 02")
        val bt = media("喵萌")
        val service = service()
        // 播放的: 在线在前, 这部作品播放时手选过在线的那个源
        val playback = preferences(order = listOf(SourceCategory.WEB, SourceCategory.BT), subject = MediaPreference.Empty.copy(mediaSourceId = "web"))
        assertEquals(web, service.best(input(web, bt), playback))
        assertEquals(SourceCategory.WEB, service.preferred(input(web, bt), playback)?.category)
        // 已完结那一套: BT 在前
        val finished = preferences(order = listOf(SourceCategory.BT, SourceCategory.DRIVE, SourceCategory.WEB))
        assertEquals(bt, service.best(input(web, bt), finished))
        assertEquals(SourceCategory.BT, service.preferred(input(web, bt), finished)?.category)
    }

    // endregion

    // region lineage

    @Test
    fun `on a lineage only its media of this episode are given`() = runTest {
        val good = media("喵萌")
        val ep3 = media("喵萌", episodes = EpisodeRange.single(EpisodeSort(3)))
        val other = media("桜都")
        val service = service()
        val lineage = lineageOf(good)
        assertEquals(good, service.onLineage(input(other, ep3, good), preferences(), lineage))
        assertNull(service.onLineage(input(other, ep3, good), preferences(), lineage, excludedMediaIds = setOf(good.mediaId)))
        // 同一条在两个站上: 记线索的站优先
        val mirror = media("喵萌", sourceId = "mikan")
        assertEquals(good, service.onLineage(input(mirror, good), preferences(), lineage))
    }

    @Test
    fun `on a lineage the selectors exclusions are kept unless asked to ignore them`() = runTest {
        val excluded = media("不要组")
        val ep3 = media("不要组", episodes = EpisodeRange.single(EpisodeSort(3)))
        val prefs = preferences(default = MediaPreference.PlatformDefault.copy(excludedAlliancePatterns = listOf("不要组")))
        val service = service()
        val lineage = lineageOf(excluded)
        assertNull(service.onLineage(input(excluded, ep3), prefs, lineage))
        // 用户从「已排除」里指定的版本: 只认是这一集、在这条线索上
        assertEquals(excluded, service.onLineageUnfiltered(input(ep3, excluded), lineage))
        assertNull(service.onLineageUnfiltered(input(ep3, excluded), lineage, excludedMediaIds = setOf(excluded.mediaId)))
    }

    // endregion
}
