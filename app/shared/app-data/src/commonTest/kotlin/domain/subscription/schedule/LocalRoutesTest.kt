/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.TestMediaCache
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.LineageResolution
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.testMetadata
import me.him188.ani.app.domain.media.query.QueryCenterFixture
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selector.MediaSelectorContext
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.facts.EpisodeQueryInput
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A198 本机那一路 ([LocalRoutes], 整部版本列表「自动」下面那一行): 本机已有的剧集来自的那一路; 来自几路时集数最多的, 一样多时照偏好的先后.
 */
class LocalRoutesTest {
    private val context = MediaSelectorContext.EmptyForPreview.copy(
        subjectInfo = SubjectInfo.Empty.copy(name = "孤独摇滚", nameCn = "孤独摇滚"),
        episodeInfo = EpisodeInfo(1002, EpisodeType.MainStory, sort = EpisodeSort(2), ep = EpisodeSort(2)),
        sourceCategories = mapOf("dmhy" to SourceCategory.BT),
    )

    private val bundle = TestSubjectCollections.first().let { subject ->
        SubjectEpisodeInfoBundle(
            subjectId = 1,
            episodeId = 1002,
            subjectCollectionInfo = subject,
            episodeCollectionInfo = subject.episodes.first(),
            seriesInfo = SubjectSeriesInfo.Fallback,
            subjectCompleted = false,
        )
    }

    private class Continuation : EpisodeContinuation {
        override fun owns(media: Media) = true
        override suspend fun lineageOf(media: Media): PlaybackLineage =
            TorrentLineage(media.mediaSourceId, null, media.properties.alliance, media.properties.resolution, media.properties.subtitleLanguageIds)

        override fun continues(lineage: PlaybackLineage, candidate: Media) = false
        override suspend fun resolve(lineage: PlaybackLineage, request: MediaFetchRequest) = LineageResolution.NotFound
    }

    private var counter = 0

    /** 第 [episode] 集 [alliance] 那一路的一份 (第 [subjectId] 部) */
    private fun copy(
        alliance: String, episode: Int, subjectId: Int = 1, site: String = "dmhy", resolution: String = "1080P",
        sort: EpisodeSort = EpisodeSort(episode),
    ): TestMediaCache {
        val id = "dmhy-${counter++}"
        val media = createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = site,
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
            originalTitle = "[$alliance] 孤独摇滚 - 0$episode [$resolution]",
            publishedTime = 0,
            properties = createTestMediaProperties(alliance = alliance, resolution = resolution, subtitleLanguageIds = listOf("CHS")),
            episodeRange = EpisodeRange.single(EpisodeSort(episode)),
            location = MediaSourceLocation.Online,
            kind = MediaSourceKind.BitTorrent,
        )
        val metadata = testMetadata(episodeId = 1000 + episode, subjectId = subjectId).copy(episodeSort = sort, episodeEp = sort)
        return TestMediaCache(CachedMedia(media, "local", ResourceLocation.LocalFile("/cache/$id")), metadata)
            .apply { state.value = MediaCacheState.COMPLETED }
    }

    /** 偏好 [alliance] 这个字幕组的那一套 (为 null 时不挑字幕组) */
    private fun preferences(alliance: String? = null) = SelectionPreferences(
        MediaPreference.Empty.copy(alliance = alliance),
        MediaPreference.PlatformDefault,
        MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.BT)),
    )

    /** 读这一集的资料读了几回 (集数一样多、交选源服务排时读) */
    private var episodeReads = 0

    private fun TestScope.routes(
        prefs: SelectionPreferences,
        readable: Boolean = true,
        stored: Flow<List<MediaCache>> = emptyFlow(),
        changes: MutableStateFlow<SelectionPreferences>? = null,
    ): LocalRoutes {
        val service = SourceSelectionService(
            contexts = { _, _ -> flowOf(context) },
            continuation = Continuation(),
            sourceNames = { emptyMap() },
            computeContext = coroutineContext[ContinuationInterceptor]!!,
        )
        return LocalRoutes(
            copies = stored,
            preferenceChanges = changes?.map { } ?: emptyFlow(),
            selection = service,
            preferences = { changes?.value ?: prefs },
            episode = { _, _ -> episodeReads++; EpisodeQueryInput(bundle, QueryCenterFixture.request(1, 2)).takeIf { readable } },
            scope = backgroundScope,
        )
    }

    private fun LocalRoute.alliance(): String? = (version.lineage as TorrentLineage).alliance

    @Test
    fun `A198 the local route of a subject is the route most of its episodes here come from`() = runTest {
        val routes = routes(preferences(alliance = "桜都")).routesOf(
            listOf(copy("桜都", 3), copy("喵萌", 1), copy("喵萌", 2), copy("北宇治", 1, subjectId = 2)),
        )
        val first = routes.getValue(1)
        // 集数多的那一路, 不管偏好要的是桜都
        assertEquals("喵萌", first.alliance())
        assertEquals(setOf(1001, 1002), first.episodeIds)
        assertEquals(setOf(setOf(1001, 1002), setOf(1003)), first.routes.mapTo(HashSet()) { it.episodeIds })
        assertEquals("北宇治", routes.getValue(2).alliance())
        assertNull(routes[3], "本机没有这部的剧集")
    }

    @Test
    fun `A198 only main episodes determine the local route`() = runTest {
        val routes = routes(preferences(alliance = "桜都"))
        val extras = listOf(
            copy("桜都", 2, sort = EpisodeSort(1, EpisodeType.SP)),
            copy("桜都", 3, sort = EpisodeSort(1, EpisodeType.OP)),
        )
        assertNull(routes.routesOf(extras)[1])
        val route = routes.routesOf(extras + copy("喵萌", 1)).getValue(1)
        assertEquals("喵萌", route.alliance())
        assertEquals(setOf(1001), route.episodeIds)
    }

    @Test
    fun `A198 routes with as many episodes here go by the preference`() = runTest {
        val copies = listOf(copy("喵萌", 1), copy("桜都", 2))
        assertEquals("桜都", routes(preferences(alliance = "桜都")).routesOf(copies).getValue(1).alliance())
        assertEquals("喵萌", routes(preferences(alliance = "喵萌")).routesOf(copies).getValue(1).alliance())
    }

    @Test
    fun `A198 routes with as many episodes here go by the version key when the episode cannot be read`() = runTest {
        val routes = routes(preferences(), readable = false)
        val sakura = routes.routesOf(listOf(copy("桜都", 2))).getValue(1).version.key
        val meow = routes.routesOf(listOf(copy("喵萌", 1))).getValue(1).version.key
        val tied = routes.routesOf(listOf(copy("桜都", 2), copy("喵萌", 1))).getValue(1).version.key
        // 同一类的照版本键排, 跟本机的各份怎么列无关
        assertEquals(minOf(sakura, meow), tied)
        assertEquals(tied, routes.routesOf(listOf(copy("喵萌", 1), copy("桜都", 2))).getValue(1).version.key)
    }

    @Test
    fun `A198 a subject whose copies here did not change keeps its route without working it out again`() = runTest {
        val routes = routes(preferences(alliance = "桜都"))
        val copies = listOf(copy("喵萌", 1), copy("桜都", 2))
        val first = routes.routesOf(copies).getValue(1)
        assertEquals(1, episodeReads)
        // 别的作品多了一份: 这一部不重算
        assertEquals(first, routes.routesOf(copies + copy("北宇治", 1, subjectId = 2)).getValue(1))
        assertEquals(1, episodeReads)
        // 对照: 这一部多了一份, 重算
        routes.routesOf(copies + copy("北宇治", 3))
        assertEquals(2, episodeReads)
    }

    @Test
    fun `A198 the same BT route counts distinct episodes across sites`() = runTest {
        val split = listOf(copy("桜都", 1), copy("桜都", 2, site = "mikan"), copy("桜都", 3, site = "mikan"))
        val other = listOf(copy("喵萌", 4), copy("喵萌", 5), copy("喵萌", 4, site = "mikan"))
        val route = routes(preferences("喵萌")).routesOf(other + split).getValue(1)
        assertEquals("桜都", route.alliance())
        assertEquals(setOf(1001, 1002, 1003), route.episodeIds)
        // 各路各有哪几集都给 (A206 认本机下好的是不是别的版本的): 换了站的同一组也认, 别的分辨率、没有的组没有
        val sakura = route.version.lineage as TorrentLineage
        assertEquals(setOf(1001, 1002, 1003), route.routes.episodesOf(sakura.copy(mediaSourceId = "elsewhere")))
        assertEquals(setOf(1004, 1005), route.routes.episodesOf(sakura.copy(alliance = "喵萌")))
        assertEquals(emptySet(), route.routes.episodesOf(sakura.copy(resolution = "720P")))
    }

    @Test
    fun `A198 tied routes use the preferred resolution and follow changes without a file event`() = runTest {
        val copies = listOf(copy("桜都", 1, resolution = "720P"), copy("喵萌", 2))
        fun order(first: String, second: String) = preferences().copy(
            default = MediaPreference.PlatformDefault.copy(fallbackResolutions = listOf(first, second)),
        )
        val prefs = MutableStateFlow(order("1080P", "720P"))
        val routes = routes(prefs.value, stored = flowOf(copies), changes = prefs)
        assertEquals("喵萌", routes.routes.first { 1 in it }.getValue(1).alliance())
        prefs.value = order("720P", "1080P")
        assertEquals("桜都", routes.routes.first { it[1]?.rankedFor == prefs.value }.getValue(1).alliance())
    }

    @Test
    fun `A198 only complete copies count and finishing changes the route without a list event`() = runTest {
        val one = copy("喵萌", 1)
        val two = copy("桜都", 2).apply { state.value = MediaCacheState.FAILED }
        val three = copy("桜都", 3).apply { state.value = MediaCacheState.IN_PROGRESS }
        val here = routes(preferences("喵萌"), stored = flowOf(listOf(one, two, three))).routes
        assertEquals("喵萌", here.first { 1 in it }.getValue(1).alliance())
        two.state.value = MediaCacheState.COMPLETED
        three.state.value = MediaCacheState.COMPLETED
        assertEquals(setOf(1002, 1003), here.first { it[1]?.alliance() == "桜都" }.getValue(1).episodeIds)
        two.state.value = MediaCacheState.PAUSED
        assertEquals("喵萌", here.first { it[1]?.alliance() == "喵萌" }.getValue(1).alliance())
    }
}
