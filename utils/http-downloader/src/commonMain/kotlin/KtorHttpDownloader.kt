/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import io.ktor.client.plugins.ResponseException
import io.ktor.client.plugins.timeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpStatement
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readRemaining
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.io.RawSink
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.readByteArray
import me.him188.ani.utils.coroutines.REJECTED_LINK_STATUSES
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.coroutines.childScope
import me.him188.ani.utils.coroutines.update
import me.him188.ani.utils.httpdownloader.DownloadStatus.CANCELED
import me.him188.ani.utils.httpdownloader.DownloadStatus.COMPLETED
import me.him188.ani.utils.httpdownloader.DownloadStatus.DOWNLOADING
import me.him188.ani.utils.httpdownloader.DownloadStatus.FAILED
import me.him188.ani.utils.httpdownloader.DownloadStatus.INITIALIZING
import me.him188.ani.utils.httpdownloader.DownloadStatus.MERGING
import me.him188.ani.utils.httpdownloader.DownloadStatus.PAUSED
import me.him188.ani.utils.httpdownloader.m3u.DefaultM3u8Parser
import me.him188.ani.utils.httpdownloader.m3u.M3u8Parser
import me.him188.ani.utils.httpdownloader.m3u.M3u8Playlist
import me.him188.ani.utils.httpdownloader.m3u.MediaSegmentEncryption
import me.him188.ani.utils.httpdownloader.m3u.ResolvedMediaPlaylist
import me.him188.ani.utils.httpdownloader.m3u.export
import me.him188.ani.utils.httpdownloader.m3u.parseResolvedMediaPlaylist
import me.him188.ani.utils.io.DEFAULT_BUFFER_SIZE
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.copyTo
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.length
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.syncFileContents
import me.him188.ani.utils.io.writeText
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.ktor.rawCookieHeader
import me.him188.ani.utils.logging.debug
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.trace
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.Uuid
import org.openani.mediamp.ffmpeg.FFmpegKit
import org.openani.mediamp.ffmpeg.FFmpegResult
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 所有下载一起最多几段在传的默认值, 不含每条连接都很慢的下载 (见 [SegmentLimits]). */
const val DEFAULT_MAX_GLOBAL_SEGMENTS = 16

/**
 * A simple implementation of [HttpDownloader] that uses Ktor and coroutines.
 * Supports both M3u8 streams and regular media files.
 */
open class KtorHttpDownloader(
    protected val client: ScopedHttpClient,
    private val fileSystem: FileSystem,
    private val baseSaveDir: Path,
    val clock: Clock = Clock.System,
    private val m3u8Parser: M3u8Parser = DefaultM3u8Parser,
    parentScope: CoroutineScope,
    private val ioDispatcher: CoroutineContext = Dispatchers.IO_,
    /** 所有下载共用的吞吐闸门 (例如播放时给播放让路), 见 [DownloadThroughputGate]; `null` 表示不管. */
    private val throughputGate: DownloadThroughputGate? = null,
    /** 位置 ([DownloadState.location]) 的根目录; 那个位置现在没接上时为 `null`. 没有位置的任务用 [baseSaveDir] */
    private val locationRoot: (location: String) -> Path? = { null },
    /**
     * 同时下的几段每路用的 client (`lane` 从 0 起, 见 [SegmentClients]);
     * `null` 时都用 [client]. [client] 同时发出的请求会被挤进一条 HTTP/2 连接时 (iOS) 给每路一个独立的.
     */
    segmentClient: ((lane: Int) -> ScopedHttpClient)? = null,
    /** 所有下载一起最多几段在传; 每条连接都很慢的下载不占这些名额, 另有自己的, 见 [SegmentLimits]. */
    maxGlobalSegments: Int = DEFAULT_MAX_GLOBAL_SEGMENTS,
    /** 自己调路数的下载至少从几路开始 (提示给的更多就按提示的); 上次调出来的数不受它限制. */
    private val minStartSegments: Int = 1,
) : HttpDownloader, RefreshableHttpDownloader {

    protected val scope = parentScope.childScope()

    // 分段的地址被拒 (签名过期) 时换新地址接着下, 见 ExpiredSourceRecovery
    override var sourceRefresher: DownloadSourceRefresher? = null
    private val sourceRecovery = ExpiredSourceRecovery(
        { sourceRefresher }, clock, ::getState, ::updateState,
        probeTotalSize = { url, options -> probeRangeSupport(url, options)?.takeIf { it.supported }?.totalSize },
        hls = HlsPlaylistReload(
            resolve = { url, options -> resolveM3u8MediaPlaylist(url, options) },
            segmentsOf = { state, resolved -> resolved.playlist.toSegments { Path(state.relativeSegmentCacheDir).resolve(it).toString() } },
            persist = { state, resolved -> persistResolvedMediaPlaylist(rootOf(state.location).resolve(state.relativeSegmentCacheDir), resolved) },
            downloadKeys = ::downloadHlsEncryptionKeys,
            keyFilesOf = { state -> state.buildHlsKeyRelativePaths().values.map { Path(state.relativeSegmentCacheDir).resolve(it).toString() } },
            deleteFile = { state, path -> deleteIfExists(rootOf(state.location).resolve(path)) },
        ),
    )

    /** [location] 位置现在的根目录, 没接上时为 `null` */
    protected fun rootOfOrNull(location: String?): Path? = if (location == null) baseSaveDir else locationRoot(location)

    /**
     * 下载出错时它所在的盘已经不在 (没接上, 或根目录已经读不到 —— 直接拔掉时写入先失败, 系统的卸载通知后到):
     * 记成暂停而不是失败, 盘插回来后缓存层重新恢复时接着下. 返回是否这样处理了.
     */
    private suspend fun pauseIfLocationGone(downloadId: DownloadId, cause: Throwable): Boolean {
        val location = getState(downloadId)?.location ?: return false
        val root = rootOfOrNull(location)
        if (root != null && fileSystem.exists(root)) return false
        logger.warn { "Download $downloadId stopped because its location $location is gone, pausing it: $cause" }
        updateState(downloadId) { it.copy(status = PAUSED, timestamp = clock.now().toEpochMilliseconds()) }
        clearSegmentFailure(downloadId)
        emitProgress(downloadId)
        return true
    }

    /** 同 [rootOfOrNull], 没接上时抛 [DownloadLocationUnavailableException] */
    protected fun rootOf(location: String?): Path =
        rootOfOrNull(location) ?: throw DownloadLocationUnavailableException(location.orEmpty())

    private val _progressFlow = MutableSharedFlow<DownloadProgress>(
        replay = 1,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    override val progressFlow: Flow<DownloadProgress> = _progressFlow.asSharedFlow()

    /**
     * 各任务最近一次分片或密钥下载失败的重试信息. 只在内存中保留, 分片成功或任务停止时清除.
     */
    private val segmentFailures = MutableStateFlow(persistentMapOf<DownloadId, SegmentFailure>())

    /** 下载地址被跳到别处时记下跳到的地址, 后面的各段直接请求那里 */
    private val segmentRedirects = SegmentRedirects()

    /**
     * 各任务正在下的分段里已经收到、但还没算进 [DownloadState.downloadedBytes] (只在整段下完时才加) 的字节. 只在内存里, 只给进度与速度用:
     * 网盘按连接限速时一段要下一两分钟, 不算这部分的话界面上的速度大半时间是 0.
     */
    private val inFlightBytes = MutableStateFlow(persistentMapOf<DownloadId, Long>())

    /** 建任务时视频地址那边明确拒绝的原因 (见 [creationRejectionOf]): 只在内存里, 不进持久化的 [DownloadState] */
    private val creationRejections = MutableStateFlow(persistentMapOf<DownloadId, DownloadRejection>())

    private fun addInFlightBytes(downloadId: DownloadId, delta: Long) {
        inFlightBytes.update {
            val updated = (this[downloadId] ?: 0L) + delta
            if (updated <= 0L) remove(downloadId) else put(downloadId, updated)
        }
    }

    override fun getProgressFlow(downloadId: DownloadId): Flow<DownloadProgress> {
        return combine(downloadStatesFlow, segmentFailures, inFlightBytes) { states, failures, inFlight ->
            states.firstOrNull { it.downloadId == downloadId }
                ?.let { createProgress(it, failures[downloadId], inFlight[downloadId] ?: 0L) }
        }
            .filterNotNull()
            .distinctUntilChanged()
    }

    override val receivedBytesFlow: Flow<Long>
        get() = combine(downloadStatesFlow, inFlightBytes) { states, inFlight ->
            states.sumOf { it.downloadedBytes } + inFlight.values.sum()
        }

    /**
     * Our map of download states.
     */
    protected val _downloadStatesFlow = MutableStateFlow(persistentMapOf<DownloadId, DownloadEntry>())

    override val downloadStatesFlow: Flow<List<DownloadState>> =
        _downloadStatesFlow.map { it.values.map { entry -> entry.state } }

    private val ffmpegKit by lazy { FFmpegKit() }
    private var ffmpegLogHandlerSet = false
    private val ffmpegLogHandlerLock = Mutex()

    override suspend fun init() {
        // No initialization needed, but place for potential future logic
        logger.info { "KtorHttpDownloader initialized." }
    }

    protected val stateMutex = Mutex()

    private val segmentLimits = SegmentLimits(maxGlobalSegments, segmentClient)
    private val partials = SegmentPartials(fileSystem)

    /** 各下载主机 (连同起始路数, 见 [downloadSegments]) 上次调出来的路数 (见 [SegmentConcurrency]), 下一次下载从它开始; 只在内存里, 应用重启后重新试 */
    private val learnedConcurrency = MutableStateFlow(persistentMapOf<String, LearnedConcurrency>())

    /** @property ramping 停下时还在起步 (见 [SegmentConcurrency.ramping]): 下一次接着翻倍 */
    private class LearnedConcurrency(val connections: Int, val ramping: Boolean)

    override suspend fun download(
        url: String,
        options: DownloadOptions,
    ): DownloadId {
        val downloadId = DownloadId(value = Uuid.randomString())
        return downloadWithId(downloadId, url, options)?.downloadId ?: downloadId
    }

    protected fun getMediaTypeFromUrl(url: String): MediaType? {
        val parsed = io.ktor.http.Url(url)
        val path = parsed.encodedPath // without query
        fun guessFromValue(value: String): MediaType? {
            return when {
                value.endsWith(".m3u8", ignoreCase = true) -> MediaType.M3U8
                value.endsWith(".mp4", ignoreCase = true) -> MediaType.MP4
                value.endsWith(".mkv", ignoreCase = true) -> MediaType.MKV
                else -> null
            }
        }
        return guessFromValue(path) // https://foo.com/bar.m3u8
            ?: guessFromValue(url) // https://foo.com/index.php?key=video.m3u8
    }

    /**
     * 实际用来下载的选项. 新建与恢复 (恢复时只有落库的请求头) 都过这一道; 子类可以按请求头里的提示调整, 例如并发几段.
     */
    protected open fun optionsFor(options: DownloadOptions): DownloadOptions = options

    override suspend fun downloadWithId(
        downloadId: DownloadId,
        url: String,
        options: DownloadOptions,
    ): DownloadState? {
        // 落库的是原样的请求头 (恢复时再过一遍 optionsFor), 请求用调整过的
        val effective = optionsFor(options)
        val mediaType = getMediaTypeFromUrl(url) ?: MediaType.MP4
        logger.info { "Preparing to download with id=$downloadId, url=$url, mediaType=$mediaType" }

        // 1) Set initial state if not present
        stateMutex.withLock {
            val currentMap = _downloadStatesFlow.value.toMutableMap()
            val existingEntry = currentMap[downloadId]
            if (existingEntry != null) {
                // A task with this id already exists (in any status): hand it back as is, callers resume it when needed
                logger.info { "Existing download found for $downloadId (status=${existingEntry.state.status}), reusing it." }
                return existingEntry.state
            }
            val segmentCacheDir = ("segments_" + downloadId.value)
                .also { fileSystem.createDirectories(rootOf(options.location).resolve(it)) }
            val initialState = DownloadState(
                downloadId = downloadId,
                url = url,
                relativeOutputPath = downloadId.value + mediaType.outputFileExtension,
                segments = emptyList(),
                totalSegments = 0,
                downloadedBytes = 0L,
                timestamp = clock.now().toEpochMilliseconds(),
                status = INITIALIZING,
                relativeSegmentCacheDir = segmentCacheDir,
                mediaType = mediaType,
                requestHeaders = options.headers,
                location = options.location,
            )
            _downloadStatesFlow.update {
                put(downloadId, DownloadEntry(job = null, state = initialState))
            }
            onCreateDownloadState(initialState)
            logger.info { "Created initial state for $downloadId" }
        }
        emitProgress(downloadId)

        // 2) Create segments
        if (!createSegments(downloadId, url, mediaType, effective)) {
            // If creation failed, the state is set to FAILED. We stop here.
            return null
        }

        // 3) Mark status=DOWNLOADING and launch the job
        updateState(downloadId) {
            it.copy(status = DOWNLOADING)
        }
        emitProgress(downloadId)

        logger.info { "Launching download job for $downloadId" }
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                logger.info { "Downloading segments for $downloadId" }
                sourceRecovery.restarting(downloadId) { downloadSegments(downloadId, effective) }

                clearSegmentFailure(downloadId)
                updateState(downloadId) {
                    it.copy(status = MERGING, timestamp = clock.now().toEpochMilliseconds())
                }
                emitProgress(downloadId)
                logger.info { "Merging segments for $downloadId" }

                mergeSegments(downloadId, effective)

                updateState(downloadId) {
                    it.copy(status = COMPLETED, timestamp = clock.now().toEpochMilliseconds())
                }
                emitProgress(downloadId)
                logger.info { "Download completed for $downloadId" }
            } catch (e: CancellationException) {
                logger.info { "Download cancelled for $downloadId" }
                throw e
            } catch (e: Throwable) {
                if (pauseIfLocationGone(downloadId, e)) return@launch
                logger.error(e) { "Download failed for $downloadId" }
                updateState(downloadId) {
                    it.copy(
                        status = FAILED,
                        error = DownloadError(
                            code = if (e is M3u8Exception) e.errorCode else DownloadErrorCode.UNEXPECTED_ERROR,
                            technicalMessage = e.toString(),
                        ),
                        timestamp = clock.now().toEpochMilliseconds(),
                    )
                }
                clearSegmentFailure(downloadId)
                emitProgress(downloadId)
            }
        }

        // 4) Store the job
        return stateMutex.withLock {
            val entry = _downloadStatesFlow.value[downloadId]
                ?: error("Job of new download request $downloadId is created, but the download state is not found.")

            _downloadStatesFlow.update { put(downloadId, entry.copy(job = job)) }

            entry.state
        }
    }

    /**
     * If segments are empty, tries to create them again.
     * Returns false if creation fails (the state will be marked FAILED), otherwise true.
     */
    override suspend fun resume(downloadId: DownloadId): Boolean {
        val st = getState(downloadId) ?: return false
        if (st.status != PAUSED && st.status != FAILED) {
            if (st.status != COMPLETED) {
                logger.info { "Cannot resume $downloadId because status=${st.status}" }
            }
            return false
        }

        // Check if there's already an active job
        val alreadyActive = stateMutex.withLock {
            val existingEntry = _downloadStatesFlow.value[downloadId]
            existingEntry?.job?.isActive == true
        }
        if (alreadyActive) {
            logger.info { "Attempting to resume $downloadId but there's already an active job." }
            emitProgress(downloadId)
            return true
        }

        if (rootOfOrNull(st.location) == null) {
            // 盘没接上: 不开始, 状态不动 (不记成失败), 插回来后由缓存层重新恢复
            logger.info { "Not resuming $downloadId: its location ${st.location} is not available" }
            return false
        }

        logger.info { "Resuming $downloadId with status=${st.status}" }
        if (!recheckSegmentFiles(st)) return true

        // 恢复时只知道请求头 (选项不落库), 统一在这里构造一次, 免得各处各自 new 一个
        val options = optionsFor(DownloadOptions(headers = st.requestHeaders))

        // If we have no segments, it means we failed during segment creation
        if (st.segments.isEmpty()) {
            if (!createSegments(downloadId, st.url, st.mediaType, options)) {
                return false // Already marked as FAILED
            }
        }

        // Mark status = DOWNLOADING
        updateState(downloadId) {
            it.copy(status = DOWNLOADING)
        }
        emitProgress(downloadId)

        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                logger.info { "Resumed: downloading segments for $downloadId" }
                sourceRecovery.restarting(downloadId) { downloadSegments(downloadId, options) }

                updateState(downloadId) {
                    it.copy(status = MERGING)
                }
                emitProgress(downloadId)
                logger.info { "Merging segments for resumed $downloadId" }
                mergeSegments(downloadId, options)

                updateState(downloadId) {
                    it.copy(status = COMPLETED)
                }
                emitProgress(downloadId)
                logger.info { "Download completed after resume for $downloadId" }
            } catch (e: CancellationException) {
                logger.info { "Download cancelled while resumed for $downloadId" }
                throw e
            } catch (t: Throwable) {
                if (pauseIfLocationGone(downloadId, t)) return@launch
                logger.info { "Resumed download failed for $downloadId: ${t.message}" }
                updateState(downloadId) {
                    it.copy(
                        status = FAILED,
                        error = DownloadError(DownloadErrorCode.UNEXPECTED_ERROR, technicalMessage = t.message),
                    )
                }
                emitProgress(downloadId)
            }
        }

        // Store the new job
        stateMutex.withLock {
            val entry = _downloadStatesFlow.value[downloadId] ?: return@withLock
            _downloadStatesFlow.update { put(downloadId, entry.copy(job = job)) }
        }
        return true
    }

    /**
     * 继续前对一遍分段文件, 见 [checkSegmentFiles]: 文件没了的分段标回没下; 早已合并完的直接记成完成.
     * @return 还要接着下载与合并时为 true
     */
    private suspend fun recheckSegmentFiles(st: DownloadState): Boolean {
        val root = rootOf(st.location)
        val check = withContext(ioDispatcher) {
            st.checkSegmentFiles(
                segmentExists = { fileSystem.exists(root.resolve(it.relativeTempFilePath)) },
                outputSize = fileSystem.metadataOrNull(root.resolve(st.relativeOutputPath))?.size,
            )
        }
        when (check) {
            SegmentFilesCheck.Intact -> return true
            SegmentFilesCheck.AlreadyMerged -> {
                logger.info { "Segments of ${st.downloadId} are gone but its output is complete, marking it completed" }
                updateState(st.downloadId) {
                    it.copy(status = COMPLETED, error = null, timestamp = clock.now().toEpochMilliseconds())
                }
                emitProgress(st.downloadId)
                return false
            }

            is SegmentFilesCheck.Redownload -> {
                logger.warn { "${check.indexes.size} downloaded segments of ${st.downloadId} are gone, downloading them again" }
                updateState(st.downloadId) { it.withSegmentsToRedownload(check.indexes) }
                return true
            }
        }
    }

    override suspend fun getActiveDownloadIds(): List<DownloadId> {
        return stateMutex.withLock {
            _downloadStatesFlow.value.values
                .filter { it.state.status == DOWNLOADING || it.state.status == INITIALIZING }
                .map { it.state.downloadId }
        }
    }

    override suspend fun pause(downloadId: DownloadId): Boolean {
        stateMutex.withLock {
            val entry = _downloadStatesFlow.value[downloadId] ?: return false
            // 终态不允许被暂停. 尤其是重启后恢复的 COMPLETED 条目 (job == null),
            // 若被置为 PAUSED 会持久化到数据库, 导致已完成的缓存永久变为不可播放的暂停态.
            if (entry.state.status == COMPLETED || entry.state.status == CANCELED) {
                logger.info { "Cannot pause $downloadId because it is already ${entry.state.status}." }
                return false
            }
            val job = entry.job
            if (job != null) {
                if (!job.isActive) {
                    logger.info { "Cannot pause $downloadId because job is not active." }
                    return false
                }
                logger.info { "Pausing download $downloadId" }
                job.cancel()
            }

            val oldState = entry.state
            _downloadStatesFlow.update {
                put(
                    downloadId,
                    entry.copy(
                        job = null,
                        state = oldState.copy(status = PAUSED),
                    ),
                )
            }
            onUpdateDownloadStatus(downloadId, PAUSED)
        }
        clearSegmentFailure(downloadId)
        emitProgress(downloadId)
        return true
    }

    override suspend fun pauseAll(): List<DownloadId> {
        val paused = mutableListOf<DownloadId>()
        stateMutex.withLock {
            _downloadStatesFlow.update {
                mutate { map ->
                    val entriesToUpdate = map.entries.toList()
                    entriesToUpdate.forEach { (id, entry) ->
                        val job = entry.job
                        if (job != null && job.isActive) {
                            logger.info { "Pausing download $id" }
                            job.cancel()
                            map[id] = entry.copy(
                                job = null,
                                state = entry.state.copy(status = PAUSED),
                            )
                            paused.add(id)
                        }
                    }
                }
            }
        }
        paused.forEach {
            onUpdateDownloadStatus(it, PAUSED)
            emitProgress(it)
        }
        return paused
    }

    override suspend fun cancel(downloadId: DownloadId): Boolean {
        stateMutex.withLock {
            val entry = _downloadStatesFlow.value[downloadId] ?: return false
            val job = entry.job
            if (job != null && job.isActive) {
                logger.info { "Cancelling download $downloadId" }
                job.cancel()
            }
            _downloadStatesFlow.update {
                put(
                    downloadId,
                    entry.copy(
                        job = null,
                        state = entry.state.copy(status = CANCELED),
                    ),
                )
            }
        }
        clearSegmentFailure(downloadId)
        onUpdateDownloadStatus(downloadId, CANCELED)
        emitProgress(downloadId)
        return true
    }

    override suspend fun cancelAll() {
        logger.info { "Cancelling all downloads." }
        stateMutex.withLock {
            _downloadStatesFlow.update {
                mutate { map ->
                    // 先收集所有需要处理的条目
                    val entriesToUpdate = map.entries.toList()

                    entriesToUpdate.forEach { (id, entry) ->
                        if (entry.job?.isActive == true) {
                            logger.info { "Cancelling download $id" }
                            entry.job.cancel()
                        }
                        val st = entry.state
                        if (st.status in listOf(INITIALIZING, DOWNLOADING, PAUSED, MERGING)) {
                            map[id] = entry.copy(
                                job = null,
                                state = st.copy(status = CANCELED),
                            )
                        }
                    }
                }
            }
        }
        val allIds = stateMutex.withLock { _downloadStatesFlow.value.keys.toList() }
        allIds.forEach {
            clearSegmentFailure(it)
            onUpdateDownloadStatus(it, CANCELED)
            emitProgress(it)
        }
    }

    override suspend fun remove(downloadId: DownloadId): Boolean {
        val removedState = stateMutex.withLock {
            val entry = _downloadStatesFlow.value[downloadId] ?: return false
            if (entry.job?.isActive == true) {
                logger.info { "Removing download $downloadId and cancelling active job first" }
                entry.job.cancel()
            }
            entry.state
        }

        val job = stateMutex.withLock { _downloadStatesFlow.value[downloadId]?.job }
        if (job != null) {
            try {
                job.join()
            } catch (_: CancellationException) {
            }
        }

        stateMutex.withLock {
            val existing = _downloadStatesFlow.value[downloadId] ?: return@withLock
            _downloadStatesFlow.update { remove(downloadId) }
            if (existing.job?.isActive == true) {
                existing.job.cancel()
            }
        }

        clearSegmentFailure(downloadId)
        creationRejections.update { remove(downloadId) }
        inFlightBytes.update { remove(downloadId) }
        partials.forgetAll(rootOfOrNull(removedState.location)?.let { root -> removedState.segments.map { root.resolve(it.relativeTempFilePath) } }.orEmpty())
        deleteDownloadArtifacts(removedState)
        onRemoveDownload(downloadId)
        return true
    }

    override suspend fun creationRejectionOf(downloadId: DownloadId): DownloadRejection? = creationRejections.value[downloadId]


    override suspend fun getState(downloadId: DownloadId): DownloadState? {
        return stateMutex.withLock {
            _downloadStatesFlow.value[downloadId]?.state
        }
    }

    override suspend fun getAllStates(): List<DownloadState> {
        return stateMutex.withLock {
            _downloadStatesFlow.value.values.map { it.state }
        }
    }

    override suspend fun relocate(downloadId: DownloadId, location: String?): Boolean {
        val entry = stateMutex.withLock { _downloadStatesFlow.value[downloadId] } ?: return false
        if (entry.job?.isActive == true) return false
        updateState(downloadId) { it.copy(location = location) }
        logger.info { "Download $downloadId is now on location ${location ?: "internal"}" }
        return true
    }

    override fun close() {
        logger.info { "Closing KtorHttpDownloader." }
        scope.launch(NonCancellable + CoroutineName("M3u8Downloader.close")) {
            closeSuspend()
        }
    }

    suspend fun closeSuspend() {
        logger.info { "closeSuspend() called; joining all active jobs." }
        stateMutex.withLock {
            val currentMap = _downloadStatesFlow.value
            currentMap.forEach { (_, entry) ->
                if (entry.job?.isActive == true) {
                    entry.job.cancelAndJoin()
                }
            }
            _downloadStatesFlow.update { clear() }
            segmentFailures.update { clear() }
            onRemoveAllDownloads()
        }
        scope.cancel()
        logger.info { "KtorHttpDownloader closed." }
    }

    // -------------------------------------------------------
    // Internal details
    // -------------------------------------------------------

    protected data class DownloadEntry(val job: Job?, val state: DownloadState)

    /**
     * Helper that attempts to create segments for the given [downloadId] & [url].
     * Returns `true` if it succeeds, or `false` if it fails (the state is set to FAILED).
     */
    private suspend fun createSegments(
        downloadId: DownloadId,
        url: String,
        mediaType: MediaType,
        options: DownloadOptions,
    ): Boolean {
        try {
            val newSegments = when (mediaType) {
                MediaType.M3U8 -> {
                    logger.info { "Resolving M3U8 media playlist for $downloadId" }
                    val resolvedPlaylist = resolveM3u8MediaPlaylist(url, options)

                    val current = getState(downloadId) ?: return false
                    val segmentCacheDir = current.relativeSegmentCacheDir
                    persistResolvedMediaPlaylist(rootOf(current.location).resolve(segmentCacheDir), resolvedPlaylist)
                    resolvedPlaylist.playlist.toSegments { Path(segmentCacheDir).resolve(it).toString() }
                }

                MediaType.MP4, MediaType.MKV -> {
                    logger.info { "Creating range segments for $downloadId" }
                    createRangeSegments(downloadId, url, options)
                }
            }

            updateState(downloadId) {
                it.copy(
                    segments = newSegments,
                    totalSegments = newSegments.size,
                )
            }
            emitProgress(downloadId)
            logger.info { "Created ${newSegments.size} segments for $downloadId" }
            return true
        } catch (e: Throwable) {
            handleSegmentCreationFailure(downloadId, e)
            return false
        }
    }

    /**
     * If segment creation fails (404, parse error, OOM, etc.), mark the state as FAILED and emit progress.
     */
    private suspend fun handleSegmentCreationFailure(downloadId: DownloadId, e: Throwable) {
        logger.error(e) { "Segment creation failed for $downloadId: ${e.message}" }
        val rejection = rejectionOf(e)
        creationRejections.update { if (rejection == null) remove(downloadId) else put(downloadId, rejection) }
        updateState(downloadId) {
            it.copy(
                status = FAILED,
                error = DownloadError(
                    code = if (e is M3u8Exception) e.errorCode else DownloadErrorCode.UNEXPECTED_ERROR,
                    technicalMessage = e.message,
                ),
                timestamp = clock.now().toEpochMilliseconds(),
            )
        }
        emitProgress(downloadId)
    }

    /**
     * Recursively resolves a MasterPlaylist to a MediaPlaylist (if needed).
     */
    private suspend fun resolveM3u8MediaPlaylist(
        url: String,
        options: DownloadOptions,
        depth: Int = 0,
    ): ResolvedMediaPlaylist {
        if (depth >= 5) {
            throw M3u8Exception(DownloadErrorCode.NO_MEDIA_LIST)
        }
        logger.info { "Resolving M3U8 playlist from $url (depth=$depth)" }
        val response = httpGet(url, options) { it.body<String>() }
        return when (val playlist = m3u8Parser.parse(response, url)) {
            is M3u8Playlist.MasterPlaylist -> {
                val bestVariant = playlist.variants.maxByOrNull { it.bandwidth }
                    ?: throw M3u8Exception(DownloadErrorCode.NO_MEDIA_LIST)
                logger.info { "Master playlist found; picking highest bandwidth variant=${bestVariant.bandwidth}" }
                resolveM3u8MediaPlaylist(bestVariant.uri, options, depth + 1)
            }

            is M3u8Playlist.MediaPlaylist -> {
                logger.info { "Media playlist resolved at depth=$depth for $url" }
                m3u8Parser.parseResolvedMediaPlaylist(response, url)
            }
        }
    }

    private suspend fun persistResolvedMediaPlaylist(cacheDir: Path, resolvedPlaylist: ResolvedMediaPlaylist) {
        withContext(ioDispatcher) {
            fileSystem.createDirectories(cacheDir)
        }
        cacheDir.resolve(UPSTREAM_PLAYLIST_FILE_NAME).inSystem.writeText(resolvedPlaylist.rawContent)
        cacheDir.resolve(UPSTREAM_PLAYLIST_URL_FILE_NAME).inSystem.writeText(resolvedPlaylist.sourceUrl)
    }

    private suspend fun downloadHlsEncryptionKeys(
        snapshot: DownloadState,
        requestOptions: DownloadOptions,
    ) {
        val cacheDir = rootOf(snapshot.location).resolve(snapshot.relativeSegmentCacheDir)
        val keyPaths = snapshot.buildHlsKeyRelativePaths()
        snapshot.orderedUniqueEncryptionKeys().forEach { encryption ->
            val relativeKeyPath = keyPaths[encryption.keyUri]
                ?: error("No local key path found for ${encryption.keyUri}")
            val keyPath = cacheDir.resolve(relativeKeyPath)
            if (keyPath.inSystem.exists()) {
                return@forEach
            }

            logger.info { "Downloading HLS key for ${snapshot.downloadId}: ${encryption.keyUri}" }
            val keyBytes = withRetry(
                maxRetries = requestOptions.maxRetriesPerSegment,
                baseDelayMillis = requestOptions.baseRetryDelayMillis,
                onFailure = { attempt, error ->
                    recordSegmentFailure(snapshot.downloadId, null, attempt, requestOptions.maxRetriesPerSegment, error)
                },
            ) {
                httpGet(encryption.keyUri, requestOptions) { it.body<ByteArray>() }
            }
            writeBytesToFile(keyPath, keyBytes)
        }
    }

    private suspend fun createLocalHlsPlaylist(st: DownloadState, cacheDir: Path): Path {
        val upstreamPlaylistPath = cacheDir.resolve(UPSTREAM_PLAYLIST_FILE_NAME)
        val upstreamPlaylistUrlPath = cacheDir.resolve(UPSTREAM_PLAYLIST_URL_FILE_NAME)
        val upstreamContent = readTextFromFile(upstreamPlaylistPath)
        val upstreamSourceUrl = readTextFromFile(upstreamPlaylistUrlPath).trim()
        val sortedSegments = st.segments.sortedBy { it.index }
        val keyPaths = st.buildHlsKeyRelativePaths()
        val resolvedPlaylist = m3u8Parser.parseResolvedMediaPlaylist(upstreamContent, upstreamSourceUrl)
        val localPlaylistContent = resolvedPlaylist.export(
            resolveSegmentUri = { _, index ->
                sortedSegments.getOrNull(index)?.localPlaylistPath()
                    ?: throw IllegalStateException(
                        "No segment found for index=$index while exporting local HLS for ${st.downloadId}",
                    )
            },
            resolveKeyUri = { encryption ->
                keyPaths[encryption.uri]
                    ?: throw IllegalStateException(
                        "No local key path found for ${encryption.uri} while exporting local HLS for ${st.downloadId}",
                    )
            },
        )

        val localPlaylistPath = cacheDir.resolve(LOCAL_PLAYLIST_FILE_NAME)
        localPlaylistPath.inSystem.writeText(localPlaylistContent)
        return localPlaylistPath
    }

    private suspend fun cleanupHlsArtifacts(st: DownloadState, cacheDir: Path) {
        st.buildHlsKeyRelativePaths().values.forEach { relativeKeyPath ->
            deleteIfExists(cacheDir.resolve(relativeKeyPath))
        }
        deleteIfExists(cacheDir.resolve("keys"))
        deleteIfExists(cacheDir.resolve(UPSTREAM_PLAYLIST_FILE_NAME))
        deleteIfExists(cacheDir.resolve(UPSTREAM_PLAYLIST_URL_FILE_NAME))
        deleteIfExists(cacheDir.resolve(LOCAL_PLAYLIST_FILE_NAME))
    }

    private suspend fun readTextFromFile(filePath: Path): String {
        return withContext(ioDispatcher) {
            fileSystem.source(filePath).buffered().use { source ->
                source.readByteArray().decodeToString()
            }
        }
    }

    private fun deleteIfExists(path: Path) {
        if (path.inSystem.exists()) {
            fileSystem.delete(path)
        }
    }

    protected suspend fun updateState(downloadId: DownloadId, transform: (DownloadState) -> DownloadState) {
        var updatedState: DownloadState? = null
        stateMutex.withLock {
            val entry = _downloadStatesFlow.value[downloadId] ?: return
            _downloadStatesFlow.update {
                val newState = transform(entry.state)
                updatedState = newState
                put(downloadId, entry.copy(state = newState))
            }
        }
        updatedState?.let { onUpdateDownloadState(downloadId, it) }
    }

    @OptIn(ExperimentalAtomicApi::class)
    protected suspend fun createRangeSegments(
        downloadId: DownloadId,
        url: String,
        options: DownloadOptions,
    ): List<SegmentInfo> {
        val probe = probeRangeSupport(url, options)
        val head = probe?.head
        if (head != null && options.acceptHead?.invoke(head) == false) throw IOException("The first bytes of $downloadId were refused")
        return segmentsOf(downloadId, url, probe)
    }

    /** 探一次范围得到的: 文件多大 (不知道为 -1), 支不支持范围, 开头几个字节 (有 [DownloadOptions.acceptHead] 时才读). */
    private data class RangeProbe(val totalSize: Long, val supported: Boolean, val head: ByteArray?)

    /** 按探出来的范围支持 [rangeProbe] (大小, 支不支持; 探不出为 null) 分段. */
    private suspend fun segmentsOf(downloadId: DownloadId, url: String, rangeProbe: RangeProbe?): List<SegmentInfo> {
        val state = getState(downloadId) ?: error("Cache dir not found")
        val root = rootOf(state.location)
        val cacheDir = root.resolve(state.relativeSegmentCacheDir)

        // If the probe fails or the server doesn't support range => single segment
        val (contentLength, rangeSupported) = rangeProbe
            ?: return listOf(
                SegmentInfo(
                    index = 0,
                    url = url,
                    isDownloaded = false,
                    byteSize = -1,
                    relativeTempFilePath = cacheDir.resolve("0.part").inSystem.absolutePath
                        .substringAfter(root.inSystem.absolutePath),
                    rangeStart = null,
                    rangeEnd = null,
                ),
            )

        if (!rangeSupported) {
            logger.info { "Range not supported for $downloadId, creating single segment." }
            return listOf(
                SegmentInfo(
                    index = 0,
                    url = url,
                    isDownloaded = false,
                    byteSize = contentLength, // might be -1 if unknown
                    relativeTempFilePath = cacheDir.resolve("0.part").inSystem.absolutePath
                        .substringAfter(root.inSystem.absolutePath),
                    rangeStart = null,
                    rangeEnd = null,
                ),
            )
        }

        logger.info { "Range supported for $downloadId, total file size: $contentLength" }
        val segmentSize = 5 * 1024 * 1024L // 5MB
        if (contentLength <= segmentSize) {
            logger.info { "File is smaller than $segmentSize for $downloadId, single segment." }
            return listOf(
                SegmentInfo(
                    index = 0,
                    url = url,
                    isDownloaded = false,
                    byteSize = contentLength,
                    relativeTempFilePath = cacheDir.resolve("0.part").inSystem.absolutePath
                        .substringAfter(root.inSystem.absolutePath),
                    rangeStart = 0,
                    rangeEnd = contentLength - 1,
                ),
            )
        }

        logger.info { "Splitting file into segments of size=$segmentSize for $downloadId" }
        val segments = mutableListOf<SegmentInfo>()
        var start = 0L
        var index = 0
        while (start < contentLength) {
            val end = (start + segmentSize - 1).coerceAtMost(contentLength - 1)
            segments.add(
                SegmentInfo(
                    index = index,
                    url = url,
                    isDownloaded = false,
                    byteSize = (end - start + 1),
                    relativeTempFilePath = cacheDir.resolve("$index.part").inSystem.absolutePath
                        .substringAfter(root.inSystem.absolutePath),
                    rangeStart = start,
                    rangeEnd = end,
                ),
            )
            start = end + 1
            index++
        }

        logger.info { "Created ${segments.size} range segments for $downloadId" }
        return segments
    }

    /**
     * Attempt a small GET with Range=0-0 to detect whether partial content is supported
     * and to parse the total file size from 'Content-Range: bytes 0-0/<size>'.
     * 有 [DownloadOptions.acceptHead] 时这一次要开头 [DownloadOptions.ACCEPT_HEAD_BYTES] 个字节, 一并读回来.
     *
     * 一次最多等 [RANGE_PROBE_TIMEOUT_MILLIS], 超时或出错再探, 共 [RANGE_PROBE_ATTEMPTS] 次: 建缓存在等它 (删这条缓存又在等建缓存),
     * 探不出来照样能整条下 (单段)。但单段只开一条连接: 网盘 CDN 按连接限速时整条下比分段慢上百倍, 也不能断点续传, 所以首包慢一次
     * 不能就当它不支持 Range。服务器明确回了 (200 / 别的状态) 的不再探。请求头同分段下载 (经 [httpGet], 网盘的 Cookie 原样发出)。
     * 再探时换一条连接 (见 [onAnotherConnection]): 没回应的可能是那条连接, 不是服务器.
     */
    private suspend fun probeRangeSupport(
        url: String,
        options: DownloadOptions,
    ): RangeProbe? {
        repeat(RANGE_PROBE_ATTEMPTS) { attempt ->
            try {
                return if (attempt == 0) probeRangeOnce(url, options, client) else onAnotherConnection(options) { probeRangeOnce(url, options, it) }
            } catch (e: CancellationException) {
                // 探测超时也是取消异常的一种 (HttpRequestTimeoutException 不是), 只有调用方取消时才往上抛
                if (!currentCoroutineContext().isActive) throw e
                logger.info { "Range probe ${attempt + 1}/$RANGE_PROBE_ATTEMPTS failed for $url: ${e.message}" }
            } catch (e: Throwable) {
                logger.info { "Range probe ${attempt + 1}/$RANGE_PROBE_ATTEMPTS failed for $url: ${e.message}" }
            }
        }
        return null
    }

    /**
     * 开始下之前补探范围. 建任务时服务器一直没回 (见 [probeRangeSupport]) 的先记成了整条下的一段; 按连接限速的直链
     * (有并发提示, 见 [DownloadOptions.adaptiveConcurrency]) 都支持范围, 整条下只有一条连接的速度 (慢上百倍)、断了也不能接着下,
     * 所以接着探 [LATE_PROBE_ATTEMPTS] 次 (间隔翻倍到上限), 探到了就分好段. 服务器明确回了的 (不给范围、地址被拒) 与一直探不通的照旧整条下.
     */
    private suspend fun splitWholeFile(state: DownloadState, options: DownloadOptions): DownloadState {
        val whole = state.segments.singleOrNull() ?: return state
        if (!options.adaptiveConcurrency || state.mediaType == MediaType.M3U8 || whole.isDownloaded || whole.rangeStart != null) return state
        var wait = LATE_PROBE_FIRST_DELAY_MILLIS
        repeat(LATE_PROBE_ATTEMPTS) { attempt ->
            try {
                val probe = onAnotherConnection(options) { probeRangeOnce(state.url, options, it) }
                if (probe == null || !probe.supported) return state
                val segments = segmentsOf(state.downloadId, state.url, probe)
                updateState(state.downloadId) { it.copy(segments = segments, totalSegments = segments.size) }
                emitProgress(state.downloadId)
                logger.info { "Range support of ${state.downloadId} is known now, split into ${segments.size} segments" }
                return getState(state.downloadId) ?: state
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e // 暂停、删除; 别的是探测超时
                logger.info { "Late range probe ${attempt + 1}/$LATE_PROBE_ATTEMPTS failed for ${state.downloadId}: ${e.message}" }
            } catch (e: Throwable) {
                if (e is ResponseException && e.response.status.value in REJECTED_LINK_STATUSES) return state // 换地址由 sourceRecovery 管
                logger.info { "Late range probe ${attempt + 1}/$LATE_PROBE_ATTEMPTS failed for ${state.downloadId}: ${e.message}" }
            }
            if (attempt < LATE_PROBE_ATTEMPTS - 1) delay(wait)
            wait = (wait * 2).coerceAtMost(LATE_PROBE_MAX_DELAY_MILLIS)
        }
        return state
    }

    /** 换一条连接发: 借一个别的 client (见 [SegmentClients]), 都在用时、没有分开的 client 时用 [client] (超时的那条连接已经关掉了). */
    private suspend fun <R> onAnotherConnection(options: DownloadOptions, block: suspend (ScopedHttpClient) -> R): R {
        val clients = segmentLimits.of(options).clients ?: return block(client)
        return clients.useIfFree(otherwise = client, block)
    }

    /** 探一次 (见 [probeRangeSupport]); 超时、连不上抛出, 服务器不给范围时回 null 或说不支持. */
    private suspend fun probeRangeOnce(url: String, options: DownloadOptions, via: ScopedHttpClient): RangeProbe? {
        val headBytes = if (options.acceptHead != null) DownloadOptions.ACCEPT_HEAD_BYTES else 0
        val rangeOptions = options.copy(
            headers = options.headers + ("Range" to "bytes=0-${(headBytes - 1).coerceAtLeast(0)}"),
        )
        return run {
            httpGet(url, rangeOptions, requestTimeoutMillis = RANGE_PROBE_TIMEOUT_MILLIS, via) { statement ->
                statement.execute { response ->
                    segmentRedirects.learn(url, url, response)
                    // 只读要的这几个字节: 不认范围的服务器会回整个文件
                    suspend fun head() = if (headBytes > 0) response.bodyAsChannel().readRemaining(headBytes.toLong()).readByteArray() else null
                    when (response.status.value) {
                        206 -> {
                            val contentRange =
                                response.headers[io.ktor.http.HttpHeaders.ContentRange] ?: return@execute null
                            val totalSize = contentRange.substringAfter('/').toLongOrNull() ?: return@execute null
                            RangeProbe(totalSize, supported = true, head())
                        }

                        200 -> {
                            val length = response.headers[io.ktor.http.HttpHeaders.ContentLength]?.toLongOrNull() ?: -1L
                            RangeProbe(length, supported = false, head())
                        }

                        else -> null
                    }
                }
            }
        }
    }

    /**
     * 下一段. 请求的总时长按这一段的大小给 (见 [segmentRequestTimeoutMillis]), 卡住交给读超时.
     * 收到的比这一段该有的短 (响应的 Content-Length, 分段时就是这一段的长度) 抛出、交给重试: 连接中途断开有时读起来就像正常读完,
     * 不查会把半截文件当成下完.
     *
     * 每条连接都很慢的下载 (见 [keepsPartials]) 从这一段收到一半的地方接着要 (见 [SegmentPartials]), 并且在 [throughputGate] 让停的时候断开连接.
     * 只停着不读的话每条连接后面还有 1 MB 多的缓冲在收 (Ktor 的响应体 1 MB, 加上系统的接收缓冲), 慢连接要一分多钟才填满:
     * 几十路一起, 这段时间照样占着网速, 还多占几十 MB 内存, 等于没让路.
     *
     * @return 这一段的字节数, 含接着要之前已经收到的
     * @param onStart 每次发请求之前报从这一段的第几个字节起要 (0 是从头), 这一段的进度从这个数重新算起
     * @param onRead 每收到一块就报, 调路数用 (见 [SegmentConcurrency]): 一条连接十几 KB/s 时攒够 [PROGRESS_REPORT_BYTES] 要二十多秒,
     * 比量速度的窗口还长, 攒着报的话量出来忽高忽低
     * @param onReceived 收到数据就报 (攒够 [PROGRESS_REPORT_BYTES] 报一次, 结束时报剩下的), 进度用
     * @param onContentLength 响应给了长度时报 (整条下的那一段原来不知道多大, 记下来进度才有总大小)
     */
    protected suspend fun downloadSingleSegment(
        segmentInfo: SegmentInfo,
        options: DownloadOptions,
        rateLimiter: ByteRateLimiter? = null,
        root: Path = baseSaveDir,
        onContentLength: suspend (Long) -> Unit = {},
        /** 认被压慢的连接 (见 [SegmentPace]); 给了的话连接被压慢时抛 [SegmentConnectionCrawlingException] */
        pace: SegmentPace? = null,
        /** 每次等完令牌 (限速、给播放让路) 报等了多久, 调路数时把这段时间排除掉 (见 [SegmentConcurrency]) */
        onGated: (Duration) -> Unit = {},
        onStart: (from: Long) -> Unit = {},
        onRead: (bytes: Int) -> Unit = {},
        onReceived: (bytes: Long) -> Unit = {},
    ): Long {
        if (!segmentInfo.keepsPartials(options)) {
            return requestSegment(
                segmentInfo, options, rateLimiter, root, onContentLength, pace, onGated, onStart, onRead, onReceived,
                from = 0, partial = null, onPaused = null,
            )
        }
        val file = root.resolve(segmentInfo.relativeTempFilePath)
        while (true) {
            // 等在发请求之前: 让停的时候没有连接开着
            val waitingSince = TimeSource.Monotonic.markNow()
            throughputGate?.acquire(0)
            onGated(waitingSince.elapsedNow())
            var paused = false
            val size = partials.use(file) { from, partial ->
                if (from >= segmentInfo.byteSize) return@use from // 正好收完时停下的
                requestSegment(
                    segmentInfo, options, rateLimiter, root, onContentLength, pace, onGated, onStart, onRead, onReceived,
                    from, partial, onPaused = { paused = true },
                )
            }
            if (paused) continue
            partials.forget(file)
            return size
        }
    }

    /**
     * 要一段 (从它的第 [from] 个字节起), 接在已经写下的后面写; 返回这一段到现在收到的字节数.
     *
     * @param partial 收到多少记在这里, 见 [SegmentPartials]
     * @param onPaused 给了的话, [throughputGate] 让停时报一声、断开连接返回; 没给时连接留着等放行
     */
    @OptIn(ExperimentalAtomicApi::class)
    private suspend fun requestSegment(
        segmentInfo: SegmentInfo,
        options: DownloadOptions,
        rateLimiter: ByteRateLimiter?,
        root: Path,
        onContentLength: suspend (Long) -> Unit,
        pace: SegmentPace?,
        onGated: (Duration) -> Unit,
        onStart: (from: Long) -> Unit,
        onRead: (bytes: Int) -> Unit,
        onReceived: (bytes: Long) -> Unit,
        from: Long,
        partial: SegmentPartials.Partial?,
        onPaused: (() -> Unit)?,
    ): Long {
        // If we have a range, add it to the request headers.
        val finalOptions = if (segmentInfo.rangeStart != null && segmentInfo.rangeEnd != null) {
            options.copy(
                headers = options.headers + ("Range" to "bytes=${segmentInfo.rangeStart + from}-${segmentInfo.rangeEnd}"),
            )
        } else {
            options
        }
        // 被跳到别处的地址直接请求跳到的那里, 见 SegmentRedirects
        return segmentRedirects.request(segmentInfo.url, finalOptions) { requestUrl, requestOptions -> withSegmentClient(options) { via ->
        if (partial != null && partial.bytes != from) {
            // 跳到的地址收了一部分才失败, 接着换原地址再要: 文件里已经不止 from 了
            throw IOException("Segment index=${segmentInfo.index} got ${partial.bytes} bytes meanwhile, not $from")
        }
        onStart(from)
        val requestedAt = TimeSource.Monotonic.markNow()
        httpGet(requestUrl, requestOptions, requestTimeoutMillis = segmentRequestTimeoutMillis(segmentInfo), via) { statement ->
            // 必须使用流式的 execute { }: 无参数的 execute() 会把整个 response body 读进一个
            // ByteArray. 当服务器不支持 range 请求时 segment 没有大小上限, 一个几百 MB 的视频
            // 会直接撑爆堆内存.
            statement.execute { response ->
                segmentRedirects.learn(segmentInfo.url, requestUrl, response)
                val segmentPath = root.resolve(segmentInfo.relativeTempFilePath)
                if (from > 0 && response.status != HttpStatusCode.PartialContent) {
                    // 回了整个文件, 不能接在后面写: 重试时从头下这一段
                    partial?.bytes = 0
                    throw IOException("Segment index=${segmentInfo.index} cannot go on from $from: ${response.status}")
                }
                withContext(ioDispatcher) {
                    fileSystem.createDirectories(
                        segmentPath.parent ?: error("Parent dir not found for segmentInfo: $segmentInfo"),
                    )
                }

                // 上游 #3407 已把这里改成流式 execute { } (与 fork 原来那条修复同一做法);
                // fork 这边只保留自己的限速器参数 (见 rateLimiter: 缓存下载会拖垮整机)
                val channel = response.bodyAsChannel()
                val expected = response.contentLength()
                    ?: segmentInfo.rangeEnd?.let { end -> segmentInfo.rangeStart?.let { start -> end - start + 1 - from } }
                if (expected != null && from == 0L) onContentLength(expected)
                var paused = false
                val byteSize = copyChannelToFile(
                    channel, segmentPath, rateLimiter, pace, requestedAt, onGated, onRead, onReceived,
                    append = from > 0,
                    onClosed = { written -> partial?.bytes = from + written },
                    onPaused = onPaused?.let { report -> { paused = true; report() } },
                )
                if (paused) return@execute from + byteSize
                if (expected != null && byteSize < expected) {
                    throw IOException("Segment index=${segmentInfo.index} cut short: $byteSize of $expected bytes")
                }
                (from + byteSize).also {
                    logger.info { "Segment index=${segmentInfo.index} downloaded, size=$it" }
                }
            }
        } } }
    }

    private suspend fun <R> withSegmentClient(options: DownloadOptions, block: suspend (ScopedHttpClient) -> R): R {
        val clients = segmentLimits.of(options).clients ?: return block(client)
        return clients.use(block)
    }

    /**
     * Reads from [channel] and writes to [filePath], returning the total bytes downloaded.
     *
     * @param append 接在 [filePath] 已有内容后面写, 不清空
     * @param onClosed 文件关掉之后报写了多少字节, 出错、取消时也报
     * @param onPaused 见 [requestSegment]
     */
    @OptIn(ExperimentalAtomicApi::class)
    private suspend fun copyChannelToFile(
        channel: ByteReadChannel,
        filePath: Path,
        rateLimiter: ByteRateLimiter? = null,
        pace: SegmentPace? = null,
        requestedAt: TimeMark = TimeSource.Monotonic.markNow(),
        onGated: (Duration) -> Unit = {},
        onRead: (bytes: Int) -> Unit = {},
        onReceived: (bytes: Long) -> Unit = {},
        append: Boolean = false,
        onClosed: (written: Long) -> Unit = {},
        onPaused: (() -> Unit)? = null,
    ): Long {
        val totalBytes = AtomicLong(0L)
        var unreported = 0L
        val startedAt = TimeSource.Monotonic.markNow()
        // 等令牌 (限速、给播放让路) 的时间不算进连接的速度
        var gated = Duration.ZERO
        val probe = pace?.start(requestedAt)
        var completed = false
        try {
            openSink(filePath, SYNC_EVERY_BYTES_DOWNLOAD, append).buffered().use { sink ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                withContext(ioDispatcher) {
                    while (true) {
                        // 先取令牌再读: 限速点放在读之前, 网络那头自然被 TCP 窗口顶住,
                        // 不会先把数据吞进内存再丢弃
                        val gateMark = TimeSource.Monotonic.markNow()
                        if (onPaused == null) {
                            throughputGate?.acquire(buffer.size)
                        } else if (throughputGate?.acquireUnlessPaused(buffer.size) == false) {
                            onPaused()
                            break
                        }
                        rateLimiter?.acquire(buffer.size)
                        val waited = gateMark.elapsedNow()
                        gated += waited
                        if (waited > Duration.ZERO) onGated(waited)
                        val bytesRead = channel.readAvailable(buffer, 0, buffer.size)
                        if (bytesRead == -1) break
                        onRead(bytesRead)
                        sink.write(buffer, startIndex = 0, endIndex = bytesRead)
                        val total = totalBytes.addAndFetch(bytesRead.toLong())
                        if (pace != null && probe != null) {
                            val active = startedAt.elapsedNow() - gated
                            probe.update(total, active)
                            pace.crawlingAgainst(probe)?.let { peers ->
                                throw SegmentConnectionCrawlingException(
                                    "connection got $total bytes in $active while other segments get ${peers / 1024} KiB/s",
                                )
                            }
                        }
                        unreported += bytesRead
                        if (unreported >= PROGRESS_REPORT_BYTES) {
                            onReceived(unreported)
                            unreported = 0
                        }
                    }
                }
            }
            completed = true
        } finally {
            onClosed(totalBytes.load())
            if (pace != null && probe != null) pace.finish(probe, completed)
        }
        if (unreported > 0) onReceived(unreported)
        return totalBytes.load()
    }

    private suspend fun writeBytesToFile(filePath: Path, data: ByteArray) {
        withContext(ioDispatcher) {
            fileSystem.createDirectories(
                filePath.parent ?: error("Parent dir not found for filePath: $filePath"),
            )
            fileSystem.sink(filePath).buffered().use { sink ->
                sink.write(data, startIndex = 0, endIndex = data.size)
            }
        }
    }

    @OptIn(DelicateCoroutinesApi::class, ExperimentalAtomicApi::class)
    protected suspend fun downloadSegments(downloadId: DownloadId, options: DownloadOptions) {
        val loaded = getState(downloadId) ?: return
        val root = rootOf(loaded.location)
        if (loaded.segments.isEmpty()) {
            logger.info { "No segments to download for $downloadId" }
            return
        }
        // 落库的请求头里可能带着给本下载器看的提示 (见 optionsFor), 合进来之后再过一遍
        val requestOptions = optionsFor(options.copy(headers = loaded.requestHeaders + options.headers))
        val snapshot = splitWholeFile(loaded, requestOptions)
        val sources = sourceRecovery.forRun(snapshot, requestOptions) { optionsFor(options.copy(headers = it.requestHeaders)) }
        // 按连接限速的下载 (解析器给了并发提示) 路数自己调 (见 SegmentConcurrency), 从上次同一个主机、同一个起始路数时调出来的数开始;
        // 起始路数随账号档位变 (会员每路快、开得少; 非会员每路几十 KB/s、开得多), 两种不能共用一个记录.
        // 限了速、或者只剩一段要下 (探不出总长时整个文件就是一段) 不调: 路数说明不了速度, 也不该记下来
        val learnedKey = runCatching { Url(snapshot.url).host }.getOrDefault("") + "#" + requestOptions.maxConcurrentSegments
        val pending = snapshot.segments.count { !it.isDownloaded }
        val limit = segmentLimits.of(requestOptions)
        val concurrency = if (requestOptions.adaptiveConcurrency && requestOptions.maxBytesPerSecond == null && pending > 1) {
            val learned = learnedConcurrency.value[learnedKey]
            SegmentConcurrency(
                learned?.connections ?: maxOf(requestOptions.maxConcurrentSegments, minStartSegments),
                max = limit.max,
                rampUp = learned == null || learned.ramping,
                slowConnections = requestOptions.hasSlowConnections,
            )
        } else {
            null
        }
        val initialConcurrency = concurrency?.limit ?: options.maxConcurrentSegments
        logger.info {
            "Downloading ${snapshot.segments.size} segments for $downloadId with concurrency=$initialConcurrency" +
                    "${if (concurrency != null) " (adjusted as it goes)" else ""}, maxBytesPerSecond=${options.maxBytesPerSecond}"
        }
        val slots = SegmentSlots(initialConcurrency, max = maxOf(initialConcurrency, limit.max))
        // 整个下载共用一个: 限的是本次下载的总吞吐, 而不是每条分段各自的
        val rateLimiter = options.maxBytesPerSecond?.let { ByteRateLimiter(it) { clock.now().toEpochMilliseconds() } }
        val pace = SegmentPace()

        if (snapshot.mediaType == MediaType.M3U8) {
            downloadHlsEncryptionKeys(snapshot, requestOptions)
        }

        val startedAt = clock.now()
        coroutineScope {
            val tuner = concurrency?.let { c ->
                launch {
                    var last = TimeSource.Monotonic.markNow()
                    while (true) {
                        delay(c.window)
                        val change = c.tick(last.elapsedNow())
                        last = TimeSource.Monotonic.markNow()
                        if (change != null) {
                            logger.info { "Segments of $downloadId: $change" }
                            slots.setLimit(c.limit)
                        }
                        learnedConcurrency.update { put(learnedKey, LearnedConcurrency(c.settled, c.ramping)) }
                    }
                }
            }
            // 上次停下时各段收到一半的 (见 SegmentPartials) 先算进进度; 停着的时候它们也留在进度里
            val pendingFiles = snapshot.segments.filter { !it.isDownloaded }.associateWith { root.resolve(it.relativeTempFilePath) }
            val kept = pendingFiles.filterKeys { it.keepsPartials(requestOptions) }.entries.associate { (seg, file) -> seg.index to partials.bytesOf(file) }
            if (kept.isNotEmpty()) {
                inFlightBytes.update { put(downloadId, kept.values.sum()) }
            } else if (pendingFiles.values.any { partials.bytesOf(it) > 0 }) {
                // 上次按慢连接下、留了一半, 这次不是了 (账号档位变了): 从头下
                inFlightBytes.update { remove(downloadId) }
                partials.forgetAll(pendingFiles.values)
            }
            val segmentJobs = snapshot.segments.mapNotNull { seg ->
                if (seg.isDownloaded) return@mapNotNull null
                slots.acquire()
                launch(ioDispatcher, start = CoroutineStart.ATOMIC) {
                    // 这一段已经收到多少 (记进 inFlightBytes 的那部分): 下完时从在途里扣掉; 失败、取消时要从头下的也扣掉
                    val keepsPartial = seg.index in kept
                    var received = kept[seg.index] ?: 0L
                    try {
                        val segmentStartedAt = clock.now()
                        // Retry with exponential backoff if download fails
                        val newSize = withRetry(
                            maxRetries = options.maxRetriesPerSegment,
                            baseDelayMillis = options.baseRetryDelayMillis,
                            onFailure = { attempt, error ->
                                if (!keepsPartial) {
                                    addInFlightBytes(downloadId, -received)
                                    received = 0L
                                }
                                concurrency?.failed()
                                recordSegmentFailure(downloadId, seg.index, attempt, options.maxRetriesPerSegment, error)
                            },
                        ) {
                            // 全局上限 (见 SegmentLimits) 只圈住真正在传输的那一刻.
                            // 圈住整个 withRetry 是错的: 退避 delay 也在里面, 而默认 100 次
                            // 重试、单次封顶 30 秒, 一条彻底失效的分段能占着名额四十多分钟 ——
                            // 六条这样的分段 (名额总数) 就让全应用的缓存下载一起停摆.
                            sources.attempt(seg) { segment, segmentOptions -> limit.withPermit {
                                downloadSegmentAvoidingCrawl(
                                    segment, segmentOptions, rateLimiter, root, pace,
                                    onContentLength = { length -> if (seg.byteSize < 0) setSegmentSize(downloadId, seg.index, length) },
                                    onGated = { concurrency?.gated(it) },
                                    onStart = { from ->
                                        addInFlightBytes(downloadId, from - received)
                                        received = from
                                    },
                                    onRead = { concurrency?.record(it.toLong()) },
                                ) { bytes ->
                                    received += bytes
                                    addInFlightBytes(downloadId, bytes)
                                }
                            } }
                        }
                        addInFlightBytes(downloadId, -received)
                        received = 0L
                        markSegmentDownloaded(downloadId, seg.index, newSize, (clock.now() - segmentStartedAt).inWholeMilliseconds)
                    } finally {
                        if (received != 0L && !keepsPartial) addInFlightBytes(downloadId, -received) // 取消或彻底失败
                        slots.release()
                    }
                }
            }
            segmentJobs.joinAll()
            tuner?.cancel()
        }
        // 这一轮下了多少、用了多久: 用户的日志里看得出是不是被限速 (网盘按连接限速时, 每段的用时见 markSegmentDownloaded)
        val millis = (clock.now() - startedAt).inWholeMilliseconds
        val bytes = (getState(downloadId)?.downloadedBytes ?: snapshot.downloadedBytes) - snapshot.downloadedBytes
        logger.info {
            "All segments downloaded for $downloadId: ${bytes / 1024} KiB in ${millis}ms with concurrency=${concurrency?.limit ?: initialConcurrency}, " +
                    "${if (millis > 0) bytes * 1000 / millis / 1024 else 0} KiB/s"
        }
    }

    /**
     * 下一段; 连接被压慢了 (见 [SegmentPace]) 就当场换个连接重下这一段, 不算失败、不退避, 最多 [SegmentPace.MAX_CRAWL_RETRIES] 次, 之后由它下完.
     */
    private suspend fun downloadSegmentAvoidingCrawl(
        segment: SegmentInfo,
        options: DownloadOptions,
        rateLimiter: ByteRateLimiter?,
        root: Path,
        pace: SegmentPace,
        onContentLength: suspend (Long) -> Unit,
        onGated: (Duration) -> Unit,
        onStart: (from: Long) -> Unit,
        onRead: (bytes: Int) -> Unit,
        onReceived: (bytes: Long) -> Unit,
    ): Long {
        repeat(SegmentPace.MAX_CRAWL_RETRIES) { retry ->
            try {
                return downloadSingleSegment(segment, options, rateLimiter, root, onContentLength, pace, onGated, onStart, onRead, onReceived)
            } catch (e: SegmentConnectionCrawlingException) {
                logger.info { "Segment index=${segment.index}: ${e.message}, downloading it again (${retry + 1})" }
            }
        }
        return downloadSingleSegment(segment, options, rateLimiter, root, onContentLength, pace = null, onGated, onStart, onRead, onReceived)
    }

    /** 不知道多大的那一段 (整条下) 从响应里知道了长度: 记下来, 进度才有总大小 */
    private suspend fun setSegmentSize(downloadId: DownloadId, segmentIndex: Int, byteSize: Long) {
        updateState(downloadId) { old ->
            old.copy(segments = old.segments.map { if (it.index == segmentIndex && it.byteSize < 0) it.copy(byteSize = byteSize) else it })
        }
        emitProgress(downloadId)
    }

    /** @param tookMillis 这一段从开始下到下完用了多久 (含重试) */
    protected suspend fun markSegmentDownloaded(downloadId: DownloadId, segmentIndex: Int, byteSize: Long, tookMillis: Long) {
        // 一段一行, 不是三行: 原先"开始下载"/"下载完"/"记账完"各打一条, 一集 380 段就是 1140 行,
        // 而这些行写的正是我们在小心保持安静的那个文件系统. 保留这一条 (段号 + 大小) 已经够还原
        // "哪一段卡住了/下了多少"; 重试有自己的日志, 进度有 progressFlow.
        logger.info { "Segment index=$segmentIndex fully downloaded for $downloadId, size=$byteSize in ${tookMillis}ms" }
        updateState(downloadId) { old ->
            val updatedSegments = old.segments.map {
                if (it.index == segmentIndex) it.copy(isDownloaded = true, byteSize = byteSize) else it
            }
            old.copy(downloadedBytes = old.downloadedBytes + byteSize, segments = updatedSegments)
        }
        clearSegmentFailure(downloadId)
        emitProgress(downloadId)
    }

    protected suspend fun mergeSegments(downloadId: DownloadId, options: DownloadOptions) = withContext(ioDispatcher) {
        val st = getState(downloadId) ?: return@withContext
        // 拼接与下载共用同一个吞吐上限选项 (设了才限)
        val mergeRateLimiter = options.maxBytesPerSecond
            ?.let { ByteRateLimiter(it * MERGE_RATE_MULTIPLIER) { clock.now().toEpochMilliseconds() } }
        val root = rootOf(st.location)
        val cacheDir = root.resolve(st.relativeSegmentCacheDir)
        val finalOutputRelativePath = st.finalOutputRelativePath()
        val finalOutput = root.resolve(finalOutputRelativePath)

        when (st.mediaType) {
            MediaType.M3U8 -> mergeM3u8Segments(st, cacheDir, finalOutput)
            MediaType.MP4,
            MediaType.MKV -> concatenateSegments(st, finalOutput, mergeRateLimiter)
        }

        if (finalOutputRelativePath != st.relativeOutputPath) {
            updateState(downloadId) {
                it.copy(relativeOutputPath = finalOutputRelativePath)
            }
        }

        // 合并中被暂停 / 取消就不删分段: 拼接不会中途停, 走到这里文件已经合好, 状态却不是完成, 继续时靠分段再合一遍
        ensureActive()
        // remove segment files
        st.segments.forEach { seg ->
            fileSystem.delete(root.resolve(seg.relativeTempFilePath))
        }
        if (st.mediaType == MediaType.M3U8) {
            cleanupHlsArtifacts(st, cacheDir)
        }
        // remove the cache dir
        fileSystem.delete(cacheDir)
        logger.info { "Segments merged into $finalOutput, removed cache dir=$cacheDir for $downloadId" }
    }

    /**
     * MP4/MKV 的"合并"就是把分块按序拼回一个文件 (没有容器转换, 所以不需要 ffmpeg).
     *
     * 写盘走 [openPeriodicSyncSink]: 大块顺序写不控脏页会把整机压到蓝牙遥控器收不到按键,
     * 见那里的说明. 这条路比 m3u8 那条更常见: 大部分在线源就是带 Range 的普通 mp4.
     * 这条路比 m3u8 那条更常见: 大部分在线源就是带 Range 的普通 mp4.
     */

    /**
     * 带周期 fsync 的输出 (平台不支持则退回普通 sink), 理由见 [openPeriodicSyncSink].
     */
    private fun openSink(path: Path, syncEveryBytes: Long, append: Boolean = false): RawSink =
        openPeriodicSyncSink(path.inSystem.absolutePath, syncEveryBytes, append) ?: fileSystem.sink(path, append)

    protected suspend fun concatenateSegments(
        st: DownloadState,
        finalOutput: Path,
        rateLimiter: ByteRateLimiter?,
    ) {
        val root = rootOf(st.location)
        openSink(finalOutput, SYNC_EVERY_BYTES_MERGE).buffered().use { out ->
            st.segments.sortedBy { it.index }.forEach { seg ->
                fileSystem.source(root.resolve(seg.relativeTempFilePath)).buffered().use { input ->
                    if (rateLimiter == null) {
                        input.copyTo(out)
                    } else {
                        // 按块取令牌, 限的只是"下一块什么时候搬"
                        val buffer = kotlinx.io.Buffer()
                        while (true) {
                            rateLimiter.acquire(MERGE_THROTTLE_CHUNK)
                            val read = input.readAtMostTo(buffer, MERGE_THROTTLE_CHUNK.toLong())
                            if (read <= 0L) break
                            out.write(buffer, buffer.size)
                        }
                    }
                }
            }
        }
    }

    /**
     * 盯着 [output], 每长 [SYNC_EVERY_BYTES_MERGE] 就替它 fsync 一次, 直到本协程被取消.
     *
     * 给的是**别人正在写**的文件 (ffmpeg 的合并输出), 见 [syncFileContents]. 平台不支持时
     * 第一次就退出, 不空转.
     */
    private suspend fun syncWhileWritten(output: Path) {
        var lastSyncedSize = 0L
        while (true) {
            delay(MERGE_SYNC_POLL_INTERVAL)
            val size = output.inSystem.let { if (it.exists()) it.length() else 0L }
            if (size - lastSyncedSize < SYNC_EVERY_BYTES_MERGE) continue
            if (!syncFileContents(output.inSystem)) return // 平台做不到, 别再轮询
            lastSyncedSize = size
        }
    }

    // mark open for tests, don't override
    open suspend fun mergeM3u8Segments(st: DownloadState, cacheDir: Path, finalOutput: Path) {
        setFFmpegKitLogHandler()
        val localPlaylistFile = createLocalHlsPlaylist(st, cacheDir).inSystem

        fun buildArgs(throttled: Boolean) = buildList {
            add("-y"); add("-nostdin")
            // FFmpegKit 默认把 av_log 开到 trace (56), 于是每个 TS 包都回调一次, 而 logback 的
            // root level 就是 TRACE —— 一次合并往 app.log 里灌进五万到十万行 `pid=100 stream_id=0xe0`.
            // 实测两集合并后 app.log 从 12MB 涨到 46MB, 其中 94% 是 FFmpeg 行. 三重代价:
            // 多出几十 MB 的写入 (正是我们在小心翼翼 fsync 的那个文件系统)、几十万次字符串格式化,
            // 以及把真正有用的日志整个冲出滚动窗口 (排查缓存问题时反复吃过这个亏).
            // info 保留 Duration/流映射/错误, 排查够用.
            add("-loglevel"); add("info")
            add("-allowed_extensions"); add("ALL")
            add("-protocol_whitelist"); add("file,crypto,data")
            if (throttled) {
                // 兜底路径才用的限速 (见下面 runOnce 的说明). -readrate N = 按 N 倍播放时长速度
                // 读输入; 取 15 时 24 分钟一集约 96 秒合并完, I/O ~5MB/s.
                add("-readrate"); add(MERGE_READRATE.toString())
            }
            add("-i"); add(localPlaylistFile.absolutePath)
            add("-map"); add("0")
            add("-c"); add("copy")
            add("-bsf:a"); add("aac_adtstoasc")
            // **刻意不加 `-movflags +faststart`** (2026-08-29 去掉): 它会把整个文件再重写一遍
            // (把 moov 原子搬到文件头), 等于把合并的读写量翻倍 —— 400MB 的缓存要多读写 400MB.
            // 而 faststart 只对"边下边播的 HTTP 渐进流"有意义, 本地缓存文件随便 seek, 播放器
            // 直接读文件尾的 moov 即可.
            add(finalOutput.inSystem.absolutePath)
        }

        suspend fun runOnce(throttled: Boolean): FFmpegResult {
            val args = buildArgs(throttled)
            logger.info {
                "Running FFmpeg merge for ${st.downloadId}: ffmpeg ${args.joinToString(" ") { it.quoteForLog() }}"
            }
            if (finalOutput.inSystem.exists()) {
                fileSystem.delete(finalOutput)
            }
            return coroutineScope {
                // ffmpeg 全速跑, 由这个协程替它的输出文件周期 fsync (见 syncFileContents):
                // 不这么做的话几百 MB 脏页一次性积起来, 整机的 fsync 全排在后面, 蓝牙遥控器
                // 按键都进不了系统. 限速 (-readrate) 是这件事做不到时的替代品, 只留作兜底.
                val syncer = launch(ioDispatcher) { syncWhileWritten(finalOutput) }
                try {
                    executeFfmpeg(args)
                } finally {
                    syncer.cancel()
                }
            }
        }

        var result = runOnce(throttled = false)
        if (!result.isSuccess) {
            // 兜底: 全速跑失败了 (输入有问题, 或者某些设备上就是不行) 再压着跑一次 ——
            // 宁可慢也不能让缓存永远合并失败
            logger.warn { "FFmpeg merge failed (exitCode=${result.exitCode}), retrying throttled for ${st.downloadId}" }
            result = runOnce(throttled = true)
        }
        if (!result.isSuccess) {
            if (finalOutput.inSystem.exists()) {
                fileSystem.delete(finalOutput)
            }
            throw IllegalStateException(
                "FFmpeg failed to merge HLS segments for ${st.downloadId}: exitCode=${result.exitCode}",
            )
        }

        val outputFile = finalOutput.inSystem
        if (!outputFile.exists() || outputFile.length() <= 0L) {
            if (outputFile.exists()) {
                fileSystem.delete(finalOutput)
            }
            throw IllegalStateException("FFmpeg failed to merge HLS segments for ${st.downloadId}: output file was not created")
        }
    }

    protected open suspend fun executeFfmpeg(args: List<String>): FFmpegResult {
        return ffmpegKit.execute(args)
    }

    private fun String.quoteForLog(): String =
        if (isEmpty() || any { it.isWhitespace() || it == '"' || it == '\'' }) {
            "\"" + replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        } else {
            this
        }

    private suspend fun setFFmpegKitLogHandler() {
        if (ffmpegLogHandlerSet) return
        ffmpegLogHandlerLock.withLock {
            if (ffmpegLogHandlerSet) return
            FFmpegKit.setLogHandler { msg ->
                // See -loglevel argument in https://ffmpeg.org/ffmpeg.html
                if (msg.isError) {
                    logger.error { "[FFmpeg:${msg.level}] ${msg.line}" }
                } else if (msg.level >= 48) {
                    // debug(48)/trace(56) 是逐包级别的洪水, 一次合并十万行. 命令行已经用
                    // `-loglevel info` 从源头关掉了, 这里是第二道闸: FFmpegKit 有自己设
                    // av_log 级别的行为, 万一 -loglevel 没拦住, 也不能让它写进 app.log
                    // (logback 的 root level 是 TRACE, 写了就是真落盘).
                    return@setLogHandler
                } else if (msg.level >= 40) {
                    logger.debug { "[FFmpeg:${msg.level}] ${msg.line}" }
                } else if (msg.level >= 32) {
                    logger.info { "[FFmpeg:${msg.level}] ${msg.line}" }
                } else if (msg.level >= 24) {
                    logger.warn { "[FFmpeg:${msg.level}] ${msg.line}" }
                } else {
                    logger.error { "[FFmpeg:${msg.level}] ${msg.line}" }
                }
            }
            // 双检锁的另一半, 原先漏了 —— 每合并一集都会重进临界区重装一次全局回调
            ffmpegLogHandlerSet = true
        }
    }

    protected suspend fun emitProgress(downloadId: DownloadId) {
        val st = getState(downloadId) ?: return
        val progress = createProgress(st)
        _progressFlow.emit(progress)
    }

    private suspend fun deleteDownloadArtifacts(state: DownloadState) = withContext(ioDispatcher) {
        val root = rootOfOrNull(state.location) ?: run {
            // 盘没接上: 文件留在盘上, 下次带着这个盘启动时由清扫回收
            logger.warn { "Location ${state.location} of ${state.downloadId} is not available, leaving its files" }
            return@withContext
        }
        val outputPath = root.resolve(state.relativeOutputPath)
        if (outputPath.inSystem.exists()) {
            fileSystem.delete(outputPath)
        }

        val cacheDir = root.resolve(state.relativeSegmentCacheDir)
        if (cacheDir.inSystem.exists()) {
            fileSystem.deleteRecursively(cacheDir)
        }
    }

    private fun createProgress(
        st: DownloadState,
        lastSegmentFailure: SegmentFailure? = segmentFailures.value[st.downloadId],
        inFlight: Long = inFlightBytes.value[st.downloadId] ?: 0L,
    ): DownloadProgress {
        val downloadedSegments = st.segments.count { it.isDownloaded }
        return DownloadProgress(
            downloadId = st.downloadId,
            url = st.url,
            mediaType = st.mediaType,
            totalSegments = st.totalSegments,
            downloadedSegments = downloadedSegments,
            downloadedBytes = st.downloadedBytes + inFlight,
            totalBytes = st.segments.sumOf { it.byteSize.coerceAtLeast(0) }
                .coerceAtLeast(st.downloadedBytes + inFlight),
            status = st.status,
            error = st.error,
            lastSegmentFailure = lastSegmentFailure,
        )
    }

    private suspend fun recordSegmentFailure(
        downloadId: DownloadId,
        segmentIndex: Int?,
        attempt: Int,
        maxAttempts: Int,
        error: Throwable,
    ) {
        val failure = SegmentFailure(
            segmentIndex = segmentIndex,
            attempt = attempt,
            maxAttempts = maxAttempts,
            message = error.toString(),
            timestampMillis = clock.now().toEpochMilliseconds(),
        )
        segmentFailures.update { put(downloadId, failure) }
        emitProgress(downloadId)
    }

    private fun clearSegmentFailure(downloadId: DownloadId) {
        segmentFailures.update { remove(downloadId) }
    }

    /**
     * @param requestTimeoutMillis 整个请求最多等多久; null 时用 client 的设置
     * @param via 用哪个 client 发
     */
    protected suspend inline fun <R> httpGet(
        url: String,
        options: DownloadOptions,
        requestTimeoutMillis: Long? = null,
        via: ScopedHttpClient = client,
        block: (HttpStatement) -> R,
    ): R {
        return via.use {
            prepareGet(url) {
                timeout {
                    // 连不上的节点早点换下一个 (同播放器): 下载域名一解析好几个 IP, 连不通的要等满连接超时才换, 默认 30 秒一个
                    connectTimeoutMillis = 3_000
                    this.requestTimeoutMillis = requestTimeoutMillis
                }
                options.headers.forEach { (k, v) ->
                    // 手写的 Cookie (网盘直链靠它鉴权) 不能交给 client 的 Cookie 插件, 它会改坏, 见 rawCookieHeader
                    if (k.equals(HttpHeaders.Cookie, ignoreCase = true)) rawCookieHeader(v) else header(k, v)
                }
            }.let { statement -> block(statement) }
        }
    }

    suspend fun joinDownload(downloadId: DownloadId) {
        val job = stateMutex.withLock {
            _downloadStatesFlow.value[downloadId]?.job
        }
        if (job != null) {
            logger.info { "Waiting for download job to complete for $downloadId" }
            job.join()
            logger.info { "Download job completed for $downloadId" }
        }
    }

    /**
     * Helper to retry the [block] up to [maxRetries] times with exponential backoff.
     * The backoff delay starts at [baseDelayMillis] and doubles each time.
     */
    private suspend fun <T> withRetry(
        maxRetries: Int,
        baseDelayMillis: Long,
        onFailure: suspend (attempt: Int, error: Throwable) -> Unit = { _, _ -> },
        block: suspend () -> T
    ): T {
        var attempt = 1
        var currentDelay = baseDelayMillis
        while (true) {
            try {
                return block()
            } catch (ce: CancellationException) {
                // Always rethrow cancellation
                throw ce
            } catch (ex: Throwable) {
                onFailure(attempt, ex)
                if (attempt >= maxRetries || ex is DownloadSourceReplacedException) {
                    logger.info {
                        "Segment download failed after $attempt/$maxRetries attempts; no more retries. " +
                                "Error: ${ex.message}"
                    }
                    throw ex
                }
                logger.info {
                    "Segment download failed on attempt $attempt/$maxRetries: ${ex.message}. " +
                            "Retrying after ${currentDelay}ms..."
                }
                delay(currentDelay)
                currentDelay = (currentDelay * 2).coerceAtMost(30_000L) // cap at 30s
                attempt++
            }
        }
    }

    /**
     * Called when the downloader requests creating a new download entry. 
     */
    open fun onCreateDownloadState(state: DownloadState) {}

    /**
     * Called when update download status.
     */
    open fun onUpdateDownloadStatus(downloadId: DownloadId, status: DownloadStatus) {}

    /**
     * Called when update the whole state
     */
    open fun onUpdateDownloadState(downloadId: DownloadId, state: DownloadState) {}

    open fun onRemoveAllDownloads() {}

    open fun onRemoveDownload(downloadId: DownloadId) {
    }

    private companion object {
        val logger = logger<KtorHttpDownloader>()
        private const val UPSTREAM_PLAYLIST_FILE_NAME = "upstream-playlist.m3u8"
        private const val UPSTREAM_PLAYLIST_URL_FILE_NAME = "upstream-playlist.url"
        private const val LOCAL_PLAYLIST_FILE_NAME = "local-playlist.m3u8"

        /** m3u8 合并限速倍率 (ffmpeg -readrate); 只有全速那次失败了才用, 见 [mergeM3u8Segments]. */
        private const val MERGE_READRATE = 15

        /**
         * 合并期间查一次输出文件大小的间隔, 见 [syncWhileWritten].
         *
         * 只是取个文件长度, 便宜; 间隔要明显小于"写满 4MB 的时间", 否则同步跟不上写入的节奏,
         * 脏页还是会积起来.
         */
        private val MERGE_SYNC_POLL_INTERVAL = 200.milliseconds

        /** 分段下载时每收到这么多字节报一次进度 (见 [downloadSingleSegment] 的 onReceived). */
        private const val PROGRESS_REPORT_BYTES = 256L * 1024


        /**
         * MP4/MKV 拼接的限速 = 下载限速 x 这个倍数.
         *
         * 比下载放宽一些: 拼接是纯顺序 I/O, 没有 TLS 与堆分配, 同样的字节数对系统的压力小得多;
         * 而且它是下载完成前的最后一步, 拖太久用户会盯着 100% 干等.
         */
        private const val MERGE_RATE_MULTIPLIER = 3L

        /** 拼接时每次取令牌的块大小 */
        private const val MERGE_THROTTLE_CHUNK = 256 * 1024

        /** 建任务时探测 Range 一次最多等多久, 见 [probeRangeSupport] */
        private const val RANGE_PROBE_TIMEOUT_MILLIS = 5_000L
        private const val RANGE_PROBE_ATTEMPTS = 2

        /**
         * 开始下之前补探几次、第一次隔多久 (之后翻倍到上限), 见 [splitWholeFile]; 全探不通约五分钟.
         * 下载节点整个连不上一分钟是常有的事, 这期间整条下也下不动, 多等不亏.
         */
        private const val LATE_PROBE_ATTEMPTS = 17
        private const val LATE_PROBE_FIRST_DELAY_MILLIS = 1_000L
        private const val LATE_PROBE_MAX_DELAY_MILLIS = 15_000L
    }
}

private class M3u8Exception(val errorCode: DownloadErrorCode) : Exception()

/** 任务的文件所在的位置现在没接上 (外接盘拔了), 见 [DownloadState.location] */
class DownloadLocationUnavailableException(val location: String) :
    IllegalStateException("Download location $location is not available")

private fun M3u8Playlist.MediaPlaylist.toSegments(resolveSegmentPath: (String) -> String): List<SegmentInfo> {
    return segments.mapIndexed { i, seg ->
        val idx = mediaSequence + i
        SegmentInfo(
            index = idx,
            url = seg.uri,
            isDownloaded = false,
            byteSize = seg.byteRange?.length ?: -1,
            durationSeconds = seg.duration,
            title = seg.title,
            isDiscontinuity = seg.isDiscontinuity,
            encryption = seg.encryption?.toSegmentEncryptionInfo(),
            relativeTempFilePath = resolveSegmentPath("$idx.ts"),
        )
    }
}

private fun MediaSegmentEncryption.toSegmentEncryptionInfo(): SegmentEncryptionInfo =
    SegmentEncryptionInfo(
        method = method,
        keyUri = uri,
        iv = iv,
    )

private fun DownloadState.orderedUniqueEncryptionKeys(): List<SegmentEncryptionInfo> =
    segments.sortedBy { it.index }
        .mapNotNull { it.encryption }
        .distinctBy { it.keyUri }

private fun DownloadState.buildHlsKeyRelativePaths(): Map<String, String> =
    orderedUniqueEncryptionKeys()
        .mapIndexed { index, encryption ->
            encryption.keyUri to "keys/key-$index-${encryption.keyUri.stablePathId()}.bin"
        }
        .toMap()

private fun SegmentInfo.localPlaylistPath(): String =
    relativeTempFilePath.substringAfterLast('/').substringAfterLast('\\')

private fun String.stablePathId(): String =
    hashCode().toUInt().toString(16)
