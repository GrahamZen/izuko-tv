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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.location.UnavailableMediaCache
import me.him188.ani.app.tools.Progress
import me.him188.ani.datasources.api.topic.FileSize
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn

private val logger = logger<MediaDownload>()

/**
 * 常年订着每一份下载时读的快照 (下载监督 `DownloadSupervisor`、订阅界面常开着的那一份 `TvSubscribeModel.steadyDownloadsOf`). 跟 [MediaDownload.snapshot] (缓存页、下载页、订阅详情各集一行读的那个) 同一套字段, 区别只在不带计时器:
 * - 进度、大小直接取缓存推来的 [me.him188.ani.app.domain.media.cache.MediaCache.fileStats] (不算速度、不按秒采样), 速度恒为 [FileSize.Unspecified];
 * - 状态类 (状态、等 BT 服务、等种子信息、给播放让路、盘在不在) 照各自的推送立刻变;
 * - 不订 [me.him188.ani.app.domain.media.cache.MediaCache.downloaderStatus] (BT 任务起来以后每秒同步查一次 BT 服务).
 *
 * 带计时器的那个快照每份每秒两拍 (速度均值、采样), 几十份常年订着就是每秒上百次唤醒压在 Default 调度器上. 这里每份只在缓存推来新值时才动;
 * 进度推得再密也只是这一份的值变了, 监督只在形状变了或它自己那一拍时才重算各份 (见 `DownloadSupervisor.steadySnapshots`).
 */
fun MediaDownload.supervisionSnapshot(waitingForPlayback: Flow<Set<String>>): Flow<DownloadSnapshot> {
    val unavailable = cache as? UnavailableMediaCache
    val phase = combine(
        cache.mergeProgress,
        cache.isAwaitingTorrentService,
        cache.isAwaitingTorrentInfo,
        waitingForPlayback.map { id in it }.distinctUntilChanged(),
        combine(unavailable?.reconnected ?: flowOf(false), cache.isYieldingForPlayback, cache.isEpisodeMissing) { reconnected, yielding, missing ->
            Triple(reconnected, yielding, missing)
        },
    ) { mergeProgress, awaitingService, awaitingInfo, waiting, (reconnected, yielding, missing) ->
        SupervisionPhase(mergeProgress, awaitingService, awaitingInfo, missing, waiting, reconnected, yielding)
    }
    return combine(cache.fileStats.conflate(), cache.state, cache.canPlay, operation, phase) { stats, state, canPlay, operation, phase ->
        DownloadSnapshot(
            id = id,
            metadata = metadata,
            status = state,
            progress = stats.downloadProgress,
            totalSize = stats.totalSize,
            downloadSpeed = FileSize.Unspecified,
            canPlay = canPlay,
            mediaSourceId = origin.mediaSourceId,
            engineKey = engineKey,
            operation = operation,
            mergeProgress = phase.mergeProgress,
            awaitingTorrentService = phase.awaitingTorrentService,
            awaitingTorrentInfo = phase.awaitingTorrentInfo,
            episodeMissing = phase.episodeMissing,
            waitingForPlayback = phase.waitingForPlayback,
            yieldingForPlayback = phase.yieldingForPlayback,
            locationUnavailable = cache.isLocationUnavailable,
            locationReconnected = phase.locationReconnected,
            locationMoving = unavailable?.moving == true,
            locationAccessLost = unavailable?.accessLost == true,
        )
    }.catch { e ->
        if (e is CancellationException) throw e
        logger.warn(e) { "Supervision snapshot of download $id failed, reporting it as FAILED" }
        emit(
            DownloadSnapshot(
                id = id,
                metadata = metadata,
                status = MediaCacheState.FAILED,
                progress = Progress.Unspecified,
                totalSize = FileSize.Unspecified,
                downloadSpeed = FileSize.Unspecified,
                canPlay = false,
                mediaSourceId = origin.mediaSourceId,
                engineKey = engineKey,
                operation = operation.value,
            ),
        )
    }.distinctUntilChanged()
}

private data class SupervisionPhase(
    val mergeProgress: Progress?,
    val awaitingTorrentService: Boolean,
    val awaitingTorrentInfo: Boolean,
    val episodeMissing: Boolean,
    val waitingForPlayback: Boolean,
    val locationReconnected: Boolean,
    val yieldingForPlayback: Boolean,
)
