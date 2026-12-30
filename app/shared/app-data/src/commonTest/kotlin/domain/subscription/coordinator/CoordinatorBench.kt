/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.subject.SplitSeason
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.data.models.subject.TestSubjectCollections
import me.him188.ani.app.data.repository.subject.CollectionFetchedAt
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.episode.SubjectTimeHints
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.engine.DummyMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.continuation.EpisodeContinuation
import me.him188.ani.app.domain.media.continuation.LineageResolution
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.AddDownloadUseCase
import me.him188.ani.app.domain.media.download.DownloadTestCache
import me.him188.ani.app.domain.media.download.DownloadTestStorage
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequests
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.download.supervisor.MemoryRequestStore
import me.him188.ani.app.domain.media.query.Query
import me.him188.ani.app.domain.media.query.QueryCenterFixture
import me.him188.ani.app.domain.media.query.QueryWhat
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.media.selection.GroupingEvent
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.media.selector.MediaSelectorContext
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.AiredFacts
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionNews
import me.him188.ani.app.domain.subscription.facts.EpisodeQueryInput
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.facts.SubscriptionFacts
import me.him188.ani.app.domain.subscription.rules.EpisodeEdit
import me.him188.ani.app.domain.subscription.rules.keptSince
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.found

/**
 * 协调器的测试装配 (协调器的测试与读模型的测试共用): 真的查询中心 (一个源 dmhy, 见 [QueryCenterFixture])、真的选源服务与下载监督, 记录给只放在内存里的
 * ([Records]); 选源服务 [selector] 与事实 [facts] 也给出来 (读模型的测试拿它们装版本列表). 条目三集 ([info]), 日期在 1970 年; [coordinatorBench] 先把测试的虚拟时间推到「现在」1970-01-28 12:00Z.
 */
internal class CoordinatorBench(
    val fixture: QueryCenterFixture,
    val records: Records,
    val coordinator: SubscriptionCoordinator,
    val supervisor: DownloadSupervisor,
    val selector: SourceSelectionService,
    val facts: SubscriptionFacts,
    /** 下载存在这里 (测试里改它们的状态: 下好了、失败了) */
    val storage: DownloadTestStorage,
    /** 各份下载的持久记录 */
    val cacheRecords: MutableStateFlow<List<MediaCacheSave>>,
) {
    /** 第 [episodeId] 集的各份连同持久记录在别处删掉了 (缓存页、控制台、看过后删) */
    fun deletedElsewhere(episodeId: Int) {
        storage.listFlow.value = storage.listFlow.value.filterNot { it.metadata.episodeId == episodeId.toString() }
        cacheRecords.value = cacheRecords.value.filterNot { it.metadata.episodeId == episodeId.toString() }
    }

    class Continuation : EpisodeContinuation {
        fun lineageOf2(media: Media): PlaybackLineage =
            TorrentLineage(media.mediaSourceId, null, media.properties.alliance, media.properties.resolution, media.properties.subtitleLanguageIds)

        override fun owns(media: Media) = true
        override suspend fun lineageOf(media: Media): PlaybackLineage = lineageOf2(media)
        override fun continues(lineage: PlaybackLineage, candidate: Media) = lineageOf2(candidate) == lineage
        override suspend fun resolve(lineage: PlaybackLineage, request: MediaFetchRequest) = LineageResolution.NotFound
    }

    /** 只记在内存里的记录: 同真的存法一样, 写了没变的不发变更 */
    class Records(var subject: RecordedSubject) : CoordinatorRecords {
        val changesFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 64)

        /** 这一部也不订了 (一部都不剩) */
        var gone = false

        /** 订阅设置 (改了要自己发 [changesFlow]) */
        var settings = SubscriptionSettings()

        /** 订阅记录这会儿没读出来 (IO 错): 快照是空的、标着没读出来 */
        var readFailed = false

        /** 记录丢了 (内容坏了读不懂, 当没有): 快照是空的, 也没有取消的记录 */
        var lost = false

        /** 当前用户档还留着这一部的新剧集通知 */
        var noticed = false
        override suspend fun snapshot() = when {
            readFailed -> RecordSnapshot(SubscriptionSettings(), emptyMap(), readFailed = true)
            lost -> RecordSnapshot(SubscriptionSettings(), emptyMap())
            // 不订了: 记录里写着取消了
            gone -> RecordSnapshot(settings, emptyMap(), ended = setOf(subject.subjectId))
            else -> RecordSnapshot(settings, mapOf(subject.subjectId to subject), noticed = if (noticed) setOf(subject.subjectId) else emptySet())
        }
        override val changes: Flow<Unit> get() = changesFlow

        /** 记录真改了几回 (同样的输入不该一轮一轮地改) */
        var writes = 0

        /** 照 [change] 改, 变了才发 */
        private inline fun update(change: (RecordedSubject) -> RecordedSubject) {
            val next = change(subject)
            if (next == subject) return
            subject = next
            writes++
            changesFlow.tryEmit(Unit)
        }

        override suspend fun versionPicked(subjectId: Int, version: PickedVersion) = update {
            val first = it.version.inUse == null
            it.copy(version = it.version.copy(auto = version.keptSince(it.version.inUse), miss = null), news = if (first) VersionNews(version.pickedAtMillis) else it.news)
        }

        override suspend fun versionMissed(subjectId: Int, miss: VersionMiss, dropAuto: Boolean) =
            update { it.copy(version = it.version.copy(auto = it.version.auto.takeUnless { dropAuto }, miss = miss)) }

        override suspend fun lagLearned(subjectId: Int, lineageKey: String, sampleMillis: Long) {}

        override suspend fun requestHandled(subjectId: Int, requestedAtMillis: Long) =
            update { if (it.request?.requestedAtMillis == requestedAtMillis) it.copy(request = null) else it }

        override suspend fun airedRead(subjectId: Int, aired: Set<Int>) = update {
            if (!it.download.airedUnread) it
            else it.copy(
                download = it.download.copy(airedUnread = false),
                episodes = it.episodes + aired.filter { id -> it.episode(id).state == null }.associateWith { episodeRecord(state = EpisodeState.WANT) },
            )
        }

        override suspend fun episodesEdited(subjectId: Int, subscribedAtMillis: Long, edits: Map<Int, List<EpisodeEdit>>) = update { s ->
            if (s.subscribedAtMillis != subscribedAtMillis) s
            else s.copy(episodes = s.episodes + edits.mapValues { (id, list) -> list.fold(s.episode(id)) { acc, edit -> edit.applyTo(acc) } }.filterValues { !it.isEmpty })
        }

        /** 你按的一次改动 (命令那一层改记录; 测试直接改) */
        fun userEdit(change: (RecordedSubject) -> RecordedSubject) = update(change)
    }

    /**
     * 协调器记的那个文件. 记的里没有错峰的数 (salt) 时读出来带上 [SALT]: 应用里每台设备头一次随机取一个, 测试里固定,
     * 不然各部看的时刻每次跑错开的分钟数不同 (0~29 分钟), 跟别的查询凑不凑到一起、发几次请求跟着变
     */
    class MemoryFile : CoordinatorMemory.File {
        var saved: CoordinatorMemoryState? = null
        override suspend fun read(): CoordinatorMemoryState = (saved ?: CoordinatorMemoryState()).let { if (it.salt == 0) it.copy(salt = SALT) else it }
        override suspend fun write(state: CoordinatorMemoryState): Boolean {
            saved = state
            return true
        }
    }

    companion object {
        /** 测试里各台「设备」的错峰的数: 第 1 部错开 15 分钟 (见 LookTimes.offsetOf) */
        const val SALT = 14

        val info: SubjectCollectionInfo = TestSubjectCollections.first().let { base ->
            base.copy(
                subjectInfo = base.subjectInfo.copy(subjectId = 1, name = "孤独摇滚", nameCn = "孤独摇滚"),
                episodes = (1..3).map { n ->
                    EpisodeCollectionInfo(
                        EpisodeInfo(1000 + n, EpisodeType.MainStory, sort = EpisodeSort(n), ep = EpisodeSort(n), airDate = PackedDate(1970, 1, 13 + 7 * n)),
                        UnifiedCollectionType.WISH,
                    )
                },
                recurrence = null,
            )
        }

        val context = MediaSelectorContext.EmptyForPreview.copy(
            subjectInfo = SubjectInfo.Empty.copy(name = "孤独摇滚", nameCn = "孤独摇滚"),
            episodeInfo = EpisodeInfo(1002, EpisodeType.MainStory, sort = EpisodeSort(2), ep = EpisodeSort(2)),
            sourceCategories = mapOf("dmhy" to SourceCategory.BT, "mikan" to SourceCategory.BT, "web" to SourceCategory.WEB),
        )

        /** 只要 BT 的选源偏好 */
        val btOnly = SelectionPreferences(MediaPreference.Empty, MediaPreference.PlatformDefault, MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.BT)))

    }
}
internal fun TestScope.coordinatorBench(
    subject: RecordedSubject,
    preferences: () -> SelectionPreferences = { CoordinatorBench.btOnly },
    preferenceChanges: Flow<VersionPreferenceKind> = emptyFlow(),
    sources: List<QuerySource> = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false)),
    /** 建这条资源的下载时抛的 (比如网盘登录过期); 不抛为 null */
    createFailure: (Media) -> Throwable? = { null },
    /** 此刻已播出的正片与本机已有的; 读不出为 null */
    airedOf: (subjectId: Int) -> AiredFacts? = { null },
    /** 作品此刻播没播完 */
    airingOf: (subjectId: Int) -> AiringState = { AiringState.AIRING },
    /** 当前用户档看过的集 (变了叫醒协调器) */
    watched: Flow<Map<Int, Set<Int>>> = flowOf(emptyMap()),
    /** 本地的条目与分集 (看过的集照分集的收藏类型) */
    info: SubjectCollectionInfo = CoordinatorBench.info,
    /** 从 bgm 对这一部的进度; 对成了为 true */
    refreshProgressOf: suspend (subjectId: Int) -> Boolean = { true },
    /** 从 bgm 刷这一部的条目与分集; 刷成了为 true */
    refreshCollectionOf: suspend (subjectId: Int) -> Boolean = { false },
    /** 从 bgm 只刷这一部的条目 */
    refreshSubjectOf: suspend (subjectId: Int) -> Boolean = { false },
    /** 本地库里这一部上次取到的时刻; 本地没有为 null */
    fetchedAtOf: (subjectId: Int) -> CollectionFetchedAt? = { null },
    /** 协调器记的那份文件 (重启前后同一份) */
    memoryFile: CoordinatorBench.MemoryFile = CoordinatorBench.MemoryFile(),
    /** 读这一部的条目 (新订上的第一次要联网补的也在这里; 读不出来为 null); 默认当场给 [info] */
    collectionOf: suspend (subjectId: Int) -> SubjectCollectionInfo? = { info },
    /** 读开着的源; 默认当场给 [sources] */
    sourcesOf: suspend () -> List<QuerySource> = { sources },
    /** 数据源列表里有、停用着的源 (J4.4 分停用与删掉) */
    disabledSourcesOf: suspend () -> Set<String> = { emptySet() },
    /** 数据源列表变了 (启用、停用、增删) */
    sourceChanges: Flow<Unit> = emptyFlow(),
    /** 放送时刻换了一版 */
    timesChanges: Flow<Unit> = emptyFlow(),
    /** 有网盘登录上了 (J3a) */
    driveSignIns: Flow<Unit> = emptyFlow(),
    /** J5.2 版本列表列着的里用的那一路以外出到这一集的版本 */
    otherListed: (subjectId: Int, versionKey: String, sort: EpisodeSort) -> OtherVersion? = { _, _, _ -> null },
    /** 最近别的数据源有没有答上来过 (J4.2 / J4.3); 默认答上来过 */
    answeredSinceOf: (sinceMillis: Long, except: Set<String>) -> Boolean = { _, _ -> true },
    /** 查这一集要的 (选源的输入) 读得出来; 默认都读得出 */
    episodeReadable: (episodeId: Int) -> Boolean = { true },
    /** 下载监督多久自己看一次 (到点再试的建不成、建时报的挡照它); 默认看得很稀, 免得推时间时一直转 */
    supervisorTick: Duration = 365.days,
    /** 下载存到的那一处的引擎 (要当 BT 下载时给 BT 的) */
    storageEngine: MediaCacheEngine = DummyMediaCacheEngine("test-storage"),
    /** 这个进程的用户档与还在的那几个档 (R5a 只在打开下载的那个档里补定) */
    profileId: Int = 1,
    profileExists: (Int) -> Boolean = { true },
    /** 选源那边的上下文准备好了没有 (没准备好时选源服务给不出版本, J3a「没准备好」) */
    contextReady: () -> Boolean = { true },
    /** 资源认是哪一路 (在线源的一路照它认: 用的那一路是在线线路的测试给 WebSourceContinuation) */
    continuation: EpisodeContinuation = CoordinatorBench.Continuation(),
    /** 选源服务真分了一次版本 (没记着、也没别人在分) */
    onGrouped: (GroupingEvent) -> Unit = {},
    /** 系列关系表上这一部的首播日期; 表上没有为 null */
    seriesAirDate: (subjectId: Int) -> PackedDate? = { null },
): CoordinatorBench {
    // 测试的虚拟时间推到「现在」(1970-01-28 12:00Z); 下载监督的定时看得很稀, 免得推时间时一直转
    advanceTimeBy(27.days + 12.hours)
    val fixture = QueryCenterFixture(this)
    fixture.openable = false
    val selector = SourceSelectionService(
        contexts = { bundle, _ ->
            val context = CoordinatorBench.context.copy(episodeInfo = bundle.episodeCollectionInfo.episodeInfo)
            flowOf(if (contextReady()) context else context.copy(subjectFinished = null))
        },
        continuation = continuation,
        sourceNames = { emptyMap() },
        computeContext = coroutineContext[ContinuationInterceptor]!!,
        onGrouped = onGrouped,
    )
    val storage = DownloadTestStorage(engine = storageEngine)
    val records = MutableStateFlow<List<MediaCacheSave>>(emptyList())
    // 同应用里删一份: 连它的持久记录一起删
    storage.onDelete = { cache ->
        records.value = records.value.filterNot {
            it.origin.mediaId == cache.origin.mediaId && it.metadata.subjectId == cache.metadata.subjectId && it.metadata.episodeId == cache.metadata.episodeId
        }
    }
    val supervisor = DownloadSupervisor(
        manager = MediaDownloadManager(listOf(storage), backgroundScope),
        records = records,
        store = DownloadRequests(MemoryRequestStore()),
        addDownload = object : AddDownloadUseCase {
            override suspend fun invoke(subject: SubjectInfo, episode: EpisodeInfo, media: Media, metadata: MediaCacheMetadata, splitSeason: SplitSeason?): MediaCache {
                createFailure(media)?.let { throw it }
                val cache = DownloadTestCache(CachedMedia(media, storage.mediaSourceId, ResourceLocation.LocalFile("/cache/${media.mediaId}")), metadata)
                storage.listFlow.value += cache
                records.value += MediaCacheSave(media, metadata, MediaCacheEngineKey("test"))
                return cache
            }
        },
        subjectOf = { subjectId, episodeId ->
            info.subjectInfo.takeIf { it.subjectId == subjectId }
                ?.let { subjectInfo -> info.episodes.firstOrNull { it.episodeInfo.episodeId == episodeId }?.let { subjectInfo to it.episodeInfo } }
        },
        torrent = null,
        locations = null,
        pausedForSpace = flowOf(emptySet()),
        scope = backgroundScope,
        clock = { testScheduler.currentTime },
        ioContext = EmptyCoroutineContext,
        tick = supervisorTick,
    )
    val facts = object : SubscriptionFacts {
        override fun now(): Long = testScheduler.currentTime
        override fun timeZone(): TimeZone = TimeZone.UTC
        override suspend fun collection(subjectId: Int): SubjectCollectionInfo? = collectionOf(subjectId)
        override suspend fun refreshCollection(subjectId: Int): Boolean = refreshCollectionOf(subjectId)
        override suspend fun refreshProgress(subjectId: Int): Boolean = refreshProgressOf(subjectId)
        override suspend fun refreshSubject(subjectId: Int): Boolean = refreshSubjectOf(subjectId)
        override suspend fun fetchedAt(subjectId: Int): CollectionFetchedAt? = fetchedAtOf(subjectId)
        override suspend fun timeHints(subjectId: Int, info: SubjectCollectionInfo): SubjectTimeHints = SubjectTimeHints.None
        override fun watchedFlow(subjectIds: Set<Int>): Flow<Map<Int, Set<Int>>> = watched
        override suspend fun sources(): List<QuerySource> = sourcesOf()
        override suspend fun disabledSources(): Set<String> = disabledSourcesOf()
        override val sourcesChanged: Flow<Unit> get() = sourceChanges
        override val timesChanged: Flow<Unit> get() = timesChanges
        override val signedInToDrive: Flow<Unit> get() = driveSignIns
        override fun answeredSince(sinceMillis: Long, except: Set<String>): Boolean = answeredSinceOf(sinceMillis, except)
        override suspend fun episode(subjectId: Int, episodeId: Int): EpisodeQueryInput? {
            if (!episodeReadable(episodeId)) return null
            val episode = info.episodes.first { it.episodeInfo.episodeId == episodeId }
            val bundle = SubjectEpisodeInfoBundle(1, episodeId, info, episode, SubjectSeriesInfo.Fallback, subjectCompleted = false)
            return EpisodeQueryInput(bundle, QueryCenterFixture.request(1, episodeId - 1000))
        }

        override suspend fun aired(subjectId: Int): AiredFacts? = airedOf(subjectId)
    }
    val fake = CoordinatorBench.Records(subject)
    val coordinator = SubscriptionCoordinator(
        records = fake,
        facts = facts,
        queries = fixture.center,
        selector = selector,
        downloads = supervisor,
        memory = CoordinatorMemory(memoryFile),
        preferences = { preferences() },
        airing = { ids -> ids.associateWith(airingOf) },
        seriesAirDate = seriesAirDate,
        preferenceChanges = preferenceChanges,
        otherListed = otherListed,
        scope = backgroundScope,
        clock = { testScheduler.currentTime },
        profileId = { profileId },
        profileExists = profileExists,
    )
    return CoordinatorBench(fixture, fake, coordinator, supervisor, selector, facts, storage, records)
}
