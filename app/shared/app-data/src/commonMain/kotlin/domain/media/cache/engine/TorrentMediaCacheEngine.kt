/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import kotlinx.io.files.FileNotFoundException
import kotlinx.io.files.Path
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheEpisodeEntity
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheInfoDao
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheInfoEntity
import me.him188.ani.app.domain.media.cache.DownloaderStatus
import me.him188.ani.app.domain.media.cache.LocalFileMediaCache
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.isFinished
import me.him188.ani.app.domain.media.cache.location.InternalOnlyMediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.MediaCacheEngineMover
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.UnavailableMediaCache
import me.him188.ani.app.domain.media.cache.location.isConnected
import me.him188.ani.app.domain.media.cache.storage.MediaSaveDirProvider
import me.him188.ani.app.domain.media.download.CopyFileState
import me.him188.ani.app.domain.media.download.copyFileStateOf
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.TorrentMediaResolver
import me.him188.ani.app.domain.media.resolver.WholeSeasonPack
import me.him188.ani.app.domain.media.resolver.TorrentSidecarSubtitles
import me.him188.ani.app.domain.torrent.TorrentEngine
import me.him188.ani.app.tools.toProgress
import me.him188.ani.app.torrent.api.TorrentDownloader
import me.him188.ani.app.torrent.api.TorrentSession
import me.him188.ani.app.torrent.api.files.EncodedTorrentInfo
import me.him188.ani.app.torrent.api.files.TorrentFileEntry
import me.him188.ani.app.torrent.api.files.TorrentFileHandle
import me.him188.ani.app.torrent.api.files.isFinished
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.MediaCacheProperties
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.contains
import me.him188.ani.datasources.api.topic.isSingleEpisode
import me.him188.ani.datasources.api.topic.titles.RawTitleParser
import me.him188.ani.datasources.api.topic.titles.parse
import me.him188.ani.torrent.pikpak.PartialListing
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.actualSize
import me.him188.ani.utils.io.delete
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.isDirectory
import me.him188.ani.utils.io.length
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.logging.debug
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds


//private const val EXTRA_TORRENT_CACHE_FILE =
//    "torrentCacheFile" // MediaCache 所对应的视频文件. 该文件一定是 [EXTRA_TORRENT_CACHE_DIR] 目录中的文件 (的其中一个)

/**
 * 以 [TorrentEngine] 实现的 [MediaCacheEngine], 意味着通过 BT 缓存 media.
 * 为每个 [MediaCache] 创建一个 [TorrentSession].
 */
class TorrentMediaCacheEngine(
    /**
     * 创建的 [CachedMedia] 将会使用此 [mediaSourceId]
     */
    private val mediaSourceId: String,
    override val engineKey: MediaCacheEngineKey,
    val torrentEngine: TorrentEngine,
    private val engineAccess: TorrentEngineAccess,
    private val dao: TorrentCacheInfoDao,
    val flowDispatcher: CoroutineContext = Dispatchers.Default,
    private val baseSaveDirProvider: MediaSaveDirProvider,
    private val onDownloadStarted: suspend (session: TorrentSession) -> Unit = {},
    /** 缓存可以放在哪些位置; 种子记录的目录 ([TorrentCacheInfoEntity.relativeDir]) 相对它所在位置的根目录 */
    private val locations: MediaCacheLocations = InternalOnlyMediaCacheLocations(Path(baseSaveDirProvider.saveDir).inSystem),
) : MediaCacheEngine, AutoCloseable {
    /** 换文件、认集后没有哪一集取着的文件在这里丢数据 (见 [discardUnusedFilesOf]): 调用方随即离开也照样丢完; 引擎关了一起停 */
    private val discardWork = CoroutineScope(SupervisorJob() + flowDispatcher)

    /** 把缓存搬到别的位置 (见 MediaCacheMover) */
    internal val mover: MediaCacheEngineMover by lazy {
        TorrentCacheMover(dao, locations, engineKey.isCloud, { torrentEngine.saveDir }, { baseSaveDirProvider.saveDir })
    }

    companion object {
        private val logger = logger<TorrentMediaCacheEngine>()
        private val unspecifiedFileStatsFlow = flowOf(MediaCache.FileStats.Unspecified)
        private val unspecifiedSessionStatsFlow = flowOf(MediaCache.SessionStats.Unspecified)
        private val unspecifiedFileSizeFlow = flowOf(FileSize.Unspecified)

        const val LEGACY_MEDIA_CACHE_DIR = "torrent-caches"
        private val DOWNLOADER_STATUS_INTERVAL = 1.seconds
    }

    val isServiceConnected = engineAccess.isServiceConnected

    /**
     * 正停在"等 BT 服务连上"这一步的建缓存请求数, 见 [createCache].
     */
    private val createsAwaitingService = MutableStateFlow(0)

    /** 各个种子有几份缓存在等种子信息; 没人等了就关掉没信息的会话 */
    private val sessionWaiters = TorrentSessionWaiters()

    /**
     * 有建缓存请求停在等 BT 服务连上 (冷启动要十几秒). 缓存页据此说明按了下载之后在等什么.
     */
    val isCreateAwaitingService: Flow<Boolean> =
        combine(createsAwaitingService, isServiceConnected) { waiting, connected -> waiting > 0 && !connected }
            .distinctUntilChanged()

    /**
     * 要着 BT 服务等它连上 (计入 [isCreateAwaitingService]). 存储新建缓存前在它自己的锁外调 ([createCache] 里也要服务):
     * 应用在后台时服务不一定拉得起来, 持着存储的锁等会挡住别的新建、删除与刷新.
     */
    suspend fun awaitServiceForNewCache(mediaId: String) {
        if (isServiceConnected.first()) return
        @OptIn(EnsureTorrentEngineIsAccessible::class)
        engineAccess.withServiceRequest("TorrentMediaCacheEngine#$this-awaitService:$mediaId") {
            createsAwaitingService.update { it + 1 }
            try {
                isServiceConnected.first { it }
            } finally {
                createsAwaitingService.update { it - 1 }
            }
        }
    }

    /**
     * 缓存要下的那个文件. 种子信息晚到时 [state] 先是 null, 拿到后才给 (见 [TorrentFileStartup]); 取 `first()` 得到的是此刻的, 不等.
     */
    class FileHandle internal constructor(internal val startup: TorrentFileStartup) {
        val state: Flow<State?> = startup.phase.map { (it as? TorrentFileStartup.Phase.Started)?.state }
        val handle = state.map { it?.handle }
        val entry = state.map { it?.entry }
        val session = state.map { it?.session }

        suspend fun close() = startup.close()

        companion object {
            /** 已经有结果的 ([state] 为 null = 打不开) */
            fun settled(state: State?): FileHandle = FileHandle(
                TorrentFileStartup(
                    if (state != null) TorrentFileStartup.Phase.Started(state) else TorrentFileStartup.Phase.Failed(null),
                ),
            )
        }

        class State(
            val session: TorrentSession,
            val entry: TorrentFileEntry?,
            val handle: TorrentFileHandle?,
            val sidecars: TorrentSidecarSubtitles.Prefetch? = null,
            /** 种子的文件都列出来了, 里面没有这一集的 (网盘引擎还没列全的不算, 等列全) */
            val episodeMissing: Boolean = false,
        )
    }

    inner class TorrentMediaCache(
        override val origin: Media,
        initialMetadata: MediaCacheMetadata,
        val fileHandle: FileHandle,
        /** 种子的保存目录, 见 [TorrentCacheInfoEntity.relativeDir]. 删除时按它找同一个种子的其他记录 */
        internal val relativeDir: String,
        /** 种子目录在哪个位置, 见 [TorrentCacheInfoEntity.location] */
        override val locationId: String? = null,
    ) : MediaCache, SynchronizedObject() {
        private val metadataFlow = MutableStateFlow(initialMetadata)
        override val metadata: MediaCacheMetadata get() = metadataFlow.value

        /**
         * 实例由本引擎创建, 创建方拿不到持久化入口, 因此只能由持有本实例的
         * [me.him188.ani.app.domain.media.cache.storage.TorrentMediaCacheStorage] 在拿到实例后赋值.
         *
         * 不赋值时 [metadata] 的变化只存在于内存: 下载完成、[resumeByUser] 的转正都不会写回 store,
         * 重启后记录回到旧状态.
         */
        var onMetadataUpdated: (suspend (MediaCacheMetadata) -> Unit)? = null

        private val metadataUpdateLock = Mutex()

        private suspend fun updateMetadata(transform: (MediaCacheMetadata) -> MediaCacheMetadata) {
            metadataUpdateLock.withLock {
                val current = metadataFlow.value
                val updated = transform(current)
                if (updated != current) {
                    metadataFlow.value = updated
                    onMetadataUpdated?.invoke(updated)
                }
            }
        }

        private val desiredState = MutableStateFlow(
            MediaCacheState.IN_PROGRESS,
        )

        override suspend fun getCachedMedia(): CachedMedia {
            // 获取 cached media 不需要让 torrent engine 一直可用
            @OptIn(EnsureTorrentEngineIsAccessible::class)
            engineAccess.withServiceRequest("TorrentMediaCache#$this-getCachedMedia:${origin.mediaId}") {
                val file = fileHandle.handle.first()
                if (file != null && file.entry.isFinished()) {
                    val filePath = file.entry.resolveFile()
                    if (!filePath.exists()) {
                        error("TorrentFileHandle has finished but file does not exist: $filePath")
                    }
                    logger.info { "getCachedMedia: Torrent has already finished, returning file $filePath" }
                    return CachedMedia(
                        origin,
                        mediaSourceId,
                        download = ResourceLocation.LocalFile(filePath.toString()),
                        cacheProperties = MediaCacheProperties(cacheId = cacheId),
                        extraFiles = TorrentSidecarSubtitles.onDisk(filePath, origin.extraFiles),
                    )
                } else {
                    logger.info { "getCachedMedia: Torrent has not yet finished, returning torrent" }
                    return CachedMedia(
                        origin,
                        mediaSourceId,
                        download = origin.download,
                        // 没下完时 download 是磁力链, 认不出是哪一份缓存 —— 身份只能靠这个,
                        // 见 MediaCacheProperties.cacheId
                        cacheProperties = MediaCacheProperties(cacheId = cacheId),
                    )
                }
            }
        }

        override val fileStats: Flow<MediaCache.FileStats> = fileHandle.entry.flatMapLatest { entry ->
            if (entry == null) return@flatMapLatest unspecifiedFileStatsFlow

            entry.fileStats.map { stats ->
                MediaCache.FileStats(
                    totalSize = entry.length.bytes,
                    downloadedBytes = stats.downloadedBytes.bytes,
                    downloadProgress = stats.downloadProgress.toProgress(),
                )
            }
        }.flowOn(flowDispatcher)

        override val sessionStats: Flow<MediaCache.SessionStats> = fileHandle.session.flatMapLatest { handle ->
            if (handle == null) return@flatMapLatest unspecifiedSessionStatsFlow
            handle.sessionStats
                .map { stats ->
                    if (stats == null) return@map MediaCache.SessionStats.Unspecified
                    MediaCache.SessionStats(
                        totalSize = stats.totalSizeRequested.bytes,
                        downloadedBytes = stats.downloadedBytes.bytes,
                        downloadSpeed = stats.downloadSpeed.bytes,
                        uploadedBytes = stats.uploadedBytes.bytes,
                        uploadSpeed = stats.uploadSpeed.bytes,
                        downloadProgress = stats.downloadProgress.toProgress(),
                    )
                }
        }.flowOn(flowDispatcher)

        override val downloaderStatus: Flow<DownloaderStatus?> = if (engineKey.isCloud) {
            fileHandle.entry.flatMapLatest { entry ->
                entry?.error ?: flowOf(null)
            }.map { error ->
                DownloaderStatus.Cloud(errorMessage = error?.let { it.message ?: it::class.simpleName })
            }.flowOn(flowDispatcher)
        } else {
            combine(isServiceConnected, fileHandle.startup.phase) { connected, phase -> connected to phase }
                .flatMapLatest { (connected, phase) ->
                    val handleState = (phase as? TorrentFileStartup.Phase.Started)?.state
                    val startup = when {
                        phase is TorrentFileStartup.Phase.AwaitingMetadata -> DownloaderStatus.TorrentStartup.AWAITING_METADATA
                        handleState == null -> DownloaderStatus.TorrentStartup.TIMED_OUT
                        handleState.handle == null -> DownloaderStatus.TorrentStartup.NO_MATCHING_FILE
                        else -> DownloaderStatus.TorrentStartup.STARTED
                    }
                    if (!connected || handleState?.handle == null) {
                        return@flatMapLatest flowOf(DownloaderStatus.Torrent(connected, startup, null, 0, 0))
                    }
                    // 节点与任务状态只能主动查询, 有订阅者时每秒刷新.
                    val session = handleState.session
                    flow {
                        while (true) {
                            val peers = session.getPeers()
                            emit(
                                DownloaderStatus.Torrent(
                                    serviceConnected = true,
                                    startup = startup,
                                    state = session.getState(),
                                    connectedPeers = peers.size,
                                    seeds = peers.count { it.progress >= 1f },
                                ),
                            )
                            delay(DOWNLOADER_STATUS_INTERVAL)
                        }
                    }.catch { e ->
                        // 任务在查询期间被关闭时停止刷新, 保留最后一次结果.
                        if (e is CancellationException) throw e
                        logger.warn(e) { "Failed to query downloader status of ${origin.mediaId}" }
                    }
                }.flowOn(flowDispatcher)
        }

        // 服务没连上时引擎给不出新的统计, 进度停在原处
        override val isAwaitingTorrentService: Flow<Boolean> = isServiceConnected.map { !it }

        override val isAwaitingTorrentInfo: Flow<Boolean> =
            fileHandle.startup.phase.map { it is TorrentFileStartup.Phase.AwaitingMetadata }.distinctUntilChanged()

        override val isEpisodeMissing: Flow<Boolean> =
            fileHandle.startup.phase.map { (it as? TorrentFileStartup.Phase.Started)?.state?.episodeMissing == true }.distinctUntilChanged()

        override val isYieldingForPlayback: Flow<Boolean>
            get() = yieldingForPlayback

        override val state: Flow<MediaCacheState> =
            combine(desiredState, fileHandle.startup.phase, fileStats) { currentState, phase, stats ->
                when {
                    // 还在等种子信息不算失败 (见 TorrentFileStartup)
                    phase is TorrentFileStartup.Phase.Failed -> MediaCacheState.FAILED
                    phase is TorrentFileStartup.Phase.Started && phase.state.episodeMissing -> MediaCacheState.FAILED
                    stats.isDownloadFinished -> MediaCacheState.COMPLETED
                    currentState == MediaCacheState.PAUSED -> MediaCacheState.PAUSED
                    else -> MediaCacheState.IN_PROGRESS
                }
            }.flowOn(flowDispatcher)

        override suspend fun pause() {
            if (isDeleted.value) return
            // 先记下来 (服务没连上时下面要等它), 记不下来也照样停; 停住之后才算暂停, 中途被打断时空间保护下一轮还会再停
            persistPaused(true)
            fileHandle.startup.pause()
            desiredState.value = MediaCacheState.PAUSED
        }

        private suspend fun persistPaused(paused: Boolean) {
            try {
                withContext(NonCancellable) { updateMetadata { it.copy(paused = paused) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn { "Failed to persist paused=$paused for ${origin.mediaId}: $e" }
            }
        }

        override suspend fun close() {
            if (isDeleted.value) return
            fileHandle.close()
        }

        override suspend fun resume() {
            if (isDeleted.value) return
            desiredState.value = MediaCacheState.IN_PROGRESS
            persistPaused(false)
            logger.info { "Resuming file: ${fileHandle.startup.started?.handle}" }
            fileHandle.startup.resume()
        }

        // User intent promotes an automatic record to a full download; lifecycle resume must not do this.
        override suspend fun resumeByUser() {
            if (isDeleted.value) return
            updateMetadata { it.copy(autoCached = false) }
            resume()
        }

        private val yielding = MutableStateFlow(false)

        /**
         * 正给播放让路 (见 [me.him188.ani.app.domain.media.download.TorrentPlaybackYield]): 文件停着. 不算暂停 —— 不写进记录, [state] 照「下载中」.
         */
        val yieldingForPlayback: StateFlow<Boolean> = yielding.asStateFlow()

        /** 能给播放让路: 在下 (没删、没暂停、没下完), 已经选好了文件 (还在等种子信息的只取元数据, 占不了带宽, 不停) */
        internal suspend fun canYieldForPlayback(): Boolean {
            if (isDeleted.value || desiredState.value == MediaCacheState.PAUSED) return false
            val handle = fileHandle.startup.started?.handle ?: return false
            return !handle.entry.isFinished()
        }

        /** 给播放让路 ([yielding] 为 true, 只停文件) 或放开; 让路期间被暂停 (用户、空间不足) 了的, 放开时不接着下 */
        internal suspend fun yieldForPlayback(yielding: Boolean) {
            if (this.yielding.value == yielding) return
            this.yielding.value = yielding
            if (isDeleted.value) return
            if (yielding) {
                fileHandle.startup.pause()
            } else if (desiredState.value != MediaCacheState.PAUSED) {
                fileHandle.startup.resume()
            }
        }

        override val isDeleted: MutableStateFlow<Boolean> = MutableStateFlow(false)

        private val rowDeletionLock = Mutex()
        private var rowsDeleted = false

        /**
         * 删除的阶段 1 (契约见 [MediaCache.deletePersistedRows]): 只动本地数据库, 立即完成, 幂等.
         *
         * **原先 TorrentMediaCache 没有实现这个方法**, 走的是基类的空实现 —— 于是种子缓存的 DAO 行
         * 完全押在阶段 2 ([closeAndDeleteFiles]) 的后台清理上。而
         * [me.him188.ani.app.domain.media.cache.storage.TorrentMediaCacheStorage.deleteFirst] 的注释里
         * 防的正是这一点: 后台要等服务冷启动 (真机数十秒), 期间进程退出或 storage 关闭就会把
         * `completed = true` 的孤儿行永久留下, 之后重新缓存同一集会被旧行判成"已完成"而交出不完整文件。
         *
         * 2026-09-20 真机实证: 某一集界面显示已完成却播不了, 文件比种子里的应有长度短 4,863,353 字节。
         */
        override suspend fun deletePersistedRows() = rowDeletionLock.withLock {
            ensureRowsDeletedLocked()
        }

        private suspend fun ensureRowsDeletedLocked() {
            if (rowsDeleted) return
            deleteEpisodeRecord(origin.mediaId, metadata.episodeId)
            // 置位放在成功之后: 提前置位会让失败后的重试直接短路
            rowsDeleted = true
        }

        override suspend fun closeAndDeleteFiles() {
            logger.info { "closeAndDeleteFiles is called" }
            if (isDeleted.value) return
            synchronized(this) {
                if (isDeleted.value) return
                isDeleted.value = true
            }

            // 阶段 1 先做完: 下面的物理清理要等服务冷启动, 中途被打断也不能留下孤儿行
            deletePersistedRows()

            // 只需要在删除缓存的时候 torrent engine 可用, 不需要保证一直可用
            @OptIn(EnsureTorrentEngineIsAccessible::class)
            engineAccess.withServiceRequest("TorrentMediaCache#$this-closeAndDeleteFiles:${origin.mediaId}") {
                logger.info { "Getting handle" }
                val handle = fileHandle.handle.first()
                if (handle == null) {
                    // 从没选中过文件 (还在等种子信息, 或种子里没有这一集), 没有可删的磁盘内容: 没有文件列表就下不了块.
                    // 种子目录里剩下的会话数据, 没有记录再用这个目录时由启动时的清扫回收 (deleteUnusedCaches).
                    // **这里原先是 `?: kotlin.run { ...; return }`** —— withServiceRequest 是 inline,
                    // 那个 return 是非局部返回, 直接退出 closeAndDeleteFiles, 把末尾的记录清理整个跳过,
                    // 按集记录和种子行就永远留在库里了 (孤儿行的来源之一)。
                    logger.info { "Deleting torrent cache: No file selected" }
                    // 不走 close(): 上面已经标成删除, 它会直接返回. 还在等种子信息的要在这里停下, 等到了也不再打开文件
                    fileHandle.close()
                    return@withServiceRequest
                }

                logger.info { "Closing TorrentCache" }
                close()

                // **不能在这里单删这一集的文件** (2026-09-20 回归, 从 v6.0.6 退化):
                // 同一个种子的其他集还在时, 会话不会被移除, libtorrent 那份 piece 完成状态
                // 跟磁盘无关 —— 绕过会话直接 delete() 文件, 它仍认为那些 piece 都在。于是重新
                // 缓存这一集时 isDownloadFinished 立刻为 true (界面秒显"下载完成"), 它也就不去下载、
                // 不创建文件, 播放时卡在 resolveDownloadingFile 的 "Still waiting to get file..." 上。
                // 真机复现: 2026-09-20 删掉第六集重新缓存, 引擎报 progress=1.0 而磁盘上根本没那个文件。
                //
                // 所以这里只关句柄, 物理空间的回收交给会话侧: 整个种子没人引用了就整目录 reclaim
                // (先失效 fastresume 再删数据); 还有其他集在就只丢掉这一集 —— 先让 libtorrent 忘掉
                // 这一集的分块, 再在文件里打洞还回空间. 有没有人引用按数据库里的记录判断 (releaseDeletedEpisodeFile).
                logger.info { "Closing torrent file handle" }
                // 网盘按集存文件, 删一集就是删它自己的文件
                if (engineKey.isCloud) handle.closeAndDelete() else dao.releaseDeletedEpisodeFile(handle, relativeDir)
            }
        }

        /**
         * 订阅当前 TorrentMediaCache 的统计信息以更新它的 metadata.
         */
        suspend fun subscribeStats(shareRatioLimitFlow: Flow<Float>) {
            isServiceConnected.collectLatest { serviceStarted ->
                if (!serviceStarted) return@collectLatest

                coroutineScope {
                    val fileEntryFlow = fileHandle.entry.filterNotNull()
                        .shareIn(this, SharingStarted.Lazily, replay = 1)
                    val sessionStatsFlow = fileHandle.session.filterNotNull()
                        .flatMapLatest { it.sessionStats }.filterNotNull()
                        .shareIn(this, SharingStarted.Lazily, replay = 1)

                    val fileEntry = fileEntryFlow.first()
                    val entryFileStats = fileEntry.fileStats.filterNotNull().first()
                    val sessionStats = sessionStatsFlow.first()

                    val currentShareRatioLimit = shareRatioLimitFlow.first()
                    val currentShareRatio = sessionStats.uploadedBytes /
                            entryFileStats.downloadedBytes.coerceAtLeast(1).toFloat()

                    // Deleting one episode of a pack leaves the others downloading, so this subscription
                    // can outlive its own record.
                    val entity = dao.getEpisode(origin.mediaId, metadata.episodeId)
                    if (entity == null) {
                        logger.info {
                            "Episode record ${origin.mediaId}/${metadata.episodeId} is gone, stop stats subscription."
                        }
                        return@coroutineScope
                    }

                    val finished = entity.completed ||
                            (entryFileStats.isDownloadFinished && currentShareRatio >= currentShareRatioLimit) // 统计判断达到条件也是完成

                    // 无论如何都先更新一次数据
                    dao.upsertEpisode(
                        entity.copy(
                            completed = entity.completed || finished,
                            pathInTorrent = fileEntry.pathInTorrent,
                            // **已完成的记录不许把这个数改小**: 重新挂上种子的那一刻 downloadedBytes 是从
                            // 零开始爬的 (2026-09-20 真机: 一条已完成记录被改写成 8,388,608 = 一个 piece),
                            // 而 completed 是粘性的, 于是 downloadSize 永远停在那个残值上 ——
                            // resolveCompletedFile 拿它当"文件应有多大"去比, 就再也对不上了.
                            downloadSize = if (entity.completed) {
                                maxOf(entity.downloadSize, entryFileStats.downloadedBytes)
                            } else {
                                entryFileStats.downloadedBytes
                            },
                            uploadSize = sessionStats.uploadedBytes,
                        ),
                    )

                    // 如果种子任务已经完成了就不启动了
                    if (finished) {
                        logger.debug { "Cache task ${origin.mediaId} is already finished, ignore stats subscription." }
                        return@coroutineScope
                    }

                    // 最后一次有上传活动的时间
                    var lastUploadActivity = currentTimeMillis()
                    // 当更新完 metadata 后需要停止 stats collector
                    // 因为 TorrentMediaCache 没有订阅 metadata 的能力, 使用一个 flow 来辅助停止
                    val finishedFlow = MutableStateFlow(false) // always false initially

                    finishedFlow.collectLatest finished@{ f ->
                        if (f) {
                            logger.debug { "Cache task ${origin.mediaId} is finished, stop stats subscription." }
                            return@finished
                        }

                        logger.debug { "Subscribed stats of cache task ${origin.mediaId}." }

                        combine(
                            sessionStatsFlow,
                            fileEntryFlow.flatMapLatest { it.fileStats.filterNotNull() },
                            shareRatioLimitFlow,
                        ) task@{ sessionStats, fileStats, shareRatioLimit ->
                            if (!fileStats.isDownloadFinished) return@task

                            val shareRatio = sessionStats.uploadedBytes /
                                    fileStats.downloadedBytes.coerceAtLeast(1).toFloat()

                            // 没达到分享率才进入这里的逻辑, 达到分享率直接更新 metadata
                            if (shareRatio < shareRatioLimit) {
                                val currentTimeMillis = currentTimeMillis()

                                // 如果距离上次上传活动小于 10 分钟, 不能更新 metadata, 因为 10 分钟内还可能有上传
                                if (currentTimeMillis - lastUploadActivity < 10.minutes.inWholeMilliseconds) {
                                    // 如果有上传活动, 更新最后的活动时间
                                    if (sessionStats.uploadSpeed > 0L) {
                                        lastUploadActivity = currentTimeMillis
                                    }
                                    return@task
                                }
                                // 如果距离上次上传活动大于 10 分钟, 直接更新 metadata
                            }

                            // 把判定依据留下来: 2026-09-20 出过"标记说下完了、磁盘上却少了小半个 piece"
                            // 的情况 (见 resolveCompletedFile 的大小校验). 真要再遇到, 这一行能直接说清
                            // 是引擎报的 isDownloadFinished 不实, 还是文件后来被动过.
                            logger.info {
                                "Marking episode ${metadata.episodeId} of ${origin.mediaId} completed: " +
                                        "downloadFinished=${fileStats.isDownloadFinished}, " +
                                        "downloaded=${fileStats.downloadedBytes}, progress=${fileStats.downloadProgress}, " +
                                        "path=${fileEntry.pathInTorrent}"
                            }
                            dao.upsertEpisode(
                                entity.copy(
                                    completed = true,
                                    pathInTorrent = fileEntry.pathInTorrent,
                                    downloadSize = fileStats.downloadedBytes,
                                    uploadSize = sessionStats.uploadedBytes,
                                ),
                            )

                            finishedFlow.value = true // side effect.
                        }.run {
                            try {
                                collect()
                            } catch (ex: CancellationException) {
                                logger.debug { "Stat subscription of cache task ${origin.mediaId} is cancelled." }
                                throw ex // re-throw it.
                            }
                        }
                    }
                }
            }
        }

        override fun toString(): String {
            return "TorrentMediaCache(subjectName='${metadata.subjectNames.firstOrNull()}', " +
                    "episodeSort=${metadata.episodeSort}, " +
                    "episodeName='${metadata.episodeName}', " +
                    "origin.mediaSourceId='${origin.mediaSourceId}')"
        }
    }

    override val stats: Flow<MediaStats> = engineAccess.isServiceConnected
        .flatMapLatest { useEngine ->
            val finishedMediaStats = dao.getAllEpisodes().map { saveList ->
                var totalFinishedDownloaded = 0L.bytes
                var totalFinishedUploaded = 0L.bytes

                saveList.filter { it.completed }.forEach { save ->
                    val downloaded = save.downloadSize.bytes
                    val uploaded = save.uploadSize.bytes

                    if (downloaded != FileSize.Unspecified) totalFinishedDownloaded += downloaded
                    if (uploaded != FileSize.Unspecified) totalFinishedUploaded += uploaded
                }

                MediaStats(
                    uploaded = totalFinishedUploaded,
                    downloaded = totalFinishedDownloaded,
                    uploadSpeed = 0L.bytes,
                    downloadSpeed = 0L.bytes,
                )
            }

            if (!useEngine) {
                return@flatMapLatest finishedMediaStats
            }

            flow { emit(torrentEngine.getDownloader()) }
                .flatMapLatest {
                    combine(finishedMediaStats, it.totalStats) { finished, engineStats ->
                        MediaStats(
                            uploaded = engineStats.uploadedBytes.bytes + finished.uploaded,
                            downloaded = engineStats.downloadedBytes.bytes + finished.downloaded,
                            uploadSpeed = engineStats.uploadSpeed.bytes + finished.uploadSpeed,
                            downloadSpeed = engineStats.downloadSpeed.bytes + finished.downloadSpeed,
                        )
                    }
                }
        }
        .flowOn(flowDispatcher)

    override fun supports(media: Media): Boolean {
        if (!torrentEngine.isSupported) return false
        return media.download is ResourceLocation.HttpTorrentFile
                || media.download is ResourceLocation.MagnetLink
    }

    @OptIn(ExperimentalStdlibApi::class)
    override suspend fun restore(
        origin: Media,
        metadata: MediaCacheMetadata,
        parentContext: CoroutineContext
    ): MediaCache? {
        val torrent = dao.get(origin.mediaId) ?: kotlin.run {
            logger.warn { "No torrent_cache row for ${origin.mediaId}, cannot restore cache: $metadata" }
            return null
        }
        val data = torrent.torrentData

        // 种子所在的盘没接上或正在搬走 (见 TorrentCacheMover): 占着位置, 不碰引擎与文件 —— 找不到文件不等于丢了, 不能当成没下完去重新开种子
        val moving = torrentMoveKey(torrent.relativeDir) in locations.moving.value
        if (moving || torrentDirOf(torrent) == null) {
            logger.info { "Location ${torrent.location} of ${origin.mediaId} is not available (moving: $moving), restoring it as unavailable" }
            return UnavailableMediaCache(origin, metadata, torrent.location, locations.isConnected(torrent.location), moving) {
                deleteEpisodeRecord(origin.mediaId, metadata.episodeId)
            }
        }

        // Completed files remain usable after the engine is disabled or credentials are removed.
        val record = getOrMigrateEpisodeRecord(origin, metadata, torrent)
        val localFile = record?.let { resolveCompletedFile(torrent, it) }
        if (localFile != null) {
            return LocalFileMediaCache(origin, metadata, localFile, locationId = torrent.location, extraFilesOf = TorrentSidecarSubtitles::onDisk) { file ->
                @OptIn(DelicateCoroutinesApi::class)
                GlobalScope.launch {
                    try {
                        if (!torrentEngine.isSupported) {
                            deleteCompletedLocalFile(origin.mediaId, metadata, file)
                            return@launch
                        }

                        // 如果想删除 LocalFileMediaCache 类型的缓存, 需要启动 torrent engine 删除.
                        // 启动后马上恢复这个缓存并删除, 这个操作需要保证 torrent engine 可用, 删除完成后释放 torrent engine 可用性.
                        @OptIn(EnsureTorrentEngineIsAccessible::class)
                        engineAccess
                            .withServiceRequest("LocalFileMediaCache#$this-closeAndDeleteFiles:${origin.mediaId}") {
                                TorrentMediaCache(
                                    origin = origin,
                                    initialMetadata = metadata,
                                    fileHandle = getFileHandle(
                                        origin,
                                        EncodedTorrentInfo.createRaw(data),
                                        metadata,
                                        coroutineContext,
                                        saveDir = saveDirArgOf(torrent),
                                    ),
                                    relativeDir = torrent.relativeDir,
                                    locationId = torrent.location,
                                ).apply {
                                    resume()
                                    closeAndDeleteFiles()
                                }
                            }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        logger.error(e) { "Failed to delete local cache of ${origin.mediaId}" }
                    }
                }
            }
        }

        if (!supports(origin)) throw UnsupportedOperationException("Media is not supported by this engine $this: ${origin.download}")

        if (record == null) {
            dao.upsertEpisode(TorrentCacheEpisodeEntity(mediaId = origin.mediaId, episodeId = metadata.episodeId))
        }

        @OptIn(EnsureTorrentEngineIsAccessible::class)
        return engineAccess.withServiceRequest("TorrentMediaCacheEngine#$this-restore:${origin.mediaId}") {
            TorrentMediaCache(
                origin = origin,
                initialMetadata = metadata,
                fileHandle = getFileHandle(
                    origin, EncodedTorrentInfo.createRaw(data), metadata, parentContext,
                    saveDir = saveDirArgOf(torrent),
                ),
                relativeDir = torrent.relativeDir,
                locationId = torrent.location,
            )
        }
    }

    /**
     * 该剧集记录的完成状态与文件. 没有剧集记录时, 检查已发布版本按资源记录在 [TorrentCacheInfoEntity] 上的完成状态:
     * 只有那个文件确实属于本集时才沿用并写入剧集记录, 否则视为未完成, 由种子会话重新校验.
     */
    private suspend fun getOrMigrateEpisodeRecord(
        origin: Media,
        metadata: MediaCacheMetadata,
        torrent: TorrentCacheInfoEntity,
    ): TorrentCacheEpisodeEntity? {
        dao.getEpisode(origin.mediaId, metadata.episodeId)?.let { return it }
        if (!torrent.completed || torrent.pathInTorrent.isEmpty()) return null
        if (!legacyFileBelongsToEpisode(origin, metadata, torrent.pathInTorrent)) return null
        return TorrentCacheEpisodeEntity(
            mediaId = origin.mediaId,
            episodeId = metadata.episodeId,
            completed = true,
            pathInTorrent = torrent.pathInTorrent,
            downloadSize = torrent.downloadSize,
            uploadSize = torrent.uploadSize,
        ).also { dao.upsertEpisode(it) }
    }

    /**
     * 按资源记录的文件是否属于 [metadata] 这一集: 单集资源只有一个文件; 合集资源按文件名解析出的集数判断.
     */
    private fun legacyFileBelongsToEpisode(origin: Media, metadata: MediaCacheMetadata, pathInTorrent: String): Boolean {
        if (origin.episodeRange?.isSingleEpisode() == true) return true
        val fileName = pathInTorrent.substringAfterLast('\\').substringAfterLast('/').substringBeforeLast('.')
        if (metadata.episodeName.isNotBlank() && fileName.contains(metadata.episodeName, ignoreCase = true)) return true
        val range = RawTitleParser.getDefault().parse(fileName, null).episodeRange ?: return false
        return range.contains(metadata.episodeSort, allowSeason = false) ||
                metadata.episodeEp?.let { range.contains(it, allowSeason = false) } == true
    }

    private val recordDeletionLock = Mutex()

    private suspend fun deleteEpisodeRecord(mediaId: String, episodeId: String) {
        recordDeletionLock.withLock { dao.deleteEpisodeRecord(mediaId, episodeId) }
    }

    /**
     * 引擎不可用时删除 [LocalFileMediaCache] 的文件: 该路径不经过种子会话, 直接删文件与记录.
     */
    private suspend fun deleteCompletedLocalFile(
        mediaId: String,
        metadata: MediaCacheMetadata,
        file: SystemPath,
    ) {
        withContext(Dispatchers.IO_) {
            if (!file.exists()) {
                logger.info { "Torrent cache does not exist, ignoring: $file" }
                return@withContext
            }
            logger.info { "Deleting torrent cache without the engine: $file" }
            try {
                file.delete()
            } catch (_: FileNotFoundException) {
            } catch (e: IOException) {
                logger.warn("Failed to delete cache file $file", e)
            }
        }
        deleteEpisodeRecord(mediaId, metadata.episodeId)
    }

    private suspend fun getFileHandle(
        origin: Media,
        encoded: EncodedTorrentInfo,
        metadata: MediaCacheMetadata,
        parentContext: CoroutineContext,
        /** 种子目录; `null` = 由引擎决定 (内部存储) */
        saveDir: SystemPath? = null,
    ): FileHandle {
        // The record already knows which file is this episode's; re-deriving it from the title can pick
        // another one after the torrent's file list changes.
        val recordedPath = dao.getEpisode(origin.mediaId, metadata.episodeId)?.pathInTorrent?.takeIf { it.isNotEmpty() }
        val expectedVideos = WholeSeasonPack.expectedVideos(origin.episodeRange, metadata.episodeSort, metadata.episodeEp, metadata.mainEpisodeCount)
        val startup = TorrentFileStartup()
        // 同一个种子同一个键 (同下载器的会话表); 没人再等它的种子信息时关掉会话, 有人在等时别的缓存关文件等它们打开了再关, 见 TorrentSessionWaiters
        val torrentKey = encoded.data.contentHashCode().toString()
        sessionWaiters.attach(torrentKey, startup)
        // 种子的元数据迟迟不来时这一段停在读文件列表上: 安卓上列表是 BT 服务那边的对象, 读它是阻塞着等, 取消不掉.
        // 放进单独的协程, 不等它就返回 (建缓存、恢复缓存不占着存储的锁、不挡建下一集), 它在后台等到了再选文件; 启动出错照 Phase.Failed 报成下载失败.
        // 阻塞着等的那条线程放在 IO 上 (测试里给了调度器的照它)
        val blocking = if (flowDispatcher === Dispatchers.Default) Dispatchers.IO_ else flowDispatcher
        // 里面出的错收成结果, 不让它顺着父协程取消别的缓存
        val starting = CoroutineScope(parentContext + blocking).launch {
            val result = try {
                TorrentFileStartup.Phase.Started(
                    startFile(encoded, metadata, recordedPath, expectedVideos, parentContext, saveDir) { session ->
                        sessionWaiters.sessionStarted(torrentKey, session)
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                TorrentFileStartup.Phase.Failed(e)
            }
            startup.settle(result)
        }
        startup.waiting = starting
        return FileHandle(startup)
    }

    /**
     * 等 BT 服务连上、开始下载种子, 等到文件列表后选出这一集的文件并打开 (选不出时句柄为 null). 服务没连上、种子信息不来时一直等
     * (在 [getFileHandle] 放到后台的协程里, 不挡建缓存、恢复缓存的调用方; 应用在后台时服务不一定会被拉起).
     * 会话开好时交给 [onSessionStarted]; 它说已经没人在等 (返回 false) 时关掉会话, 不再往下走.
     */
    private suspend fun startFile(
        encoded: EncodedTorrentInfo,
        metadata: MediaCacheMetadata,
        recordedPath: String?,
        /** 见 [WholeSeasonPack.expectedVideos] */
        expectedVideos: Int,
        parentContext: CoroutineContext,
        saveDir: SystemPath?,
        onSessionStarted: suspend (TorrentSession) -> Boolean,
    ): FileHandle.State {
        val downloader = torrentEngine.getDownloader()
        val session = if (saveDir == null) {
            downloader.startDownload(encoded, parentContext)
        } else {
            downloader.startDownloadAt(encoded, saveDir, parentContext)
        }
        if (!onSessionStarted(session)) {
            withContext(NonCancellable) { session.closeIfNotInUse() }
            throw CancellationException("The cache was closed while the torrent was starting")
        }
        logger.info { "$mediaSourceId: waiting for files" }
        onDownloadStarted(session)

        val files = session.getFiles()
        val listingComplete = (session as? PartialListing)?.listingComplete ?: true

        val selectedFile = recordedPath
            ?.let { path -> files.firstOrNull { it.pathInTorrent == path } }
            ?: TorrentMediaResolver.selectVideoFileEntry(
                files,
                { fileName },
                listOf(metadata.episodeName),
                episodeSort = metadata.episodeSort,
                episodeEp = metadata.episodeEp,
                listingComplete = listingComplete,
                getSize = { length },
                expectedVideos = expectedVideos,
            )

        if (selectedFile == null) {
            logger.error {
                """
                        $mediaSourceId: Selected null file to download. Diagnosis:
                        - Files: ${files.map { it.fileName }}
                        - Metadata: $metadata
                    """.trimIndent()
            }
        } else {
            // 打印文件路径而不是对象 (Android 上是 AIDL 代理, toString 无意义), 便于核对选中的是不是目标剧集.
            logger.info { "$mediaSourceId: Selected file to download: ${selectedFile.pathInTorrent}" }
        }

        // 等的时候缓存被关掉 (删除) 了: 安卓上读列表那一下取消不掉, 读完在这里停下, 不再打开文件
        currentCoroutineContext().ensureActive()
        val handle = selectedFile?.createHandle()
        if (handle == null) {
            session.closeIfNotInUse()
        }
        val sidecars = handle?.let { TorrentSidecarSubtitles.prefetch(CoroutineScope(parentContext), it.entry, files) }
        return FileHandle.State(session, selectedFile, handle, sidecars, episodeMissing = selectedFile == null && listingComplete && files.isNotEmpty())
    }

    @OptIn(ExperimentalStdlibApi::class)
    override suspend fun createCache(
        origin: Media,
        metadata: MediaCacheMetadata,
        episodeMetadata: EpisodeMetadata,
        parentContext: CoroutineContext
    ): TorrentMediaCache {
        if (!supports(origin)) throw UnsupportedOperationException("Media is not supported by this engine $this: ${origin.download}")
        // 创建缓存需要保证 torrent engine 一直可用, 所以 getFileHandle 直接启动协程创建好缓存.
        @OptIn(EnsureTorrentEngineIsAccessible::class)
        engineAccess.withServiceRequest("TorrentMediaCacheEngine#$this-createCache:${origin.mediaId}") {
            // 服务没连上时 getDownloader 一直等到连上, 这段时间计入 isCreateAwaitingService
            createsAwaitingService.update { it + 1 }
            val downloader = try {
                torrentEngine.getDownloader()
            } finally {
                createsAwaitingService.update { it - 1 }
            }
            // 同一合集的另一集: 种子数据已经在库里, 不再取一遍 (.torrent 链接要重下文件)
            val existingTorrent = dao.get(origin.mediaId)
            val data = existingTorrent?.let { EncodedTorrentInfo.createRaw(it.torrentData) } ?: downloader.fetchTorrent(origin.download.uri)

            val relativeDir = downloader.getSaveDirForTorrent(data).absolutePath.let { path ->
                val stripped = path.substringAfter(baseSaveDirProvider.saveDir)
                if (path == stripped) {
                    throw UnsupportedOperationException(
                        "Failed to strip torrent save path of media ${origin.mediaId}, " +
                                "path: $path, base: ${baseSaveDirProvider.saveDir}",
                    )
                }
                stripped
            }
            // 同一合集的其他剧集记录共用种子行, 只更新种子数据与目录.
            val torrent = existingTorrent?.copy(torrentData = data.data, relativeDir = relativeDir)
                ?: TorrentCacheInfoEntity(
                    mediaId = origin.mediaId,
                    torrentData = data.data,
                    relativeDir = relativeDir,
                    location = locationOfNewTorrent(relativeDir),
                )
            if (torrentDirOf(torrent) == null) {
                throw IllegalStateException(
                    "The torrent of ${origin.mediaId} is on location ${torrent.location}, which is not available",
                )
            }
            dao.upsert(torrent)
            if (dao.getEpisode(origin.mediaId, metadata.episodeId) == null) {
                // 指定了文件的 (见 EpisodeMetadata.fileInTorrent) 记下: 挑文件时先照记下的取
                val designated = episodeMetadata.fileInTorrent.orEmpty()
                dao.upsertEpisode(TorrentCacheEpisodeEntity(mediaId = origin.mediaId, episodeId = metadata.episodeId, pathInTorrent = designated))
            }

            logger.info { "$mediaSourceId: torrent of ${origin.mediaId} is on location ${torrent.location ?: "internal"}" }
            return TorrentMediaCache(
                origin = origin,
                initialMetadata = metadata,
                fileHandle = getFileHandle(origin, data, metadata, parentContext, saveDir = saveDirArgOf(torrent)),
                relativeDir = relativeDir,
                locationId = torrent.location,
            )
        }
    }

    @OptIn(ExperimentalStdlibApi::class)
    override suspend fun deleteUnusedCaches(all: List<MediaCache>) {
        if (!withContext(Dispatchers.IO_) { torrentEngine.saveDir.exists() }) {
            logger.debug { "$mediaSourceId: engine save dir does not exist, skipping cache pruning." }
            return
        }
        if (!torrentEngine.isSupported) {
            logger.debug { "$mediaSourceId: engine is not supported, skipping cache pruning." }
            return
        }

        // 只需要在删除缓存的时候 torrent engine 可用, 不需要保证一直可用
        @OptIn(EnsureTorrentEngineIsAccessible::class)
        engineAccess.withServiceRequest("TorrentMediaCacheEngine#$this-deleteUnusedCaches") {
            val downloader = torrentEngine.getDownloader()

            // 等正在搬的那一份改完记录再按记录认归属 (见 MediaCacheLocations.moveLock): 下面读的都是拿到锁之后的记录
            locations.moveLock.withLock {
                val allowedAbsolute = buildSet {
                    dao.batchGet(all.map { it.origin.mediaId }).forEach {
                        torrentDirOf(it)?.let { dir -> add(dir.absolutePath) }
                        // 引擎按种子算出的目录在内部存储上; 放在别的位置 (或已经搬走) 的种子不占它
                        if (it.location == null) add(downloader.getSaveDirForTorrent(EncodedTorrentInfo.createRaw(it.torrentData)).absolutePath)
                    }
                }

                withContext(Dispatchers.IO_) {
                    val saves = downloader.listSaves()
                    for (save in saves) {
                        if (save.absolutePath !in allowedAbsolute) {
                            logger.warn { "本地种子缓存文件未找到匹配的 MediaCache, 已释放 ${save.actualSize().bytes}: ${save.absolutePath}" }
                            save.deleteRecursively()
                        }
                    }
                    if (!engineKey.isCloud) dao.deleteUnusedTorrentDirsOnOtherLocations(locations, torrentEngine.saveDir, baseSaveDirProvider.saveDir)
                }
            }
        }
    }

    /** [torrent] 的种子目录; 它所在的盘没接上时为 `null` */
    private fun torrentDirOf(torrent: TorrentCacheInfoEntity): SystemPath? =
        locations.rootOf(torrent.location)?.let { Path(it.absolutePath, torrent.relativeDir).inSystem }

    /** 交给下载引擎的种子目录: 内部存储上的照旧由引擎决定, 别的位置上的指定目录 */
    private fun saveDirArgOf(torrent: TorrentCacheInfoEntity): SystemPath? =
        if (torrent.location == null) null else torrentDirOf(torrent)

    /**
     * 本进程里 BT 播放给各个种子目录定下的位置 (值为 null = 内部存储), 见 [playbackSaveDirOf].
     * 下载器按种子复用正在播的会话, 之后建的缓存要跟着它: 开播之后才插上盘、改了默认位置时, 按当时的默认位置算会和播放分家.
     */
    private val playbackLocations = MutableStateFlow(emptyMap<String, String?>())

    /**
     * 新种子放在哪个位置. 一个种子只放一个地方 (一个下载会话): 别的数据源已经缓存过同一个种子时跟着它,
     * 播放已经给它定过位置 (那块盘还接着) 时跟着播放, 否则用现在选的默认位置. 网盘引擎的文件只放内部存储.
     */
    private suspend fun locationOfNewTorrent(relativeDir: String): String? {
        dao.locationsOfDir(relativeDir).let { if (it.isNotEmpty()) return it.first() }
        if (engineKey.isCloud) return null
        playbackLocations.value.let { played ->
            if (relativeDir in played) {
                val location = played[relativeDir]
                if (location == null || locations.rootOf(location) != null) return location
            }
        }
        return locations.locationForNewCache()
    }

    /**
     * BT 播放 (还没建缓存时) 的种子目录, 见 [TorrentPlaybackSaveDir]: 与建缓存时算出的相同 ([locationOfNewTorrent]).
     * `null` = 内部存储 (由引擎决定), 那块盘没接上时也是.
     */
    suspend fun playbackSaveDirOf(downloader: TorrentDownloader, data: EncodedTorrentInfo): SystemPath? {
        val path = downloader.getSaveDirForTorrent(data).absolutePath
        val relativeDir = path.substringAfter(baseSaveDirProvider.saveDir).takeIf { it != path } ?: return null
        val location = locationOfNewTorrent(relativeDir)
        val dir = location?.let { locations.rootOf(it) }?.let { Path(it.absolutePath, relativeDir).inSystem }
        playbackLocations.update { it + (relativeDir to location?.takeIf { dir != null }) }
        return dir
    }

    /**
     * 这条 BT 资源 [origin] 种子里的文件, 只取种子信息、不下载 (长按看匹配到哪个文件, 见 [TorrentFileListing]); 至多等 [timeout], 等不到为 null.
     * 缓存过的照库里存着的种子数据与目录; 没缓存过的取种子同建缓存, 会话放在建缓存会放的目录 ([playbackSaveDirOf]), 紧接着建缓存时复用同一个会话.
     * 只取过信息、没下过的磁力会在那个目录留下续传记录, 照没有记录用着的种子目录清掉 (启动清扫, 见 [discardFilesWithoutRecords]).
     */
    suspend fun torrentFilesOf(origin: Media, timeout: Duration): List<ListedTorrentFile>? = withTimeoutOrNull(timeout) {
        @OptIn(EnsureTorrentEngineIsAccessible::class)
        engineAccess.withServiceRequest("TorrentMediaCacheEngine#$this-listFiles:${origin.mediaId}") {
            val downloader = torrentEngine.getDownloader()
            val stored = dao.get(origin.mediaId)
            val data = stored?.let { EncodedTorrentInfo.createRaw(it.torrentData) } ?: downloader.fetchTorrent(origin.download.uri)
            val saveDir = if (stored != null) saveDirArgOf(stored) else playbackSaveDirOf(downloader, data)
            val blocking = if (flowDispatcher === Dispatchers.Default) Dispatchers.IO_ else flowDispatcher
            withTorrentInfoSession(
                data.data.contentHashCode().toString(), sessionWaiters, timeout, blocking,
                open = { if (saveDir == null) downloader.startDownload(data) else downloader.startDownloadAt(data, saveDir) },
                use = { session -> session.getFiles().map { ListedTorrentFile(it.pathInTorrent, it.length) } },
            )
        }
    }

    /**
     * [cache] (这个引擎的一份) 此刻取的文件与它下完没有 (见 [copyFileStateOf]): 文件照记录; 下完照记录的完成标记 (下完且做种结束),
     * 或 [cache] 打开的正是记录里那个文件、照下载进度报下完了 (做种没结束也算; 至多等 [FILE_STATE_READ] 读它的状态, 读不出照记录). 没有记录、还没挑出文件为 null
     */
    internal suspend fun fileStateOf(cache: MediaCache): CopyFileState? {
        val record = dao.getEpisode(cache.origin.mediaId, cache.metadata.episodeId) ?: return null
        val path = record.pathInTorrent.takeIf { it.isNotEmpty() } ?: return null
        val downloaded = record.completed || cache is TorrentMediaCache &&
            cache.fileHandle.startup.started?.handle?.entry?.pathInTorrent == path &&
            withTimeoutOrNull(FILE_STATE_READ) { cache.isFinished() } == true
        return CopyFileState(path, downloaded)
    }

    /** 第 [episodeId] 集 [mediaId] 的剧集记录 (认集, 见 TorrentMediaCacheStorage.changeEpisodeRecords); 没有为 null */
    internal suspend fun episodeRecordOf(mediaId: String, episodeId: String): TorrentCacheEpisodeEntity? = dao.getEpisode(mediaId, episodeId)

    /** [mediaId] 的种子目录里已经下好 [path] 的一条记录 (同一个种子经别的数据源缓存的集也算); 没有为 null */
    internal suspend fun finishedRecordOf(mediaId: String, path: String): TorrentCacheEpisodeEntity? {
        val dir = dao.get(mediaId)?.relativeDir ?: return null
        val mediaIds = dao.getAll().first().filter { it.relativeDir == dir }.mapTo(HashSet()) { it.mediaId }
        return dao.getAllEpisodes().first().firstOrNull { it.mediaId in mediaIds && it.pathInTorrent == path && it.completed }
    }

    /** [mediaId] 的种子目录里除了这条资源 [episodeIds] 这几集, 还有别的记录取着 [path] (同一个种子经别的数据源缓存的集也算) */
    internal suspend fun isFileUsedByOthers(mediaId: String, path: String, episodeIds: Set<String>): Boolean {
        val dir = dao.get(mediaId)?.relativeDir ?: return false
        return dao.isUsedByOtherRecords(dir, path, mediaId, episodeIds)
    }

    /** 写 [upserts] 这几条剧集记录, 再删掉 [deletes] 这几集的 (先写后删: 删到一条资源的最后一条记录会连资源行一起删) */
    internal suspend fun writeEpisodeRecords(upserts: List<TorrentCacheEpisodeEntity>, deletes: List<Pair<String, String>>) {
        upserts.forEach { dao.upsertEpisode(it) }
        deletes.forEach { (mediaId, episodeId) -> deleteEpisodeRecord(mediaId, episodeId) }
    }

    /**
     * 在引擎自己的后台丢掉 [mediaId] 种子目录里没有记录用着的文件的数据 (认集、换文件后没有哪一集取着的), 同删一集时只丢文件; 至多等 [timeout].
     * 这条资源的记录都没了 (资源行跟着删了) 时不管, 整个种子目录由启动清扫回收
     */
    internal fun discardUnusedFilesOf(mediaId: String, timeout: Duration = TorrentFileListing.FETCH_TIMEOUT) {
        discardWork.launch {
            try {
                val stored = dao.get(mediaId) ?: return@launch
                discardUnreferencedFiles(stored, timeout)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "$mediaSourceId: failed to discard the files without records of $mediaId" }
            }
        }
    }

    /** 丢掉 [stored] 种子目录里没有记录用着的文件的数据: 这个种子开着时照那个会话丢, 没开着时开一个只拿种子信息、不下载的会话丢完收掉 (见 [withTorrentInfoSession]) */
    private suspend fun discardUnreferencedFiles(stored: TorrentCacheInfoEntity, timeout: Duration) {
        val inUse = dao.filesInUse(stored.relativeDir) ?: return
        withTimeoutOrNull(timeout) {
            @OptIn(EnsureTorrentEngineIsAccessible::class)
            engineAccess.withServiceRequest("TorrentMediaCacheEngine#$this-discardUnusedFiles:${stored.mediaId}") {
                val downloader = torrentEngine.getDownloader()
                val data = EncodedTorrentInfo.createRaw(stored.torrentData)
                val saveDir = saveDirArgOf(stored)
                val blocking = if (flowDispatcher === Dispatchers.Default) Dispatchers.IO_ else flowDispatcher
                withTorrentInfoSession(
                    data.data.contentHashCode().toString(), sessionWaiters, timeout, blocking,
                    open = { if (saveDir == null) downloader.startDownload(data) else downloader.startDownloadAt(data, saveDir) },
                    use = { session ->
                        // 丢之前等种子信息到 (丢文件要知道有哪些文件)
                        session.getFiles()
                        session.discardFilesExcept(inUse)
                    },
                )
            }
        }
    }

    /** 第 [episodeId] 集已经有 [mediaId] 的缓存时它取的种子里的文件 (这一集的记录); 没有、还没挑出文件为 null */
    suspend fun recordedFileOf(mediaId: String, episodeId: String): String? =
        dao.getEpisode(mediaId, episodeId)?.pathInTorrent?.takeIf { it.isNotEmpty() }

    /** 启动清扫之前在存储的锁外等 BT 服务, 见 [awaitEngineForPruning] */
    suspend fun <T> withEngineForPruning(block: suspend () -> T): T = awaitEngineForPruning(engineAccess, torrentEngine, "$this-prune", block)

    /** 启动恢复之后丢掉打开的种子里没有记录用着的文件, 见 [TorrentCacheInfoDao.discardFilesWithoutRecords]. */
    suspend fun discardFilesWithoutRecords(all: List<MediaCache>) {
        @OptIn(EnsureTorrentEngineIsAccessible::class)
        engineAccess.withServiceRequest("TorrentMediaCacheEngine#$this-discardFilesWithoutRecords") {
            dao.discardFilesWithoutRecords(all)
        }
    }

    override fun close() {
        discardWork.cancel()
        torrentEngine.close()
    }

    private suspend fun resolveCompletedFile(torrent: TorrentCacheInfoEntity, record: TorrentCacheEpisodeEntity): SystemPath? {
        if (!record.completed) return null
        val pathInTorrent = record.pathInTorrent.takeIf { it.isNotEmpty() } ?: return null

        val file = (torrentDirOf(torrent) ?: return null).resolve(pathInTorrent)
        if (!file.exists() || file.isDirectory()) {
            return null
        }

        /*
         * 标记说"下完了"还不够, 文件本身也得对得上。
         *
         * 走到这里就会把它包成 [LocalFileMediaCache] —— 那个类的 `state` 是写死的 COMPLETED、`fileStats`
         * 拿当前文件长度**同时**当已下载和总大小, 进度恒等于 1。于是标记一旦是错的, 界面上显示"已完成",
         * 播放器却打开一个残缺文件, 表现为"已完成但播不了", 而且 `completed` 在上游是粘性的
         * (`finished = entity.completed || ...`), 错了永远不会自我纠正。
         *
         * 2026-09-20 真机实证: 某一集记录 `completed=1`, `downloadSize` 与种子里该文件的长度一致
         * (323,630,457), 磁盘上却只有 318,767,104 —— 少了不到一个 piece 的尾巴, 点开就是播不了。
         *
         * 这里只比 [TorrentCacheEpisodeEntity.downloadSize]: 它在标记完成时记的就是这个文件下完的字节数,
         * 实测与种子里的应有长度逐字节相等。**不去解种子**, 因为本地文件这条路的意义正是不必启动种子引擎。
         * 老记录可能没有这个数 (为 0), 那就无从校验, 照旧放行, 不制造新的回归。
         *
         * 对不上时返回 null = 回落到正常的种子缓存路径, 由引擎重新校验分片、把缺的补上。
         */
        val expectedSize = record.downloadSize
        if (expectedSize > 0) {
            val actualSize = file.length()
            if (actualSize != expectedSize) {
                logger.warn {
                    "Episode ${record.episodeId} of ${record.mediaId} is marked completed but the file is " +
                            "$actualSize bytes instead of $expectedSize; clearing the flag and falling back to " +
                            "the torrent so the missing pieces get downloaded: ${file.absolutePath}"
                }
                /*
                 * 顺手把这个不可信的标记清掉。`completed` 在上游是粘性的
                 * (`finished = entity.completed || ...`), 不清的话 [subscribeStats] 会以"早就完成了"为由
                 * 直接跳过订阅, 这条记录既不会被修正、也再没机会重新标成完成 —— 于是每次恢复都白白回落到
                 * 种子路径, 永远好不了。清掉之后走的是正常流程: 引擎重新校验分片, 真下完了再标记。
                 *
                 * 清标记只会让状态更保守 (已完成 -> 缓存中), 不动任何文件.
                 */
                dao.upsertEpisode(record.copy(completed = false))
                return null
            }
        }

        return file
    }
}

/** 读一份缓存对象的状态至多等这么久 (见 [TorrentMediaCacheEngine.fileStateOf]) */
private val FILE_STATE_READ = 2.seconds
