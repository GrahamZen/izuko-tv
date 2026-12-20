/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SplitSeason
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.domain.media.TestMediaList
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.download.AddDownloadUseCase
import me.him188.ani.app.domain.media.download.DownloadTestCache
import me.him188.ani.app.domain.media.download.DownloadTestStorage
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequests
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.download.supervisor.MemoryRequestStore
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.media.download.testMetadata
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.coroutines.EmptyCoroutineContext

/**
 * 订阅记录测试用的文件 (内存里的, 见 [RecordFile] 为什么): 整机一份与 1~[PROFILES] 号用户档各一份. [hold] 以后写文件停在那里
 * (模拟写得慢、一直占着锁), [release] 时接着写.
 */
/**
 * 测订阅记录用的内存文件. [advanced]: 整机那份一开始打开着高级订阅 (这里的用例多半测的是高级订阅那一整套, 产品设计 4a); null = 整机那份没有文件 (出厂)
 */
internal class TestRecordFiles(advanced: Boolean? = true) {
    private var gate: CompletableDeferred<Unit>? = null

    inner class MemoryFile<T> : RecordFile<T> {
        var saved: T? = null
        var writes = 0

        /** 写不进 (盘满、出错): 写返回 false, 存的不变 */
        var failing = false

        /** 接下来这么多次写不进 (一时出错), 之后照常 */
        var failNext = 0

        /** 读出 IO 错 (盘一时读不了): 读返回 null, 文件原样留着 */
        var readFailing = false
        override var readFailed = false
        override suspend fun read(): T? {
            readFailed = readFailing
            return if (readFailing) null else saved
        }
        override suspend fun write(value: T): Boolean {
            gate?.await()
            if (failing) return false
            if (failNext > 0) {
                failNext--
                return false
            }
            saved = value
            writes++
            return true
        }
    }

    /** 整机那份: 照 [advanced] 一开始有没有文件、开没开高级订阅 */
    val deviceFile = MemoryFile<SubscriptionStoreState>().apply { saved = advanced?.let { SubscriptionStoreState(settings = SubscriptionSettings(advanced = it)) } }
    private val profileFiles = (1..PROFILES).associateWith { MemoryFile<SubscriptionProfileState>() }

    /** 第 [profile] 号用户档的那份 */
    fun profileFile(profile: Int): MemoryFile<SubscriptionProfileState> = profileFiles.getValue(profile)

    /** 第 [profile] 号用户档在用这台电视 (一个进程) 时的存储 */
    fun store(profile: Int = 1, clock: () -> Long): SubscriptionRecordStore = SubscriptionRecordStore(deviceFile, profileFile(profile), clock = clock)

    /** 整机那份此刻存的 (没写过为出厂的) */
    fun device(): SubscriptionStoreState = deviceFile.saved ?: SubscriptionStoreState()

    /** 第 [profile] 号用户档那份此刻存的 */
    fun profile(profile: Int): SubscriptionProfileState = profileFile(profile).saved ?: SubscriptionProfileState()

    fun hold() {
        gate = CompletableDeferred()
    }

    fun release() {
        gate?.complete(Unit)
        gate = null
    }

    private companion object {
        const val PROFILES = 3
    }
}

/**
 * 订阅命令测试用的真下载监督 (同 DownloadSupervisorTest 的装法): 内存里的缓存存储与持久记录, 建下载就是在存储里加一份.
 */
internal class TestDownloads(private val scope: TestScope) {
    val storage = DownloadTestStorage()
    private val manager = MediaDownloadManager(listOf(storage), scope.backgroundScope)
    private val records = MutableStateFlow<List<MediaCacheSave>>(emptyList())

    /** 下载那边记的 (请求、各份的归属、要删的; 跨 [restart] 留着) */
    val requests = MemoryRequestStore()

    /** 这几集建下载时读不到条目与这一集 (请求留在排队里不建) */
    var unreadEpisodes: Set<Int> = emptySet()

    /** 建的时候加进下载列表以后停在这里, 完成了才返回 (不为 null 时) */
    var gate: CompletableDeferred<Unit>? = null

    /** 建下载时交来的指定文件 (cacheId → 种子里的路径; 没指定的不记) */
    val filesInTorrent = HashMap<String, String>()

    /** 这一个「进程」里的下载监督跑在这里; [restart] 时停掉 */
    private var process = Job(scope.backgroundScope.coroutineContext[Job])

    var supervisor = newSupervisor()
        private set

    /** 应用被收掉又起来: 停掉这个下载监督, 照存下的请求起一个新的; 下载与持久记录还在 */
    fun restart() {
        process.cancel()
        process = Job(scope.backgroundScope.coroutineContext[Job])
        supervisor = newSupervisor()
    }

    private fun newSupervisor() = DownloadSupervisor(
        manager = manager,
        records = records,
        store = DownloadRequests(requests),
        addDownload = object : AddDownloadUseCase {
            override suspend fun invoke(
                subject: SubjectInfo,
                episode: EpisodeInfo,
                media: Media,
                metadata: MediaCacheMetadata,
                splitSeason: SplitSeason?,
            ): MediaCache = add(media, metadata).also { gate?.await() }

            override suspend fun invoke(
                subject: SubjectInfo,
                episode: EpisodeInfo,
                media: Media,
                metadata: MediaCacheMetadata,
                fileInTorrent: String?,
                splitSeason: SplitSeason?,
            ): MediaCache = add(media, metadata).also { cache -> fileInTorrent?.let { filesInTorrent[cache.cacheId] = it } }.also { gate?.await() }
        },
        subjectOf = { subjectId, episodeId ->
            if (episodeId in unreadEpisodes) null
            else SubjectInfo.Empty.copy(subjectId = subjectId) to EpisodeInfo(episodeId = episodeId, type = EpisodeType.MainStory, sort = EpisodeSort(episodeId))
        },
        torrent = null,
        locations = null,
        pausedForSpace = flowOf(emptySet()),
        scope = CoroutineScope(scope.backgroundScope.coroutineContext + process),
        clock = { scope.testScheduler.currentTime },
        ioContext = EmptyCoroutineContext,
    )

    private fun add(media: Media, metadata: MediaCacheMetadata): DownloadTestCache {
        val cache = DownloadTestCache(CachedMedia(media, storage.mediaSourceId, ResourceLocation.LocalFile("/cache/${media.mediaId}")), metadata)
        storage.listFlow.value += cache
        records.value += MediaCacheSave(media, metadata, MediaCacheEngineKey("test"))
        return cache
    }

    /**
     * 第 [subjectId] 部第 [episodeId] 集的一份 (资源 [mediaId], 给了 [hash] 的是那个种子的磁力链接): [owner] (那一次订阅) 交请求建的, 为 null 是订阅外的
     * (用户自己缓存的); [finished] = 下好了; [lineageKey] 是订阅建的那一份请求记的那一路. 返回它的 cacheId.
     */
    suspend fun copy(
        subjectId: Int,
        episodeId: Int,
        owner: DownloadOwner.Subscription? = null,
        finished: Boolean = false,
        mediaId: String = "m$subjectId-$episodeId",
        hash: String? = null,
        named: Boolean = true,
        lineageKey: String? = null,
    ): String {
        val media = TestMediaList.first().let { base ->
            base.copy(mediaId = mediaId, download = hash?.let { ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$it") } ?: base.download)
        }
        val cache = if (owner == null) {
            add(media, testMetadata(episodeId, subjectId).let { if (named) it else it.copy(subjectNames = emptyList()) })
        } else {
            supervisor.submit(DownloadRequest(owner, subjectId, episodeId, media, lineageKey = lineageKey))
            val listed = supervisor.downloads.filterNotNull().first { list -> list.any { it.owner == owner && it.episodeId == episodeId && it.mediaId == mediaId } }
            val cacheId = listed.first { it.owner == owner && it.episodeId == episodeId && it.mediaId == mediaId }.cacheId
            storage.listFlow.value.first { it.cacheId == cacheId }
        }
        if (finished) (cache as DownloadTestCache).state.value = MediaCacheState.COMPLETED
        // 等下载监督列出它 (下好了的等列成下好了)
        supervisor.downloads.filterNotNull().first { list -> list.any { it.cacheId == cache.cacheId && it.finished == finished } }
        return cache.cacheId
    }

    /** [cacheId] 那一份下到了 [downloadedBytes] 字节 (共 1000): 等下载监督列出它有进度 */
    suspend fun moved(cacheId: String, downloadedBytes: Long = 100) {
        (storage.listFlow.value.first { it.cacheId == cacheId } as DownloadTestCache).fileStats.value =
            MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = downloadedBytes.bytes)
        supervisor.downloads.filterNotNull().first { list -> list.any { it.cacheId == cacheId && it.progress > 0f } }
    }

    /** 此刻下载监督列的各份 */
    suspend fun copies(): List<SupervisedDownload> = supervisor.downloads.filterNotNull().first()

    /** [cacheId] 那一份下好了 / 下到一半出错了 */
    fun finish(cacheId: String, state: MediaCacheState = MediaCacheState.COMPLETED) {
        (storage.listFlow.value.first { it.cacheId == cacheId } as DownloadTestCache).state.value = state
    }

    /** 存储里还在的那几份 */
    fun cacheIds(): Set<String> = storage.listFlow.value.mapTo(HashSet()) { it.cacheId }

    /** [cacheId] 那一份的完整身份 (存储里有几份同一个 cacheId 时取第一份; 存储里没有的照它编一个, 认不出是谁的) */
    fun keyOf(cacheId: String): MediaCacheKey = storage.listFlow.value.firstOrNull { it.cacheId == cacheId }?.mediaCacheKey ?: MediaCacheKey(cacheId, "0", "0")

    /** [cacheId] 那一份连同持久记录在别处删掉了 (缓存页、手机控制台、看过后删: 不经订阅、不经下载监督); 等下载监督列出它没了 */
    suspend fun deletedElsewhere(cacheId: String) {
        storage.listFlow.value = storage.listFlow.value.filterNot { it.cacheId == cacheId }
        records.value = records.value.filterNot { MediaCache.calculateCacheId(it.origin.mediaId, it.metadata) == cacheId }
        supervisor.downloads.filterNotNull().first { list -> list.none { it.cacheId == cacheId && it.presence != Presence.GONE } }
    }
}
