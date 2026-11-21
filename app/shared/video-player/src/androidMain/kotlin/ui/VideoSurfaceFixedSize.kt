/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.ui

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import org.openani.mediamp.MediampPlayer

/**
 * 平板模式 ([LocalTvTouchInputEnabled]) 下视频层 (SurfaceView) 的画布固定成片源的分辨率: 视频区变大变小 (分栏 ⇄ 全屏) 只是把同一帧缩放过去.
 *
 * 不固定时画布跟着视频区的大小走, 视频区一换尺寸画布跟着换, 要等下一帧画上来才照新尺寸显示, 在那之前上一帧照原尺寸摆着、超出的裁掉.
 * 暂停时没有下一帧: 切全屏后画面只占左上角一块, 退出全屏只露出一截, 按播放才好. 画布尺寸不变就没有这一等, 系统按视频区缩放已有的那一帧.
 * 解码器本来就按片源的分辨率出帧, 固定成它不多一次缩放.
 *
 * 片源尺寸还不知道 (画质增强这类视频特效下 media3 不报) 或画面要转 90° 的不固定, 照旧跟着视频区. 电视上视频区不换尺寸, 不动.
 * [player] 是登记视频层用的那个 (见 [registerAndroidVideoSurface]), [exoPlayer] 是它里面实际出画面的.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun VideoSurfaceFixedSizeEffect(player: MediampPlayer, exoPlayer: ExoPlayer) {
    if (!LocalTvTouchInputEnabled.current) return
    DisposableEffect(player, exoPlayer) {
        val holder = player.findAndroidVideoSurface()?.holder ?: return@DisposableEffect onDispose {}
        fun apply() {
            val size = exoPlayer.videoSize
            val rotated = (exoPlayer.videoFormat?.rotationDegrees ?: 0) % 180 != 0
            if (size.width > 0 && size.height > 0 && !rotated) holder.setFixedSize(size.width, size.height) else holder.setSizeFromLayout()
        }

        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) = apply()
        }
        exoPlayer.addListener(listener)
        apply()
        onDispose {
            exoPlayer.removeListener(listener)
            holder.setSizeFromLayout()
        }
    }
}
