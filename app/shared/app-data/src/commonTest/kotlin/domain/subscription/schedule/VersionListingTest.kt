/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.repository.subject.CollectionFetchedAt
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.data.models.subject.TestSubjectCollections
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.episode.SubjectTimeHints
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.TestMediaCache
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.LineageResolution
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.testMetadata
import me.him188.ani.app.domain.media.query.QueryCenterFixture
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.media.selection.GroupingEvent
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.MediaSelectorContext
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.AiredFacts
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.facts.EpisodeQueryInput
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.facts.SubscriptionFacts
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.coroutines.ContinuationInterceptor
import me.him188.ani.app.domain.media.fetch.batchedSizedSource
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.datasources.api.source.TestHttpMediaSource
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.MatchKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 版本列表: 各源的结果从查询中心来 (这里一个源 dmhy, 见 [QueryCenterFixture]), 经选源服务分成版本.
 * 也测换一套偏好重分不联网.
 */
class VersionListingTest {
    private val context = MediaSelectorContext.EmptyForPreview.copy(
        subjectInfo = SubjectInfo.Empty.copy(name = "孤独摇滚", nameCn = "孤独摇滚"),
        episodeInfo = EpisodeInfo(2, EpisodeType.MainStory, sort = EpisodeSort(2), ep = EpisodeSort(2)),
        sourceCategories = mapOf("dmhy" to SourceCategory.BT),
    )

    private val bundle = TestSubjectCollections.first().let { subject ->
        SubjectEpisodeInfoBundle(
            subjectId = 1,
            episodeId = EPISODE,
            subjectCollectionInfo = subject,
            episodeCollectionInfo = subject.episodes.first(),
            seriesInfo = SubjectSeriesInfo.Fallback,
            subjectCompleted = false,
        )
    }

    private var counter = 0
    private fun media(alliance: String, resolution: String = "1080P"): Media {
        val id = "dmhy-${counter++}"
        return createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = "dmhy",
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
            originalTitle = "[$alliance] 孤独摇滚 [$resolution]",
            publishedTime = 0,
            properties = createTestMediaProperties(alliance = alliance, resolution = resolution, subtitleLanguageIds = listOf("CHS")),
            episodeRange = EpisodeRange.single(EpisodeSort(2)),
            location = MediaSourceLocation.Online,
            kind = MediaSourceKind.BitTorrent,
        )
    }

    private class Continuation : EpisodeContinuation {
        override fun owns(media: Media) = true
        override suspend fun lineageOf(media: Media): PlaybackLineage =
            TorrentLineage("dmhy", null, media.properties.alliance, media.properties.resolution, media.properties.subtitleLanguageIds)

        override fun continues(lineage: PlaybackLineage, candidate: Media) = false
        override suspend fun resolve(lineage: PlaybackLineage, request: MediaFetchRequest) = LineageResolution.NotFound
    }

    /** 条目与分集 (知道各集什么时候播出); 没给为 null */
    private var info: SubjectCollectionInfo? = null

    /** 订阅能查的源 (默认只有 dmhy) */
    private var sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false))

    /** 这一集的资料本地读不读得出 */
    private var readable = true

    /**
     * 各集照自己的集号出查询资料、选源器的上下文 (照上一集认版本要分得出两集), 读不出的集在 [unreadableEpisodes], 读了几次记在 [episodeReads];
     * 为 false 时各集都照第 2 集出, 看 [readable]
     */
    private var perEpisodeInputs = false
    private var unreadableEpisodes: Set<Int> = emptySet()
    private var episodeReads = 0

    /** 本机缓存那个源 (总答得上来, 答 [localResults]) */
    private var localResults: List<Media> = emptyList()
    private val localSource = QuerySource("local", "本机缓存", category = null, webView = false)
    private val localInstance = createTestMediaSourceInstance(
        TestHttpMediaSource(mediaSourceId = "local", fetch = { _ ->
            val matches = localResults.map { MediaMatch(it, MatchKind.EXACT) }
            batchedSizedSource(flowOf(matches), flowOf(true), flowOf(matches.size))
        }),
        instanceId = "local",
    )

    /** 第二个外站 (蜜柑): 交 [mikanResults] (隔 [mikanDelay] 才答), [mikanError] 不为 null 时这一次查不成 */
    private var mikanResults: List<Media> = emptyList()
    private var mikanError: Throwable? = null
    private var mikanDelay: Duration = Duration.ZERO
    private val mikanSource = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
    private val mikanInstance = createTestMediaSourceInstance(
        TestHttpMediaSource(mediaSourceId = "mikan", fetch = { _ ->
            mikanError?.let { throw it }
            val matches = mikanResults.map { MediaMatch(it, MatchKind.EXACT) }
            val delayed = mikanDelay
            batchedSizedSource(flow { delay(delayed); emit(matches) }, flowOf(true), flowOf(matches.size))
        }),
        instanceId = "mikan",
    )

    private inner class Facts(private val scope: TestScope) : SubscriptionFacts {
        override fun now(): Long = scope.testScheduler.currentTime
        override fun timeZone(): TimeZone = TimeZone.UTC
        override suspend fun collection(subjectId: Int): SubjectCollectionInfo? = info
        override suspend fun refreshCollection(subjectId: Int): Boolean = false
        override suspend fun refreshProgress(subjectId: Int): Boolean = false
        override suspend fun refreshSubject(subjectId: Int): Boolean = false
        override suspend fun fetchedAt(subjectId: Int): CollectionFetchedAt? = null
        override suspend fun timeHints(subjectId: Int, info: SubjectCollectionInfo): SubjectTimeHints = SubjectTimeHints.None
        override fun watchedFlow(subjectIds: Set<Int>): Flow<Map<Int, Set<Int>>> = flowOf(emptyMap())
        override suspend fun sources(): List<QuerySource> = sourceList
        override suspend fun episode(subjectId: Int, episodeId: Int): EpisodeQueryInput? {
            if (!perEpisodeInputs) return EpisodeQueryInput(bundle, QueryCenterFixture.request(1, 2)).takeIf { readable }
            episodeReads++
            if (episodeId in unreadableEpisodes) return null
            val subject = info ?: return null
            val episode = subject.episodes.firstOrNull { it.episodeInfo.episodeId == episodeId } ?: return null
            val episodeBundle = bundle.copy(subjectCollectionInfo = subject, episodeId = episodeId, episodeCollectionInfo = episode)
            return EpisodeQueryInput(episodeBundle, QueryCenterFixture.request(1, episodeId - 1000))
        }
        override suspend fun aired(subjectId: Int): AiredFacts? = null
    }

    private fun preferences(order: List<SourceCategory> = listOf(SourceCategory.BT)) =
        SelectionPreferences(MediaPreference.Empty, MediaPreference.PlatformDefault, MediaSelectorSettings.AllVisible.withKindOrder(order))

    /**
     * 测试台与一份新的版本列表 (同一个查询中心、同一个选源服务上再建一份 = 内存里列着的清空, 选源服务记着的分好的版本还在);
     * 选源服务真分了一次版本记进 [groupings]
     */
    private class Bench(
        val fixture: QueryCenterFixture,
        val groupings: List<GroupingEvent>,
        val selection: SourceSelectionService,
        val listing: () -> VersionListing,
    )

    /** [contexts]: 选源器要的那一集的上下文 (不发 = 选源器还没准备好) */
    private fun TestScope.bench(
        contexts: Flow<MediaSelectorContext> = flowOf(context),
        onPreferredListed: suspend (Int) -> Unit = {},
        currentPreferences: () -> SelectionPreferences = { preferences() },
        airing: () -> AiringState = { AiringState.AIRING },
        waitingForVersion: () -> Boolean = { false },
        localCopies: suspend (subjectId: Int, episodeId: Int) -> List<MediaCache> = { _, _ -> emptyList() },
        localRoutes: StateFlow<Map<Int, LocalRoute>> = MutableStateFlow(emptyMap()),
    ): Bench {
        val fixture = QueryCenterFixture(this)
        val groupings = mutableListOf<GroupingEvent>()
        val service = SourceSelectionService(
            // 各集照自己的集号出查询资料时, 选源器的上下文也照那一集 (认上一集的版本时照上一集的集号)
            contexts = { episodeBundle, _ -> if (perEpisodeInputs) contexts.map { it.copy(episodeInfo = episodeBundle.episodeCollectionInfo.episodeInfo) } else contexts },
            continuation = Continuation(),
            sourceNames = { emptyMap() },
            computeContext = coroutineContext[ContinuationInterceptor]!!,
            onGrouped = { if (it.versions != null) groupings += it },
        )
        return Bench(fixture, groupings, service) {
            VersionListing(
                queries = fixture.center,
                selection = service,
                facts = Facts(this),
                preferences = { currentPreferences() },
                versionInfo = { emptyMap<String, Long>() to null },
                airing = { airing() },
                onPreferredListed = onPreferredListed,
                waitingForVersion = { waitingForVersion() },
                localCopies = localCopies,
                scope = backgroundScope,
                localRoutes = localRoutes,
            )
        }
    }

    /** 本机 [media] 的一份 (这一集的) */
    private fun copyOf(media: Media): MediaCache =
        TestMediaCache(CachedMedia(media, "local", ResourceLocation.LocalFile("/cache/${media.mediaId}")), testMetadata(episodeId = EPISODE, subjectId = 1))

    // 列表里始终有本机那一份 (用户定): 这一集本机的每一份照它当初那条资源、同一套偏好各成一行 (一份一行, 同一份只一行), 不联网; 读不出本机各份为空
    @Test
    fun `each local copy of the episode is a version row graded by the same preferences`() = runTest {
        val meow = media("喵萌")
        val low = media("低清组", resolution = "480P")
        val bench = bench(localCopies = { _, _ -> listOf(copyOf(meow), copyOf(low), copyOf(meow)) })
        val rows = bench.listing().localCopyVersions(1, EPISODE)
        assertEquals(listOf(meow.mediaId, low.mediaId), rows.map { it.version.best.mediaId })
        assertEquals(listOf(listOf(meow), listOf(low)), rows.map { it.version.media })
        assertEquals(listOf(VersionStanding.PREFERRED, VersionStanding.NOT_PREFERRED), rows.map { it.version.standing })
        assertEquals(listOf(1, 1), rows.map { it.version.occurrences })
        assertEquals(0, bench.fixture.fetches, "不联网")
        assertEquals(emptyList(), bench(localCopies = { _, _ -> error("unreadable") }).listing().localCopyVersions(1, EPISODE))
    }

    // 选源器没准备好: 本机那一份照「不满足偏好」列, 类别照偏好里的类别先后
    @Test
    fun `a local copy is listed as not preferred while the selector is not ready`() = runTest {
        val meow = media("喵萌")
        val notReady = bench(contexts = flow { awaitCancellation() }, localCopies = { _, _ -> listOf(copyOf(meow)) })
        val row = notReady.listing().localCopyVersions(1, EPISODE).single()
        assertEquals(VersionStanding.NOT_PREFERRED, row.version.standing)
        assertEquals(listOf(meow), row.version.media)
        assertEquals(true, row.version.kindListed)
        assertEquals(false, row.faster)
        // 对照: 偏好里的类别先后不含 BT
        val webOnly = bench(contexts = flow { awaitCancellation() }, currentPreferences = { preferences(listOf(SourceCategory.WEB)) }, localCopies = { _, _ -> listOf(copyOf(meow)) })
        assertEquals(false, webOnly.listing().localCopyVersions(1, EPISODE).single().version.kindListed)
    }

    private suspend fun VersionListing.listed(): VersionListView = versions(1, EPISODE).first { it.refreshedAtMillis != null && !it.listing }

    @Test
    fun `versions are grouped from what the query center answers`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"), media("低清组", resolution = "480P"))
        advanceTimeBy(1_000)
        val view = bench.listing().listed()

        assertEquals(listOf(VersionStanding.PREFERRED, VersionStanding.NOT_PREFERRED), view.rows.map { it.version.standing })
        assertEquals(1, bench.fixture.fetches)
        assertEquals(1, view.fetchingCount, "this time the source sent a request")
        assertEquals(1, view.fetchedCount)
        assertEquals(1_000, view.listedAtMillis)
    }

    @Test
    fun `J5_2 another listed version that has the episode is told without asking again`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"), media("低清组", resolution = "480P"))
        advanceTimeBy(1_000)
        val listing = bench.listing()
        val (meow, low) = listing.listed().rows.map { it.version }
        assertEquals(low.name, listing.otherVersionWith(1, meow.key, EpisodeSort(2))?.label)
        assertEquals(meow.name, listing.otherVersionWith(1, low.key, EpisodeSort(2))?.label)
        assertNull(listing.otherVersionWith(1, meow.key, EpisodeSort(3)), "第 3 集都还没有")
        assertNull(listing.otherVersionWith(2, meow.key, EpisodeSort(2)), "别的作品没列过")
        assertEquals(1, bench.fixture.fetches, "不另发请求")
    }

    @Test
    fun `A61 a whole list that finds a version meeting the preference tells the subscription`() = runTest {
        info = TestSubjectCollections.first().copy(
            episodes = listOf(EpisodeCollectionInfo(EpisodeInfo(1001, EpisodeType.MainStory, sort = EpisodeSort(1), ep = EpisodeSort(1), airDate = PackedDate(1970, 1, 1)), UnifiedCollectionType.WISH)),
            recurrence = null,
        )
        // 列到的都不满足偏好: 不叫
        val none = mutableListOf<Int>()
        val worse = bench(onPreferredListed = { none += it })
        worse.fixture.results = listOf(media("低清组", resolution = "480P"))
        advanceTimeBy(1.days)
        worse.listing().versions(1).first { it.refreshedAtMillis != null && !it.listing }
        runCurrent()
        assertEquals(emptyList(), none)
        // 列到了满足偏好的: 叫订阅照查到的重挑
        val told = mutableListOf<Int>()
        val better = bench(onPreferredListed = { told += it })
        better.fixture.results = listOf(media("喵萌"))
        better.listing().versions(1).first { it.refreshedAtMillis != null && !it.listing }
        runCurrent()
        assertEquals(listOf(1), told)
    }

    @Test
    fun `fresh stored results answer without a request and tell when they were fetched`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1_000)
        bench.listing().listed()
        advanceTimeBy(1.hours)

        val view = bench.listing().listed()
        assertEquals(1, bench.fixture.fetches, "the stored result answers")
        assertEquals(1_000, assertIs<SourceListing.Done>(view.sources.single()).storedAtMillis)
        assertEquals(1_000, view.listedAtMillis, "the list says when the stored result was fetched, not just now")
        assertEquals(0, view.fetchingCount, "no source sends a request so there is no progress row")
    }

    @Test
    fun `a listing stays fresh for days until the next episode airs`() = runTest {
        // 第 1 集 1 月 1 日播出, 第 2 集 1 月 4 日
        info = TestSubjectCollections.first().copy(
            episodes = listOf(1 to PackedDate(1970, 1, 1), 2 to PackedDate(1970, 1, 4)).map { (n, date) ->
                EpisodeCollectionInfo(EpisodeInfo(1000 + n, EpisodeType.MainStory, sort = EpisodeSort(n), ep = EpisodeSort(n), airDate = date), UnifiedCollectionType.WISH)
            },
            recurrence = null,
        )
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        listing.listed()
        // 两天后还没有新的一集: 照存着的, 不重列
        advanceTimeBy(2.days)
        listing.refresh(1, EPISODE)
        runCurrent()
        assertEquals(1, bench.fixture.fetches)
        // 第 2 集播出了: 旧了, 重列
        advanceTimeBy(3.days)
        listing.refresh(1, EPISODE)
        runCurrent()
        assertEquals(2, bench.fixture.fetches)
    }

    @Test
    fun `refresh asks again even when stored results are fresh`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        listing.listed()
        advanceTimeBy(1.hours)

        listing.refresh(1, EPISODE, force = true)
        val view = listing.versions(1, EPISODE).first { !it.listing && it.refreshedAtMillis == 1.hours.inWholeMilliseconds }
        assertEquals(2, bench.fixture.fetches)
        assertEquals(1.hours.inWholeMilliseconds, view.listedAtMillis)
    }

    @Test
    fun `another preference set regroups the same results without asking again`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        assertEquals(VersionStanding.PREFERRED, listing.listed().rows.single().version.standing)

        // 先发手上的行 (A191), 照这一套分好了再发
        val regrouped = listing.versions(1, EPISODE, preferences = preferences(order = listOf(SourceCategory.WEB)))
            .first { it.rows.single().version.standing != VersionStanding.PREFERRED }
        assertEquals(VersionStanding.NOT_PREFERRED, regrouped.rows.single().version.standing)
        assertEquals(1, bench.fixture.fetches)
    }

    @Test
    fun `J1_6 the list follows the preference set in use when it changes without asking again`() = runTest {
        var current = preferences()
        val bench = bench(currentPreferences = { current })
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        assertEquals(VersionStanding.PREFERRED, listing.listed().rows.single().version.standing)
        // 改成只选在线: 重新进来照新的那套重分
        current = preferences(order = listOf(SourceCategory.WEB))
        val regrouped = listing.versions(1, EPISODE).first { it.rows.singleOrNull()?.version?.standing == VersionStanding.NOT_PREFERRED }
        assertEquals(VersionStanding.NOT_PREFERRED, regrouped.rows.single().version.standing)
        assertEquals(1, bench.fixture.fetches)
    }

    @Test
    fun `J1_6 a list opened again takes newer results the background queries stored without asking again`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1_000)
        val listing = bench.listing()
        assertEquals(listOf("喵萌"), listing.listed().rows.map { it.version.best.properties.alliance })
        // 两小时后后台的 BT 查询带回了桜都
        advanceTimeBy(2.hours)
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))
        bench.fixture.center.answer(QueryCenterFixture.search(testScheduler.currentTime, Urgency.Periodic))
        runCurrent()
        assertEquals(2, bench.fixture.fetches)
        val reopened = listing.versions(1, EPISODE).first { it.rows.size == 2 }
        assertEquals(setOf("喵萌", "桜都"), reopened.rows.mapTo(HashSet()) { it.version.best.properties.alliance })
        assertEquals(2, bench.fixture.fetches, "照存着的重读, 不另发请求")
    }

    @Test
    fun `J1_6 a listing where every source failed keeps the last rows and lists again next time`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        val first = listing.listed()
        advanceTimeBy(1.hours)
        // 按刷新时唯一的源出错: 不当成列到了空的, 行照旧, 不算列完
        bench.fixture.error = IllegalStateException("connection reset")
        listing.refresh(1, EPISODE, force = true)
        val failed = listing.versions(1, EPISODE).first { !it.listing && it.unanswered }
        assertEquals(first.rows, failed.rows)
        assertEquals(first.refreshedAtMillis, failed.refreshedAtMillis)
        // 好了: 下次打开当场再列 (照存着的那份够新的结果, 不算没查成了); 按刷新照查
        bench.fixture.error = null
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))
        advanceTimeBy(1.hours)
        val again = listing.versions(1, EPISODE).first { !it.listing && !it.unanswered }
        assertEquals(first.rows.map { it.version.key }, again.rows.map { it.version.key })
        listing.refresh(1, EPISODE, force = true)
        assertEquals(2, listing.versions(1, EPISODE).first { !it.listing && it.rows.size == 2 }.rows.size)
    }

    @Test
    fun `J1_6 a first listing where every source failed shows nothing yet and is not kept as empty`() = runTest {
        val bench = bench()
        bench.fixture.error = IllegalStateException("connection reset")
        val listing = bench.listing()
        val failed = listing.versions(1, EPISODE).first { !it.listing && it.unanswered }
        assertTrue(failed.rows.isEmpty())
        assertNull(failed.refreshedAtMillis)
        bench.fixture.error = null
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(2.hours)
        assertEquals(1, bench.listing().let { it.listed() }.rows.size)
        assertEquals(1, listing.versions(1, EPISODE).first { !it.listing && it.rows.isNotEmpty() }.rows.size)
    }

    @Test
    fun `A90 J3a an outside source failing is not answered even when the local cache answers`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), localSource)
        val bench = bench()
        bench.fixture.others = listOf(localInstance)
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        val first = listing.listed()
        assertEquals(1, first.rows.size)
        advanceTimeBy(1.hours)
        // 按刷新时外站出错, 只有本机缓存答了 (空的): 行照旧, 不算列完
        bench.fixture.error = IllegalStateException("connection reset")
        listing.refresh(1, EPISODE, force = true)
        val failed = listing.versions(1, EPISODE).first { !it.listing && it.unanswered }
        assertEquals(first.rows, failed.rows)
        assertEquals(first.refreshedAtMillis, failed.refreshedAtMillis)
        // 下次打开再列 (外站存着的那份够新的结果照样算外站答的), 不再标没查成
        bench.fixture.error = null
        advanceTimeBy(1.hours)
        val again = listing.versions(1, EPISODE).first { !it.listing && !it.unanswered }
        assertEquals(first.rows.map { it.version.key }, again.rows.map { it.version.key })
    }

    @Test
    fun `A92 J1_6 a whole list read again from stored results that now meets the preference tells the subscription`() = runTest {
        info = TestSubjectCollections.first().copy(
            episodes = listOf(EpisodeCollectionInfo(EpisodeInfo(1001, EpisodeType.MainStory, sort = EpisodeSort(1), ep = EpisodeSort(1), airDate = PackedDate(1970, 1, 1)), UnifiedCollectionType.WISH)),
            recurrence = null,
        )
        val told = mutableListOf<Int>()
        val bench = bench(onPreferredListed = { told += it })
        bench.fixture.results = listOf(media("低清组", resolution = "480P"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }
        runCurrent()
        assertEquals(emptyList(), told)
        // 后台的查询带回了满足偏好的; 再打开整部的列表照存着的重读
        advanceTimeBy(2.hours)
        bench.fixture.results = listOf(media("低清组", resolution = "480P"), media("喵萌"))
        bench.fixture.center.answer(QueryCenterFixture.search(testScheduler.currentTime, Urgency.Periodic))
        runCurrent()
        val fetches = bench.fixture.fetches
        listing.versions(1).first { view -> view.rows.any { it.version.standing == VersionStanding.PREFERRED } }
        runCurrent()
        assertEquals(listOf(1), told)
        assertEquals(fetches, bench.fixture.fetches, "不另发请求")
    }

    @Test
    fun `A93 J3a an episode that cannot be read yet is not kept as listed and is listed once readable`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        readable = false
        val listing = bench.listing()
        val notReady = listing.versions(1, EPISODE).first { !it.listing }
        assertTrue(notReady.rows.isEmpty())
        assertNull(notReady.refreshedAtMillis)
        assertEquals(0, bench.fixture.fetches)
        // 读得出了: 再打开就查、出行
        readable = true
        advanceTimeBy(4.hours)
        assertEquals(1, listing.listed().rows.size)
        assertEquals(1, bench.fixture.fetches)
    }

    @Test
    fun `a listing done again keeps the old rows until it finishes`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        val old = listing.listed().rows
        advanceTimeBy(1.hours)
        val gate = CompletableDeferred<Unit>()
        bench.fixture.gate = gate
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))

        listing.refresh(1, EPISODE, force = true)
        val running = listing.versions(1, EPISODE).first { it.listing }
        assertEquals(old, running.rows, "the old rows stay while the sources are being asked")

        gate.complete(Unit)
        val done = listing.versions(1, EPISODE).first { !it.listing && it.rows.size == 2 }
        assertEquals(2, done.rows.size)
    }

    @Test
    fun `the listing progress counts only the sources that send requests this time`() {
        val bt = SourceCategory.BT
        val view = VersionListView(
            subjectId = 1,
            episodeId = 2,
            sources = listOf(
                SourceListing.Done("stored", "存着的", bt, storedAtMillis = 100),
                SourceListing.Cooling("cooling", "冷却中", bt, untilMillis = 200),
                SourceListing.Done("fetched", "真查的", bt),
                SourceListing.Failed("blocked", "这回被拦", bt, "403"),
                SourceListing.Searching("searching", "在查", bt),
            ),
        )
        // 照存着的出的、开查时就在冷却里的不算; 这回发了请求被拦下的算查完
        assertEquals(3, view.fetchingCount)
        assertEquals(2, view.fetchedCount)
    }

    // ---------------------------------------------------------------- A190~A192, A194 有东西能显示时不空着等、输入没变不重分

    @Test
    fun `A190 sources that answer nothing new while listing do not group the versions again`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikanSource)
        mikanDelay = 10.seconds
        val bench = bench()
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))
        val listing = bench.listing()
        // 动漫花园先答, 边查边出行; 蜜柑十秒后答空的
        val first = listing.versions(1, EPISODE).first { it.listing && it.rows.size == 2 }
        val done = listing.listed()
        assertEquals(first.rows, done.rows)
        assertEquals(1, bench.groupings.size, "蜜柑答空的, 结果没变不重分: ${bench.groupings}")
        assertTrue(bench.groupings.single().purpose.endsWith("first"), bench.groupings.single().purpose)
    }

    @Test
    fun `A190 a list opened again over unchanged stored results is not grouped again`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))
        advanceTimeBy(1_000)
        val rows = bench.listing().listed().rows
        assertEquals(1, bench.groupings.size)
        // 重启后再打开 (内存里列着的没了, 照存着的结果答): 同一份结果不再分
        val reopened = bench.listing().listed()
        assertEquals(rows, reopened.rows)
        assertEquals(1, bench.groupings.size, "照存着的结果出, 结果没变: ${bench.groupings}")
        assertEquals(1, bench.fixture.fetches)
    }

    @Test
    fun `A289 J3a a list whose other sites answered is complete while a drive is signed out and is listed again after signing in`() = runTest {
        val drive = mikanSource.copy(name = "网盘", signedOut = true)
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), drive)
        mikanError = CloudDriveAuthException(driveId = "pan")
        val bench = bench()
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        val first = listing.listed()
        assertFalse(first.partial)
        assertIs<SourceListing.NeedsLogin>(first.sources.single { it.mediaSourceId == "mikan" }, "照旧写要登录")
        // 还没登录: 再打开照存着的, 不重列
        advanceTimeBy(1.minutes)
        listing.refresh(1, EPISODE)
        advanceTimeBy(1.minutes)
        assertEquals(first.refreshedAtMillis, listing.listed().refreshedAtMillis)

        // 登录好了: 再打开时连它一起列, 答过的站不重发
        val fetches = bench.fixture.fetches
        sourceList = listOf(sourceList.first(), drive.copy(signedOut = false))
        mikanError = null
        mikanResults = listOf(onMikan())
        bench.fixture.accounts.emit(Unit)
        advanceTimeBy(1.seconds)
        listing.refresh(1, EPISODE)
        val signedIn = listing.versions(1, EPISODE).first { !it.listing && it.rows.size == 2 }
        assertEquals(setOf("喵萌", "桜都"), signedIn.rows.mapTo(HashSet()) { it.version.best.properties.alliance })
        assertFalse(signedIn.partial)
        assertEquals(fetches, bench.fixture.fetches)
    }

    @Test
    fun `A190 a partial list listed again on every opening is not grouped again while the results stay the same`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikanSource)
        mikanError = IllegalStateException("520")
        val bench = bench()
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        val partial = listing.versions(1, EPISODE).first { !it.listing && it.partial }
        assertEquals(1, partial.rows.size)
        assertEquals(1, bench.groupings.size)
        // 没查全的每次打开都再列: 结果没变不重分
        repeat(2) {
            advanceTimeBy(1.minutes)
            listing.refresh(1, EPISODE)
            advanceTimeBy(1.minutes)
            listing.versions(1, EPISODE).first { !it.listing && it.partial }
        }
        assertEquals(1, bench.groupings.size, "重列照存着的, 结果没变: ${bench.groupings}")
        // 对照: 存着的结果变了 (后台的查询带回了桜都) 照新的分
        advanceTimeBy(2.hours)
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))
        bench.fixture.center.answer(QueryCenterFixture.search(testScheduler.currentTime, Urgency.Periodic))
        runCurrent()
        listing.versions(1, EPISODE).first { !it.listing && it.rows.size == 2 }
        assertEquals(2, bench.groupings.size)
        assertTrue(bench.groupings.last().purpose.endsWith("results changed"), bench.groupings.last().purpose)
    }

    @Test
    fun `A191 the list shows the rows it has at once and then the rows of a changed preference set`() = runTest {
        var current = preferences()
        val bench = bench(currentPreferences = { current })
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        assertEquals(VersionStanding.PREFERRED, listing.listed().rows.single().version.standing)
        // 改成只选在线: 再打开先显示手上的行, 照新的那套分好了再换
        current = preferences(order = listOf(SourceCategory.WEB))
        val shown = mutableListOf<VersionListView>()
        backgroundScope.launch { listing.versions(1, EPISODE).collect { shown += it } }
        runCurrent()
        assertEquals(VersionStanding.PREFERRED, shown.first().rows.single().version.standing, "先发手上的: $shown")
        assertEquals(VersionStanding.NOT_PREFERRED, shown.last().rows.single().version.standing)
        assertTrue(bench.groupings.last().purpose.endsWith("preferences changed"), bench.groupings.last().purpose)
        // 改回原来那套: 照那套分过的直接拿, 不再分
        val groupings = bench.groupings.size
        current = preferences()
        listing.versions(1, EPISODE).first { it.rows.single().version.standing == VersionStanding.PREFERRED }
        assertEquals(groupings, bench.groupings.size)
        assertEquals(1, bench.fixture.fetches)
    }

    @Test
    fun `A191 a list with unsaved preferences keeps its own rows while the listing goes on`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        listing.listed()
        val webOnly = preferences(order = listOf(SourceCategory.WEB))
        val shown = mutableListOf<VersionListView>()
        backgroundScope.launch { listing.versions(1, EPISODE, preferences = webOnly).collect { shown += it } }
        runCurrent()
        assertEquals(VersionStanding.NOT_PREFERRED, shown.last().rows.single().version.standing)
        // 按刷新重列: 列的过程中照弹窗里那套的行显示, 不闪回这部此刻那套的
        val from = shown.size
        advanceTimeBy(1.hours)
        listing.refresh(1, EPISODE, force = true)
        advanceTimeBy(1.minutes)
        assertTrue(shown.size > from)
        assertTrue(shown.drop(from).all { view -> view.rows.single().version.standing == VersionStanding.NOT_PREFERRED }, "$shown")
    }

    @Test
    fun `A192 the list of a subject does not change while another subject is being listed`() = runTest {
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        listing.listed()
        val shown = mutableListOf<VersionListView>()
        backgroundScope.launch { listing.versions(1, EPISODE).collect { shown += it } }
        runCurrent()
        val before = shown.size
        // 别的作品在列 (同一个进程里列着的另一份)
        listing.versions(2, EPISODE).first { !it.listing && it.refreshedAtMillis != null }
        runCurrent()
        assertEquals(before, shown.size, "第 1 部的列表不因第 2 部在列再发: $shown")
    }

    @Test
    fun `A194 the preview of the preference set the whole list uses does not group again`() = runTest {
        info = twoEpisodes()
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }
        val groupings = bench.groupings.size
        val ready = listing.preview(1, preferences()).first { it != VersionPreviewState.Pending }
        assertNotNull(assertIs<VersionPreviewState.Ready>(ready).preview.picked)
        assertEquals(groupings, bench.groupings.size, "照列表分好的那一份挑: ${bench.groupings}")
        // 对照: 另一套偏好要自己分一次; 同一套再看一次不再分
        listing.preview(1, preferences(order = listOf(SourceCategory.WEB))).first { it != VersionPreviewState.Pending }
        assertEquals(groupings + 1, bench.groupings.size)
        assertTrue(bench.groupings.last().purpose.startsWith("version preview"), bench.groupings.last().purpose)
        listing.preview(1, preferences(order = listOf(SourceCategory.WEB))).first { it != VersionPreviewState.Pending }
        assertEquals(groupings + 1, bench.groupings.size)
    }

    @Test
    fun `A196 a preview opened again shows the pick it had while it picks again`() = runTest {
        info = twoEpisodes()
        var ready = true
        val bench = bench(contexts = flow { if (ready) emit(context) else awaitCancellation() })
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }
        val first = assertIs<VersionPreviewState.Ready>(listing.preview(1, preferences()).first { it != VersionPreviewState.Pending })
        assertEquals(first.preview, listing.previewNow(1, preferences()), "打开时当场拿得到上一次挑的")
        assertNull(listing.previewNow(1, preferences(order = listOf(SourceCategory.WEB))), "这一套没挑过")
        // 后台的查询带回了桜都; 再打开时选源器一时准备不好
        advanceTimeBy(2.hours)
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))
        bench.fixture.center.answer(QueryCenterFixture.search(testScheduler.currentTime, Urgency.Periodic))
        runCurrent()
        ready = false
        val states = mutableListOf<VersionPreviewState>()
        backgroundScope.launch { listing.preview(1, preferences()).collect { states += it } }
        advanceTimeBy(1.minutes)
        assertEquals(first, states.firstOrNull(), "$states")
        assertTrue(states.none { it == VersionPreviewState.Pending }, "有上一次算好的, 不写在算: $states")
    }

    // ---------------------------------------------------------------- A198、A199 本机那一路 (J1.7)

    @Test
    fun `A99 pinning uses the whole list even after a single episode was listed first`() = runTest {
        perEpisodeInputs = true
        advanceTimeBy(14.days)
        val season = context.copy(subjectSeriesInfo = SubjectSeriesInfo.Fallback.copy(seasonSort = 1, sequelSubjectNames = setOf("孤独摇滚 第五季")))
        // 前一集也会供整部列表挑选。让两份同键结果分属第 1、3 集，避免混入上一集的有效版本。
        val subject = twoEpisodes()
        info = subject.copy(
            subjectInfo = season.subjectInfo!!.copy(airDate = PackedDate(1970, 1, 1), totalEpisodes = 12),
            episodes = subject.episodes + EpisodeCollectionInfo(
                EpisodeInfo(1003, EpisodeType.MainStory, sort = EpisodeSort(3), ep = EpisodeSort(3), airDate = PackedDate(1970, 1, 11)),
                UnifiedCollectionType.WISH,
            ),
        )

        fun release(number: Int, otherSeason: Boolean) = (media("桜都") as DefaultMedia).copy(
            originalTitle = "[桜都] 孤独摇滚 S0${if (otherSeason) 5 else 1}E0$number [1080P]",
            episodeRange = EpisodeRange.single(EpisodeSort(number)),
        )

        // 哪一集是别的季的都能指定: 最新一集是别的季的 (第 3 集) 时照往回找到的第 1 集认 (A217)
        for (otherSeasonNewest in listOf(true, false)) {
            val bench = bench(contexts = flowOf(season))
            bench.fixture.results = listOf(release(1, !otherSeasonNewest), release(3, otherSeasonNewest))
            val listing = bench.listing()
            val one = listing.versions(1, 1001).first { !it.listing && it.refreshedAtMillis != null }.rows.single().version
            assertEquals(otherSeasonNewest, one.pinnable)
            assertNull(listing.pinnable(1, one.key), "单集列表不能决定整部的指定限制")

            val whole = listing.versions(1).first { !it.listing && it.refreshedAtMillis != null }.rows.map { it.version }
            assertEquals(setOf(one.key), whole.mapTo(HashSet()) { it.key })
            assertEquals(if (otherSeasonNewest) listOf(true, false) else listOf(true), whole.map { it.pinnable })
            assertEquals(true, listing.pinnable(1, one.key))
            assertNull(listing.pinnable(2, one.key))
        }
        // 这一路只有别的季的: 不能指定
        val bench = bench(contexts = flowOf(season))
        bench.fixture.results = listOf(release(3, true))
        val listing = bench.listing()
        val whole = listing.versions(1).first { !it.listing && it.refreshedAtMillis != null }.rows.single().version
        assertEquals(false, whole.pinnable)
        assertEquals(false, listing.pinnable(1, whole.key))
    }

    @Test
    fun `A198 the whole list carries the local route at once and keeps its rows as listed`() = runTest {
        info = twoEpisodes()
        val routes = MutableStateFlow<Map<Int, LocalRoute>>(emptyMap())
        val bench = bench(localRoutes = routes)
        val gate = CompletableDeferred<Unit>()
        bench.fixture.gate = gate
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))
        advanceTimeBy(1.days)
        val here = assertNotNull(bench.selection.ungradedVersionOf(media("桜都"), preferences()))
        routes.value = mapOf(1 to LocalRoute(1, here, setOf(1002)))
        val listing = bench.listing()
        // 一个源都还没答: 本机那一路当场就有 (照本机那几份建), 列表的行还空着
        val first = listing.versions(1).first()
        assertEquals(here.key, first.local?.version?.key)
        assertEquals(emptyList(), first.rows)
        assertEquals(here.key, listing.viewNow(1)?.local?.version?.key)
        // 查回来了: 本机那一路用列到的同一行 (照偏好分的); 行照列表的先后, 同一路照常在它自己的位置
        gate.complete(Unit)
        val done = listing.versions(1).first { !it.listing && it.refreshedAtMillis != null }
        assertEquals(listOf("喵萌", "桜都"), done.rows.map { (it.version.lineage as TorrentLineage).alliance })
        assertEquals(done.rows.single { it.version.key == here.key }, done.local)
        assertEquals(VersionStanding.PREFERRED, done.local?.version?.standing)
        // 对照: 单集的列表没有本机那一路; 本机那几份删了就没有
        assertNull(listing.versions(1, EPISODE).first { !it.listing && it.refreshedAtMillis != null }.local)
        routes.value = emptyMap()
        assertNull(listing.versions(1).first { it.local == null && it.refreshedAtMillis != null }.local)
    }

    @Test
    fun `A198 the local route published on another site takes the listed row and adds none`() = runTest {
        info = twoEpisodes()
        val routes = MutableStateFlow<Map<Int, LocalRoute>>(emptyMap())
        val bench = bench(localRoutes = routes)
        advanceTimeBy(1.days)
        val torrent = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + "a".repeat(40))
        val remote = (media("桜都") as DefaultMedia).copy(download = torrent)
        val local = remote.copy(mediaId = "mikan-1", mediaSourceId = "mikan")
        val here = assertNotNull(bench.selection.ungradedVersionOf(local, preferences()))
        routes.value = mapOf(1 to LocalRoute(1, here, setOf(1002)))
        bench.fixture.results = listOf(remote)
        val view = bench.listing().versions(1).first { !it.listing && it.refreshedAtMillis != null }
        // 别的站发的同一个种子: 列到的那一行就是本机那一路 (照偏好分的), 列表不另加一行
        assertEquals(1, view.rows.size)
        assertEquals(here.key, view.local?.version?.key)
        assertEquals(view.rows.single(), view.local)
        assertEquals(VersionStanding.PREFERRED, view.local?.version?.standing)
    }

    @Test
    fun `A199 the preview goes by the preference whatever is here`() = runTest {
        info = twoEpisodes()
        val routes = MutableStateFlow<Map<Int, LocalRoute>>(emptyMap())
        val bench = bench(localRoutes = routes)
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val here = assertNotNull(bench.selection.ungradedVersionOf(media("低清组", resolution = "480P"), preferences()))
        routes.value = mapOf(1 to LocalRoute(1, here, setOf(1001)))
        val listing = bench.listing()
        val ready = assertIs<VersionPreviewState.Ready>(listing.preview(1, preferences()).first { it is VersionPreviewState.Ready })
        assertEquals("喵萌", (ready.preview.picked?.lineage as TorrentLineage).alliance, "照偏好挑, 不看本机的低清组")
        assertEquals(ready.preview.picked?.key, listing.previewNow(1, preferences())?.picked?.key)
        // 对照: 本机没有这部的剧集时挑的一样
        routes.value = emptyMap()
        val without = assertIs<VersionPreviewState.Ready>(listing.preview(1, preferences()).first { it is VersionPreviewState.Ready })
        assertEquals(ready.preview.picked?.key, without.preview.picked?.key)
    }

    // ---------------------------------------------------------------- A201 第一次列攒一批再分

    @Test
    fun `A201 answers arriving within a second of each other are grouped once`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikanSource)
        mikanDelay = 500.milliseconds
        mikanResults = listOf(media("桜都"))
        val bench = bench()
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.results = listOf(media("喵萌"))
        val done = bench.listing().listed()
        assertEquals(2, done.rows.size)
        assertEquals(1, bench.groupings.size, "动漫花园与半秒后的蜜柑一起分: ${bench.groupings}")
    }

    @Test
    fun `A201 a batch is grouped a second after its first answer and later answers make the next batch`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikanSource)
        mikanDelay = 10.seconds
        mikanResults = listOf(media("桜都"))
        val bench = bench()
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        val opened = testScheduler.currentTime
        val first = listing.versions(1, EPISODE).first { it.rows.isNotEmpty() }
        assertEquals(1, first.rows.size)
        assertTrue(first.listing)
        assertEquals(1_000, testScheduler.currentTime - opened, "动漫花园答了以后等一秒出行")
        val done = listing.listed()
        assertEquals(2, done.rows.size)
        assertEquals(2, bench.groupings.size, "蜜柑十秒后另成一批: ${bench.groupings}")
    }

    @Test
    fun `A201 only the local cache answering does not group`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), localSource)
        val bench = bench()
        bench.fixture.others = listOf(localInstance)
        val gate = CompletableDeferred<Unit>()
        bench.fixture.gate = gate
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        backgroundScope.launch { listing.versions(1, EPISODE).collect {} }
        advanceTimeBy(5.seconds)
        assertEquals(0, bench.groupings.size, "本机缓存答了空的, 外站还在查: ${bench.groupings}")
        gate.complete(Unit)
        assertEquals(1, listing.listed().rows.size)
        assertEquals(1, bench.groupings.size)
    }

    // ---------------------------------------------------------------- A202、A203 打开当场就有

    @Test
    fun `A202 the copies here are shown at once and graded afterwards`() = runTest {
        val meow = media("喵萌")
        val bench = bench(localCopies = { _, _ -> listOf(copyOf(meow)) })
        val shown = bench.listing().localCopyVersionsFlow(1, EPISODE).toList()
        assertEquals(listOf(VersionStanding.NOT_PREFERRED, VersionStanding.PREFERRED), shown.map { it.single().version.standing })
        // 对照: 选源器准备不好时只发当场那一份
        val notReady = bench(contexts = flow { awaitCancellation() }, localCopies = { _, _ -> listOf(copyOf(meow)) })
        assertEquals(1, notReady.listing().localCopyVersionsFlow(1, EPISODE).toList().size)
    }

    @Test
    fun `A203 the first view of a list names the sources it is about to ask`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikanSource)
        info = twoEpisodes()
        val routes = MutableStateFlow<Map<Int, LocalRoute>>(emptyMap())
        val bench = bench(localRoutes = routes)
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.gate = CompletableDeferred()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val here = assertNotNull(bench.selection.ungradedVersionOf(media("桜都"), preferences()))
        routes.value = mapOf(1 to LocalRoute(1, here, setOf(1002)))
        val listing = bench.listing()
        runCurrent()
        // 本机那一行刚出来、这一份还没列: 各源照在查写, 带名字
        assertEquals(listOf("动漫花园", "蜜柑"), listing.viewNow(1)?.sources?.map { it.name })
        assertEquals(listOf("动漫花园", "蜜柑"), listing.versions(1).first().sources.map { it.name })
        // 单集的列表开列那一刻也一样
        val episode = listing.versions(1, EPISODE).first()
        assertEquals(listOf("动漫花园", "蜜柑"), episode.sources.map { it.name })
        assertTrue(episode.sources.all { it is SourceListing.Searching })
    }

    private companion object {
        const val EPISODE = 1002
    }

    /** 第 1 集 1 月 1 日播出, 第 2 集 1 月 4 日 (预览照最新播出的那一集) */
    private fun twoEpisodes(): SubjectCollectionInfo = TestSubjectCollections.first().copy(
        episodes = listOf(1 to PackedDate(1970, 1, 1), 2 to PackedDate(1970, 1, 4)).map { (n, date) ->
            EpisodeCollectionInfo(EpisodeInfo(1000 + n, EpisodeType.MainStory, sort = EpisodeSort(n), ep = EpisodeSort(n), airDate = date), UnifiedCollectionType.WISH)
        },
        recurrence = null,
    )

    @Test
    fun `the preview says it is still choosing until the selector is ready and then shows the pick`() = runTest {
        // 新订上: 列完了, 选源器这时还没准备好 (条目、分集还在读)
        info = twoEpisodes()
        val contexts = MutableSharedFlow<MediaSelectorContext>(replay = 1)
        val bench = bench(contexts)
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        val states = mutableListOf<VersionPreviewState>()
        backgroundScope.launch { listing.preview(1, preferences()).collect { states += it } }
        advanceTimeBy(1.minutes)
        assertTrue(states.isNotEmpty() && states.all { it == VersionPreviewState.Pending }, "still choosing, not done with nothing: $states")

        contexts.emit(context)
        advanceTimeBy(30.seconds)
        val ready = assertIs<VersionPreviewState.Ready>(states.last())
        assertNotNull(ready.preview.picked, "the pick shows once the selector is ready")
        assertEquals(1, bench.fixture.fetches, "the results listed before are used, no new request")
    }

    @Test
    fun `the preview of an episode that has not aired keeps the recorded version`() = runTest {
        // 读不到这部的条目: 预览照这一集没有能挑的显示 (不算列完, 见 A93 那条)
        info = null
        val bench = bench()
        val listing = bench.listing()
        val states = mutableListOf<VersionPreviewState>()
        backgroundScope.launch { listing.preview(1, preferences()).collect { states += it } }
        advanceTimeBy(1.minutes)
        assertEquals(VersionPreviewState.NoEpisode, states.last())
    }

    @Test
    fun `the preview of a listed episode shows the pick`() = runTest {
        info = twoEpisodes()
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        val ready = listing.preview(1, preferences()).first { it != VersionPreviewState.Pending }
        assertNotNull(assertIs<VersionPreviewState.Ready>(ready).preview.picked)
    }

    @Test
    fun `A97 before the premiere the whole list and the preview do not look and they list once it airs`() = runTest {
        // 第 1 集 1 月 1 日 (日本时间那天过完才算首播), 此刻是那天 0 点
        info = twoEpisodes()
        var airing = AiringState.NOT_AIRED
        val bench = bench(airing = { airing })
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        val before = listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }
        assertTrue(before.notAired, "写「开播后查找」")
        assertEquals(emptyList(), before.rows)
        assertEquals(VersionPreviewState.NoEpisode, listing.preview(1, preferences()).first())
        advanceTimeBy(1.hours)
        listing.refresh(1, force = true)
        runCurrent()
        assertEquals(0, bench.fixture.fetches, "首播前按刷新也不查")

        airing = AiringState.AIRING
        advanceTimeBy(1.days)
        val after = listing.versions(1).first { it.refreshedAtMillis != null && !it.listing && !it.notAired }
        assertEquals(1, bench.fixture.fetches, "首播以后照常列")
        assertEquals(listOf(VersionStanding.PREFERRED), after.rows.map { it.version.standing })
    }

    /** 首播过了、连载中, 正片三集都还没写播出日期 */
    private fun undatedEpisodes(): SubjectCollectionInfo = TestSubjectCollections.first().copy(
        episodes = (1..3).map { n ->
            EpisodeCollectionInfo(EpisodeInfo(1000 + n, EpisodeType.MainStory, sort = EpisodeSort(n), ep = EpisodeSort(n)), UnifiedCollectionType.WISH)
        },
        recurrence = null,
    )

    // 验收 A145: 订阅判「分集没写播出日期」(没有能查的集) 的, 整部的列表与预览同样不查
    @Test
    fun `A145 an airing show whose episodes have no dates is not looked up by the whole list or the preview`() = runTest {
        info = undatedEpisodes()
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        val views = mutableListOf<VersionListView>()
        val previews = mutableListOf<VersionPreviewState>()
        val watching = backgroundScope.launch { listing.versions(1).collect { views += it } }
        val previewing = backgroundScope.launch { listing.preview(1, preferences()).collect { previews += it } }
        advanceTimeBy(1.minutes)
        watching.cancel()
        previewing.cancel()
        assertEquals(0, bench.fixture.fetches, "不拿第 1 集去查")
        assertTrue(views.all { it.rows.isEmpty() }, "$views")
        assertEquals(MissReason.UNDATED, views.last().unlisted, "列表空着照订阅写为什么")
        assertEquals(VersionPreviewState.NoEpisode, previews.last())

        // 补上日期以后照常列最近播出的那一集
        info = twoEpisodes()
        advanceTimeBy(2.hours)
        val listed = listing.versions(1).first { it.refreshedAtMillis != null && !it.listing && it.rows.isNotEmpty() }
        assertEquals(1, bench.fixture.fetches)
        assertEquals(listOf(VersionStanding.PREFERRED), listed.rows.map { it.version.standing })
    }

    // 验收 A148: 整部的列表判过「分集没写播出日期」, 补上日期以后再打开 (一小时的重看还没到; 不是自动等版本的, 如还没订、指定了版本):
    // 先照本地的分集表再判, 选得出要列的集就清掉旧原因、照常查, 预览跟着出
    @Test
    fun `A148 a whole list that found no dated episode checks the episode table again when opened and lists once dates are filled in`() = runTest {
        info = undatedEpisodes()
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        suspend fun open(): Pair<VersionListView, VersionPreviewState> {
            val views = mutableListOf<VersionListView>()
            val previews = mutableListOf<VersionPreviewState>()
            val watching = backgroundScope.launch { listing.versions(1).collect { views += it } }
            val previewing = backgroundScope.launch { listing.preview(1, preferences()).collect { previews += it } }
            advanceTimeBy(1.minutes)
            watching.cancel()
            previewing.cancel()
            return views.last() to previews.last()
        }
        val (before, _) = open()
        assertEquals(MissReason.UNDATED, before.unlisted)
        assertEquals(0, bench.fixture.fetches)

        info = twoEpisodes()
        advanceTimeBy(2.minutes)
        val (after, preview) = open()
        assertEquals(1, bench.fixture.fetches, "本地分集表选得出要列的集: 照常查")
        assertNull(after.unlisted, "旧原因清掉: $after")
        assertEquals(listOf(VersionStanding.PREFERRED), after.rows.map { it.version.standing })
        assertIs<VersionPreviewState.Ready>(preview, "$preview")
    }

    /** 连载中、第 2 集刚播 (第 1 集 1 月 1 日, 第 2 集 1 月 4 日, 共 12 集), 站上只有第 1 集 (照上一集认版本) */
    private fun TestScope.secondEpisodeJustAired(): Bench {
        advanceTimeBy(4.days)
        info = twoEpisodes().copy(subjectInfo = context.subjectInfo!!.copy(airDate = PackedDate(1970, 1, 1), totalEpisodes = 12))
        perEpisodeInputs = true
        val bench = bench()
        bench.fixture.results = listOf((media("喵萌") as DefaultMedia).copy(originalTitle = "[喵萌] 孤独摇滚 - 01 [1080P]", episodeRange = EpisodeRange.single(EpisodeSort(1))))
        return bench
    }

    // 验收 A166: 照上一集认版本而上一集的查询资料一时读不出: 整部的列表与预览不当成查完没有 (不查、不存成列完、不写「暂无符合偏好的版本」),
    // 越隔越长地再读; 读得出了不用重开、不用按刷新, 照上一集挑上
    @Test
    fun `A166 a whole list waiting for the previous episode to be readable is not kept as having no version`() = runTest {
        unreadableEpisodes = setOf(1001)
        val bench = secondEpisodeJustAired()
        val listing = bench.listing()
        val views = mutableListOf<VersionListView>()
        val states = mutableListOf<VersionPreviewState>()
        backgroundScope.launch { listing.versions(1).collect { views += it } }
        backgroundScope.launch { listing.preview(1, preferences()).collect { states += it } }
        advanceTimeBy(30.seconds)
        assertIs<VersionPreviewState.NotReady>(states.last(), "上一集的资料读不出: 不写没有版本: $states")
        assertTrue(views.none { it.refreshedAtMillis != null }, "不存成列完: $views")
        assertEquals(0, bench.fixture.fetches)

        // 一直读不出: 至多 30 分钟读一轮, 不查、不写没有
        val reads = episodeReads
        advanceTimeBy(3.hours)
        assertIs<VersionPreviewState.NotReady>(states.last(), "$states")
        assertTrue(views.none { it.refreshedAtMillis != null }, "$views")
        assertEquals(0, bench.fixture.fetches)
        assertTrue(episodeReads - reads <= 2 * 12, "3 小时至多读 12 轮: ${episodeReads - reads}")

        unreadableEpisodes = emptySet()
        advanceTimeBy(31.minutes)
        val ready = assertIs<VersionPreviewState.Ready>(states.last(), "$states")
        assertNotNull(ready.preview.picked, "$ready")
        assertEquals(listOf(VersionStanding.PREFERRED), views.last().rows.map { it.version.standing })
        assertNotNull(views.last().refreshedAtMillis)
        assertEquals(1, bench.fixture.fetches)
    }

    // 验收 A166: 读不出的那一回关掉列表, 读得出了再打开 (还没到下一次再读): 当场再读、照上一集挑上, 不用按刷新
    @Test
    fun `A166 a whole list opened again after the previous episode became readable lists it at once`() = runTest {
        unreadableEpisodes = setOf(1001)
        val bench = secondEpisodeJustAired()
        val listing = bench.listing()
        suspend fun open(): Pair<VersionListView?, VersionPreviewState> {
            val views = mutableListOf<VersionListView>()
            val previews = mutableListOf<VersionPreviewState>()
            val watching = backgroundScope.launch { listing.versions(1).collect { views += it } }
            val previewing = backgroundScope.launch { listing.preview(1, preferences()).collect { previews += it } }
            advanceTimeBy(65.seconds)
            watching.cancel()
            previewing.cancel()
            return views.lastOrNull() to previews.last()
        }
        val (before, notReady) = open()
        assertIs<VersionPreviewState.NotReady>(notReady)
        assertNull(before?.refreshedAtMillis)

        unreadableEpisodes = emptySet()
        advanceTimeBy(20.minutes)
        val (after, preview) = open()
        assertEquals(listOf(VersionStanding.PREFERRED), after?.rows?.map { it.version.standing })
        assertNotNull(assertIs<VersionPreviewState.Ready>(preview).preview.picked)
        assertEquals(1, bench.fixture.fetches)
    }

    // 验收 A166 成对: 两集的资料都读得出时打开就照上一集挑上, 只查一次
    @Test
    fun `A166 a whole list with both episodes readable lists the route that has only the previous episode`() = runTest {
        val bench = secondEpisodeJustAired()
        val listing = bench.listing()
        val listed = listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }
        assertEquals(listOf(VersionStanding.PREFERRED), listed.rows.map { it.version.standing })
        assertNotNull(assertIs<VersionPreviewState.Ready>(listing.preview(1, preferences()).first { it != VersionPreviewState.Pending }).preview.picked)
        assertEquals(1, bench.fixture.fetches)
    }

    /** [alliance] 组第 [episode] 集的单集资源 */
    private fun episodeMedia(alliance: String, episode: Int): Media =
        (media(alliance) as DefaultMedia).copy(originalTitle = "[$alliance] 孤独摇滚 - 0$episode [1080P]", episodeRange = EpisodeRange.single(EpisodeSort(episode)))

    /**
     * 连载中, 第 1 集播出后 (1 月 2 日) 打开过整部的列表, 那时站上有 [earlier]; 第 2 集播出后 (1 月 5 日) 站上有 B 组第 2 集, 再打开整部的列表与预览,
     * 这时 [unreadable] 那几集的查询资料读不出. 返回再打开 4 分钟时的预览, 与读得出了再过 16 分钟的预览、列表
     */
    private suspend fun TestScope.reopenAfterSecondEpisode(earlier: List<Media>, unreadable: Set<Int>): Triple<VersionPreviewState, VersionPreviewState, VersionListView> {
        advanceTimeBy(1.days)
        info = twoEpisodes().copy(subjectInfo = context.subjectInfo!!.copy(airDate = PackedDate(1970, 1, 1), totalEpisodes = 12))
        perEpisodeInputs = true
        val bench = bench()
        val listing = bench.listing()
        bench.fixture.results = earlier
        val first = backgroundScope.launch { listing.versions(1).collect { } }
        advanceTimeBy(1.minutes)
        first.cancel()

        advanceTimeBy(3.days)
        bench.fixture.results = listOf(episodeMedia("B", 2))
        unreadableEpisodes = unreadable
        val views = mutableListOf<VersionListView>()
        val states = mutableListOf<VersionPreviewState>()
        val watching = backgroundScope.launch { listing.versions(1).collect { views += it } }
        val previewing = backgroundScope.launch { listing.preview(1, preferences()).collect { states += it } }
        advanceTimeBy(4.minutes)
        val waiting = states.last()
        unreadableEpisodes = emptySet()
        advanceTimeBy(16.minutes)
        watching.cancel()
        previewing.cancel()
        return Triple(waiting, states.last(), views.last())
    }

    // 验收 A166: 第 1 集时列过整部 (那时挑得出 A 组), 第 2 集播出后再打开, 要照它认版本的第 1 集资料读不出: 预览写没准备好, 不照第 1 集那一份写 A;
    // 读得出了照第 2 集挑上
    @Test
    fun `A166 a preview after a new episode aired does not keep the pick of the episode before while the previous episode cannot be read`() = runTest {
        val (waiting, after, view) = reopenAfterSecondEpisode(earlier = listOf(episodeMedia("A", 1)), unreadable = setOf(1001))
        assertIs<VersionPreviewState.NotReady>(waiting, "不照第 1 集那一份写 A: $waiting")
        assertEquals("B 1080P 简中", assertIs<VersionPreviewState.Ready>(after).preview.picked?.label)
        assertEquals(1002, view.episodeId)
    }

    // 验收 A166: 同上, 第 1 集时什么都没列到, 第 2 集的资料读不出: 预览写没准备好, 不照第 1 集那一份写「暂无符合偏好的版本」
    @Test
    fun `A166 a preview after a new episode aired does not keep the miss of the episode before while this episode cannot be read`() = runTest {
        val (waiting, after, _) = reopenAfterSecondEpisode(earlier = emptyList(), unreadable = setOf(1002))
        assertIs<VersionPreviewState.NotReady>(waiting, "不照第 1 集那一份写没有: $waiting")
        assertEquals("B 1080P 简中", assertIs<VersionPreviewState.Ready>(after).preview.picked?.label)
    }

    // 验收 A166 成对: 两集的资料都读得出时照第 2 集挑上 B (第 1 集那一份的 A 不留)
    @Test
    fun `A166 a preview after a new episode aired picks from the new episode when its data can be read`() = runTest {
        val (waiting, after, view) = reopenAfterSecondEpisode(earlier = listOf(episodeMedia("A", 1)), unreadable = emptySet())
        assertEquals("B 1080P 简中", assertIs<VersionPreviewState.Ready>(waiting).preview.picked?.label)
        assertEquals("B 1080P 简中", assertIs<VersionPreviewState.Ready>(after).preview.picked?.label)
        assertEquals(listOf("B 1080P 简中"), view.rows.map { it.version.name })
    }

    // 验收 A171: 第一次打开整部的列表, 外站一个都没答上来 (也没有上一次的): 列完了预览给终态 (这一次查不到), 不一直写「正在选择」;
    // 不自己重查 (J3a: 下次打开再查), 再打开时照常查、挑上
    @Test
    fun `A171 a first whole list where every site failed gives the preview an end state instead of choosing forever`() = runTest {
        info = twoEpisodes()
        val bench = bench()
        bench.fixture.error = IllegalStateException("connection reset")
        advanceTimeBy(1.days)
        val listing = bench.listing()
        val views = mutableListOf<VersionListView>()
        val states = mutableListOf<VersionPreviewState>()
        val watching = backgroundScope.launch { listing.versions(1).collect { views += it } }
        val previewing = backgroundScope.launch { listing.preview(1, preferences()).collect { states += it } }
        advanceTimeBy(1.minutes)
        assertTrue(views.last().unanswered && !views.last().listing, "${views.last()}")
        assertIs<VersionPreviewState.Unanswered>(states.last(), "列完了不写正在选择: $states")

        // 站恢复了: 开着不自己重查, 一小时后照旧
        bench.fixture.error = null
        bench.fixture.results = listOf(media("喵萌"))
        val fetches = bench.fixture.fetches
        advanceTimeBy(1.hours)
        assertIs<VersionPreviewState.Unanswered>(states.last(), "$states")
        assertEquals(fetches, bench.fixture.fetches)
        watching.cancel()
        previewing.cancel()

        val ready = listing.preview(1, preferences()).first { it is VersionPreviewState.Ready }
        assertNotNull(assertIs<VersionPreviewState.Ready>(ready).preview.picked, "再打开照常查")
    }

    // 验收 A171 成对: 这一集以前列到过, 这一次外站都没答上来: 预览照上一次的结果挑 (不是终态)
    @Test
    fun `A171 a whole list that failed this time keeps the preview of the results listed before`() = runTest {
        info = twoEpisodes()
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        assertNotNull(assertIs<VersionPreviewState.Ready>(listing.preview(1, preferences()).first { it != VersionPreviewState.Pending }).preview.picked)

        bench.fixture.error = IllegalStateException("connection reset")
        val views = mutableListOf<VersionListView>()
        val states = mutableListOf<VersionPreviewState>()
        val watching = backgroundScope.launch { listing.versions(1).collect { views += it } }
        val previewing = backgroundScope.launch { listing.preview(1, preferences()).collect { states += it } }
        // 打开时的重读做完了再按刷新
        advanceTimeBy(1.seconds)
        listing.refresh(1, force = true)
        advanceTimeBy(1.minutes)
        assertTrue(views.last().unanswered, "${views.last()}")
        assertNotNull(assertIs<VersionPreviewState.Ready>(states.last()).preview.picked, "$states")
        watching.cancel()
        previewing.cancel()
    }

    // 验收 A147: 分集表读得出、这一集的查询资料一时读不出: 预览照「正在选择」, 资料能读了自己再准备、再查, 不用重开
    @Test
    fun `A147 the preview waiting for an episode that cannot be read yet goes on by itself once it can`() = runTest {
        info = twoEpisodes()
        readable = false
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        val states = mutableListOf<VersionPreviewState>()
        backgroundScope.launch { listing.preview(1, preferences()).collect { states += it } }
        advanceTimeBy(30.seconds)
        val notReady = assertIs<VersionPreviewState.NotReady>(states.last(), "读不出: 写什么时候再读, 不算还在算: $states")
        assertEquals(testScheduler.currentTime - 30.seconds.inWholeMilliseconds + 1.minutes.inWholeMilliseconds, notReady.retryAtMillis)
        assertEquals(0, bench.fixture.fetches)

        readable = true
        advanceTimeBy(15.minutes)
        assertIs<VersionPreviewState.Ready>(states.last(), "资料能读了: 不用重开就接着查: $states")
        assertEquals(1, bench.fixture.fetches)
    }

    // 验收 A146: 外站答回来了、选源器一时分不了组: 不算列完, 不写刷新时刻; 选源器好了再分组、续期
    @Test
    fun `A146 a first listing the selector cannot group yet is not taken as done and is grouped once the selector is ready`() = runTest {
        info = twoEpisodes()
        val contexts = MutableSharedFlow<MediaSelectorContext>(replay = 1)
        val bench = bench(contexts)
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        val views = mutableListOf<VersionListView>()
        backgroundScope.launch { listing.versions(1).collect { views += it } }
        advanceTimeBy(1.minutes)
        assertTrue(views.none { it.refreshedAtMillis != null }, "没分出行不算列完: $views")

        contexts.emit(context)
        advanceTimeBy(30.seconds)
        val listed = views.last()
        assertNotNull(listed.refreshedAtMillis, "选源器好了: 分组、记列完")
        assertEquals(listOf(VersionStanding.PREFERRED), listed.rows.map { it.version.standing })
        assertEquals(1, bench.fixture.fetches, "照这一次查回来的分, 不再发请求")
    }

    // 验收 A146
    @Test
    fun `A146 a listing done again that the selector cannot group keeps the old rows and time until it can`() = runTest {
        info = twoEpisodes()
        var ready = true
        val bench = bench(flow { if (ready) emit(context) else awaitCancellation() })
        bench.fixture.results = listOf(media("喵萌"))
        advanceTimeBy(1.days)
        val listing = bench.listing()
        val first = listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }
        assertEquals(1, first.rows.size)

        // 按刷新: 外站答回了新的一路, 选源器这时分不了组
        ready = false
        bench.fixture.results = listOf(media("喵萌"), media("桜都"))
        advanceTimeBy(1.hours)
        listing.refresh(1, force = true)
        advanceTimeBy(1.minutes)
        val during = listing.versions(1).first()
        assertEquals(first.refreshedAtMillis, during.refreshedAtMillis, "没分出行: 照旧的刷新时刻")
        assertEquals(first.rows.map { it.version.key }, during.rows.map { it.version.key }, "照旧的行")

        ready = true
        advanceTimeBy(30.seconds)
        val after = listing.versions(1).first { it.refreshedAtMillis != first.refreshedAtMillis && !it.listing }
        assertEquals(2, after.rows.size)
        assertEquals(2, bench.fixture.fetches)
    }

    // 验收 A149: 一个外站答回了版本、另一个没答上来, 选源器一时分不了组: 收到的结果照样等选源器好了再分 (不用重开、不再发请求);
    // 整轮仍算没查全: 标未刷新、不写刷新时刻
    @Test
    fun `A149 a listing where one site failed and the selector cannot group yet is grouped once the selector is ready`() = runTest {
        info = twoEpisodes()
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikanSource)
        var ready = false
        var told = 0
        val bench = bench(flow { if (ready) emit(context) else awaitCancellation() }, onPreferredListed = { told++ }, airing = { AiringState.FINISHED })
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.results = listOf(media("喵萌"))
        mikanError = IllegalStateException("offline")
        advanceTimeBy(9.days)
        val listing = bench.listing()
        val views = mutableListOf<VersionListView>()
        backgroundScope.launch { listing.versions(1).collect { views += it } }
        advanceTimeBy(1.minutes)
        assertTrue(views.last().listing, "分不了组: 还在列, 不当成列完了没有: ${views.last()}")

        ready = true
        advanceTimeBy(1.minutes)
        val grouped = views.last()
        assertEquals(listOf(VersionStanding.PREFERRED), grouped.rows.map { it.version.standing }, "选源器好了: 照收到的分组, 不用重开: $grouped")
        assertTrue(grouped.partial && !grouped.listing, "$grouped")
        assertNull(grouped.refreshedAtMillis, "没查全: 不写刷新时刻")
        assertEquals(1, bench.fixture.fetches)
        assertEquals(1, told)
    }

    /** 蜜柑那一路 (桜都): 只在蜜柑上有 */
    private fun onMikan(): Media = (media("桜都") as DefaultMedia).copy(mediaSourceId = "mikan")

    private suspend fun VersionListing.relisted(): VersionListView {
        refresh(1, EPISODE, force = true)
        return versions(1, EPISODE).first { !it.listing && it.rows.isNotEmpty() && it.sources.none { s -> s is SourceListing.Searching } }
    }

    @Test
    fun `J1_6 a site that times out this time keeps its versions from last time marked not refreshed`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikanSource)
        val bench = bench()
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.results = listOf(media("喵萌"))
        mikanResults = listOf(onMikan())
        val listing = bench.listing()
        val first = listing.listed()
        assertEquals(setOf("喵萌", "桜都"), first.rows.mapTo(HashSet()) { it.version.best.properties.alliance })

        // 这次蜜柑没答上来: 它的那一路照上一次的列着, 标这次没刷新; 不算列完
        advanceTimeBy(1.hours)
        mikanError = IllegalStateException("timed out")
        val partial = listing.relisted()
        assertTrue(partial.partial)
        assertEquals(mapOf("喵萌" to false, "桜都" to true), partial.rows.associate { it.version.best.properties.alliance to it.notRefreshed })
        assertEquals(first.refreshedAtMillis, partial.refreshedAtMillis, "不续期")

        // 成对: 这次蜜柑正常答, 同一路照样在, 不标
        advanceTimeBy(1.hours)
        mikanError = null
        val answered = listing.relisted()
        assertTrue(!answered.partial)
        assertEquals(mapOf("喵萌" to false, "桜都" to false), answered.rows.associate { it.version.best.properties.alliance to it.notRefreshed })
    }

    @Test
    fun `J1_6 a site that answers empty clears its own versions while a failed site keeps its versions`() = runTest {
        sourceList = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikanSource)
        val bench = bench()
        bench.fixture.others = listOf(mikanInstance)
        bench.fixture.results = listOf(media("喵萌"))
        mikanResults = listOf(onMikan())
        val listing = bench.listing()
        val first = listing.listed()
        assertEquals(setOf("喵萌", "桜都"), first.rows.mapTo(HashSet()) { it.version.best.properties.alliance })

        // 这次动漫花园正常答了空 (撤下了), 蜜柑没答上来: 动漫花园的那一路清掉, 蜜柑的照上一次列着、标这次没刷新; 整轮不算列完、不续期
        advanceTimeBy(1.hours)
        bench.fixture.results = emptyList()
        mikanError = IllegalStateException("timed out")
        val partial = listing.relisted()
        assertTrue(partial.partial)
        assertEquals(mapOf("桜都" to true), partial.rows.associate { it.version.best.properties.alliance to it.notRefreshed })
        assertEquals(first.refreshedAtMillis, partial.refreshedAtMillis, "不续期")
    }

    @Test
    fun `A93 a whole list whose episodes cannot be read is not kept as listed and is prepared again when opened`() = runTest {
        // 条目、分集表这时读不到 (系列表知道在播): 不当成没开播、没有能列的, 不写刷新时刻
        info = null
        val bench = bench()
        bench.fixture.results = listOf(media("喵萌"))
        val listing = bench.listing()
        val views = mutableListOf<VersionListView>()
        val watching = backgroundScope.launch { listing.versions(1).collect { views += it } }
        advanceTimeBy(1.minutes)
        watching.cancel()
        assertEquals(0, bench.fixture.fetches)
        assertTrue(views.all { it.refreshedAtMillis == null && !it.notAired }, "不记成列完、不写开播后查找: $views")

        // 读得到了 (第 1 集已首发): 下次打开当场准备、查
        info = twoEpisodes()
        advanceTimeBy(1.days)
        val listed = listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }
        assertEquals(1, bench.fixture.fetches)
        assertEquals(listOf(VersionStanding.PREFERRED), listed.rows.map { it.version.standing })
    }

    @Test
    fun `A61 an automatic subscription without a version looks again when its whole list is opened`() = runTest {
        info = twoEpisodes()
        var waiting = true
        val bench = bench(waitingForVersion = { waiting })
        bench.fixture.results = emptyList()
        advanceTimeBy(1.days)
        val listing = bench.listing()
        assertEquals(emptyList(), listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }.rows)
        assertEquals(1, bench.fixture.fetches)

        // 两天后外站有了: 自动、还没有版本的, 打开时先照存着的显示, 再查一次
        advanceTimeBy(2.days)
        bench.fixture.results = listOf(media("喵萌"))
        val again = listing.versions(1).first { it.rows.isNotEmpty() && !it.listing }
        assertEquals(2, bench.fixture.fetches)
        assertEquals(listOf(VersionStanding.PREFERRED), again.rows.map { it.version.standing })

        // 10 分钟以内再开: 照刚查到的, 不重发; 过了 10 分钟再开照查
        advanceTimeBy(5.minutes)
        listing.versions(1).first { !it.listing }
        runCurrent()
        assertEquals(2, bench.fixture.fetches, "10 分钟以内不重发")
        advanceTimeBy(10.minutes)
        listing.versions(1).first { !it.listing }
        runCurrent()
        assertEquals(3, bench.fixture.fetches, "过了 10 分钟照查")

        // 成对: 已经有版本的, 存着的没过期照存着的列, 不另查 (一小时后再开, 这期间没有新的一集播出)
        waiting = false
        advanceTimeBy(1.hours)
        listing.versions(1).first { !it.listing }
        runCurrent()
        assertEquals(3, bench.fixture.fetches)
    }

    @Test
    fun `A61 an automatic subscription without a version looks again the first time its list is opened after a restart`() = runTest {
        info = twoEpisodes()
        var waiting = false
        val bench = bench(waitingForVersion = { waiting })
        bench.fixture.results = emptyList()
        advanceTimeBy(1.days)
        assertEquals(emptyList(), bench.listing().versions(1).first { it.refreshedAtMillis != null && !it.listing }.rows)
        assertEquals(1, bench.fixture.fetches)

        // 重启: 查询中心还存着两天前查到的空结果, 列表对象是新的. 外站已经有了, 自动、还没有版本的第一次打开就再查
        advanceTimeBy(2.days)
        waiting = true
        bench.fixture.results = listOf(media("喵萌"))
        val reopened = bench.listing()
        val first = reopened.versions(1).first { it.refreshedAtMillis != null && !it.listing }
        assertEquals(2, bench.fixture.fetches, "第一次打开就重查")
        assertEquals(listOf(VersionStanding.PREFERRED), first.rows.map { it.version.standing })

        // 成对: 已经有版本的, 重启后第一次打开照存着的 (7 天以内), 不另查
        waiting = false
        advanceTimeBy(1.hours)
        bench.fixture.results = emptyList()
        bench.listing().versions(1).first { it.refreshedAtMillis != null && !it.listing }
        runCurrent()
        assertEquals(2, bench.fixture.fetches)
    }

    @Test
    fun `E16 a pack counts only the episodes it names while a single episode route counts up to its latest`() = runTest {
        info = TestSubjectCollections.first().copy(
            episodes = (1..3).map { n ->
                EpisodeCollectionInfo(EpisodeInfo(1000 + n, EpisodeType.MainStory, sort = EpisodeSort(n), ep = EpisodeSort(n), airDate = PackedDate(1970, 1, n * 3)), UnifiedCollectionType.WISH)
            },
            recurrence = null,
        )
        val bench = bench()
        val pack = (media("合集组") as DefaultMedia).copy(episodeRange = EpisodeRange.range(EpisodeSort(2), EpisodeSort(3)), originalTitle = "[合集组] 孤独摇滚 [02-03] [1080P]")
        bench.fixture.results = listOf(pack, media("喵萌"))
        // 第 1 集 (1 月 3 日) 已首发、第 2 集还没有: 整部的列表列第 1 集
        advanceTimeBy(3.days)
        val listing = bench.listing()
        val rows = listing.versions(1).first { it.refreshedAtMillis != null && !it.listing }.rows.map { it.version }
        val packed = rows.single { it.best.properties.alliance == "合集组" }
        val single = rows.single { it.best.properties.alliance == "喵萌" }
        assertEquals(setOf(EpisodeSort(2), EpisodeSort(3)), listing.routeEpisodes(1, packed.key), "第 1 集不往前推")
        assertNull(listing.otherVersionWith(1, single.key, EpisodeSort(1)), "只有第 2–3 集的合集不算有第 1 集")
        assertEquals(packed.name, listing.otherVersionWith(1, single.key, EpisodeSort(3))?.label)
        // 成对: 单集发布的一路照出到的最新一集推前面都有
        assertEquals(setOf(EpisodeSort(1), EpisodeSort(2)), listing.routeEpisodes(1, single.key))
    }
}
