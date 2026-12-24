/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.ui

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.PlaybackSpeed
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.AVPlayerTimeControlStatus
import platform.AVFoundation.AVPlayerTimeControlStatusPaused
import platform.AVFoundation.AVPlayerTimeControlStatusPlaying
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.playbackLikelyToKeepUp
import platform.AVFoundation.presentationSize
import platform.AVFoundation.rate
import platform.AVFoundation.reasonForWaitingToPlay
import platform.AVFoundation.seekToTime
import platform.AVFoundation.timeControlStatus
import platform.AVFoundation.timebase
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimebaseGetRate
import platform.CoreMedia.kCMTimeZero

/**
 * 盯着播放器此刻登记的视频图层 (见 [IosVideoLayerRegistry.register]), 播放卡住了就拨一下.
 *
 * 两种卡法. 一是 AVPlayer 报在播、速率不为 0、缓冲也够, item 的时钟 (`timebase`) 却一直不启动: 当前时间不走, 画面停在一帧上或黑着.
 * 偶发在开播的立即播放之后, 不挑源, 跟音频会话与图层无关; 正常开播时钟在 1 秒内启动. 二是时钟在走而图层一直没出过一帧 (`isReadyForDisplay` 为 false).
 *
 * 时钟 [STALL_MILLIS] 不启动, 或者图层该有画面 ([IosSystemPictureInPicture.appLayersShouldShow]) 却 [NO_FRAME_MILLIS] 没出帧, 就暂停、原地精确 seek、再播放 (暂停与播放经 [MediampPlayer], 状态跟着走),
 * 每条视频 (换源、换集换了 item) 最多拨 [MAX_NUDGES] 次. 盯到这块图层被换掉为止. 这几样状态一变就记一行日志 (`[PiP] 图层 …`);
 * item 打不开时把 AVPlayer 自己的错误记录也记下来 (见 [IosAvPlayerErrorLog]).
 *
 * 另外, 只有声音、画面解不了的视频在这里判出来, 报成播放失败 (见 [IosUndecodableVideo]); 等数据卡死 (缓冲一点不长) 也在这里判出来,
 * 请求原地重开 (见 [IosDataStall]).
 *
 * 还有一种: 在等数据 (缓冲) 时 AVPlayer 的速率与设定的倍速 ([PlaybackSpeed]) 对不上, 就直接改成设定的. mediamp 的 `PlaybackSpeed.set` 只在在播时下发,
 * 长按倍速撞上缓冲时松手、或缓冲中在菜单里改倍速, 都没落到 AVPlayer 上; AVPlayer 按长按时的倍速等「不会再卡」的缓冲, 片源跟不上 2 倍速就一直等,
 * 播放页的补发又要等它恢复播放 (见 TvEpisodeScreen 的倍速还原补发), 两边互相等, 一直转圈.
 */
@OptIn(ExperimentalForeignApi::class)
internal object IosVideoLayerWake {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    fun watch(player: MediampPlayer, avPlayer: AVPlayer, layer: AVPlayerLayer, isCurrent: () -> Boolean) {
        IosAvPlayerErrorLog.install()
        IosPictureInPictureHold.install()
        job?.cancel()
        job = scope.launch {
            val tag = "图层 ${layer.hashCode()}"
            var item: AVPlayerItem? = null
            var failedLogged: AVPlayerItem? = null
            var nudges = 0
            var noFrameMillis = 0L
            var stalledMillis = 0L
            var lastState = ""
            val undecodable = IosUndecodableVideo.Watch()
            val dataStall = IosDataStall.Watch()
            while (isCurrent()) {
                val current = avPlayer.currentItem
                if (current != item) {
                    item = current
                    nudges = 0
                    noFrameMillis = 0L
                    stalledMillis = 0L
                }
                if (current != null && current.status == AVPlayerItemStatusFailed && current != failedLogged) {
                    failedLogged = current
                    IosAvPlayerErrorLog.logFailed(current)
                }
                val ready = layer.isReadyForDisplay()
                val itemReady = current?.status == AVPlayerItemStatusReadyToPlay
                val hasVideo = current != null && current.presentationSize.useContents { width > 0.0 }
                val status = avPlayer.timeControlStatus
                val clockRate = current?.timebase?.let { CMTimebaseGetRate(it) } ?: 0.0
                val keepUp = current?.playbackLikelyToKeepUp ?: false
                val playing = avPlayer.rate > 0f && itemReady && status == AVPlayerTimeControlStatusPlaying
                val desiredSpeed = player.features[PlaybackSpeed]?.value

                val state = buildString {
                    append(if (ready) "出过帧" else "没出帧")
                    append(", ").append(statusText(status, avPlayer.reasonForWaitingToPlay))
                    append(", 速率 ").append(avPlayer.rate)
                    append(", 时钟 ").append(clockRate)
                    append(", item ").append(if (current == null) "无" else if (itemReady) "就绪" else "未就绪")
                    append(", 视频 ").append(current?.presentationSize?.useContents { "${width.toInt()}x${height.toInt()}" } ?: "-")
                    append(", 缓冲够 ").append(keepUp)
                    append(", 图层 ").append(layer.bounds.useContents { "${size.width.toInt()}x${size.height.toInt()}" })
                    append(if (layer.superlayer == null) " 未挂上" else "")
                }
                val time = CMTimeGetSeconds(avPlayer.currentTime())
                if (state != lastState) {
                    lastState = state
                    logger.info { "[PiP] $tag: $state (t=${(time * 10).toLong() / 10.0}s)" }
                }

                if (current != null && undecodable.check(current, playing && clockRate > 0.0, ready, time)) {
                    logger.info { "[PiP] $tag: 播了几秒一直没有画面 (视频尺寸 0x0), 当成画面解不了, 报播放失败 (t=${(time * 10).toLong() / 10.0}s)" }
                    IosUndecodableVideo.fail(current)
                }
                val waitingForData = itemReady && avPlayer.rate > 0f && status == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
                if (current != null && dataStall.check(current, waitingForData, POLL_MILLIS)) IosDataStall.reopen(player, current, time, dataStall.stalledFor)

                if (status == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate &&
                    desiredSpeed != null && desiredSpeed > 0f && avPlayer.rate > 0f && avPlayer.rate != desiredSpeed
                ) {
                    logger.info { "[PiP] $tag: 等数据时速率 ${avPlayer.rate} 与设定的倍速 $desiredSpeed 不一致, 改成设定的 (t=${(time * 10).toLong() / 10.0}s)" }
                    avPlayer.rate = desiredSpeed
                }

                // 画面去了系统小窗时拨一下, 用户会看到播放与暂停来回跳. 时钟没走的那段不算: 刚拨过还在重新缓冲, 接着又拨会让缓冲一再从头来
                noFrameMillis = if (playing && clockRate > 0.0 && hasVideo && !ready && IosSystemPictureInPicture.appLayersShouldShow) noFrameMillis + POLL_MILLIS else 0L
                stalledMillis = if (playing && keepUp && clockRate == 0.0) stalledMillis + POLL_MILLIS else 0L
                if ((noFrameMillis >= NO_FRAME_MILLIS || stalledMillis >= STALL_MILLIS) && nudges < MAX_NUDGES) {
                    nudges++
                    val why = if (noFrameMillis >= NO_FRAME_MILLIS) "没出帧 ${noFrameMillis}ms" else "缓冲够了时钟 ${stalledMillis}ms 没启动"
                    noFrameMillis = 0L
                    stalledMillis = 0L
                    logger.info { "[PiP] $tag: $why, 暂停、原地 seek 再播放 (第 $nudges 次)" }
                    player.pause()
                    avPlayer.seekToTime(avPlayer.currentTime(), toleranceBefore = kCMTimeZero.readValue(), toleranceAfter = kCMTimeZero.readValue())
                    player.resume()
                }
                delay(POLL_MILLIS)
            }
        }
    }

    private fun statusText(status: AVPlayerTimeControlStatus, waitReason: String?): String = when (status) {
        AVPlayerTimeControlStatusPlaying -> "在播"
        AVPlayerTimeControlStatusPaused -> "暂停"
        else -> "等着 (${waitReason ?: "?"})"
    }

    private val logger = logger<IosVideoLayerWake>()

    private const val POLL_MILLIS = 250L

    /** 播放中换到新的图层 (小窗进播放页) 时, 第一帧可能要 1 秒以上才出来; 拨一下会清掉缓冲, 慢的片源反而更久才有画面 */
    private const val NO_FRAME_MILLIS = 3000L
    private const val STALL_MILLIS = 1500L
    private const val MAX_NUDGES = 2
}
