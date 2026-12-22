/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionStatus
import me.him188.ani.app.ui.foundation.playback.TvPlaybackStep
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * 遥控电视的会话缩成应用内小窗时, 视频那一块画这个: 封面压暗 (同系统媒体控件那张, 见 [TvRemotePlayer.nowPlayingArt]: 电视在播的那一集的
 * 剧照 / 横屏图, 同网页控制台的播放卡片), 正中写电视此刻的情况, 同动作面板上这张卡的那行状态
 * ([tvRemoteSessionStatusFlow] + [playbackSessionStatusText]): 在播这一集「正在电视上播放」; 刚让电视播、还在查源 / 缓冲时转圈写那一步;
 * 电视在播别的、退出了播放页、连不上照实写, 不转圈. 画面在电视上, 手机这边没有视频.
 * 小窗上的播放暂停、快退、展开照常作用在播放器上, 也就是发给电视 (见 TvRemotePlayer).
 */
@Composable
internal fun TvRemoteMiniVideo(vm: EpisodeViewModel, modifier: Modifier = Modifier) {
    val player = vm.player as? TvRemotePlayer
    val status by remember(player) { player?.let(::tvRemoteSessionStatusFlow) ?: emptyFlow() }.collectAsStateWithLifecycle(null)
    val playerState by vm.player.state.collectAsStateWithLifecycle()
    val art by remember(player) { player?.nowPlayingArt ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val image by produceState<ImageBitmap?>(null, art) {
        value = art?.let { bytes -> withContext(Dispatchers.Default) { runCatching { bytes.decodeToImageBitmap() }.getOrNull() } }
    }
    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        image?.let { bitmap ->
            Image(bitmap, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
        }
        Column(
            Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val s = status
            // 还没读到电视、电视在换过来 / 查源 / 缓冲: 转圈; 电视播起来以后中途缓冲也转
            val busy = s == null || s is PlaybackSessionStatus.Preparing || s == PlaybackSessionStatus.Buffering ||
                    (s is PlaybackSessionStatus.OnTv && (s.step == TvPlaybackStep.Starting || (s.step == TvPlaybackStep.Playing && playerState.isBuffering)))
            val text = s?.let { playbackSessionStatusText(it) }
            when {
                busy -> CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
                s is PlaybackSessionStatus.OnTv && (s.step == TvPlaybackStep.Unreachable || s.step == TvPlaybackStep.Outdated) ->
                    MiniIcon(Icons.Rounded.TvOff)

                text?.severity == PlaybackSessionStatusSeverity.Error -> MiniIcon(Icons.Rounded.ErrorOutline)
                else -> MiniIcon(Icons.Rounded.Tv)
            }
            if (text != null) {
                Text(
                    text.text,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MiniIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, Modifier.size(28.dp), tint = Color.White)
}
