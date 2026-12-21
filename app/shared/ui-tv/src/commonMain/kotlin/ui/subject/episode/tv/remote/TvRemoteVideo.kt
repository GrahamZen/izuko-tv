/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.TvOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_remote_checking
import me.him188.ani.app.ui.lang.touch_phone_remote_on_tv
import me.him188.ani.app.ui.lang.touch_phone_remote_play_this
import me.him188.ani.app.ui.lang.touch_phone_remote_starting
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_idle
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_left
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_outdated
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_outdated_hint
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_other
import me.him188.ani.app.ui.lang.touch_phone_local_network_denied
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_hint
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import me.him188.ani.app.ui.main.LocalNetworkSettingsButton
import me.him188.ani.app.ui.main.rememberTouchPhoneTvFront
import me.him188.ani.app.ui.main.rememberTvAppState
import me.him188.ani.app.ui.main.tvAwayText
import me.him188.ani.app.ui.main.tvFrontButtonLabel
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletEpisodeStillPicture
import me.him188.ani.app.videoplayer.ui.gesture.LevelController
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.MediaStatus

/*
 * 遥控模式 (播放页的播放器是 TvRemotePlayer: 手机连着电视、开着「播放到电视」, 见 docs/contributing/code/tv-remote.md) 的视频框:
 * 不放本机的视频面, 铺这一集的剧照 ([tvRemoteVideoBackdrop]), 正中一句电视此刻的情况 ([tvRemoteVideoStatus]).
 * 其余 (进度条、播放暂停、倍速、选集、双击快进退、长按倍速) 照旧, 都发给电视.
 */

/** 视频面那一格: 遥控模式铺剧照并返回 true (调用方就不放本机的视频面), 否则什么也不画. */
@Composable
internal fun tvRemoteVideoBackdrop(vm: EpisodeViewModel, episodeId: Int, modifier: Modifier = Modifier): Boolean {
    if (vm.player !is TvRemotePlayer) return false
    Box(modifier.background(Color.Black)) {
        TabletEpisodeStillPicture(vm.subjectId, episodeId, Modifier.matchParentSize())
    }
    return true
}

/**
 * 加载提示那一格 (画面正中, 压在手势层上面, 按钮点得到): 遥控模式写电视此刻的情况并返回 true, 否则什么也不画.
 * - 连不上电视: 哪一台、怎么排查; 电视上的 Izuko 太旧 (没有遥控用的接口, 见 TvRemoteConsole.outdated): 让先更新电视;
 * - 电视上没在显示 Izuko (屏保 / 别的应用): 同网页控制台那一条, 给「打开 Izuko」;
 * - 电视在播这一集: 缓冲、准备中写电视给的那句 (如「准备中 · 已查完 9/14 个数据源」), 否则「正在电视上播放」;
 * - 手机刚让电视播这一集、电视还没换过来 (见 TvRemotePlayer.awaitingSwitch): 转圈等;
 * - 电视退出了播放页 (这一集留在电视的后台会话里) / 在播别的 / 没在播: 照实写, 给一颗「在电视上播放此集」(后台会话时电视把播放页打开接着放).
 * 电视没做成的操作 (Izuko 不在前台等) 弹一句电视给的原因. 控件在场时 ([hidden]) 不写 (压着进度条), 只弹提示.
 */
@Composable
internal fun tvRemoteVideoStatus(vm: EpisodeViewModel, episodeId: Int, hidden: Boolean, modifier: Modifier = Modifier): Boolean {
    val player = vm.player as? TvRemotePlayer ?: return false
    val toaster = LocalToaster.current
    LaunchedEffect(player) {
        player.rejections.collect { toaster.toast(it) }
    }
    if (!hidden) TvRemoteVideoStatus(player, vm.subjectId, episodeId, modifier)
    return true
}

@Composable
private fun TvRemoteVideoStatus(player: TvRemotePlayer, subjectId: Int, episodeId: Int, modifier: Modifier) {
    val snapshot by player.snapshot.collectAsState()
    val reachable by player.reachable.collectAsState()
    val outdated by player.console.outdated.collectAsState()
    val state by player.state.collectAsState()
    val scope = rememberCoroutineScope()
    // 手机刚让电视播这一集 (进这一集、按了「在电视上播放此集」)、电视还在换过来: 转圈等 (见 TvRemotePlayer.awaitingSwitch).
    // 电视报了新的状态、在播别的 (控制台上换了别的), 或手机没让它播过 (从小窗回到播放页): 照电视此刻的样子写
    val starting by remember(player) { player.awaitingSwitchFlow() }.collectAsState(player.awaitingSwitch(subjectId, episodeId))

    // 电视上 Izuko 在不在前台: 这个播放器接的就是连着的那台时才看 (换了电视、旧会话接的别的电视不算)
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val linkTarget by link.target.collectAsState()
    // 系统拦着连局域网 (iPhone「本地网络」权限被拒): 连不上时改说去设置里打开
    val localNetworkDenied by link.localNetworkDenied.collectAsState()
    val appState = rememberTvAppState()
    val away = appState?.takeIf { it.away && linkTarget?.root == player.console.root }
    val front = rememberTouchPhoneTvFront()
    front.Dialogs()
    val s = snapshot
    val thisEpisode = s != null && s.available && s.subjectId == subjectId && (s.episodeId == null || s.episodeId == episodeId)
    // 后台会话 (电视上按返回退出了播放页) 不算在播: 电视上看不到画面, 手机上按播放也会被电视按回暂停
    val onThisEpisode = thisEpisode && !s.background
    Column(
        modifier.padding(24.dp).widthIn(max = 360.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            reachable == false && localNetworkDenied -> {
                StatusIcon(Icons.Rounded.TvOff)
                StatusText(stringResource(Lang.touch_phone_local_network_denied))
                LocalNetworkSettingsButton()
            }

            reachable == false -> {
                StatusIcon(Icons.Rounded.TvOff)
                StatusText(stringResource(Lang.touch_phone_remote_unreachable_short, player.console.host))
                HintText(stringResource(Lang.touch_phone_remote_unreachable_hint))
            }

            outdated -> {
                StatusIcon(Icons.Rounded.TvOff)
                StatusText(stringResource(Lang.touch_phone_remote_tv_outdated))
                HintText(stringResource(Lang.touch_phone_remote_tv_outdated_hint))
            }

            s == null -> {
                Spinner()
                StatusText(stringResource(Lang.touch_phone_remote_checking, player.console.host))
            }

            // 电视上没在显示 Izuko (屏保 / 别的应用): 同网页控制台页顶那一条, 给「打开 Izuko」(三态见 TouchPhoneTvFront)
            away != null -> {
                StatusIcon(Icons.Rounded.TvOff)
                StatusText(tvAwayText(away))
                FilledTonalButton(onClick = { front.act(away) }) { Text(tvFrontButtonLabel(away)) }
            }

            onThisEpisode -> {
                // 电视还没播起来时给一句它在做什么 (查源、缓冲), 播起来就不给了
                val tvLine = listOfNotNull(s.sessionLabel, s.sessionText).filter { it.isNotBlank() }.joinToString(" · ")
                val busy = !state.isPlaying && (tvLine.isNotEmpty() || state.isBuffering || state.mediaStatus is MediaStatus.Opening)
                when {
                    // 电视那边出了问题 (加载失败等): 不转圈, 电视给的那句说下一步怎么办
                    busy && s.sessionKind == "error" -> StatusIcon(Icons.Rounded.ErrorOutline)
                    busy -> Spinner()
                    else -> StatusIcon(Icons.Rounded.Tv)
                }
                StatusText(if (busy && tvLine.isNotEmpty()) tvLine else stringResource(Lang.touch_phone_remote_on_tv))
            }

            starting -> {
                Spinner()
                StatusText(stringResource(Lang.touch_phone_remote_starting))
            }

            else -> {
                StatusIcon(Icons.Rounded.Tv)
                val title = s.title
                StatusText(
                    when {
                        thisEpisode -> stringResource(Lang.touch_phone_remote_tv_left)
                        s.available && !title.isNullOrBlank() -> stringResource(Lang.touch_phone_remote_tv_other, title)
                        else -> stringResource(Lang.touch_phone_remote_tv_idle)
                    },
                )
                FilledTonalButton(
                    onClick = { scope.launch { player.askToPlay(subjectId, episodeId) } },
                ) {
                    Text(stringResource(Lang.touch_phone_remote_play_this))
                }
            }
        }
    }
}

@Composable
private fun StatusIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, Modifier.size(40.dp), tint = Color.White)
}

@Composable
private fun Spinner() {
    CircularProgressIndicator(Modifier.size(36.dp), color = Color.White, strokeWidth = 3.dp)
}

@Composable
private fun StatusText(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = Color.White, textAlign = TextAlign.Center)
}

@Composable
private fun HintText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
}

/**
 * 遥控模式下画面右边上下滑调的音量 (见 TabletLevelGestures): 电视的音量 (按电视的档位, 见 TvRemotePlayer.setTvVolume);
 * 不是遥控模式时 null (调这台设备的媒体音量). 电视还没报音量时从一半起调.
 */
@Composable
internal fun rememberTvRemoteVolumeLevel(vm: EpisodeViewModel): LevelController? {
    val player = vm.player as? TvRemotePlayer ?: return null
    return remember(player) {
        object : LevelController {
            override val level: Float get() = player.tvVolume.value?.level ?: 0.5f
            override val range: ClosedRange<Float> get() = 0f..1f
            override val levelStep: Float get() = player.tvVolume.value?.step ?: (1f / 15)
            override fun setLevel(level: Float) = player.setTvVolume(level)
        }
    }
}
