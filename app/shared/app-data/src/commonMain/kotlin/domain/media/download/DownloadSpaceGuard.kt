/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.location.UnavailableMediaCache
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.delete
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.usableSpace
import me.him188.ani.utils.io.writeText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * 缓存所在的盘快满时暂停那个盘上正在进行的下载, 并经 [lowSpacePauses] 交给界面提示. 各盘分开算 (缓存可以放在外接盘上,
 * 见 [MediaCache.locationId]): 一个盘满了不影响别的盘上的下载.
 *
 * 下载不会因为空间不够自己停下, 会一直写到分区只剩几百 KB. 那时系统和别的应用写不进数据库, 会被判定损坏而删掉
 * (电视的节目数据库就这样没过), 删缓存的记录也写不进去, 重启后被删的缓存又回来. 所以剩余空间低于 [lowSpaceBytes]
 * 就先全部停下 (正在合并分段的除外, 见 [isMerging]). 停下的记在 [pausedForSpace] (存进 [pausedFile], 进程重启后接得上),
 * 那个盘剩余空间回到 [resumeBytes] 以上时自己接着下, 不用用户一个个去点; 用户在这之间自己继续过的不再算 (之后用户暂停的不替他继续).
 * 正在搬到别的盘的、盘没接上的仍记着: 搬到空间够的盘上以后接着下.
 * 正在播放的 BT 视频本身也在写盘, 它不是下载记录, 这里不管.
 *
 * torrent 服务断开重连时, 有的下载读状态会一直等到服务回来 (或报错); 每个下载的读取与暂停都限时, 一次检查出错只记日志,
 * 不能让一个读不出状态的下载把整个保护停住 —— 重连后下载照常恢复, 这时正要靠它停下.
 */
class DownloadSpaceGuard(
    private val downloadManager: MediaDownloadManager,
    /** 位置 ([MediaCache.locationId]) 的缓存根目录; 那个盘没接上时为 `null`, 不管 */
    private val rootOf: (location: String?) -> SystemPath?,
    private val scope: CoroutineScope,
    private val freeBytes: (SystemPath) -> Long? = { it.usableSpace() },
    private val lowSpaceBytes: Long = LOW_SPACE_BYTES,
    private val checkInterval: Duration = CHECK_INTERVAL,
    /** 因空间不足停下的下载 (id 一行一个) 存在这里; 为 null 时只记在内存里 */
    private val pausedFile: SystemPath? = null,
    /** 剩余空间回到它以上时接着下停下的 (比 [lowSpaceBytes] 高出一截: 刚腾出一点就继续, 很快又满) */
    private val resumeBytes: Long = lowSpaceBytes * 2,
) {
    private val _pausedForSpace = MutableStateFlow<Set<String>>(emptySet())

    /** 因空间不足停下、还没接着下的下载 ([MediaDownload.id]) */
    val pausedForSpace: StateFlow<Set<String>> = _pausedForSpace.asStateFlow()

    /** 这次启动以来在下载列表里出现过的 ([MediaDownload.id]): 启动恢复是一条条列出来的, 没出现过的是还没恢复, 不是删掉了 */
    private val listed = HashSet<String>()

    fun start() {
        scope.launch {
            _pausedForSpace.value = readPaused()
            while (isActive) {
                delay(checkInterval)
                try {
                    check()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.warn(e) { "Failed to check the free space for caches" }
                }
            }
        }
    }

    /** 空间不足的盘上有下载在进行时暂停它们, 返回一共暂停了几个; 空间回来了的盘上接着下它停下的. */
    internal suspend fun check(): Int {
        val downloads = downloadManager.downloads.value
        downloads.mapTo(listed) { it.id }
        // 先只看剩余空间 (便宜), 空间都够、也没有停下的时不去读各下载的状态
        val free = downloads.mapTo(LinkedHashSet()) { it.cache.locationId }
            .mapNotNull { location -> rootOf(location)?.let(freeBytes)?.let { location to it } }
            .toMap()
        var paused = 0
        for ((location, bytes) in free) {
            if (bytes < lowSpaceBytes) paused += pauseRunning(downloads.filter { it.cache.locationId == location }, location, bytes)
        }
        if (_pausedForSpace.value.isNotEmpty()) {
            resumePaused(downloads.filter { it.id in _pausedForSpace.value }) { location -> free[location]?.let { it >= resumeBytes } == true }
        }
        return paused
    }

    /**
     * 停下的 [paused] 里: 删掉了的 (出现过又不在列表里, 见 [listed])、用户自己继续过的 (在下或下完了) 不再记; 盘的空间回来了的 ([roomy]) 接着下.
     * 读不出状态的、读成失败的 (正在搬到别的盘、盘没接上, 见 [UnavailableMediaCache]) 这次不动, 下次再看.
     */
    private suspend fun resumePaused(paused: List<MediaDownload>, roomy: (location: String?) -> Boolean) {
        val known = paused.mapTo(HashSet()) { it.id }
        val done = _pausedForSpace.value.filterTo(HashSet()) { it in listed && it !in known }
        for (download in paused) {
            when (stateOf(download)) {
                null, MediaCacheState.FAILED -> continue
                MediaCacheState.PAUSED -> if (roomy(download.cache.locationId)) {
                    try {
                        withTimeoutOrNull(STATE_TIMEOUT) { download.resume() }
                        logger.info { "Space is back on location ${download.cache.locationId ?: "internal"}, resuming download ${download.id}" }
                        done += download.id
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.warn(e) { "Failed to resume download ${download.id} after the space came back" }
                    }
                }

                MediaCacheState.IN_PROGRESS, MediaCacheState.COMPLETED -> done += download.id
            }
        }
        if (done.isNotEmpty()) updatePaused(_pausedForSpace.value - done)
    }

    private suspend fun pauseRunning(downloads: List<MediaDownload>, location: String?, free: Long): Int {
        val running = downloads.filter { stateOf(it) == MediaCacheState.IN_PROGRESS && !isMerging(it) }
        if (running.isEmpty()) return 0
        logger.warn { "Only ${free.bytes} left on location ${location ?: "internal"}, pausing ${running.size} downloads" }
        for (download in running) {
            try {
                if (withTimeoutOrNull(STATE_TIMEOUT) { download.pause() } == null) {
                    logger.warn { "Pausing download ${download.id} for low storage timed out" }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Failed to pause download ${download.id} for low storage" }
            }
        }
        updatePaused(_pausedForSpace.value + running.map { it.id })
        _lowSpacePauses.tryEmit(LowSpacePause(freeBytes = free, paused = running.size, location = location))
        return running.size
    }

    private fun readPaused(): Set<String> = try {
        pausedFile?.takeIf { it.exists() }?.readText()?.lines()?.filterTo(LinkedHashSet()) { it.isNotBlank() }.orEmpty()
    } catch (e: Exception) {
        logger.warn { "Failed to read the downloads paused for space: $e" }
        emptySet()
    }

    private fun updatePaused(next: Set<String>) {
        if (next == _pausedForSpace.value) return
        _pausedForSpace.value = next
        val file = pausedFile ?: return
        try {
            if (next.isEmpty()) file.delete() else file.writeText(next.joinToString("\n"))
        } catch (e: Exception) {
            logger.warn { "Failed to save the downloads paused for space: $e" }
        }
    }

    /** 读不出来 (超时 / 出错) 时为 null, 这次不管它, 下次检查再看. */
    private suspend fun stateOf(download: MediaDownload): MediaCacheState? = try {
        withTimeoutOrNull(STATE_TIMEOUT) { download.cache.state.first() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn { "Failed to read the state of download ${download.id}: $e" }
        null
    }

    /**
     * 已经下完、正在把分段合成一个文件的不停: 合完分段就删, 占的空间回到合并前; 这时停下, 停的只是记录
     * (拼接不会中途停), 合好的文件与分段两份都占着, 继续时还要再合一遍. 读不出来时当没在合并.
     */
    private suspend fun isMerging(download: MediaDownload): Boolean = try {
        withTimeoutOrNull(STATE_TIMEOUT) { download.cache.isMerging.first() } == true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn { "Failed to read whether download ${download.id} is merging: $e" }
        false
    }

    /** 因空间不足暂停了 [location] 这个位置上的 [paused] 个下载, 那个盘当时还剩 [freeBytes] 字节. */
    data class LowSpacePause(val freeBytes: Long, val paused: Int, val location: String? = null)

    companion object {
        /** 剩余空间低于它就暂停. 下得最快时 (十几 MB/s) 两次检查之间写进去的远小于它. */
        const val LOW_SPACE_BYTES: Long = 1L shl 30
        val CHECK_INTERVAL: Duration = 5.seconds
        private val STATE_TIMEOUT: Duration = 3.seconds

        private val logger = logger<DownloadSpaceGuard>()
        private val _lowSpacePauses =
            MutableSharedFlow<LowSpacePause>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        /** 界面订阅它弹提示 (下载可能在任何一页、或经 Web 控制台开始). */
        val lowSpacePauses: SharedFlow<LowSpacePause> = _lowSpacePauses.asSharedFlow()
    }
}
