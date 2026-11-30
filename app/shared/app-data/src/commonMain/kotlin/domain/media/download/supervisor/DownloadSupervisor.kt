/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.engine.TorrentEngineAccess
import me.him188.ani.app.domain.media.cache.engine.UnsafeTorrentEngineAccessApi
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.download.AddDownloadUseCase
import me.him188.ani.app.domain.media.download.DownloadSnapshot
import me.him188.ani.app.domain.media.download.DownloadSpaceGuard
import me.him188.ani.app.domain.media.download.MediaDownload
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.fetch.create
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveApiException
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.usableSpace
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 下载监督: 照「要哪一集的哪一条资源」建、取消、删下载, 给出每一份的归属、在不在、问题 (见 docs/contributing/code/media/media-downloads.md 「下载监督」).
 * 不判该不该下、下几集 (那是要的人的事); 让路照旧在缓存层 (PlaybackYieldingGate、TorrentPlaybackYield).
 *
 * - 命令都可以重复调: 已经有的给那一份, 已经不在的当成功.
 * - 归属记在 [owners]; 没记的下载归 [DownloadOwner.Other].
 * - 在不在分「读得到」「读不到」「刚建」「没了」([Presence]); 下载列表一时没有而持久记录 ([records]) 还在的算读不到.
 * - 问题与起点见 [DownloadProblems], 起点只在这个进程里算.
 * - 整机的挡 ([deviceHold]): 选的缓存位置用不了、新缓存的位置空间不够; 建 BT、网盘下载时的挡由 [ensure] 当场报.
 *
 * @param records 缓存的持久记录 (元数据)
 * @param pausedForSpace 因空间不足停下的下载 (见 [DownloadSpaceGuard.pausedForSpace])
 * @param ioContext 读剩余空间 (读盘) 在这里跑
 */
class DownloadSupervisor internal constructor(
    private val manager: MediaDownloadManager,
    private val records: Flow<List<MediaCacheSave>>,
    private val owners: DownloadOwners,
    private val addDownload: AddDownloadUseCase,
    private val torrent: TorrentEngineAccess?,
    private val locations: MediaCacheLocations?,
    pausedForSpace: Flow<Set<String>>,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { currentTimeMillis() },
    private val freeBytes: (SystemPath) -> Long? = { it.usableSpace() },
    ioContext: CoroutineContext = Dispatchers.IO_,
    tick: Duration = TICK,
) {
    private val watch = ProgressWatch()
    private val ticks: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(tick)
        }
    }

    /** 各份下载 (谁建的都在); 各存储还没读完时为 null */
    @OptIn(ExperimentalCoroutinesApi::class)
    val downloads: StateFlow<List<SupervisedDownload>?> =
        combine(listedSnapshots(), records, owners.state, pausedForSpace, ticks) { listed, saves, owned, paused, _ ->
            supervised(listed, saves, owned, paused, clock())
        }.stateIn(scope, SharingStarted.Eagerly, null)

    /** 整机挡着新下载的原因 ([DeviceHold.STORAGE]、[DeviceHold.LOW_SPACE]); 不挡为 null */
    val deviceHold: StateFlow<DeviceHold?> =
        (locations?.let { location -> combine(location.selectedLocationState, ticks) { _, _ -> holdNow() } } ?: flowOf(null))
            .distinctUntilChanged()
            .flowOn(ioContext)
            .stateIn(scope, SharingStarted.Eagerly, null)

    private val lock = SynchronizedObject()
    private val ensuring = HashMap<EnsureKey, Deferred<EnsureResult>>()

    init {
        // 没了的记下从几点没的, 留够了清掉 (不等要的人回话)
        scope.launch {
            downloads.filterNotNull().collect { list ->
                owners.reconcile(list.filter { it.presence == Presence.GONE }.mapTo(HashSet()) { it.cacheId }, clock())
            }
        }
    }

    /** 各份下载 (按 cacheId) 此刻的问题; 没有问题的不列. 缓存管理页显示它 */
    val problems: Flow<Map<String, DownloadProblem>> = downloads.filterNotNull()
        .map { list -> list.mapNotNull { download -> download.problem?.let { download.cacheId to it } }.toMap() }
        .distinctUntilChanged()

    /** [owner] 的各份 */
    fun downloadsOf(owner: DownloadOwner): Flow<List<SupervisedDownload>> =
        downloads.filterNotNull().map { list -> list.filter { it.owner == owner } }.distinctUntilChanged()

    /**
     * 要 [owner] 为 [subject] 的 [episode] 下 [media]: 已经有一份 (谁建的都算) 给 [EnsureResult.Exists], 没有就建.
     * 同一集同一条资源同时要两次只建一次. 要的人取消了等待, 已经开始建的照建完.
     */
    suspend fun ensure(owner: DownloadOwner, subject: SubjectInfo, episode: EpisodeInfo, media: Media): EnsureResult {
        val key = EnsureKey(subject.subjectId, episode.episodeId, media.mediaId)
        val job = synchronized(lock) {
            ensuring[key] ?: scope.async(start = CoroutineStart.LAZY) {
                try {
                    create(owner, subject, episode, media)
                } finally {
                    synchronized(lock) { ensuring.remove(key) }
                }
            }.also {
                ensuring[key] = it
                it.start()
            }
        }
        return job.await()
    }

    /**
     * 停掉、删掉还没下完的 [cacheId]: 已经不在的当成功; 已经下完的不删, 也当成功 (只有 [delete] 删下完的).
     * 删不成 (BT 服务没连上、记录还没恢复) 为 false.
     */
    suspend fun cancel(cacheId: String): Boolean {
        val cache = manager.findCaches { it.cacheId == cacheId }.firstOrNull() ?: return true.also { owners.forget(cacheId) }
        if (cache.state.first() == MediaCacheState.COMPLETED) return true
        return delete(cacheId)
    }

    /** 删掉 [cacheId] (下完的也删): 已经不在的当成功; 删不成为 false */
    suspend fun delete(cacheId: String): Boolean {
        val cache = manager.findCaches { it.cacheId == cacheId }.firstOrNull()
        val deleted = cache == null || try {
            withTimeoutOrNull(DELETE_TIMEOUT) { manager.deleteDownload(cache) } == true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.info { "Deleting download $cacheId failed: $e" }
            false
        }
        if (deleted) owners.forget(cacheId)
        return deleted
    }

    @OptIn(UnsafeTorrentEngineAccessApi::class)
    private suspend fun create(owner: DownloadOwner, subject: SubjectInfo, episode: EpisodeInfo, media: Media): EnsureResult {
        val subjectKey = subject.subjectId.toString()
        val episodeKey = episode.episodeId.toString()
        manager.findCaches { it.origin.mediaId == media.mediaId && it.metadata.subjectId == subjectKey && it.metadata.episodeId == episodeKey }
            .firstOrNull()
            ?.let { return EnsureResult.Exists(it.cacheId, owners.ownerOf(it.cacheId)) }
        holdNow()?.let { return EnsureResult.Held(it) }
        try {
            manager.defaultStorageFor(media)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return failed(owner, subject, episode, media, "no storage takes it")
        }
        val bt = media.kind == MediaSourceKind.BitTorrent
        // 应用不在前台时也要起 BT 服务 (后台下载); 在前台时与 requestService 一样
        val token = "DownloadSupervisor:${media.mediaId}"
        if (bt) torrent?.requestServiceInBackground(token, true)
        try {
            if (bt && torrent != null && withTimeoutOrNull(SERVICE_WAIT) { torrent.isServiceConnected.first { it } } == null) {
                return EnsureResult.Held(DeviceHold.BT_SERVICE)
            }
            val cache = try {
                withTimeoutOrNull(CREATE_TIMEOUT) {
                    addDownload(subject, episode, media, MediaCacheMetadata(MediaFetchRequest.create(subject, episode)))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val causes = generateSequence<Throwable>(e) { it.cause?.takeIf { cause -> cause !== it } }.take(8).toList()
                return when {
                    causes.any { it is CloudDriveAuthException } -> EnsureResult.Held(DeviceHold.DRIVE_LOGIN)
                    causes.any { it is CloudDriveApiException && it.isCapacityLimit } -> EnsureResult.Held(DeviceHold.DRIVE_SPACE)
                    causes.any { it is IOException } && locations?.selectedLocationReady() == false -> EnsureResult.Held(DeviceHold.STORAGE)
                    else -> failed(owner, subject, episode, media, e.message ?: e::class.simpleName.orEmpty())
                }
            } ?: return failed(owner, subject, episode, media, "creating the download timed out")
            if (owner != DownloadOwner.Other) {
                owners.recorded(cache.cacheId, OwnedCopy(owner, subject.subjectId, episode.episodeId, media.mediaId, clock()))
            }
            logger.info { "Created download ${cache.cacheId} of subject ${subject.subjectId} episode ${episode.episodeId} for $owner" }
            return EnsureResult.Created(cache.cacheId)
        } finally {
            if (bt) torrent?.requestServiceInBackground(token, false)
        }
    }

    private suspend fun failed(owner: DownloadOwner, subject: SubjectInfo, episode: EpisodeInfo, media: Media, reason: String): EnsureResult.Failed {
        val attempts = owners.failedAttempt(owner, subject.subjectId, episode.episodeId, media.mediaId, clock())
        logger.info { "Creating a download of subject ${subject.subjectId} episode ${episode.episodeId} failed (attempt $attempts): $reason" }
        return EnsureResult.Failed(reason, attempts)
    }

    /** 此刻整机挡着新下载的原因 */
    private suspend fun holdNow(): DeviceHold? {
        val location = locations ?: return null
        if (!location.selectedLocationReady()) return DeviceHold.STORAGE
        val free = location.rootOf(location.locationForNewCache())?.let(freeBytes) ?: return null
        return DeviceHold.LOW_SPACE.takeIf { free < DownloadSpaceGuard.LOW_SPACE_BYTES }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun listedSnapshots(): Flow<List<Pair<MediaDownload, DownloadSnapshot>>> = manager.loaded.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyList()) else combine(list.map { download -> download.snapshot.map { download to it } }) { it.toList() }
    }

    private fun supervised(
        listed: List<Pair<MediaDownload, DownloadSnapshot>>,
        saves: List<MediaCacheSave>,
        owned: DownloadOwnersState,
        paused: Set<String>,
        now: Long,
    ): List<SupervisedDownload> {
        val listedIds = listed.mapTo(HashSet()) { it.first.id }
        watch.retain(listedIds)
        val present = listed.map { (download, snapshot) ->
            val copy = owned.copies[download.id]
            val unreadable = snapshot.locationUnreadable
            val progress = snapshot.progress.getOrNull() ?: 0f
            val since = watch.observe(download.id, progress, snapshot.status == MediaCacheState.FAILED, snapshot.awaitingTorrentInfo, now)
            val createdAt = copy?.createdAtMillis
            SupervisedDownload(
                cacheId = download.id,
                owner = copy?.owner ?: DownloadOwner.Other,
                subjectId = download.metadata.subjectId.toIntOrNull(),
                episodeId = download.metadata.episodeId.toIntOrNull(),
                mediaId = download.origin.mediaId,
                slotKey = torrentHashOf(download.origin)?.let { "torrent:$it" } ?: download.id,
                presence = if (unreadable) Presence.UNREADABLE else Presence.PRESENT,
                progress = progress,
                totalBytes = snapshot.totalSize.inBytes,
                finished = snapshot.status == MediaCacheState.COMPLETED,
                awaitingTorrentInfo = snapshot.awaitingTorrentInfo,
                pausedForSpace = download.id in paused,
                problem = DownloadProblems.problemOf(
                    bt = download.engineKey == MediaCacheEngineKey.Anitorrent,
                    state = snapshot.status,
                    awaitingTorrentInfo = snapshot.awaitingTorrentInfo,
                    unreadable = unreadable,
                    pausedForSpace = download.id in paused,
                    infoSince = since.infoSince,
                    progressSince = since.progressSince,
                    failedSince = since.failedSince,
                    now = now,
                ),
                createdAtMillis = createdAt,
            )
        }
        val missing = owned.copies.filterKeys { it !in listedIds }.map { (cacheId, copy) ->
            val hasRecord = saves.any {
                it.origin.mediaId == copy.mediaId && it.metadata.subjectId == copy.subjectId.toString() && it.metadata.episodeId == copy.episodeId.toString()
            }
            SupervisedDownload(
                cacheId = cacheId,
                owner = copy.owner,
                subjectId = copy.subjectId,
                episodeId = copy.episodeId,
                mediaId = copy.mediaId,
                slotKey = cacheId,
                presence = DownloadProblems.presenceOf(listed = false, unreadable = false, hasRecord, copy.createdAtMillis, now),
                progress = 0f,
                totalBytes = 0,
                finished = false,
                awaitingTorrentInfo = false,
                pausedForSpace = false,
                problem = null,
                createdAtMillis = copy.createdAtMillis,
            )
        }
        return present + missing
    }

    /** 同一集同一条资源 (要的人不同也算同一份: 一集一条资源只下一份) */
    private data class EnsureKey(val subjectId: Int, val episodeId: Int, val mediaId: String)

    companion object {
        private val logger = logger<DownloadSupervisor>()

        /** 隔多久重看一次 (判卡住、等种子信息、剩余空间都看时刻) */
        val TICK: Duration = 1.minutes

        /** 建 BT 下载时等 BT 服务连上至多这么久 */
        private val SERVICE_WAIT = 30.seconds

        /** 建一份下载至多等这么久 */
        private val CREATE_TIMEOUT = 2.minutes

        /** 删一份下载至多等这么久 */
        private val DELETE_TIMEOUT = 1.minutes

    }
}
