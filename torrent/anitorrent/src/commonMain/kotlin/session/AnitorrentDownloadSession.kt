/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.torrent.anitorrent.session

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.him188.ani.app.torrent.anitorrent.DisposableTaskQueue
import me.him188.ani.app.torrent.api.TorrentSession
import me.him188.ani.app.torrent.api.files.AbstractTorrentFileEntry
import me.him188.ani.app.torrent.api.TorrentHandleState
import me.him188.ani.app.torrent.api.files.FilePriority
import me.him188.ani.app.torrent.api.files.TorrentFileEntry
import me.him188.ani.app.torrent.api.files.TorrentFileHandle
import me.him188.ani.app.torrent.api.files.TorrentFilePieceMatcher
import me.him188.ani.app.torrent.api.pieces.MutablePieceList
import me.him188.ani.app.torrent.api.pieces.Piece
import me.him188.ani.app.torrent.api.pieces.PieceList
import me.him188.ani.app.torrent.api.pieces.PiecePriorities
import me.him188.ani.app.torrent.api.pieces.PieceState
import me.him188.ani.app.torrent.api.pieces.TorrentDownloadController
import me.him188.ani.app.torrent.api.pieces.asSequence
import me.him188.ani.app.torrent.api.pieces.count
import me.him188.ani.app.torrent.api.pieces.first
import me.him188.ani.app.torrent.api.pieces.isEmpty
import me.him188.ani.app.torrent.api.pieces.last
import me.him188.ani.app.torrent.api.pieces.maxBy
import me.him188.ani.app.torrent.api.pieces.minBy
import me.him188.ani.app.torrent.api.pieces.sumOf
import me.him188.ani.app.torrent.api.reclaimTorrentSaveDir
import me.him188.ani.app.torrent.io.DEFAULT_BUFFER_PER_DIRECTION
import me.him188.ani.app.torrent.io.RawTorrentInputConstructorParameter
import me.him188.ani.app.torrent.io.TorrentInput
import me.him188.ani.app.torrent.io.TorrentInputParameters
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.coroutines.update
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.list
import me.him188.ani.utils.io.moveTo
import me.him188.ani.utils.io.name
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.resolveSibling
import me.him188.ani.utils.io.syncFileContents
import me.him188.ani.utils.logging.debug
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.thisLogger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.annotations.TestOnly
import me.him188.ani.utils.platform.currentTimeMillis
import org.openani.mediamp.io.SeekableInput
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext
import kotlin.jvm.JvmField
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val PROGRESS_RANGE = 0f..1f

class AnitorrentDownloadSession(
    private val handle: TorrentHandle,
    private val saveDirectory: SystemPath,
    private val fastResumeFile: SystemPath,
    private val onClose: (AnitorrentDownloadSession) -> Unit,
    private val onPostClose: (AnitorrentDownloadSession) -> Unit,
    private val onDelete: (AnitorrentDownloadSession) -> Unit,
    parentCoroutineContext: CoroutineContext,
    dispatcher: CoroutineContext = Dispatchers.IO_,
) : TorrentSession, SynchronizedObject() {
    internal val logger = thisLogger()
    val handleId get() = handle.id // 内存地址, 不可持久

    private val scope = CoroutineScope(
        parentCoroutineContext + dispatcher + SupervisorJob(parentCoroutineContext[Job]),
    )

    // 要放在 init 前面, 因为 init 会用到它
    override val sessionStats: MutableSharedFlow<TorrentSession.Stats?> =
        MutableSharedFlow<TorrentSession.Stats?>(
            replay = 1,
            extraBufferCapacity = 1,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        ).apply {
            tryEmit(null)
        }

    /**
     * complete 此属性为 true 后, 将会开始循环获取文件信息. 用于处理在收到事件时没有文件信息导致需要延后一段时间再获取的情况.
     */
    private val shouldTryLoadFiles = CompletableDeferred<Boolean>()

    // 要放在 init 前面, 因为 init 会用到它
    private val resumeSaver = TorrentResumeSaver(
        progress = { sessionStats.replayCache.lastOrNull()?.let { it.downloadedBytes to it.uploadedBytes } },
        syncFiles = ::syncWrittenFiles,
        postSave = { handle.postSaveResume() },
    )

    init {
        scope.launch {
            while (isActive) {
                if (!handle.isValid) {
                    return@launch
                }
                handle.postStatusUpdates()
                delay(1000)
            }
        }

        scope.launch {
            resumeSaver.run { handle.isValid }
        }

        scope.launch {
            while (shouldTryLoadFiles.await()) {
                if (!handle.isValid) {
                    return@launch
                }
                reloadFilesAndInitializeIfNotYet(force = false)
                delay(1000)
            }
        }
    }

    private val openFiles = MutableStateFlow(persistentListOf<AnitorrentEntry.EntryHandle>())
    private val fileDiscard = TorrentFileDiscard(handle, fastResumeFile, ::saveResumeData)
    private val downloadOrder = TorrentFileDownloadOrder(this, handle) { actualTorrentInfo.takeIf { it.isCompleted }?.getCompleted()?.entries }
    private val prioritizer = createPiecePriorities()

    inner class AnitorrentEntry(
        override val pieces: PieceList,
        index: Int,
        val offset: Long,
        length: Long, saveDirectory: SystemPath, relativePath: String,
        isDebug: Boolean, parentCoroutineContext: CoroutineContext,
        initialDownloadedBytes: Long,
    ) : AbstractTorrentFileEntry(
        index, length, saveDirectory, relativePath, handleId.toString(), isDebug,
        parentCoroutineContext,
    ) {
        override val supportsStreaming: Boolean get() = true

        /**
         * 是 [Piece.pieceIndex], 不是 file offset
         */
        val pieceIndexRange = with(pieces) {
            if (pieces.isEmpty()) IntRange.EMPTY else pieces.first().pieceIndex..pieces.last().pieceIndex
        }

        private fun createController(): TorrentDownloadController = with(pieces) {
            val pieceSize = if (pieces.isEmpty()) 1024 else pieces.first().size
            TorrentDownloadController(
                pieces,
                prioritizer,
                // libtorrent 可能会平均地请求整个 window, 所以不能太大
                windowSize = (8 * 1024 * 1024 / pieceSize).toInt().coerceIn(2, 64),
                headerSize = 2 * 1024 * 1024,
                footerSize = (0.5 * 1024 * 1024).toLong(),
                possibleFooterSize = 8 * 1024 * 1024,
            )
        }

        /** 丢掉这个文件的数据后换一个新的 (旧的以为首尾和下过的分块都有了, 窗口不会再动) */
        var controller: TorrentDownloadController = createController()
            private set

        fun resetController() {
            controller = createController()
        }

        /**
         * 有句柄在请求下载这个文件 (没暂停), 也没在排队等同一个种子里排在前面的文件 (见 [TorrentFileDownloadOrder]).
         * 在事件线程上读, 由改优先级的那个线程在 [updatePriority] 里更新, 不必在事件线程上遍历优先级请求的表.
         */
        @Volatile
        var isWanted: Boolean = false
            internal set

        inner class EntryHandle : AbstractTorrentFileHandle() {
            override val entry get() = this@AnitorrentEntry

            /** 关句柄时不顺带关会话, 见 [closeAndDiscard] */
            private var keepsSessionOnClose = false

            override suspend fun closeImpl() {
                openFiles.update { remove(this@EntryHandle) }
                if (!keepsSessionOnClose) closeIfNotInUse()
            }

            override fun resumeImpl(priority: FilePriority) {
                if (isWanted) controller.resume() // 排队时不排下载窗口, 轮到时由 downloadOrder 排
                handle.resume()
            }

            override fun setPrefetchRangeImpl(byteRange: LongRange?) {
                val pieceIndices = if (byteRange == null) emptyList() else piecesInFileRange(byteRange)
                logger.info { "[$handleId][TorrentDownloadControl] Prefetch $relativePath range $byteRange -> pieces $pieceIndices" }
                controller.setPrefetchPieces(pieceIndices)
            }

            override suspend fun closeAndDelete() {
                close()
                withContext(Dispatchers.IO_) {
                    deleteEntireTorrentIfNotInUse()
                    discardEntryIfOthersInUse(this@AnitorrentEntry)
                }
            }

            // 会话要留到丢完数据再关: 这是最后一个句柄时, 关了会话就没法让 libtorrent 忘掉那些分块了
            override suspend fun closeAndDiscard(filesInUse: Set<String>) {
                keepsSessionOnClose = true
                close()
                withContext(Dispatchers.IO_) {
                    if (pathInTorrent !in filesInUse) discardEntry(this@AnitorrentEntry)
                }
                closeIfNotInUse()
            }
        }

        /**
         * 文件内 [byteRange] (相对文件开头, 闭区间) 覆盖的 pieceIndex, 按顺序.
         */
        fun piecesInFileRange(byteRange: LongRange): List<Int> {
            if (length <= 0L) return emptyList()
            val start = byteRange.first.coerceIn(0L, length - 1) + offset
            val endInclusive = byteRange.last.coerceIn(0L, length - 1) + offset
            if (endInclusive < start) return emptyList()
            return with(pieces) {
                pieces.asSequence()
                    .filter { it.dataEndOffset > start && it.dataStartOffset <= endInclusive }
                    .map { it.pieceIndex }
                    .toList()
            }
        }

        override fun updatePriority() {
            logger.info { "[$handleId] Set file priority to $requestingPriority: $relativePath" }
            downloadOrder.request(this, requestingPriority)
            // 停下了 (暂停、关掉): 之后可能很久不再写续传数据, 现在就记下下到哪了
            if (requestingPriority == null) resumeSaver.saveSoon()
        }

        val downloadedBytes: MutableStateFlow<Long> = MutableStateFlow(initialDownloadedBytes)
        override val fileStats: Flow<TorrentFileEntry.Stats> = downloadedBytes.map { downloaded ->
            TorrentFileEntry.Stats(
                downloadedBytes = downloaded.coerceAtMost(length),
                downloadProgress = if (length == 0L) {
                    0f
                } else {
                    (downloaded.toFloat() / length).coerceIn(PROGRESS_RANGE)
                },
            )
        }

        override fun createHandle(): TorrentFileHandle {
            return EntryHandle().also {
                openFiles.update { add(it) }
            }
        }

        override suspend fun createInput(awaitCoroutineContext: CoroutineContext): SeekableInput {
            val input = resolveDownloadingFile()
            return withContext(Dispatchers.IO_) {
                TorrentInput(
                    input,
                    pieces,
                    logicalStartOffset = offset,
                    onWait = { piece ->
                        updatePieceDeadlinesForSeek(piece)
                    },
                    size = length,
                    awaitCoroutineContext = awaitCoroutineContext,
                )
            }
        }

        /**
         * 在 Remote TorrentFileEntry 中创建 TorrentInput 实例, 需要获取 TorrentInput 构建参数
         */
        @OptIn(RawTorrentInputConstructorParameter::class)
        suspend fun createTorrentInputParameters(): TorrentInputParameters {
            return TorrentInputParameters(
                resolveDownloadingFile(),
                logicalStartOffset = offset,
                bufferSize = DEFAULT_BUFFER_PER_DIRECTION,
                size = length,
            )
        }

        fun updatePieceDeadlinesForSeek(requested: Piece) {
            with(pieces) {
                if (!controller.isDownloading(requested.pieceIndex)) {
                    logger.info { "[TorrentDownloadControl] $torrentId: Resetting deadlines to download ${requested.pieceIndex}" }
                    handle.clearPieceDeadlines()
                    controller.seekTo(requested.pieceIndex) // will request further pieces
                } else {
                    logger.info { "[TorrentDownloadControl] $torrentId: Requested piece ${requested.pieceIndex} is already downloading" }
                    return
                }
            }
        }
    }

    /**
     * 延迟获取的具体文件信息. 因为如果是添加磁力链的话, 文件信息需要经过耗时的网络查询后才能得到.
     * @see useTorrentInfoOrLaunch
     */
    inner class TorrentInfo(
        val name: String,
        val allPiecesInTorrent: MutablePieceList,
        val entries: List<AnitorrentEntry>,
    ) {
        override fun toString(): String {
            return "TorrentInfo(name=$name, numPieces=${allPiecesInTorrent.count}, entries.size=${entries.size})"
        }
    }

    private val actualTorrentInfo = CompletableDeferred<TorrentInfo>()

    /**
     * 会话关完了 (见 [close]). 等种子信息的 ([getName] / [getFiles]) 同时等它: 会话关了种子信息就再也不会来,
     * 不能让调用方一直等 (安卓上那是 BT 服务里一个挂着的回调, 应用那边一条线程跟着等).
     */
    private val sessionClosed = CompletableDeferred<Unit>()

    /** 等种子信息; 会话先关了就抛 [TorrentSessionClosedException] */
    private suspend fun awaitTorrentInfo(): TorrentInfo = select {
        actualTorrentInfo.onAwait { it }
        sessionClosed.onAwait { throw TorrentSessionClosedException("Session $handleId closed before its torrent info arrived") }
    }

    @TestOnly
    val isActualTorrentInfoCompleted get() = actualTorrentInfo.isCompleted

    /**
     * 在某些时候 [close] 需要等待此 session 完全关闭，通过 [onTorrentRemoved] 来监听此事件
     */
    private val closingDeferred: CompletableDeferred<Unit> by lazy { CompletableDeferred() }

    /**
     * 当 [actualTorrentInfo] 还未完成时的任务队列, 用于延迟执行需要 [TorrentInfo] 的任务.
     *
     * 这是因为 [onTorrentFinished] 和 [onPieceDownloading] 可能会早于 [onTorrentChecked] 调用.
     * 而且 [onPieceDownloading] 会非常频繁调用, 不能为它启动过多协程
     */
    private val taskQueue: DisposableTaskQueue<AnitorrentDownloadSession> = DisposableTaskQueue(this).apply {
        scope.launch {
            actualTorrentInfo.await()
            runAndDispose()
        }
    }

    // 回调可能会早于 [actualTorrentInfo] 计算完成之前调用, 所以需要考虑延迟的情况
    private inline fun useTorrentInfoOrLaunch(
        // receiver 是为了让 lambda 无需捕获 this 对象. 因为 [onPieceDownloading] 可能会调用数万次
        // will be inlined multiple times!
        crossinline block: AnitorrentDownloadSession.(TorrentInfo) -> Unit
    ) {
        if (actualTorrentInfo.isCompleted) {
            block(actualTorrentInfo.getCompleted())
        } else {
            val added = taskQueue.add {
                block(actualTorrentInfo.getCompleted())
            }
            if (!added) {
                // taskQueue disposed, then actualTorrentInfo must have completed now
                check(actualTorrentInfo.isCompleted) {
                    "taskQueue disposed however actualTorrentInfo is not completed yet"
                }
                block(actualTorrentInfo.getCompleted())
            }
        }
    }

    private fun initializeTorrentInfo(info: TorrentDescriptor) {
        check(this.actualTorrentInfo.isActive) {
            "actualTorrentInfo has already been completed or closed"
        }
        logger.info { "initializeTorrentInfo" }
        val allPiecesInTorrent =
            PieceList.create(info.numPieces) {
                if (it == info.numPieces - 1) {
                    info.lastPieceSize
                } else info.pieceLength
            }

        val entries: List<AnitorrentEntry> = kotlin.run {
            val numFiles = info.fileSequence.toList()

            var currentOffset = 0L
            val list = numFiles.mapIndexed { index, file ->
                val size = file.size
                val path = file.path.takeIf { it.isNotBlank() } ?: file.name
                val list = TorrentFilePieceMatcher.matchPiecesForFile(
                    allPiecesInTorrent,
                    currentOffset,
                    size,
                ).also { pieces ->
                    logPieces(pieces, path)
                }
                AnitorrentEntry(
                    pieces = list,
                    index = index,
                    offset = currentOffset,
                    length = size,
                    saveDirectory = saveDirectory,
                    relativePath = path,
                    isDebug = false,
                    parentCoroutineContext = Dispatchers.IO_,
                    initialDownloadedBytes = calculateTotalFinishedSize(list).coerceAtMost(size),
                ).also {
                    currentOffset += size
                }
            }
            list
        }
        val value = TorrentInfo(
            name = info.name,
            allPiecesInTorrent,
            entries,
        )
        logger.info { "[$handleId] Got torrent info: $value" }
//        handle.ignore_all_files() // no need because we set libtorrent::torrent_flags::default_dont_download in native
        this.actualTorrentInfo.complete(value)
    }

    fun onTorrentChecked() {
        logger.info { "[$handleId] onTorrentChecked" }
        reloadFilesAndInitializeIfNotYet(force = true)
    }

    // 这个不一定会触发. 有可能是如果种子内已经有信息的就不会触发
    fun onMetadataReceived() {
        logger.info { "[$handleId] onMetadataReceived" }
        reloadFilesAndInitializeIfNotYet(force = true)
    }

    private val reloadFilesLock = SynchronizedObject()

    private fun reloadFilesAndInitializeIfNotYet(
        force: Boolean,
    ): Boolean = synchronized(reloadFilesLock) {
        val handleIsValid = handle.isValid
        val state = handle.getState()
        val metadataReady = state?.isMetadataReady() == true
        if (actualTorrentInfo.isActive && handleIsValid && metadataReady) {
            logger.info { "[$handleId] reloadFiles" }
            val info = try {
                handle.reloadFile() // split to multiple lines for debugging
            } catch (_: TorrentHandleReleasedException) {
                // 刚看过还有效, 读文件信息前会话关了、句柄释放了: 不再读
                logger.info { "[$handleId] reloadFiles: the handle was released meanwhile" }
                return false
            }
            if (info.fileCount == 0 && !force) {
                logger.debug { "[$handleId] reloadFiles fileCount is 0, actualTorrentInfo=$actualTorrentInfo handleIsValid=$handleIsValid, state=$state, metadataReady=$metadataReady" }
                return false
            }
            initializeTorrentInfo(info)
            shouldTryLoadFiles.complete(false) // cancel coroutine
            return true
        } else {
            logger.debug { "[$handleId] reloadFiles condition not met, actualTorrentInfo=$actualTorrentInfo handleIsValid=$handleIsValid, state=$state, metadataReady=$metadataReady" }
            return false
        }
    }

    fun onPieceDownloading(pieceIndex: Int) {
        useTorrentInfoOrLaunch { info ->
            with(info.allPiecesInTorrent) {
                getByPieceIndex(pieceIndex).compareAndSetState(
                    PieceState.READY,
                    PieceState.DOWNLOADING,
                )
            }
        }
    }

    fun onPieceFinished(pieceIndex: Int) {
        // 注意, 在恢复时, libtorrent 不一定会为所有 piece 发送这个事件
        useTorrentInfoOrLaunch { info ->
            onPieceFinishedImpl(info, pieceIndex) // avoid being inlined multiple times
        }
    }

    private fun onPieceFinishedImpl(
        info: TorrentInfo,
        pieceIndex: Int
    ) {
        with(info.allPiecesInTorrent) {
            info.allPiecesInTorrent.getByPieceIndex(pieceIndex).state = PieceState.FINISHED
        }
        for (file in openFiles.value) {
            // 句柄都暂停了的文件不推进下载窗口: 窗口里的分块会被设截止时间, libtorrent 不管文件优先级照样下.
            // 继续时 controller.resume() 按分块状态重排窗口
            if (pieceIndex in file.entry.pieceIndexRange && file.entry.isWanted) {
                file.entry.controller.onPieceDownloaded(pieceIndex)
            }
        }
        // TODO: Anitorrent 计算 file 完成度的算法需要优化性能, 这有 n^2 复杂度
        for (entry in info.entries) {
            if (pieceIndex !in entry.pieceIndexRange) continue

            val downloadedBytes = entry.downloadedBytes.value
            if (downloadedBytes == entry.length) {
                // entry already finished
                continue
            }

            entry.downloadedBytes.compareAndSet(
                downloadedBytes,
                calculateTotalFinishedSize(entry.pieces).coerceAtMost(entry.length),
            ) // lazy set, if already finished, don't update
        }
        downloadOrder.onPieceFinished(info.entries, pieceIndex)
    }

    // 这可能会被调用多次
    fun onTorrentFinished() {
        // 注意, 这个事件不一定是所有文件下载完成了. 
        // 在刚刚创建任务的时候所有文件都是完全不下载的状态, libtorrent 会立即广播这个事件.
        logger.info { "[$handleId] onTorrentFinished" }
        handle.postSaveResume()

        if (!reloadFilesAndInitializeIfNotYet(force = false)) {
            shouldTryLoadFiles.complete(true)
        }
    }

    fun onStatsUpdate(stats: TorrentStats) {
        this.sessionStats.tryEmit(
            TorrentSession.Stats(
                totalSizeRequested = stats.total,
                downloadedBytes = stats.totalDone,
                downloadSpeed = stats.downloadPayloadRate,
                uploadedBytes = stats.allTimeUpload,
                uploadSpeed = stats.uploadPayloadRate,
                downloadProgress = stats.progress,
            ),
        )
    }

    fun onFileCompleted(index: Int) {
        useTorrentInfoOrLaunch { info ->
            val entry = info.entries.getOrNull(index) ?: return@useTorrentInfoOrLaunch
            // 没有设置 pieces 状态, 因为假如首尾 pieces 不是精确匹配, 首尾 pieces 可能实际上没有完成
            entry.downloadedBytes.value = entry.length
            downloadOrder.onFileCompleted(info.entries, index)
        }
    }

    /** 每写完一次续传数据发一个信号, 给 [saveResumeData] 等. */
    private val resumeDataSaved = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    fun onSaveResumeData(data: TorrentResumeData) {
        logger.info { "[$handleId] saving resume data to: ${fastResumeFile.absolutePath}" }
        // 先写到旁边再换过去: 写到一半被杀时留下的是上一份完整的续传数据. 在原生层的回调里同步做完 (那里持着续传数据的锁, 见 TorrentFileDiscard)
        val pending = fastResumeFile.resolveSibling(fastResumeFile.name + ".tmp")
        try {
            data.saveToPath(pending.path)
            pending.moveTo(fastResumeFile)
        } catch (e: Exception) {
            logger.error(e) { "[$handleId] Failed to write resume data" }
        }
        resumeDataSaved.tryEmit(Unit)
    }

    /** 上次落盘时各文件下了多少 (见 [syncWrittenFiles]); 只在写续传数据的那个协程里读写 */
    private val syncedBytes = HashMap<String, Long>()

    /** 这个种子上次落盘之后写过的文件 (下载量变了的, 有的话连同没选中的集所在的 .parts) 落盘, 见 [TorrentResumeSaver] */
    private suspend fun syncWrittenFiles() = withContext(Dispatchers.IO_) {
        val entries = actualTorrentInfo.takeIf { it.isCompleted }?.getCompleted()?.entries.orEmpty()
        val downloaded = entries.associate { it.relativePath to it.downloadedBytes.value }
        val changed = filesToSync(downloaded, syncedBytes)
        if (changed.isEmpty()) return@withContext
        val files = changed.map { saveDirectory.resolve(it) } +
                saveDirectory.list().filter { it.name.endsWith(".parts") }.map { it.inSystem }
        for (file in files) if (file.exists()) syncFileContents(file)
        for (path in changed) syncedBytes[path] = downloaded.getValue(path)
    }

    /**
     * 立刻把续传数据 (哪些 piece 已经下完) 写进 [fastResumeFile], 写完才返回.
     *
     * 平时每隔几分钟有变化才写 (见 [TorrentResumeSaver]); 关掉之前不先写一次, 上次写入之后下完的 piece 下次打开都要重下.
     *
     * libtorrent 不一定回应 (句柄已失效、种子出错), 调用方要自己限时.
     *
     * does not throw (取消除外): 服务停止时逐个调用, 一个会话出错不能让后面的都关不掉.
     */
    suspend fun saveResumeData() {
        if (!handle.isValid) return
        try {
            resumeDataSaved.onSubscription { handle.postSaveResume() }.first()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(e) { "[$handleId] Failed to save resume data" }
        }
    }

    override suspend fun getName(): String = awaitTorrentInfo().name

    /** 种子名; 还没拿到种子信息时为 null, 不等 (磁力链接没人做种时一直拿不到). 原生事件的线程上用它, 不用 [getName] */
    fun nameIfKnown(): String? = actualTorrentInfo.takeIf { it.isCompleted }?.getCompleted()?.name

    /** 已经开始关了 (见 [close]) */
    val isClosing: Boolean get() = closed

    override suspend fun getFiles(): List<TorrentFileEntry> = awaitTorrentInfo().entries

    override fun getPeers() = handle.getPeers()

    override fun getState(): TorrentHandleState? = handle.getState()

    @Volatile
    private var closed = false

    override suspend fun close() {
        if (closed) { // 多次调用此 close 会等待同一个 deferred, 完成时一起返回
            closingDeferred.await()
            return
        }

        kotlin.run {
            synchronized(this) {
                if (closed) return@synchronized // 多次调用此 close 会等待同一个 deferred, 完成时一起返回
                closed = true
                return@run // set close = true, 跳出 run lambda 并真正执行 onClose() 并等待
            }
            closingDeferred.await() // 只有在 synchronized 里检查 closed == true 时会在此 await
            return
        }

        logger.info { "[$handleId] closing" }
        onClose(this)
        // 调用方中途被取消也要关完: 收尾 (onPostClose 把会话移出会话表) 不做的话, 这个会话一直算「正在关」,
        // 同一个种子到进程退出前都开不了新会话 (见 AnitorrentTorrentDownloader.startDownloadIn). 最多等 7.5 秒
        withContext(NonCancellable) {
            try {
                withTimeout(7500L) {
                    closingDeferred.await() // 收到 on_torrent_removed 事件时返回
                }
            } catch (timeout: TimeoutCancellationException) {
                logger.warn { "[$handleId] timeout on closing this session, force to mark as closed." }
                closingDeferred.complete(Unit)
            }
            scope.cancel()
            sessionClosed.complete(Unit)
            onPostClose(this@AnitorrentDownloadSession)
        }
    }

    fun onTorrentRemoved() {
        logger.info { "[$handleId] onTorrentRemoved" }
        closingDeferred.complete(Unit)
    }

    override suspend fun closeIfNotInUse() {
        if (openFiles.value.isEmpty()) {
            close()
        }
    }

    fun deleteEntireTorrentIfNotInUse() {
        if (openFiles.value.isEmpty() && closed) {
            // 删除失败不能抛出去: 文件被占用等原因删不掉属于可容忍情况, 留着即可, 下次启动
            // deleteUnusedCaches 会兜底清理. 抛出去则会顺着 (现已同步的) binder 代理传给调用方,
            // 把整个删除流程中断在半途.
            // 必须走 reclaimTorrentSaveDir: 它保证"先失效 fastresume 再删数据", 否则递归删除半途
            // 失败会留下"陈旧 fastresume + 残缺数据", 重新缓存时秒判完成并交出稀疏坏文件.
            val started = saveDirectory.reclaimTorrentSaveDir { message, cause ->
                logger.warn(cause) { "[$handleId] $message" }
            }
            if (!started) return
            onDelete(this)
        } else {
            // 会话仍被占用 (如同种子的磁力流播持有句柄) 时跳过删除, 目录保留并延迟到下次启动的
            // deleteUnusedCaches 清扫回收; 单集的数据由 [discardEntryIfOthersInUse] 经 libtorrent 丢掉,
            // 磁盘与 piece 状态始终一致. 绝不能从活会话脚下直接删目录 (会话会重建文件/fastresume, 重缓存又会
            // 复用其内存 piece 状态得到稀疏坏文件). 打 warn 是为了让"以为删了实际没删"可取证.
            logger.warn {
                "[$handleId] Skip deleting torrent save directory, still in use: " +
                        "openFiles=${openFiles.value.size}, closed=$closed, dir=${saveDirectory.absolutePath}"
            }
        }
    }

    /**
     * 同一种子还有别的句柄开着 (比如在播别的集) 时, 丢掉 [entry] 这一集已下载的数据;
     * 整个种子没人用时由 [deleteEntireTorrentIfNotInUse] 整目录回收.
     */
    private suspend fun discardEntryIfOthersInUse(entry: AnitorrentEntry) {
        if (openFiles.value.isEmpty()) return
        discardEntry(entry)
    }

    /**
     * 丢掉 [entry] 已下载的数据, 腾出空间 (见 [TorrentFileDiscard]); 这一集还有句柄 (比如正在播放) 时不动.
     * 不能绕过 libtorrent 直接删文件: 它仍以为有这些分块, 别人来要时读不到, 整个种子报错停下;
     * 重新缓存这一集时也会秒判完成而交出不存在的文件.
     */
    private suspend fun discardEntry(entry: AnitorrentEntry): Boolean {
        val handlesOnEntry = openFiles.value.count { it.entry === entry }
        if (handlesOnEntry > 0 || !actualTorrentInfo.isCompleted) {
            logger.info {
                "[$handleId] Kept the data of ${entry.relativePath}: handles=$handlesOnEntry, " +
                        "infoReady=${actualTorrentInfo.isCompleted}"
            }
            return false
        }
        if (!fileDiscard.discard(entry.index)) return false
        // 与原生层同一个口径: 完全落在这个文件里的分块算没下载, 首尾与相邻集共用的不动
        val fileEnd = entry.offset + entry.length
        with(actualTorrentInfo.getCompleted().allPiecesInTorrent) {
            for (index in entry.pieceIndexRange) {
                val piece = getByPieceIndex(index)
                if (piece.dataStartOffset >= entry.offset && piece.dataEndOffset <= fileEnd) piece.state = PieceState.READY
            }
        }
        entry.downloadedBytes.value = calculateTotalFinishedSize(entry.pieces).coerceAtMost(entry.length)
        entry.resetController()
        logger.info { "[$handleId] Discarded the downloaded data of ${entry.relativePath}" }
        return true
    }

    override suspend fun discardFilesExcept(filesInUse: Set<String>): Int {
        val info = actualTorrentInfo.takeIf { it.isCompleted }?.getCompleted() ?: return 0
        return info.entries.count { entry -> entry.pathInTorrent !in filesInUse && discardEntry(entry) }
    }

    /** 给这个种子加上 [trackers] (已有的 libtorrent 不会重复加). */
    fun addTrackers(trackers: List<String>) {
        for (tracker in trackers) handle.addTracker(tracker, 0, 0)
        logger.info { "[$handleId] Added ${trackers.size} trackers" }
    }

    /** 网络恢复后重新连 peer, 见 [TorrentHandle.reconnectPeers] */
    fun reconnectPeers(): Boolean = handle.reconnectPeers()

    private fun createPiecePriorities(): PiecePriorities {
        return object : PiecePriorities {
            private val baseDeadline = -5000
            private val highestDeadline = -10000

            override fun downloadOnly(highPriorityPieces: List<Int>, normalPriorityPieces: List<Int>) {
                if (highPriorityPieces.isEmpty() && normalPriorityPieces.isEmpty()) {
                    return
                }

                if (enablePieceLogs || (currentTimeMillis() - startupTime).milliseconds > 5.seconds) {
                    enablePieceLogs = true
                    logger.debug { "[$handleId][TorrentDownloadControl] Prioritizing pieces: ${highPriorityPieces + normalPriorityPieces}" }
                }

                if (highPriorityPieces.isNotEmpty()) {
                    // 以 deadline = 5000 为分界点,  
                    // highPriorityPieces 的 deadline < 5000, normalPriorityPieces 的 deadline > 5000

                    // 让 high priority 的 piece 均匀分布在 highestDeadline 到 baseDeadline 之间, 
                    // 第一个 piece 的 deadline 一定是 highestDeadline
                    val highPriorityStep = (baseDeadline - highestDeadline) / highPriorityPieces.size
                    highPriorityPieces.asReversed().forEachIndexed { index, pieceIndex ->
                        handle.setPieceDeadline(pieceIndex, baseDeadline - (index + 1) * highPriorityStep)
                    }

                    // 让 normal priority 的 piece 根据等差数列分布到 baseDeadline 到 IntMax
                    normalPriorityPieces.forEachIndexed { index, pieceIndex ->
                        handle.setPieceDeadline(pieceIndex, baseDeadline + (index + 1) * 700)
                    }
                } else {
                    // 既然 highPriorityPieces 已经全部下载完了, 那我们的 normal priority 也可以成为 high priority
                    val highPriorityStep = (baseDeadline - highestDeadline) / normalPriorityPieces.size
                    normalPriorityPieces.asReversed().forEachIndexed { index, pieceIndex ->
                        handle.setPieceDeadline(pieceIndex, baseDeadline - (index + 1) * highPriorityStep)
                    }
                }
            }
        }
    }

    private companion object {
        @JvmField
        val startupTime = currentTimeMillis()

        @JvmField
        var enablePieceLogs = false // faster
    }
}


private fun AnitorrentDownloadSession.logPieces(pieces: PieceList, pathInTorrent: String): Unit = with(pieces) {
    if (pieces.isEmpty()) {
        logger.warn { "[$handleId] File '$pathInTorrent' piece initialized, empty pieces" }
        return@with
    }
    logger.info {
        val start = pieces.minBy { it.dataStartOffset }
        val end = pieces.maxBy { it.dataLastOffset }
        "[$handleId] File '$pathInTorrent' piece initialized, ${pieces.count} pieces, " +
                "index range: ${start.pieceIndex..end.pieceIndex}, " +
                "offset range: $start..$end"
    }
}

val TorrentDescriptor.fileSequence
    get() = sequence {
        val fileCount = fileCount
        repeat(fileCount) {
            val file = fileAtOrNull(it)
            checkNotNull(file) { "fileAtOrNull($it) returned null, however fileCount was $fileCount" }
            yield(file)
        }
    }

private fun calculateTotalFinishedSize(pieces: PieceList) = with(pieces) {
    pieces.sumOf { if (it.state == PieceState.FINISHED) it.size else 0 }
}

private fun TorrentHandleState.isMetadataReady(): Boolean {
    return when (this) {
        TorrentHandleState.QUEUED_FOR_CHECKING -> false
        TorrentHandleState.CHECKING_FILES -> false
        TorrentHandleState.DOWNLOADING_METADATA -> false
        TorrentHandleState.DOWNLOADING -> true
        TorrentHandleState.FINISHED -> true
        TorrentHandleState.SEEDING -> true
        TorrentHandleState.ALLOCATING -> false
        TorrentHandleState.CHECKING_RESUME_DATA -> false
    }
}

/** 会话在种子信息到之前就关了 (见 [AnitorrentDownloadSession.close]), 种子信息不会再来 */
class TorrentSessionClosedException(message: String) : IllegalStateException(message)
