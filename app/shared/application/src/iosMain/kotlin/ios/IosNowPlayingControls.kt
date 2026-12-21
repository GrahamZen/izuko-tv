/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(ExperimentalForeignApi::class)

package me.him188.ani.app.ios

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import platform.Foundation.NSData
import platform.Foundation.dataWithBytes
import platform.MediaPlayer.MPChangePlaybackPositionCommandEvent
import platform.MediaPlayer.MPMediaItemArtwork
import platform.MediaPlayer.MPMediaItemPropertyArtist
import platform.MediaPlayer.MPMediaItemPropertyArtwork
import platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration
import platform.MediaPlayer.MPMediaItemPropertyTitle
import platform.MediaPlayer.MPNowPlayingInfoCenter
import platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime
import platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate
import platform.MediaPlayer.MPRemoteCommand
import platform.MediaPlayer.MPRemoteCommandCenter
import platform.MediaPlayer.MPRemoteCommandEvent
import platform.MediaPlayer.MPRemoteCommandHandlerStatus
import platform.MediaPlayer.MPRemoteCommandHandlerStatusCommandFailed
import platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
import platform.UIKit.UIImage

/**
 * 控制中心与锁屏上的「正在播放」(系统的 MPNowPlayingInfoCenter 与 MPRemoteCommandCenter) 的公共部分: 本机播放 (IosLocalNowPlaying)
 * 与遥控电视 (IosTvRemoteNowPlaying) 都经它, 各自只管写什么、按钮按下去做什么。系统里只有一份, 同一时刻只有一个用的 ([owner]):
 * [attach] 换成新的那个时先撤掉上一个的按钮。
 *
 * 按钮: 播放、暂停、播放暂停切换、前后跳 [SKIP_SECONDS] 秒、拖进度条; 给了 [Actions.stepEpisode] 时再加上一首 / 下一首 (系统只在没有前后跳的地方画,
 * 锁屏上是 ±10 秒, 耳机、车载上照样用得到)。进度由系统按倍速往前推, 调用方隔一会儿再 [show] 一次校准。
 */
internal object IosNowPlayingControls {
    private val logger = logger("IosNowPlayingControls")

    /** 按钮按下去做什么; [playing] 给播放暂停切换那颗用 */
    class Actions(
        val play: () -> Unit,
        val pause: () -> Unit,
        val playing: () -> Boolean,
        val skip: (deltaMillis: Long) -> Unit,
        val seekTo: (positionMillis: Long) -> Unit,
        val stepEpisode: ((delta: Int) -> Unit)? = null,
    )

    /** 锁屏上写什么: 番名 [title]、第几集 [subtitle]、进度、时长 (不知道时 null)、倍速 [rate] (停着是 0)、图 [artwork] (还没有时 null) */
    class Info(
        val title: String,
        val subtitle: String,
        val positionMillis: Long,
        val durationMillis: Long?,
        val rate: Double,
        val artwork: MPMediaItemArtwork?,
    )

    /** 此刻是谁在用 (本机的播放器、接电视的播放器); 没人用时 null */
    var owner: Any? = null
        private set

    /** 加在各个按钮上的处理, 撤的时候按它撤 */
    private val targets = mutableListOf<Pair<MPRemoteCommand, Any>>()

    /** 换成 [newOwner] 用: 先撤掉上一个的, 再按 [actions] 接上各个按钮。已经是它在用时什么也不做。 */
    fun attach(newOwner: Any, actions: Actions) {
        if (owner === newOwner) return
        release()
        owner = newOwner
        val center = MPRemoteCommandCenter.sharedCommandCenter()
        handle(center.playCommand) { actions.play() }
        handle(center.pauseCommand) { actions.pause() }
        handle(center.togglePlayPauseCommand) { if (actions.playing()) actions.pause() else actions.play() }
        center.skipForwardCommand.preferredIntervals = listOf(SKIP_SECONDS)
        handle(center.skipForwardCommand) { actions.skip((SKIP_SECONDS * 1000).toLong()) }
        center.skipBackwardCommand.preferredIntervals = listOf(SKIP_SECONDS)
        handle(center.skipBackwardCommand) { actions.skip(-(SKIP_SECONDS * 1000).toLong()) }
        actions.stepEpisode?.let { step ->
            handle(center.previousTrackCommand) { step(-1) }
            handle(center.nextTrackCommand) { step(1) }
        }
        addTarget(center.changePlaybackPositionCommand) { event ->
            val seconds = (event as? MPChangePlaybackPositionCommandEvent)?.positionTime ?: return@addTarget MPRemoteCommandHandlerStatusCommandFailed
            actions.seekTo((seconds * 1000).toLong())
            MPRemoteCommandHandlerStatusSuccess
        }
        logger.info { "Control center now follows $newOwner" }
    }

    /** [current] 不用了: 是它在用时撤掉按钮、清掉「正在播放」; 已经换成别的了不动 */
    fun detach(current: Any) {
        if (owner !== current) return
        release()
    }

    /** 写上「正在播放」; 不是 [current] 在用时不写 (换下来的那个晚到的一次) */
    fun show(current: Any, info: Info) {
        if (owner !== current) return
        val values = mutableMapOf<Any?, Any?>(
            MPMediaItemPropertyTitle to info.title,
            MPMediaItemPropertyArtist to info.subtitle,
            MPNowPlayingInfoPropertyElapsedPlaybackTime to info.positionMillis / 1000.0,
            MPNowPlayingInfoPropertyPlaybackRate to info.rate,
        )
        info.durationMillis?.takeIf { it > 0 }?.let { values[MPMediaItemPropertyPlaybackDuration] = it / 1000.0 }
        info.artwork?.let { values[MPMediaItemPropertyArtwork] = it }
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = values
    }

    private fun release() {
        val previous = owner ?: return
        owner = null
        for ((command, target) in targets) {
            command.removeTarget(target)
            command.enabled = false
        }
        targets.clear()
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null
        logger.info { "Control center released by $previous" }
    }

    private fun handle(command: MPRemoteCommand, action: () -> Unit) = addTarget(command) {
        action()
        MPRemoteCommandHandlerStatusSuccess
    }

    private fun addTarget(command: MPRemoteCommand, handler: (MPRemoteCommandEvent?) -> MPRemoteCommandHandlerStatus) {
        command.enabled = true
        targets += command to command.addTargetWithHandler(handler)
    }

    private const val SKIP_SECONDS = 10.0
}

/** 图片字节解成 [UIImage]; 解不出来时 null. */
internal fun ByteArray.toUIImage(): UIImage? {
    if (isEmpty()) return null
    val data = usePinned { NSData.dataWithBytes(it.addressOf(0), size.convert()) }
    return UIImage.imageWithData(data)
}

/** 图片字节解成锁屏上的图; 解不出来时 null */
internal fun ByteArray.toNowPlayingArtwork(): MPMediaItemArtwork? {
    val image = toUIImage() ?: return null
    return MPMediaItemArtwork(boundsSize = image.size, requestHandler = { _ -> image })
}
