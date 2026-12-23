/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import me.him188.ani.app.data.persistent.database.dao.HttpCacheDownloadStateDao
import me.him188.ani.app.platform.PlaybackRequestHints
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.httpdownloader.DEFAULT_MAX_GLOBAL_SEGMENTS
import me.him188.ani.utils.httpdownloader.DownloadId
import me.him188.ani.utils.httpdownloader.DownloadOptions
import me.him188.ani.utils.httpdownloader.DownloadState
import me.him188.ani.utils.httpdownloader.DownloadThroughputGate
import me.him188.ani.utils.httpdownloader.DownloadStatus
import me.him188.ani.utils.httpdownloader.KtorHttpDownloader
import me.him188.ani.utils.httpdownloader.m3u.DefaultM3u8Parser
import me.him188.ani.utils.httpdownloader.m3u.M3u8Parser
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A persistent version of [me.him188.ani.utils.httpdownloader.KtorHttpDownloader] that automatically:
 * - Loads saved download states from [dao] on construction.
 * - Saves new/updated states whenever [_downloadStatesFlow] changes.
 *
 * 下载中的进度攒着写 (见 [saveProgress]): 一份状态带着全部分段, 几百段就是几百 KB, 慢的设备上写一次要零点几秒, 而数据库同一时间只有一个写位置.
 * 几部缓存同时全速下时每下完一段写一次, 写位置一直排着队, 界面上要读库的地方 (Room 的 Flow 开始收集时也要用一下写位置) 就跟着等.
 * 状态变化 (开始、暂停、下完、失败) 当场写. 进程被杀时丢的是还没轮到写的那一小段进度, 没记上的分段续传时重下.
 */
open class KtorPersistentHttpDownloader(
    private val dao: HttpCacheDownloadStateDao,
    client: ScopedHttpClient,
    fileSystem: FileSystem,
    baseSaveDir: Path,
    ioDispatcher: CoroutineContext = Dispatchers.IO_,
    clock: Clock = Clock.System,
    m3u8Parser: M3u8Parser = DefaultM3u8Parser,
    scope: CoroutineScope,
    throughputGate: DownloadThroughputGate? = null,
    locationRoot: (location: String) -> Path? = { null },
    segmentClient: ((lane: Int) -> ScopedHttpClient)? = null,
    maxGlobalSegments: Int = DEFAULT_MAX_GLOBAL_SEGMENTS,
    minStartSegments: Int = 1,
    private val progressSaveInterval: Duration = 3.seconds,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : KtorHttpDownloader(
    client = client,
    fileSystem = fileSystem,
    baseSaveDir = baseSaveDir,
    clock = clock,
    m3u8Parser = m3u8Parser,
    parentScope = scope,
    ioDispatcher = ioDispatcher,
    throughputGate = throughputGate,
    locationRoot = locationRoot,
    segmentClient = segmentClient,
    maxGlobalSegments = maxGlobalSegments,
    minStartSegments = minStartSegments,
) {
    /** 有进度还没写进库的任务. 只记是哪个, 写的时候取内存里此刻的状态, 所以不会把旧状态盖回去 */
    private val unsaved = MutableStateFlow(persistentSetOf<DownloadId>())

    /** 一次只写一条, 删除排在它前面开始的写入后面, 删掉的任务不会又被写回来 */
    private val writes = Mutex()

    override suspend fun init() {
        super.init()
        restoreStates()
        scope.launch { saveProgress() }
    }

    override fun optionsFor(options: DownloadOptions): DownloadOptions = options.withParallelRangeHint()

    /**
     * Replaces the current in-memory map with data loaded from [dataStore], but does not resume them.
     * To resume downloads, call [resume] for each entry in the restored map.
     */
    private suspend fun restoreStates() {
        val savedList: List<DownloadState> = dao.listAll()
        stateMutex.withLock {
            val currentMap: MutableMap<DownloadId, DownloadEntry> = LinkedHashMap(savedList.size)

            savedList.forEach { st ->
                currentMap[st.downloadId] = DownloadEntry(
                    job = null,
                    state = st.copy(
                        status = when (val status = st.status) {
                            // 恢复时必须将原本的下载中状态设置为 PAUSED, 否则无法 resume.
                            DownloadStatus.INITIALIZING,
                            DownloadStatus.DOWNLOADING,
                            DownloadStatus.MERGING -> DownloadStatus.PAUSED

                            DownloadStatus.PAUSED,
                            DownloadStatus.COMPLETED,
                            DownloadStatus.FAILED,
                            DownloadStatus.CANCELED -> status
                        },
                    ),
                )
            }
            _downloadStatesFlow.value = currentMap.toPersistentMap()
            logger.info { "Restored ${currentMap.size} downloads from DataStore" }
        }
    }

    override fun onCreateDownloadState(state: DownloadState) {
        scope.launch {
            writes.withLock { dao.upsert(state) }
        }
    }

    override fun onUpdateDownloadState(downloadId: DownloadId, state: DownloadState) {
        if (state.status != DownloadStatus.DOWNLOADING) {
            scope.launch { save(downloadId) }
        } else {
            unsaved.update { it.add(downloadId) }
        }
    }

    override fun onUpdateDownloadStatus(downloadId: DownloadId, status: DownloadStatus) {
        scope.launch {
            // 暂停时把攒着的进度一起写进去
            if (downloadId in unsaved.value) save(downloadId) else writes.withLock { dao.updateStatus(downloadId, status) }
        }
    }

    override fun onRemoveAllDownloads() {
        scope.launch {
            writes.withLock { dao.deleteAll() }
        }
    }

    override fun onRemoveDownload(downloadId: DownloadId) {
        scope.launch {
            writes.withLock { dao.deleteById(downloadId) }
        }
    }

    /**
     * 有进度没写的任务等 [progressSaveInterval] 后挨个写. 每写一次歇它用时的 [PROGRESS_SAVE_REST] 倍再写下一个:
     * 同时下的再多、设备再慢, 写进度也只占数据库的一小部分时间, 别处要用时最多等正在写的这一次.
     */
    private suspend fun saveProgress() {
        while (true) {
            unsaved.first { it.isNotEmpty() }
            delay(progressSaveInterval)
            for (downloadId in unsaved.value) {
                if (downloadId !in unsaved.value) continue // 状态变化时已经一起写了
                val started = timeSource.markNow()
                try {
                    save(downloadId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Failed to save progress of $downloadId" }
                }
                delay(started.elapsedNow() * PROGRESS_SAVE_REST)
            }
        }
    }

    private suspend fun save(downloadId: DownloadId) = writes.withLock {
        unsaved.update { it.remove(downloadId) }
        _downloadStatesFlow.value[downloadId]?.let { dao.upsert(it.state) }
    }

    private companion object {
        private val logger = logger<KtorPersistentHttpDownloader>()
        private const val PROGRESS_SAVE_REST = 4
    }
}

/**
 * 解析器在请求头里放了并发提示 (每个连接限速的网盘直链 [PlaybackRequestHints.PARALLEL_RANGE_HEADER], 或只给缓存看的
 * [PlaybackRequestHints.PARALLEL_DOWNLOAD_HEADER]) 就从这个路数开始同时下几段, 之后照实际速度自己调 ([DownloadOptions.adaptiveConcurrency]).
 * 提示只在落库的请求头里留着 (恢复时还要用), 发出去的请求里去掉 (连同和它一起给的其他提示).
 */
internal fun DownloadOptions.withParallelRangeHint(): DownloadOptions {
    val hint = headers[PlaybackRequestHints.PARALLEL_RANGE_HEADER] ?: headers[PlaybackRequestHints.PARALLEL_DOWNLOAD_HEADER] ?: return this
    val connections = hint.toIntOrNull()?.takeIf { it > 1 }
    return copy(
        headers = PlaybackRequestHints.strip(headers),
        maxConcurrentSegments = connections ?: maxConcurrentSegments,
        adaptiveConcurrency = connections != null,
    )
}
