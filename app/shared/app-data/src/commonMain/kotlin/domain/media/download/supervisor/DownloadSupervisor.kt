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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.engine.TorrentEngineAccess
import me.him188.ani.app.domain.media.cache.engine.UnsafeTorrentEngineAccessApi
import me.him188.ani.app.domain.media.cache.engine.cacheCreateRejectionOf
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.download.AddDownloadUseCase
import me.him188.ani.app.domain.media.download.CopyFileState
import me.him188.ani.app.domain.media.download.DownloadSnapshot
import me.him188.ani.app.domain.media.download.DownloadSpaceGuard
import me.him188.ani.app.domain.media.download.EpisodeFileChain
import me.him188.ani.app.domain.media.download.EpisodeFileChainOutcome
import me.him188.ani.app.domain.media.download.EpisodeFileChainResult
import me.him188.ani.app.domain.media.download.MediaDownload
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.changeEpisodeFiles
import me.him188.ani.app.domain.media.download.copyFileStateOf
import me.him188.ani.app.domain.media.download.isSameResource
import me.him188.ani.app.domain.media.download.localCopyOf
import me.him188.ani.app.domain.media.download.supervisionSnapshot
import me.him188.ani.app.domain.media.fetch.create
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveApiException
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.tools.Progress
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.httpdownloader.DownloadRejection
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.usableSpace
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 下载监督 (见 docs/contributing/code/media/media-downloads.md 「下载监督」): 收要下载的人 (订阅) 的请求, 排队、建, 当场删,
 * 给出每条请求的结果、每一份的归属、在不在与问题. 不判该不该下、下哪一条 (那是要的人的事); 让路照旧在缓存层
 * (PlaybackYieldingGate、TorrentPlaybackYield).
 *
 * - 请求 ([submit]): 一个人一集一条, 存盘 ([DownloadRequests]), 重复交不多建, 重启照建; 建不成的隔 [CREATE_RETRY] 再试, 连着
 *   [DownloadProblems.CREATE_ATTEMPTS] 次不再建 (等要的人换一条). 新交的换了资源就顶替旧的: 旧的那一回建的、没下完的停下删掉, 下好的留着.
 * - 撤回 ([withdraw]): 不再要了: 没下完的停下删掉, 下好的留着.
 * - 当场删 ([deleteNow]): 订阅里用户按的「删除下载」经这里删 (同缓存页删), 删不成当场返回. 缓存页、手机控制台、「标记看过后删除缓存」照旧自己删,
 *   不经这里; 删掉的是哪条请求这一回建的, 那一条记成那一份没了 ([RequestStatus.copyGone], 不再建). 启动时的回收清理只清没有记录的文件 (D9).
 * - 排队 ([DownloadQueue]): 名额、设备挡、建时报的挡 ([CreateHolds])、网页内核、要的人暂停 ([DownloadRequestPolicy]).
 * - 在不在 ([Presence]) 与问题 ([DownloadProblems]) 照各份下载列表、持久记录与看到的算; 没进度照「应用开着时连着没进度累计了多久」, 存盘 ([DownloadStalls]),
 *   重启后接着算; 订阅建的 BT 多久没进度算卡住照 [DownloadRequestPolicy.btStalledAfter].
 *
 * @param records 缓存的持久记录 (元数据)
 * @param subjectOf 建下载要的条目与这一集 (本地读, 不发请求); 读不到时先不建
 * @param pausedForSpace 因空间不足停下的下载 (见 [DownloadSpaceGuard.pausedForSpace])
 * @param playing 播放页在眼前 (要起网页内核的先不建); [playingChanges] 它可能变了
 * @param ioContext 读剩余空间 (读盘) 在这里跑
 * @param stalls 「没进度累计了多久」存在哪 (见 [DownloadStalls])
 * @param offline 整机没网 (E11): 这段各份都不计没进度、不判问题、算说不准, 联网后接着算
 * @param answeredSince 这一刻以后外面的数据源有没有查询答上来过 (不另发请求): 没有的话, 连不上的那几回多半是外网不通 (见 [failed])
 * @param copyFileState 本机一份此刻取的种子里的文件与它下完没有 (见 [copyFileStateOf]); 认不出为 null
 */
class DownloadSupervisor internal constructor(
    private val manager: MediaDownloadManager,
    private val records: Flow<List<MediaCacheSave>>,
    private val store: DownloadRequests,
    private val addDownload: AddDownloadUseCase,
    private val subjectOf: suspend (subjectId: Int, episodeId: Int) -> Pair<SubjectInfo, EpisodeInfo>?,
    private val torrent: TorrentEngineAccess?,
    private val locations: MediaCacheLocations?,
    pausedForSpace: Flow<Set<String>>,
    private val scope: CoroutineScope,
    private val policy: DownloadRequestPolicy = DownloadRequestPolicy(),
    private val playing: () -> Boolean = { false },
    playingChanges: Flow<Unit> = emptyFlow(),
    private val clock: () -> Long = { currentTimeMillis() },
    private val freeBytes: (SystemPath) -> Long? = { it.usableSpace() },
    ioContext: CoroutineContext = Dispatchers.IO_,
    tick: Duration = TICK,
    private val stalls: DownloadStalls = DownloadStalls.None,
    offline: Flow<Boolean> = flowOf(false),
    private val answeredSince: suspend (sinceMillis: Long) -> Boolean = { true },
    private val copyFileState: suspend (MediaCacheKey) -> CopyFileState? = { manager.copyFileStateOf(it) },
) {
    private val watch = ProgressWatch()

    /** 整机没网 (E11): 这段不建 (建不成不计次, 联网再建) */
    private val offlineNow: StateFlow<Boolean> = offline.stateIn(scope, SharingStarted.Eagerly, false)

    /** 存下的「没进度累计了多久」读回来了 (读回来以前不判, 免得从零算起) */
    private val stallsRestored = MutableStateFlow(false)
    private val ticks: Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(tick)
        }
    }

    /** 正在建的 (作品, 集, 资源) → 哪一回请求: 下载列表里先冒出来、归属还没记下的那一份照它认, 不会有一刻算成别人的 */
    private val creating = MutableStateFlow<Map<Triple<Int, Int, String>, Pair<DownloadOwner, Long>>>(emptyMap())

    /** 各份下载 (谁建的都在); 各存储还没读完时为 null */
    @OptIn(ExperimentalCoroutinesApi::class)
    val downloads: StateFlow<List<SupervisedDownload>?> =
        combine(
            steadySnapshots(), records, store.state,
            combine(
                pausedForSpace, creating, policy.btStalledAfter, manager.restoringEngines,
                combine(stallsRestored.filter { it }, offline) { _, away -> away },
            ) { paused, made, btStalledAfter, restoring, offlineNow ->
                Inputs(paused, made, btStalledAfter, restoring, offlineNow)
            },
        ) { listed, saves, state, inputs ->
            mutableCounts.update { it.copy(rebuilds = it.rebuilds + 1) }
            withFiles(supervised(listed, saves, state, inputs.paused, inputs.making, inputs.btStalledAfter, inputs.restoringEngines, inputs.offline, clock()), state)
        }.stateIn(scope, SharingStarted.Eagerly, null)

    /** 这一集有钉了文件的请求的那几份 (谁的都算) 带上它此刻取的文件 ([SupervisedDownload.file]); 别的不查 */
    private suspend fun withFiles(list: List<SupervisedDownload>, state: DownloadRequestsState): List<SupervisedDownload> {
        val pinned = state.requests.filter { it.request.fileInTorrent != null }.mapTo(HashSet()) { it.request.subjectId to it.request.episodeId }
        if (pinned.isEmpty()) return list
        return list.map { download ->
            val key = download.key
            if (key == null || download.presence == Presence.GONE || (download.subjectId to download.episodeId) !in pinned) download
            else download.copy(file = copyFileState(key))
        }
    }

    /** 重算各份要的那几样 (因空间停着的、正在建的、BT 停滞时限、还在恢复的引擎、整机没网) */
    private class Inputs(
        val paused: Set<String>,
        val making: Map<Triple<Int, Int, String>, Pair<DownloadOwner, Long>>,
        val btStalledAfter: Duration?,
        val restoringEngines: Set<MediaCacheEngineKey>,
        val offline: Boolean,
    )

    private val mutableCounts = MutableStateFlow(SupervisorCounts())

    /** 重建各份、走排队一共几次 (调试接口列出来, 量下载在动时的开销) */
    val counts: StateFlow<SupervisorCounts> = mutableCounts

    /** 整机挡着新下载的原因 ([DeviceHold.STORAGE]、[DeviceHold.LOW_SPACE]); 不挡为 null */
    val deviceHold: StateFlow<DeviceHold?> =
        (locations?.let { location -> combine(location.selectedLocationState, ticks) { _, _ -> holdNow() } } ?: flowOf(null))
            .distinctUntilChanged()
            .flowOn(ioContext)
            .stateIn(scope, SharingStarted.Eagerly, null)

    private val mutableCreateHolds = MutableStateFlow<Map<String, CreateHold>>(emptyMap())

    /** 建下载时报的挡, 按受影响的那一类 (见 [CreateHolds]); 整机的那几样 (位置、空间) 另照 [deviceHold] */
    val createHolds: StateFlow<Map<String, CreateHold>> = mutableCreateHolds

    /** 各条请求此刻的样子; 还没读盘时为 null */
    val requests: StateFlow<List<RequestStatus>?> =
        combine(store.state, mutableCreateHolds, deviceHold) { state, holds, hold -> statusOf(state, holds, hold, clock()) }
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** 各份下载 (按 cacheId) 此刻的问题; 没有问题的不列. 缓存管理页显示它 */
    val problems: Flow<Map<String, DownloadProblem>> = downloads.filterNotNull()
        .map { list -> list.mapNotNull { download -> download.problem?.let { download.cacheId to it } }.toMap() }
        .distinctUntilChanged()

    private val lock = SynchronizedObject()
    private val passing = Mutex()
    private val wakes = Channel<Unit>(Channel.CONFLATED)

    init {
        // 存下的「没进度累计了多久」: 起来时读回, 之后隔一会儿存一次 (变了才写)
        scope.launch {
            watch.restore(stalls.read().orEmpty())
            stallsRestored.value = true
            var saved = watch.records()
            while (true) {
                delay(STALL_SAVE_EVERY)
                val now = watch.records()
                if (now != saved && stalls.write(now)) saved = now
            }
        }
        scope.launch {
            merge(
                store.state.map { },
                // 只是进度变了不排一轮 (排队、删、再试都不看进度)
                downloads.map { list -> list?.map { it.copy(progress = 0f) } }.distinctUntilChanged().map { },
                deviceHold.map { },
                policy.maxActiveOthers.map { },
                policy.paused.map { },
                playingChanges,
                // 到点再试的 (建不成的、删不成的、建时报的挡) 照时刻看
                ticks,
            ).collect { wakes.trySend(Unit) }
        }
        // BT 服务连上了: 因它连不上挡着的 BT 下载当场接着建
        if (torrent != null) {
            scope.launch {
                torrent.isServiceConnected.filter { it }.collect {
                    if (mutableCreateHolds.value != CreateHolds.serviceConnected(mutableCreateHolds.value)) {
                        mutableCreateHolds.update { CreateHolds.serviceConnected(it) }
                        logger.info { "Creating BT downloads is no longer held: the BT service connected" }
                        wakes.trySend(Unit)
                    }
                }
            }
        }
        scope.launch {
            for (unit in wakes) {
                try {
                    mutableCounts.update { it.copy(passes = it.passes + 1) }
                    pass()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Download requests: a pass failed" }
                }
            }
        }
    }

    /** [owner] 的各份 */
    fun downloadsOf(owner: DownloadOwner): Flow<List<SupervisedDownload>> =
        downloads.filterNotNull().map { list -> list.filter { it.owner == owner } }.distinctUntilChanged()

    // ---------------------------------------------------------------- 命令

    /**
     * 交一条请求. 同一个人同一集同一条资源、同一个请求编号 ([DownloadRequest.requestId]) 的是同一条;
     * 换了资源或编号的顶替旧的 (新的一回, 建不成的次数从头数). 返回记下了没有 (写不进盘时内存里照记, 返回 false).
     */
    suspend fun submit(request: DownloadRequest): Boolean {
        val now = clock()
        val written = store.update { state ->
            val previous = state.requestOf(request.owner, request.episodeId)?.generation ?: 0
            state.submitted(request, generation = maxOf(now, previous + 1), now = now)
        }
        wakes.trySend(Unit)
        return written
    }

    /** 撤回 [owner] 的 [episodeIds] 那几集 (null = 全部) 的请求: 没下完的停下删掉, 下好的留着 */
    suspend fun withdraw(owner: DownloadOwner, episodeIds: Set<Int>? = null): Boolean {
        val written = store.update { it.withdrawn(owner, episodeIds) }
        wakes.trySend(Unit)
        return written
    }

    /** 撤回订阅的请求里 [keep] 不留的那几个人的 (不再订着的作品、取消再订的上一次) */
    suspend fun withdrawOwnersExcept(keep: (DownloadOwner.Subscription) -> Boolean): Boolean {
        val written = store.update { state ->
            state.requests.map { it.request.owner }.distinct()
                .filter { owner -> owner is DownloadOwner.Subscription && !keep(owner) }
                .fold(state) { acc, owner -> acc.withdrawn(owner, null) }
        }
        wakes.trySend(Unit)
        return written
    }

    /**
     * 第 [subjectId] 部第 [episodeId] 集本机 [media] 这条资源的那一份当初那条资源 (编号一样, 或同一个种子: 别的站列出的同一个种子编号不同, 见 [localCopyOf]);
     * 本机没有为 null. 订阅换资源、换文件时照它记 (订阅设计 T12a)
     */
    suspend fun localMediaOf(media: Media, subjectId: Int, episodeId: Int): Media? =
        manager.localCopyOf(media, subjectId.toString(), episodeId.toString())?.origin

    /**
     * 当场删掉 [cacheId] 那一份 (下完的也删; 给了完整身份 [key] 的只删对得上的那一份, id 撞了的别的一份不动), 同缓存页删.
     * 返回删掉了没有 (已经不在的算删掉了; 删不成、认不清是哪一份的为 false, 由调用的那一头当场说没删成, 这里不记着再删).
     */
    suspend fun deleteNow(cacheId: String, key: MediaCacheKey? = null): Boolean =
        remove(cacheId, "deleted by the user", keepFinished = false, key = key).let { it == CancelOutcome.CANCELLED || it == CancelOutcome.GONE }

    /**
     * 换文件连同认集一次办 (订阅设计 O10b, 见 [MediaDownloadManager.changeEpisodeFiles]): 一开始那一集改取 [EpisodeFileChain.newFile]
     * (种子目录里的改指, 身份不变、回到没下完), 换下来的依次认给 [EpisodeFileChain.handovers]. 办成了一开始那一集记着的下好时刻去掉
     * (下好的是原来那个文件, 照新的文件下好再记).
     */
    suspend fun changeEpisodeFiles(chain: EpisodeFileChain): EpisodeFileChainResult {
        val result = manager.changeEpisodeFiles(chain)
        // 认回给一开始那一集的: 它拿到的是已经下好的那一份, 下好时刻照旧
        if (result.outcome == EpisodeFileChainOutcome.DONE && result.assigned.none { it.episodeId == chain.key.episodeId }) {
            store.update { state ->
                state.copy(copies = state.copies.mapValues { (_, copy) -> if (copy.key == chain.key) copy.copy(finishedAtMillis = null) else copy })
            }
            wakes.trySend(Unit)
        }
        logger.info { "Download requests: ${chain.key} takes ${chain.newFile}, handed over to ${chain.handovers.map { it.episodeId }}, delete last ${chain.deleteLast}: ${result.outcome}, assigned ${result.assigned}, dropped ${result.dropped}" }
        return result
    }

    /**
     * 删 [cacheId] ([keepFinished] = 只删没下完的; [why] 只写进日志): 不再记它的归属.
     * 照完整身份认那一份: 给了 [key] 的只删它那一份; 记了归属的照记着的 (资源、作品、分集) 找, 对不上的 (id 撞了的别的一份) 不动;
     * 没记归属的、id 撞了几份的认不清, 一份都不删, 记一行日志.
     */
    private suspend fun remove(cacheId: String, why: String, keepFinished: Boolean, key: MediaCacheKey? = null): CancelOutcome {
        val owned = store.current().copies[cacheId]
        val candidates = manager.findCaches { it.cacheId == cacheId }
        val cache = if (key != null) {
            candidates.firstOrNull { it.mediaCacheKey == key }
        } else if (owned != null) {
            candidates.firstOrNull { it.mediaCacheKey == owned.key }
        } else {
            if (candidates.map { it.mediaCacheKey }.distinct().size > 1) {
                logger.warn { "Download requests: $cacheId matches ${candidates.size} different downloads, not removing any of them ($why)" }
                store.update { it.forgotten(cacheId) }
                return CancelOutcome.AMBIGUOUS
            }
            candidates.firstOrNull()
        }
        // 照完整身份删的: 记着的归属是 id 撞了的别的一份时不动它
        fun forget(state: DownloadRequestsState): DownloadRequestsState =
            if (key == null || owned == null || owned.key == key) state.forgotten(cacheId) else state
        if (cache == null) {
            // 要删的那一份已经不在; 同一个 cacheId 此刻是另一份 (删了以后又缓存的) 的不动它
            if (candidates.isEmpty()) store.update(::forget)
            return CancelOutcome.GONE
        }
        if (keepFinished && cache.state.first() == MediaCacheState.COMPLETED) return CancelOutcome.FINISHED_KEPT
        val deleted = try {
            withTimeoutOrNull(DELETE_TIMEOUT) { manager.deleteDownload(cache) } == true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.info { "Deleting download $cacheId failed: $e" }
            false
        }
        if (!deleted) return CancelOutcome.FAILED
        store.update(::forget)
        logger.info { "Download requests: removed $cacheId ($why)" }
        return CancelOutcome.CANCELLED
    }

    // ---------------------------------------------------------------- 排队与建

    /** 照此刻的请求与各份对一遍: 记没了的、停掉顶替了与撤回了的、照排队规矩建 */
    private suspend fun pass() = passing.withLock {
        val list = downloads.value ?: return@withLock
        val now = clock()
        store.update { state ->
            state.reconciled(
                gone = list.filter { d -> d.presence == Presence.GONE }.mapTo(HashSet()) { d -> d.cacheId },
                // 只认记着的那一份自己下完 (id 撞了的别的一份下完不算)
                finished = list.mapNotNull { d -> d.finishedAtMillis?.takeIf { state.copies[d.cacheId]?.isOf(d) == true }?.let { d.cacheId to it } }.toMap(),
            )
        }

        val byId = list.byCacheId()

        // 先认领: 还没有这一回的那一份, 同一个人同一集已经有一份是要的那一份 (同一条资源; 钉了文件的此刻取着那个文件, 见 [holds]: 换回原来那一条、
        // 又点了正在下的那一条、别的站列出的同一个种子): 认作这一回的, 接着下, 不另建. 认领在清旧份之前, 接上的不会先被当成顶替了的删掉
        for (stored in store.current().requests) {
            val fresh = store.current()
            if (stored.copyGone || fresh.copyOf(stored) != null) continue
            val same = fresh.copies.entries.firstOrNull { (id, owned) ->
                owned.owner == stored.request.owner && owned.episodeId == stored.request.episodeId &&
                    byId[id]?.let { it.presence != Presence.GONE && it.holds(stored.request) } == true
            }?.key ?: continue
            store.update { it.adopted(stored, same) }
        }

        // 再清旧份: 顶替了的、撤回了的那一回建的、没下完的停下删掉 (下好的留着); 新的一条接替它的 (停滞的那份, [DownloadRequest.handsOver]),
        // 新的那一份建起来 (列出来了) 以前接着下, 新的建不成也留着
        val state = store.current()
        for ((cacheId, owned) in state.copies) {
            val copy = byId[cacheId] ?: continue
            if (copy.presence != Presence.PRESENT || copy.finished) continue
            // 记着下好过的也留着: BT 还在做种时重启, 核对完以前看着是没下完的
            if (owned.finishedAtMillis != null) continue
            val stored = state.requestOf(owned.owner, owned.episodeId)
            if (stored != null && stored.generation == owned.generation) continue
            if (stored != null && cacheId in stored.request.handsOver && state.copyOf(stored)?.let { byId[it]?.presence } != Presence.PRESENT) continue
            remove(cacheId, if (stored != null && cacheId in stored.request.handsOver) "handed over" else "withdrawn", keepFinished = true)
        }

        // 照排队规矩建
        val current = store.current()
        val waiting = current.requests
            .filter { stored -> !stored.copyGone && stored.attempts < DownloadProblems.CREATE_ATTEMPTS && current.copyOf(stored) == null }
            // 建不成的隔 [CREATE_RETRY] 再试 (一时连不上的不会一下子把次数用完); 视频地址那边明确拒绝的马上换新地址再建一次 (见 [failed])
            .filter { stored -> stored.attempts == 0 && stored.unreachableSince == 0L || stored.rejection != null || now - stored.lastAttemptAtMillis >= CREATE_RETRY.inWholeMilliseconds }
            .filterNot { stored -> list.any { it.blocks(stored.request) } }
            .sortedBy { it.submittedAtMillis }
        if (waiting.isEmpty()) return@withLock
        // 整机没网 (E11): 这段不建, 建不成不计次 (D6), 联网再建
        if (offlineNow.value) return@withLock
        // 分集资料本地还读不到的先不排 (不占名额, 留着请求, 读到了再排), 名额给建得了的
        val infos = HashMap<StoredRequest, Pair<SubjectInfo, EpisodeInfo>>()
        for (stored in waiting) subjectOf(stored.request.subjectId, stored.request.episodeId)?.let { infos[stored] = it }
        val ready = waiting.filter { it in infos }
        if (ready.isEmpty()) return@withLock
        val admitted = DownloadQueue.admitted(
            ready.map { it.request }, list, policy.maxActiveOthers.first(), deviceHold.value, mutableCreateHolds.value,
            paused = policy.paused.first(), playing = playing(), now = now,
        )
        for ((request, borrowedSlot) in admitted) {
            // 这一轮里同一类刚被挡了的, 剩下的先不试
            if (CreateHolds.heldFor(mutableCreateHolds.value, request.media, now) != null) continue
            val stored = store.current().requestOf(request.owner, request.episodeId) ?: continue
            if (stored.request.media.mediaId != request.media.mediaId) continue
            val info = ready.firstOrNull { it.request.owner == stored.request.owner && it.request.episodeId == stored.request.episodeId }?.let { infos[it] }
                ?: subjectOf(stored.request.subjectId, stored.request.episodeId) ?: continue
            create(stored, info.first, info.second, borrowedSlot)
        }
    }

    /** 建 [stored] 这一回的那一份 ([subject] 的 [episode]); [borrowedSlot] = 借了哪一份的名额 (见 [DownloadQueue.Admission]) */
    @OptIn(UnsafeTorrentEngineAccessApi::class)
    private suspend fun create(stored: StoredRequest, subject: SubjectInfo, episode: EpisodeInfo, borrowedSlot: String?) {
        val request = stored.request
        val media = request.media
        val now = clock()
        holdNow()?.let { return }
        val key = Triple(request.subjectId, request.episodeId, media.mediaId)
        synchronized(lock) { creating.value += key to (request.owner to stored.generation) }
        val bt = media.kind == MediaSourceKind.BitTorrent
        // 应用不在前台时也要起 BT 服务 (后台下载); 在前台时与 requestService 一样
        val token = "DownloadSupervisor:${media.mediaId}"
        if (bt) torrent?.requestServiceInBackground(token, true)
        try {
            try {
                manager.defaultStorageFor(media)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(stored, "no storage takes it")
                return
            }
            if (bt && torrent != null && withTimeoutOrNull(SERVICE_WAIT) { torrent.isServiceConnected.first { it } } == null) {
                held(DeviceHold.BT_SERVICE, request, now)
                return
            }
            val cache = try {
                withTimeoutOrNull(CREATE_TIMEOUT) {
                    addDownload(subject, episode, media, MediaCacheMetadata(MediaFetchRequest.create(subject, episode)), fileInTorrent = request.fileInTorrent)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val causes = generateSequence<Throwable>(e) { it.cause?.takeIf { cause -> cause !== it } }.take(8).toList()
                when {
                    causes.any { it is CloudDriveAuthException } -> held(DeviceHold.DRIVE_LOGIN, request, now)
                    causes.any { it is CloudDriveApiException && it.isCapacityLimit } -> held(DeviceHold.DRIVE_SPACE, request, now)
                    causes.any { it is IOException } && locations?.selectedLocationReady() == false -> held(DeviceHold.STORAGE, request, now)
                    else -> failed(stored, e.message ?: e::class.simpleName.orEmpty(), cacheCreateRejectionOf(e), unreachableFrom = now.takeIf { causes.any { it is IOException } })
                }
                return
            }
            if (cache == null) {
                failed(stored, "creating the download timed out", unreachableFrom = now)
                return
            }
            store.update { state ->
                state.copy(
                    copies = state.copies + (
                        cache.cacheId to OwnedCopy(
                            request.owner, request.subjectId, request.episodeId, cache.origin.mediaId, stored.generation, clock(),
                            lineageKey = request.lineageKey, picked = request.picked, borrowedSlot = borrowedSlot,
                        )
                    ),
                    requests = state.requests.map { if (it.isGeneration(stored)) it.copy(attempts = 0, lastFailure = null, rejection = null, unreachableSince = 0) else it },
                )
            }
            mutableCreateHolds.update { CreateHolds.created(it, media) }
            logger.info {
                "Created download ${cache.cacheId} of subject ${request.subjectId} episode ${request.episodeId} for ${request.owner} (generation ${stored.generation})" +
                    if (cache.origin.mediaId != media.mediaId) ": the copy here of the same torrent, ${cache.origin.mediaId}" else ""
            }
        } finally {
            if (bt) torrent?.requestServiceInBackground(token, false)
            synchronized(lock) { creating.value -= key }
        }
    }

    /**
     * 这一回建不成 ([reason]). 视频地址那边明确拒绝的 ([rejection]: 地区、权限、链接失效、证书): 头一回马上换新地址再建 (建时重新解析, 见排队那一段;
     * 这一回不计进 [DownloadProblems.CREATE_ATTEMPTS], 前面几回一时建不成的也照样换新地址再试一次), 上一回也是被拒的就不会自己好了, 这一回算建不成
     * (不再隔 [CREATE_RETRY] 白试, 交给要的人, 订阅照 J6 办). 别的照旧隔 [CREATE_RETRY] 再试.
     *
     * 连不上、超时的 ([unreachableFrom] = 这一回开始的时刻), 从上一回计过的以后 (还没计过的从头一回连不上起) 外面没有一个数据源答上来过:
     * 多半是外网不通 (路由器还连着, 系统照样报有网), 同没网不计次, 照隔 [CREATE_RETRY] 再试; 有别的源答上来过的是它自己连不上, 照计.
     */
    private suspend fun failed(stored: StoredRequest, reason: String, rejection: DownloadRejection? = null, unreachableFrom: Long? = null) {
        val now = clock()
        val since = stored.unreachableSince.takeIf { it > 0 } ?: unreachableFrom
        val counts = unreachableFrom == null || since == null || answeredSince(since)
        store.update { state ->
            state.copy(
                requests = state.requests.map {
                    if (!it.isGeneration(stored)) return@map it
                    val attempts = when {
                        rejection == null -> if (counts) it.attempts + 1 else it.attempts
                        it.rejection != null -> DownloadProblems.CREATE_ATTEMPTS
                        else -> it.attempts
                    }
                    it.copy(
                        attempts = attempts, lastFailure = reason, lastAttemptAtMillis = now, rejection = rejection,
                        unreachableSince = if (unreachableFrom == null) 0 else if (counts) now else since ?: 0,
                    )
                },
            )
        }
        logger.info {
            "Creating a download of subject ${stored.request.subjectId} episode ${stored.request.episodeId} failed: $reason" +
                if (counts) "" else " (nothing outside answered since, not counted)"
        }
        // 被拒的头一回: 叫醒排队那一段马上换新地址再建
        if (rejection != null) wakes.trySend(Unit)
    }

    private fun held(hold: DeviceHold, request: DownloadRequest, now: Long) {
        mutableCreateHolds.update { CreateHolds.held(it, request.media, hold, now) }
        logger.info { "Creating downloads of ${CreateHolds.scopeOf(hold, request.media)} is held: $hold" }
    }

    /** 此刻整机挡着新下载的原因 */
    private suspend fun holdNow(): DeviceHold? {
        val location = locations ?: return null
        if (!location.selectedLocationReady()) return DeviceHold.STORAGE
        val free = location.rootOf(location.locationForNewCache())?.let(freeBytes) ?: return null
        return DeviceHold.LOW_SPACE.takeIf { free < DownloadSpaceGuard.LOW_SPACE_BYTES }
    }

    // ---------------------------------------------------------------- 读

    private fun statusOf(state: DownloadRequestsState, holds: Map<String, CreateHold>, hold: DeviceHold?, now: Long): List<RequestStatus> =
        state.requests.map { stored ->
            RequestStatus(
                request = stored.request,
                generation = stored.generation,
                cacheId = state.copyOf(stored),
                attempts = stored.attempts,
                lastFailure = stored.lastFailure,
                hold = CreateHolds.heldFor(holds, stored.request.media, now)?.hold ?: hold,
                copyGone = stored.copyGone,
                rejection = stored.rejection,
                submittedAtMillis = stored.submittedAtMillis,
            )
        }

    /** 各份下载的监督快照 (不带计时器、不轮询 BT 服务, 见 [supervisionSnapshot]): 常年订着全部下载, 带计时器的那个快照会把 Default 调度器压满 */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun listedSnapshots(): Flow<List<Pair<MediaDownload, DownloadSnapshot>>> = manager.loaded.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyList()) else combine(list.map { download -> download.supervisionSnapshot(manager.waitingForPlayback).map { download to it } }) { it.toList() }
    }

    /**
     * 重建各份 ([downloads]) 用的快照: 多一份少一份、哪一份的状态变了 (下完、失败、在不在、等种子信息、大小、在合并) 当场给;
     * 只是进度变了不给, 照 [ticks] (全机一个, 每 [tick] 一拍) 给一次各份推来的最新进度 —— 判卡住看的进度 ([ProgressWatch]) 照这一拍读, 至多晚一拍,
     * 门槛是几十分钟起的. 进度推得再密, 重算各份也只在形状变了与这一拍时 ([SupervisorCounts.rebuilds]).
     */
    private fun steadySnapshots(): Flow<List<Pair<MediaDownload, DownloadSnapshot>>> = flow {
        var latest: List<Pair<MediaDownload, DownloadSnapshot>>? = null
        var shape: List<Pair<String, DownloadSnapshot>>? = null
        merge<List<Pair<MediaDownload, DownloadSnapshot>>?>(listedSnapshots(), ticks.map { null }).collect { next ->
            if (next == null) {
                latest?.let { emit(it) }
                return@collect
            }
            latest = next
            val nextShape = next.map { (download, snapshot) -> download.id to snapshot.withoutProgress() }
            if (nextShape != shape) {
                shape = nextShape
                emit(next)
            }
        }
    }

    private fun supervised(
        listed: List<Pair<MediaDownload, DownloadSnapshot>>,
        saves: List<MediaCacheSave>,
        state: DownloadRequestsState,
        paused: Set<String>,
        making: Map<Triple<Int, Int, String>, Pair<DownloadOwner, Long>>,
        btStalledAfter: Duration?,
        restoringEngines: Set<MediaCacheEngineKey>,
        offline: Boolean,
        now: Long,
    ): List<SupervisedDownload> {
        val listedIds = listed.mapTo(HashSet()) { it.first.id }
        val listedKeys = listed.mapTo(HashSet()) { it.first.cache.mediaCacheKey }
        // 判没进度的组: 读回来还没看到的组只留还认得的 (下载列表里的、有持久记录的那几份的组; 按份记的旧 BT 记录键对不上种子组, 不留)
        val knownGroups = listed.mapTo(HashSet()) { (download, _) -> DownloadQueue.slotOf(download.origin, download.id) }
        saves.mapTo(knownGroups) { DownloadQueue.slotOf(it.origin, MediaCache.calculateCacheId(it.origin.mediaId, it.metadata)) }
        watch.retain(listedIds, known = knownGroups)
        // 先把各份都看一遍 (没进度按组累计, BT 一组是整个种子), 再照各组累计判问题
        val looked = listed.map { (download, snapshot) ->
            // 记着的归属只认完整身份对得上的那一份 (展示用的 id 撞了的别的一份不是它)
            val copy = state.copies[download.id]?.takeIf { it.key == download.cache.mediaCacheKey }
            val subjectId = download.metadata.subjectId.toIntOrNull()
            val episodeId = download.metadata.episodeId.toIntOrNull()
            // 正在建的那一份: 归属还没记下就先照正在建的那一回认
            val made = if (copy == null && subjectId != null && episodeId != null) making[Triple(subjectId, episodeId, download.origin.mediaId)] else null
            val unreadable = snapshot.locationUnreadable
            val owner = copy?.owner ?: made?.first ?: DownloadOwner.Other
            val bt = download.engineKey == MediaCacheEngineKey.Anitorrent
            // 读不到的那一份 (盘没接上) 照知道的算下没下完: 订阅建的看归属里记的下好时刻, 别的看这个进程里见过它下完; 盘拔着不等于没下好.
            // BT 下好后到做种结束才记成下完, 那之前重启的先列成没下完, 连上 BT 服务、读出种子信息才核对得出: 这段照记的下好时刻算
            val unchecked = bt && (snapshot.awaitingTorrentService || snapshot.awaitingTorrentInfo)
            val finished = when {
                unreadable -> copy?.finishedAtMillis != null || watch.finished(download.id)
                else -> snapshot.status == MediaCacheState.COMPLETED || unchecked && copy?.finishedAtMillis != null
            }
            // 进度说不准的 (BT 刚起来、统计还没出来) 照 null 交给 ProgressWatch, 列出来的照 0
            val knownProgress = if ((unreadable || unchecked) && finished) 1f else snapshot.progress.getOrNull()
            val progress = knownProgress ?: 0f
            val failed = !unreadable && snapshot.status == MediaCacheState.FAILED
            val pausedNow = download.id in paused
            // 设备那边的事: BT 服务没连上 (断开了、用户在通知里停了)、整机没网 (E11). 不计没进度 (等种子信息的计时也停着)、不判问题, 好了接着算
            val serviceAway = bt && snapshot.awaitingTorrentService || offline
            // 给播放让路的 (别的集在播、缓冲不够) 与等同一集播完的: 停着是应用自己让的, 不计没进度
            val yielding = snapshot.yieldingForPlayback || snapshot.waitingForPlayback
            // 该有进度的时候才计没进度 (在下、没因空间停着、没在等种子信息、没在让路、设备那边没挡着、读得到)
            val counting = !unreadable && !pausedNow && !serviceAway && !yielding && snapshot.status == MediaCacheState.IN_PROGRESS && !snapshot.awaitingTorrentInfo
            // 用户在缓存页里暂停着 (因空间停着的是监督自己停的, 另算)
            val pausedByUser = !unreadable && !pausedNow && snapshot.status == MediaCacheState.PAUSED
            // 名额键就是判没进度的组: BT 是整个种子 (同一个种子里一集一集下, 排在后面的几集等着时不算没进度), 别的是这一份自己
            val slotKey = DownloadQueue.slotOf(download.origin, download.id)
            val since = watch.observe(
                download.id, knownProgress, failed, snapshot.awaitingTorrentInfo, now, finished, counting, serviceAway,
                paused = pausedNow || pausedByUser,
                group = slotKey,
            )
            // 判问题等这一拍各份都看过 (同组后看的一份动了, 先看的那几份也不算没进度)
            slotKey to { stalledMillis: Long ->
                // 订阅建的 BT 照订阅设置判没进度 (null = 不限); 手动下载、播放时缓存的 BT 与网盘、在线照各自的门槛
                val bySetting = bt && owner is DownloadOwner.Subscription
                val problem = DownloadProblems.problemOf(
                    bt = bt,
                    state = snapshot.status,
                    awaitingTorrentInfo = snapshot.awaitingTorrentInfo,
                    unreadable = unreadable,
                    pausedForSpace = pausedNow,
                    infoSince = since.infoSince,
                    stalledMillis = stalledMillis,
                    failedSince = since.failedSince,
                    now = now,
                    stalledAfter = if (bySetting) btStalledAfter else if (bt) DownloadProblems.STALLED_AFTER_BT else DownloadProblems.STALLED_AFTER_OTHER,
                    settingHours = if (bySetting) btStalledAfter?.inWholeHours?.toInt() else null,
                    serviceAway = serviceAway,
                    episodeMissing = snapshot.episodeMissing,
                )
                SupervisedDownload(
                    cacheId = download.id,
                    owner = owner,
                    subjectId = subjectId,
                    episodeId = episodeId,
                    mediaId = download.origin.mediaId,
                    torrentHash = torrentHashOf(download.origin),
                    slotKey = slotKey,
                    presence = if (unreadable) Presence.UNREADABLE else Presence.PRESENT,
                    progress = progress,
                    totalBytes = snapshot.totalSize.inBytes,
                    finished = finished,
                    awaitingTorrentInfo = snapshot.awaitingTorrentInfo,
                    pausedForSpace = pausedNow,
                    problem = problem,
                    createdAtMillis = copy?.createdAtMillis ?: made?.let { now },
                    generation = copy?.generation ?: made?.second,
                    finishedAtMillis = if (finished) copy?.finishedAtMillis ?: since.finishedSince else null,
                    lineageKey = copy?.lineageKey,
                    picked = copy?.picked == true,
                    borrowedSlot = copy?.borrowedSlot,
                    key = download.cache.mediaCacheKey,
                    pausedByUser = pausedByUser,
                    uncertain = DownloadProblems.uncertain(
                        bt = bt,
                        state = snapshot.status,
                        awaitingTorrentInfo = snapshot.awaitingTorrentInfo,
                        unreadable = unreadable,
                        pausedForSpace = pausedNow,
                        progressKnown = knownProgress != null,
                        serviceAway = serviceAway,
                        problem = problem,
                    ),
                )
            }
        }
        val present = looked.map { (group, build) -> build(watch.stalledOf(group)) }
        val missing = state.copies.filterValues { it.key !in listedKeys }.map { (cacheId, copy) ->
            val save = saves.firstOrNull {
                it.origin.mediaId == copy.mediaId && it.metadata.subjectId == copy.subjectId.toString() && it.metadata.episodeId == copy.episodeId.toString()
            }
            val presence = DownloadProblems.presenceOf(listed = false, unreadable = false, hasRecord = save != null, copy.createdAtMillis, now)
            // 读不到的里面, 存储启动时还在恢复的 (BT 等服务连上) 是还没恢复出来, 不是盘拔着: 照旧占名额
            val restoring = presence == Presence.UNREADABLE && save != null && save.engine in restoringEngines
            // 建它的那一条请求的资源 (刚建、列表还没同步的照它占 BT 或网盘、在线的名额)
            val media = state.requests.firstOrNull { it.request.owner == copy.owner && it.request.episodeId == copy.episodeId && it.generation == copy.generation }?.request?.media
            // 一时读不到的照记下的: 下好过的还是下好的
            val finished = presence == Presence.UNREADABLE && copy.finishedAtMillis != null
            SupervisedDownload(
                cacheId = cacheId,
                owner = copy.owner,
                subjectId = copy.subjectId,
                episodeId = copy.episodeId,
                mediaId = copy.mediaId,
                torrentHash = (save?.origin ?: media)?.let(::torrentHashOf),
                slotKey = media?.let { DownloadQueue.slotOf(it, cacheId) } ?: cacheId,
                presence = presence,
                progress = if (finished) 1f else 0f,
                totalBytes = 0,
                finished = finished,
                awaitingTorrentInfo = false,
                pausedForSpace = false,
                problem = null,
                createdAtMillis = copy.createdAtMillis,
                generation = copy.generation,
                finishedAtMillis = copy.finishedAtMillis.takeIf { finished },
                lineageKey = copy.lineageKey,
                picked = copy.picked,
                borrowedSlot = copy.borrowedSlot,
                key = copy.key,
                // 还没列出来、一时读不到的说不准; 没了的、下好过的说得准
                uncertain = presence != Presence.GONE && !finished,
                restoring = restoring,
            )
        }
        // 有持久记录、还没列出来的别的几份 (片库还在扫、BT 还没恢复、盘没接上): 不论谁建的都算暂时读不到, 记录没了才算没了
        val known = listedIds + state.copies.keys
        val unlisted = saves.mapNotNull { save ->
            val subjectId = save.metadata.subjectId.toIntOrNull() ?: return@mapNotNull null
            val episodeId = save.metadata.episodeId.toIntOrNull() ?: return@mapNotNull null
            val cacheId = MediaCache.calculateCacheId(save.origin.mediaId, save.metadata)
            if (cacheId in known) return@mapNotNull null
            SupervisedDownload(
                cacheId = cacheId,
                owner = DownloadOwner.Other,
                subjectId = subjectId,
                episodeId = episodeId,
                mediaId = save.origin.mediaId,
                torrentHash = torrentHashOf(save.origin),
                key = MediaCacheKey(save.origin.mediaId, save.metadata),
                slotKey = cacheId,
                presence = Presence.UNREADABLE,
                progress = 0f,
                totalBytes = 0,
                finished = false,
                awaitingTorrentInfo = false,
                pausedForSpace = false,
                problem = null,
                createdAtMillis = null,
                uncertain = true,
            )
        }.distinctBy { it.cacheId }
        return present + missing + unlisted
    }

    /** 按 cacheId 认各份; 展示用的 id 撞了几份时取记着归属的那一份 (归属照完整身份认, 见 [supervised]) */
    private fun List<SupervisedDownload>.byCacheId(): Map<String, SupervisedDownload> =
        groupBy { it.cacheId }.mapValues { (_, same) -> same.firstOrNull { it.generation != null } ?: same.first() }

    /**
     * 这一份在, [request] 就不另建 (谁建的都算: 一集一条资源只下一份): 同一集里同一个身份 (资源编号一样, 取的哪个文件都算: 一个身份只有一份,
     * 换文件走 [changeEpisodeFiles]; 钉了别的文件而这一份还取着原来的那一拍, 等它换好再认领), 或是要的那一份 ([holds])
     */
    private suspend fun SupervisedDownload.blocks(request: DownloadRequest): Boolean =
        presence != Presence.GONE && subjectId == request.subjectId && episodeId == request.episodeId &&
            (mediaId == request.media.mediaId || holds(request))

    /**
     * 是 [request] 要的那一份: 同一条资源 (编号一样, 或别的站列出的同一个种子, [isCopyOf]); 请求钉了种子里的文件 ([DownloadRequest.fileInTorrent])
     * 时编号一样的也要此刻取着那个文件 (当场照 [copyFileState] 查, 不用列表里汇总的: 刚换了文件、汇总还是原来的样子时不会冒充; 认不出的不算)
     */
    private suspend fun SupervisedDownload.holds(request: DownloadRequest): Boolean {
        if (!isCopyOf(request.media)) return false
        val pinned = request.fileInTorrent ?: return true
        return key?.let { copyFileState(it) }?.path == pinned
    }

    /** 是 [media] 这条资源的一份: 编号一样, 或是同一个种子 (几个站列出的同一个种子编号不同, 见 [isSameResource]) */
    private fun SupervisedDownload.isCopyOf(media: Media): Boolean =
        mediaId == media.mediaId || torrentHash != null && torrentHash == torrentHashOf(media)

    companion object {
        private val logger = logger<DownloadSupervisor>()

        /** 隔多久重看一次 (判卡住、等种子信息、剩余空间、建时的挡都看时刻) */
        val TICK: Duration = 1.minutes

        /** 「没进度累计了多久」隔多久存一次 (进程被收掉时至多丢这么久的累计) */
        val STALL_SAVE_EVERY: Duration = 2.minutes

        /** 一条请求建不成以后隔多久再试 */
        val CREATE_RETRY: Duration = 5.minutes

        /** 建 BT 下载时等 BT 服务连上至多这么久 */
        private val SERVICE_WAIT = 30.seconds

        /** 建一份下载至多等这么久 */
        private val CREATE_TIMEOUT = 2.minutes

        /** 删一份下载至多等这么久 */
        private val DELETE_TIMEOUT = 1.minutes
    }
}

/** 下载监督重建各份 ([rebuilds]) 与走排队 ([passes]) 的次数, 从进程起来算 */
data class SupervisorCounts(val rebuilds: Long = 0, val passes: Long = 0)

/** 一份下载的快照去掉进度、速度与合并进度 (在不在合并留着): 照它判这一份的状态变没变 */
private fun DownloadSnapshot.withoutProgress(): DownloadSnapshot =
    copy(progress = Progress.Zero, downloadSpeed = 0.bytes, mergeProgress = mergeProgress?.let { Progress.Zero })
