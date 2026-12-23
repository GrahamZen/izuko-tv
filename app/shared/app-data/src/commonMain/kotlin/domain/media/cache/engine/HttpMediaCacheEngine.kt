/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import androidx.compose.runtime.Composable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.Buffer
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString
import me.him188.ani.app.data.persistent.database.dao.HttpCacheDownloadStateDao
import me.him188.ani.app.domain.media.cache.DownloaderStatus
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.tools.Progress
import me.him188.ani.app.tools.toProgress
import me.him188.ani.app.torrent.api.files.averageRate
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.MediaCacheProperties
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.httpdownloader.finalOutputRelativePath
import me.him188.ani.utils.httpdownloader.DownloadId
import me.him188.ani.utils.httpdownloader.DownloadOptions
import me.him188.ani.utils.httpdownloader.DownloadProgress
import me.him188.ani.utils.httpdownloader.DownloadState
import me.him188.ani.utils.httpdownloader.DownloadStatus
import me.him188.ani.utils.httpdownloader.HttpDownloader
import me.him188.ani.utils.httpdownloader.MediaType
import me.him188.ani.utils.io.DigestAlgorithm
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.actualSize
import me.him188.ani.utils.io.delete
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.length
import me.him188.ani.utils.io.readAndDigest
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isIos
import org.openani.mediamp.source.SeekableInputMediaData
import org.openani.mediamp.source.UriMediaData
import me.him188.ani.app.domain.media.cache.location.InternalOnlyMediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.MOVING_SUFFIX
import me.him188.ani.app.domain.media.cache.location.MediaCacheEngineMover
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.UnavailableMediaCache
import me.him188.ani.app.domain.media.cache.location.isConnected
import me.him188.ani.utils.httpdownloader.DownloadLocationUnavailableException
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds

class HttpMediaCacheEngine(
    private val downloader: HttpDownloader,
    private val saveDir: Path,
    private val mediaResolver: MediaResolver,
    private val mediaSourceId: String,
    private val dao: HttpCacheDownloadStateDao,
    /** 缓存可以放在哪些位置; 任务的文件放在 [DownloadState.location] 那个位置的 [MEDIA_CACHE_DIR] 下 */
    private val locations: MediaCacheLocations = InternalOnlyMediaCacheLocations(saveDir.inSystem),
    /** 建缓存时要不要认名不副实的文件, 见 [CacheContainerCheck] */
    checksContainer: Boolean = currentPlatform().isIos(),
) : MediaCacheEngine {
    private val containerCheck = CacheContainerCheck(checksContainer)

    /** 网盘视频旁边的外挂字幕随缓存存到本地, 见 [CacheSidecarSubtitles] */
    private val sidecarSubtitles = CacheSidecarSubtitles(saveDir)

    /** 下载地址过期时重新解析原资源 */
    private val sourceRefresher = HttpCacheSourceRefresher(mediaResolver, containerCheck).also { it.attachTo(downloader) }

    /** 把缓存搬到别的位置 (见 MediaCacheMover) */
    internal val mover: MediaCacheEngineMover = HttpCacheMover(dao, downloader, saveDir, locations)
    override val engineKey: MediaCacheEngineKey = MediaCacheEngineKey.WebM3u

    override val stats: Flow<MediaStats> = run {
        // 含正在下的分段里已经收到的字节: 只算下完的分段的话, 一段要下很久时 (网盘按连接限速) 速度大半时间是 0
        val downloadSpeedFlow = downloader.receivedBytesFlow.averageRate()

        combine(downloader.receivedBytesFlow, downloadSpeedFlow) { received, speed ->
            MediaStats(
                uploaded = FileSize.Zero,
                downloaded = received.bytes,
                uploadSpeed = FileSize.Zero,
                downloadSpeed = speed.bytes,
            )
        }
    }

    override fun supports(media: Media): Boolean {
        // Check that the media is not already cached
        when (media) {
            is CachedMedia -> return false
            is DefaultMedia -> {} // for smart cast
        }

        return when (media.download) {
            is ResourceLocation.HttpStreamingFile -> mediaResolver.supports(media)
            is ResourceLocation.HttpTorrentFile,
            is ResourceLocation.MagnetLink,
            is ResourceLocation.LocalFile,
                -> {
                false
            }

            is ResourceLocation.WebVideo -> mediaResolver.supports(media)
        }
    }


    @Composable
    override fun ComposeContent(): Unit = mediaResolver.ComposeContent()

    override suspend fun restore(
        origin: Media,
        metadata: MediaCacheMetadata,
        parentContext: CoroutineContext,
    ): MediaCache? {
        if (!supports(origin)) throw UnsupportedOperationException("Media is not supported by this engine $this: ${origin.download}")

        logger.info { "Restarting cache '${origin.mediaId}'" }
        val downloadId = restoredHttpDownloadId(origin, metadata)
        sourceRefresher.register(downloadId, origin, metadata)

        // 文件所在的盘没接上: 占着位置, 不恢复下载 (不然会被记成失败)
        val known = downloader.getState(downloadId) ?: dao.getById(downloadId)
        val moving = httpMoveKey(downloadId) in locations.moving.value
        if (known != null && (moving || dirOfOrNull(known.location) == null)) {
            logger.info { "Location ${known.location} of $downloadId is not available (moving: $moving), restoring it as unavailable" }
            // 盘刚拔掉或要搬走时任务可能还在跑: 停下 (记成暂停, 不是失败), 之后恢复时接着下
            if (downloadId in downloader.getActiveDownloadIds()) downloader.pause(downloadId)
            return UnavailableMediaCache(origin, metadata, known.location, locations.isConnected(known.location), moving) {
                downloader.remove(downloadId)
                dao.deleteById(downloadId)
            }
        }

        // 注意, getState 一般不会返回 null, 除非 downloader 的 persistent datastore 出问题了 (例如文件损坏).
        if (downloader.getState(downloadId) != null) {
            downloader.resume(downloadId) // ignore result.
            // Task already exists
            logger.info { "Resumed download $downloadId" }
            return HttpMediaCache(origin, downloadId, metadata, known?.location)
        }

        val persistentState = dao.getById(downloadId) ?: kotlin.run {
            logger.error { "Failed to find download state $downloadId from persistent storage while recreating cache." }
            return null
        }

        logger.info { "Download not found, recreating $downloadId" }
        downloader.downloadWithId(
            downloadId = downloadId,
            persistentState.url,
            // 在记下的位置上重建 (不跟着现在的默认位置走)
            options = DownloadOptions(headers = persistentState.requestHeaders, location = persistentState.location),
        )
        return HttpMediaCache(origin, downloadId, metadata, persistentState.location)
    }

    override suspend fun createCache(
        origin: Media,
        metadata: MediaCacheMetadata,
        episodeMetadata: EpisodeMetadata,
        parentContext: CoroutineContext,
    ): MediaCache {
        if (!supports(origin)) throw UnsupportedOperationException("Media is not supported by this engine $this: ${origin.download}")
        return containerCheck.create(origin) { createCache(origin, metadata, episodeMetadata, parentContext, it) }
    }

    private suspend fun createCache(
        origin: Media,
        metadata: MediaCacheMetadata,
        episodeMetadata: EpisodeMetadata,
        parentContext: CoroutineContext,
        head: CacheContainerCheck.Head,
    ): MediaCache {
        val mediaDataProvider = mediaResolver.resolve(origin, episodeMetadata)
        when (val mediaData = mediaDataProvider.open(CoroutineScope(parentContext))) {
            is SeekableInputMediaData -> {
                // This should not happen.
                throw UnsupportedOperationException("SeekableInputMediaData is not supported")
            }

            is UriMediaData -> {
                val downloadId = httpDownloadId(origin, metadata)
                sourceRefresher.register(downloadId, origin, metadata)
                val location = locations.locationForNewCache()
                logger.info { "New download $downloadId is on location ${location ?: "internal"}" }
                val options = DownloadOptions(headers = mediaData.headers, location = location, acceptHead = head.acceptorFor(mediaData.headers))
                val state = downloader.downloadWithId(
                    downloadId = downloadId,
                    mediaData.uri,
                    options = options,
                )
                if (state == null) {
                    // Segment creation failed: the downloader keeps a FAILED task (and its segment directory) that no cache
                    // will own. Remove it, so that the next attempt for the same URL fails the same way instead of reusing it.
                    // 删之前读出它记的原因: 视频地址那边明确拒绝的 (地区、权限、链接失效、证书) 带上去, 界面照它写
                    val error = downloader.getState(downloadId)?.error
                    val rejection = downloader.creationRejectionOf(downloadId)
                    downloader.remove(downloadId)
                    head.throwIfRefused()
                    // 原话可能带着整页 HTML: 只留第一行
                    val detail = error?.technicalMessage?.lineSequence()?.firstOrNull()?.take(DETAIL_MAX_CHARS) ?: "state is null"
                    val message = "Failed to create download job of $downloadId: $detail"
                    throw rejection?.let { CacheCreateRejectedException(it, message) } ?: UnsupportedOperationException(message)
                }
                sidecarSubtitles.saveInBackground(CoroutineScope(parentContext), downloadId.value, mediaData.extraFiles.subtitles, mediaData.headers)

                return HttpMediaCache(
                    origin,
                    downloadId,
                    metadata,
                    location,
                )
            }
        }
    }

    /** [location] 位置上放在线源缓存的目录 (见 [DownloadState.location]); 那个盘没接上时为 `null` */
    private fun dirOfOrNull(location: String?): Path? = httpCacheDirOf(saveDir, locations, location)

    private fun dirOf(location: String?): Path =
        dirOfOrNull(location) ?: throw DownloadLocationUnavailableException(location.orEmpty())

    /**
     * 新建任务的标识, 由 mediaId, subjectId 与 episodeId 共同决定: 合集资源各集有独立的任务与文件.
     */
    private fun httpDownloadId(media: Media, metadata: MediaCacheMetadata): DownloadId {
        val identity = listOf(media.mediaId, metadata.subjectId, metadata.episodeId)
            .joinToString("") { "${it.length}:$it" }
        val digest = Buffer().apply { writeString(identity) }.readAndDigest(DigestAlgorithm.SHA256).toHexString()
        return DownloadId("http-v2-$digest")
    }

    /**
     * 恢复记录时的任务标识: 优先 [httpDownloadId]; downloader 与 [dao] 中都没有时回退到 [toSafeDownloadId], 以匹配旧记录.
     */
    private suspend fun restoredHttpDownloadId(media: Media, metadata: MediaCacheMetadata): DownloadId {
        val current = httpDownloadId(media, metadata)
        if (downloader.getState(current) != null || dao.getById(current) != null) return current
        return media.toSafeDownloadId()
    }

    override suspend fun deleteUnusedCaches(all: List<MediaCache>) {
        sidecarSubtitles.prune(all.filterIsInstance<HttpMediaCache>().mapTo(HashSet()) { it.downloadId.value })
        if (!(SystemFileSystem.exists(saveDir))) return


        fun MutableSet<String>.addFilesOf(state: DownloadState) {
            val dir = dirOfOrNull(state.location) ?: return
            add(Path(dir, state.relativeOutputPath).inSystem.absolutePath)
            add(Path(dir, state.relativeSegmentCacheDir).inSystem.absolutePath)
        }
        // 等正在搬的那一份改完记录再按记录认归属 (见 MediaCacheLocations.moveLock): 下面读的都是拿到锁之后的记录,
        // 也不会碰到正在复制的 .izuko-moving (它在下面一律当垃圾删)
        locations.moveLock.withLock {
            val allowedAbsolute = buildSet {
                for (mediaCache in all.filterIsInstance<HttpMediaCache>()) {
                    downloader.getState(mediaCache.downloadId)?.let { addFilesOf(it) }
                }
                // 外接盘上的按全部记录算, 不只这次恢复出来的: 恢复时盘还没接上的记录是占位, 盘随后接上时它的文件也不能当成没人用
                dao.listAll().filter { it.location != null }.forEach { addFilesOf(it) }
            }
            withContext(Dispatchers.IO_) {
                // 只扫接着的盘: 没接上的盘上的缓存是占位, 它的文件这时也扫不到
                val dirs = listOf(saveDir) + locations.locations.value.mapNotNull { location ->
                    location.id?.let { dirOfOrNull(it) }?.takeIf { SystemFileSystem.exists(it) }
                }
                val saves = dirs.flatMap { SystemFileSystem.list(it) }
                for (save in saves) {
                    val myPath = save.inSystem.absolutePath
                    // 搬到一半留下的 (见 HttpCacheMover) 名字以记录里的文件名开头, 不能按前缀算作有主
                    if (myPath.endsWith(MOVING_SUFFIX) || allowedAbsolute.none {
                            myPath.startsWith(it)
                        }) {
                        logger.warn { "本地 WEB 缓存文件未找到匹配的 MediaCache, 已释放 ${save.inSystem.actualSize().bytes}: ${save.inSystem.absolutePath}" }
                        SystemFileSystem.deleteRecursively(save)
                    }
                }
            }
        }
    }

    inner class HttpMediaCache(
        override val origin: Media,
        internal val downloadId: DownloadId,
        override val metadata: MediaCacheMetadata,
        /** 文件在哪个位置, 见 [DownloadState.location] */
        override val locationId: String? = null,
    ) : MediaCache {
        // 同 [canPlay]: 状态只有四档, 每段完成都重发一遍会让缓存列表整屏跟着重组
        override val state: Flow<MediaCacheState> =
            downloader.getProgressFlow(downloadId).map { it.status.toMediaCacheState() }
                .distinctUntilChanged()

        // **必须 distinctUntilChanged**: 上游 getProgressFlow 的 distinct 比的是整个 DownloadProgress
        // (含已下载字节), 下载中每段完成都会发一次 —— 而这里只关心一个布尔. 不收窄的话每秒
        // 几次的重复 false 会一路推到 MediaSelectorContext, 让整条筛选+排序流水线空转重算
        // (每个资源都要做条目名相似度匹配), 缓存时界面明显变卡.
        override val canPlay: Flow<Boolean>
            get() = downloader.getProgressFlow(downloadId).map {
                it.status == DownloadStatus.COMPLETED
            }.distinctUntilChanged()

        // 同样必须 distinctUntilChanged, 理由见上面 canPlay
        override val isMerging: Flow<Boolean>
            get() = downloader.getProgressFlow(downloadId).map {
                it.status == DownloadStatus.MERGING
            }.distinctUntilChanged()

        // 只在合并期间、有人订阅时每秒看一次输出文件多大, 估法见 [estimateMergeProgress]
        override val mergeProgress: Flow<Progress?>
            get() = isMerging.flatMapLatest { merging ->
                if (merging) pollMergeProgress() else flowOf(null)
            }

        private fun pollMergeProgress(): Flow<Progress> = flow {
            // 合并开始时分段都已下完, 已下载字节数就是合并的输入总量, 合并期间不再变
            val state = downloader.getState(downloadId)
            if (state == null) {
                emit(Progress.Unspecified)
                return@flow
            }
            val output = Path(dirOf(state.location), state.finalOutputRelativePath()).inSystem
            while (true) {
                val written = if (output.exists()) output.length() else 0L
                emit(estimateMergeProgress(written, state.downloadedBytes))
                delay(MERGE_PROGRESS_POLL_INTERVAL)
            }
        }.distinctUntilChanged().flowOn(Dispatchers.IO_)

        override val fileStats: Flow<MediaCache.FileStats> = downloader.getProgressFlow(downloadId).map {
            val totalSize = it.totalBytes
            val downloadedBytes = it.downloadedBytes
            MediaCache.FileStats(
                totalSize = totalSize.bytes,
                downloadedBytes = downloadedBytes.bytes,
                downloadProgress = it.toHttpCacheProgress(),
            )
        }
        override val downloaderStatus: Flow<DownloaderStatus?> = downloader.getProgressFlow(downloadId).map {
            DownloaderStatus.Http(
                status = it.status,
                error = it.error,
                downloadedSegments = it.downloadedSegments,
                totalSegments = it.totalSegments,
                lastSegmentFailure = it.lastSegmentFailure,
            )
        }

        override val sessionStats: Flow<MediaCache.SessionStats> = run {
            val downloadSpeedFlow = fileStats.map { it.downloadedBytes.inBytes }.averageRate()

            combine(downloadSpeedFlow, fileStats) { speed, stats ->
                MediaCache.SessionStats(
                    totalSize = stats.totalSize,
                    downloadedBytes = stats.downloadedBytes,
                    downloadSpeed = speed.bytes,
                    uploadedBytes = FileSize.Zero,
                    uploadSpeed = FileSize.Zero,
                    downloadProgress = stats.downloadProgress,
                )
            }
        }
        override val isDeleted: MutableStateFlow<Boolean> = MutableStateFlow(false)
        private val closeMutex = Mutex()

        override suspend fun getCachedMedia(): CachedMedia {
            val state = downloader.getState(downloadId)
                ?: throw IllegalStateException("Download state not found for $downloadId")

            return when (state.status) {
                DownloadStatus.INITIALIZING,
                DownloadStatus.DOWNLOADING,
                DownloadStatus.MERGING,
                DownloadStatus.PAUSED,
                    -> {
                    // **没下完也要给出 CachedMedia, 不能抛** (2026-08-29): 抛出去的话这条缓存连同
                    // 同一存储里已经下完的那些会一起从选源菜单消失 (见 MediaCacheStorageSource.fetch),
                    // 用户看到的是"我明明缓存过却找不到". 由选源器按 MediaCache.canPlay 标成
                    // "缓存未完成"并禁止选中 (见 MediaExclusionReason.CacheNotReady).
                    //
                    // **download 必须指向最终的本地文件, 不能回退到 origin.download** (第一版这么写,
                    // 当天真机就炸了): web 源的 origin.download 是 [ResourceLocation.WebVideo] ——
                    // 一个要靠 WebView 现抓地址的网页, 而解析器是按 download 的类型派发的
                    // (AndroidWebMediaResolver.supports = download is WebVideo). 于是这条"缓存"会被
                    // 拿去重新解析网页, 报 NO_MATCHING_RESOURCE.
                    //
                    // 更要命的是**选源菜单的资源列表是一次性快照** (MediaSourceMediaFetcher 的
                    // runningFold + distinctBy, 同 mediaId 重发会被丢弃): 下载完成后这个对象不会被
                    // 换掉, 而 CacheNotReady 的排除又会随 canPlay 解除 —— 于是变成一颗"看着可用、
                    // 点了必失败"的地雷. 而 relativeOutputPath 从创建那一刻就定死了, 所以这里直接
                    // 用最终路径: 没下完时它被排除、点不了; 下完之后这个快照恰好就是正确的.
                    CachedMedia(
                        origin,
                        cacheMediaSourceId = mediaSourceId,
                        download = ResourceLocation.LocalFile(
                            Path(dirOf(state.location), state.finalOutputRelativePath()).inSystem.absolutePath,
                            state.toFileType(),
                            originalUri = state.url,
                        ),
                        cacheProperties = MediaCacheProperties(
                            totalSegments = state.totalSegments,
                            httpDownloaderStatus = state.status.toString(),
                            cacheId = cacheId,
                        ),
                    )
                }

                DownloadStatus.COMPLETED -> {
                    val actualFileSize = withContext(Dispatchers.IO_) {
                        try {
                            Path(dirOf(state.location), state.relativeOutputPath).inSystem.actualSize().bytes
                        } catch (_: Exception) {
                            FileSize.Unspecified
                        }
                    }
                    CachedMedia(
                        origin,
                        cacheMediaSourceId = mediaSourceId,
                        download = ResourceLocation.LocalFile(
                            Path(dirOf(state.location), state.relativeOutputPath).inSystem.absolutePath,
                            state.toFileType(),
                            originalUri = state.url,
                        ),
                        properties = origin.properties.copy(
                            size = if (actualFileSize.isUnspecified) {
                                origin.properties.size
                            } else {
                                actualFileSize
                            },
                        ),
                        cacheProperties = MediaCacheProperties(
                            totalSegments = state.totalSegments,
                            httpDownloaderStatus = state.status.toString(),
                            cacheId = cacheId,
                        ),
                        extraFiles = withContext(Dispatchers.IO_) { sidecarSubtitles.extraFilesOf(downloadId.value, origin.extraFiles) },
                    )
                }

                DownloadStatus.FAILED,
                DownloadStatus.CANCELED,
                    -> {
                    error("Download failed or canceled")
                }
            }
        }

        override suspend fun pause() {
            downloader.pause(downloadId)
        }

        override suspend fun close() {
            if (isDeleted.value) return
            closeMutex.withLock {
                if (isDeleted.value) return
                downloader.cancel(downloadId)
            }
        }

        override suspend fun resume() {
            downloader.resume(downloadId)
        }

        override suspend fun closeAndDeleteFiles() {
            if (isDeleted.value) return
            closeMutex.withLock {
                if (isDeleted.value) return
                val removed = downloader.remove(downloadId)
                sidecarSubtitles.delete(downloadId.value)
                if (!removed) {
                    dao.getById(downloadId)?.let { state ->
                        deleteDownloadFiles(state)
                    }
                }
                isDeleted.value = true
            }
        }
    }

    private suspend fun deleteDownloadFiles(state: DownloadState) {
        withContext(Dispatchers.IO_) {
            val dir = dirOfOrNull(state.location) ?: run {
                // 盘没接上: 文件留在盘上, 下次带着这个盘启动时由清扫回收
                logger.warn { "Location ${state.location} of ${state.downloadId} is not available, leaving its files" }
                return@withContext
            }
            val outputPath = Path(dir, state.relativeOutputPath).inSystem
            if (outputPath.exists()) {
                outputPath.delete()
            }

            val cacheDir = Path(dir, state.relativeSegmentCacheDir).inSystem
            if (cacheDir.exists()) {
                cacheDir.deleteRecursively()
            }
        }
        dao.deleteById(state.downloadId)
    }

    companion object {
        private val logger = logger<HttpMediaCacheEngine>()
        private val MERGE_PROGRESS_POLL_INTERVAL = 1.seconds

        @Deprecated("Use HttpMediaCacheEngine.MEDIA_CACHE_DIR instead")
        const val LEGACY_MEDIA_CACHE_DIR = "web-m3u-cache"
        const val MEDIA_CACHE_DIR = "web-m3u"
    }
}

private val PATH_AFFECTING_CHARS_REGEX = Regex("[\\\\/:*?\"<>|]")

// Legacy id derived from mediaId only. Rows written before httpDownloadId are keyed by it, so both
// the restore fallback and the PikPak migration derive it the same way. Any change orphans those rows.
internal fun Media.toSafeDownloadId(): DownloadId {
    return DownloadId(mediaId.replace(PATH_AFFECTING_CHARS_REGEX, "-"))
}

/**
 * 合并进度的估计: 输出文件现在的大小 [writtenBytes] / 分段一共的字节数 [inputBytes], 最多 99%.
 *
 * mp4/mkv 的合并是把分段按序拼成一个文件, 逐字节搬运, 这个比值就是真实进度. m3u8 由 ffmpeg 把 TS
 * 重新封装成 MP4, TS 的封包开销被去掉, 输出通常比输入小一些, 比值到不了 100%, 合并结束时会直接跳到
 * 完成 —— 所以这只是估计. 封顶 99% 是为了合并没结束时不显示 100%.
 */
internal fun estimateMergeProgress(writtenBytes: Long, inputBytes: Long): Progress {
    if (inputBytes <= 0L) return Progress.Unspecified
    return (writtenBytes.toDouble() / inputBytes).toFloat().coerceIn(0f, MAX_ESTIMATED_MERGE_PROGRESS).toProgress()
}

private const val MAX_ESTIMATED_MERGE_PROGRESS = 0.99f

/** 建不成时异常里带的下载层原话至多几个字 */
private const val DETAIL_MAX_CHARS = 200

internal fun DownloadStatus.toMediaCacheState(): MediaCacheState {
    return when (this) {
        DownloadStatus.INITIALIZING,
        DownloadStatus.DOWNLOADING,
        DownloadStatus.MERGING,
            -> MediaCacheState.IN_PROGRESS

        DownloadStatus.PAUSED,
            -> MediaCacheState.PAUSED

        DownloadStatus.FAILED,
        DownloadStatus.CANCELED,
            -> MediaCacheState.FAILED

        DownloadStatus.COMPLETED,
            -> MediaCacheState.COMPLETED
    }
}

internal fun DownloadProgress.toHttpCacheProgress(): Progress {
    if (status == DownloadStatus.COMPLETED) {
        return 1f.toProgress()
    }

    return when (mediaType) {
        MediaType.M3U8 -> {
            if (totalSegments <= 0) {
                Progress.Unspecified
            } else {
                (downloadedSegments.toFloat() / totalSegments.toFloat()).toProgress()
            }
        }

        MediaType.MP4,
        MediaType.MKV,
            -> {
            if (totalBytes <= 0L) {
                Progress.Unspecified
            } else {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).toProgress()
            }
        }
    }
}

private fun DownloadState.toFileType(): ResourceLocation.LocalFile.FileType? {
    return when {
        relativeOutputPath.endsWith(".ts", ignoreCase = true) -> ResourceLocation.LocalFile.FileType.MPTS
        else -> ResourceLocation.LocalFile.FileType.CONTAINED
    }
}
