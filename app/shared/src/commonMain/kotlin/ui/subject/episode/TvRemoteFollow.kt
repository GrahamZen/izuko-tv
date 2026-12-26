/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.tvremote.TvRemoteHandoff
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNowPlaying
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.TvRemoteWatch
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.ui.foundation.playback.BackgroundStart
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_tv_close_failed
import me.him188.ani.app.ui.lang.touch_phone_tv_close_outdated
import me.him188.ani.app.ui.lang.touch_phone_tv_close_unreachable
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.stringResource

private val logger = logger("TvRemoteFollow")

/**
 * 保留会话与播放页跟着电视那边变 (docs/contributing/code/tv-remote.md), 三件事:
 *
 * 遥控模式下手机跟着电视换番, 同网页控制台「电视播什么就是什么」: 电视换到别的番
 * (电视上另点了一部、网页控制台上换的、自动连播到续作…) 时 TvRemoteExtension 报给播放器 ([me.him188.ani.app.domain.tvremote.TvRemotePlayer.tvMovedTo]),
 * 这里接着换:
 * - 手机正开着播放页: 退掉这一页、开电视在播的那一页 (返回时回到进播放页之前那一页);
 * - 不在播放页 (小窗、动作面板上的保留会话): 保留会话换成那一集 (同动作面板的「在后台准备」), 小窗弹没弹照旧.
 * 电视本来就在播那一集, 新的一页 / 会话不会再叫它. 同一部番里换集播放页自己就地跟, 不走这里.
 *
 * 「播放到电视」开关或接的电视变了 (不管在哪儿拨的: 改的都是 [TvRemoteLink]): 退在后台的会话按新模式重建、进度交过去, 只是跟着电视的在手机上结束,
 * 停着的在电视上已经有一集时改成跟着电视 ([RetainedPlaybackSessionHolder.followRemoteMode]); 播放页开着时那一页自己重建.
 *
 * 开着「播放到电视」时手机像开着网页控制台 (docs 的「常驻条与动作面板跟着电视」): 应用在前台而手机上没有接电视的播放器时一直读电视
 * ([TvRemoteWatch.watch]), 电视上有播放器就建一个跟着它的会话 ([BackgroundStart.Follow]), 常驻条、动作面板、锁屏照电视写;
 * 跟着电视的后台会话在电视上的播放器没了时一起结束 ([TvRemotePlayer.tvPlayerGone]), 回到「接下来播放」。播放页开着时那一页照旧, 等退出播放页再结束。
 * 手机上关掉了跟着电视的会话而电视没关掉时 ([TvRemoteWatch.closeFailures]) 提示一句。
 *
 * 连着电视、应用在前台时一直读电视上 Izuko 的样子 ([TvRemoteLink.appState]), 哪种布局都一样: 观看数据同步靠它看到电视上新记的。
 *
 * 挂在应用根部 (AniAppContent 一行).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun TvRemoteFollowEffect(navigator: AniNavigator, backStack: List<NavRoutes>, holder: RetainedPlaybackSessionHolder?) {
    val context = LocalContext.current
    val currentBackStack by rememberUpdatedState(backStack)
    val currentHolder by rememberUpdatedState(holder)
    LaunchedEffect(navigator) {
        TvRemoteNowPlaying.player
            .flatMapLatest { player -> player?.tvMovedTo?.filterNotNull()?.map { player to it } ?: emptyFlow() }
            .collect { (player, target) ->
                val (subjectId, episodeId) = target
                val retained = currentHolder
                when {
                    currentBackStack.lastOrNull() is NavRoutes.EpisodeDetail -> {
                        logger.info { "Following the TV to subject $subjectId episode $episodeId: replacing the player page" }
                        TvRemoteHandoff.followNext(subjectId)
                        navigator.popBackStack()
                        navigator.navigateEpisodeDetails(subjectId, episodeId, force = true)
                    }

                    retained != null && retained.currentViewModel?.player === player -> {
                        logger.info { "Following the TV to subject $subjectId episode $episodeId: replacing the retained session" }
                        TvRemoteHandoff.followNext(subjectId)
                        // 只是跟着电视的 (没弹小窗) 换过去还是只跟着
                        val quietly = retained.followingQuietly === retained.currentViewModel
                        retained.startInBackground(subjectId, episodeId, context, if (quietly) BackgroundStart.Follow else BackgroundStart.Prepare)
                    }
                }
            }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(navigator, lifecycle) {
        val link = GlobalKoin.getOrNull<TvRemoteLink>() ?: return@LaunchedEffect
        val enabledRoot = link.target.map { it?.takeIf { t -> t.enabled }?.root }
        val foreground = lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }
        val hasRemotePlayer = TvRemoteNowPlaying.player.map { it != null }
        // 要读电视的那台 (控制台地址): 开着「播放到电视」、应用在前台、手机上没有接电视的播放器 (有的话由它读)
        combine(enabledRoot, foreground, hasRemotePlayer) { root, front, has -> root.takeIf { front && !has } }
            .distinctUntilChanged()
            .collectLatest { root ->
                root ?: return@collectLatest
                val retained = currentHolder ?: return@collectLatest
                TvRemoteWatch.watch(link.console(root)) { subjectId, episodeId ->
                    // 开始跟哪一集 TvRemoteWatch 记过了, 这里只记没起来的
                    if (!retained.startInBackground(subjectId, episodeId, context, BackgroundStart.Follow)) {
                        logger.warn { "Could not start a session following subject $subjectId episode $episodeId" }
                    }
                }
            }
    }
    LaunchedEffect(navigator) {
        // 播放页开着时那一页照旧 (视频框上写电视上没有在播, 可以再叫电视播); 电视上没了以后才退出播放页的, 退出时再结束
        val onPlayerPage = snapshotFlow { currentBackStack.lastOrNull() is NavRoutes.EpisodeDetail }
        TvRemoteNowPlaying.player
            .flatMapLatest { player ->
                player?.let { p ->
                    combine(p.tvPlayerGone(), onPlayerPage) { gone, onPage -> gone && !onPage }
                        .distinctUntilChanged()
                        .filter { it }
                        .map { p }
                } ?: emptyFlow()
            }
            .collect { player ->
                val retained = currentHolder
                if (retained?.currentViewModel?.player === player) {
                    logger.info { "The player on the TV is gone: ending the background session that followed it" }
                    retained.closeOnPhone()
                }
            }
    }
    LaunchedEffect(navigator) {
        val link = GlobalKoin.getOrNull<TvRemoteLink>() ?: return@LaunchedEffect
        // 此刻接哪台 (控制台地址, null = 在手机上播): 开关、换电视、断开都会变它
        link.target.map { it?.takeIf { t -> t.enabled }?.root }.distinctUntilChanged().collectLatest { root ->
            currentHolder?.followRemoteMode(root?.let(link::console), context)
        }
    }
    LaunchedEffect(lifecycle) {
        val link = GlobalKoin.getOrNull<TvRemoteLink>() ?: return@LaunchedEffect
        // 连着电视、应用在前台时一直读电视上 Izuko 的样子 (不管「播放到电视」开没开): 观看数据同步靠它看到电视上新记的 (TvRemoteSync),
        // 手机、平板、iPad 哪种布局都一样; 退到后台就停
        lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }.distinctUntilChanged().collectLatest { front ->
            if (front) coroutineScope {
                launch { link.appState.collect() }
                // 配对过的别的电视也跟着同步
                GlobalKoin.getOrNull<TvRemoteSync>()?.followOthers()
            }
        }
    }
    val toaster = LocalToaster.current
    val closeFailed = stringResource(Lang.touch_phone_tv_close_failed)
    val closeOutdated = stringResource(Lang.touch_phone_tv_close_outdated)
    val closeUnreachable = stringResource(Lang.touch_phone_tv_close_unreachable)
    LaunchedEffect(toaster) {
        // 手机上关掉了跟着电视的会话, 电视却没关掉 (这一集随后照实跟回来): 说一声为什么
        TvRemoteWatch.closeFailures.collect { failure ->
            toaster.toast(
                when (failure) {
                    is TvRemoteWatch.CloseFailure.Refused -> failure.message.ifBlank { closeFailed }
                    TvRemoteWatch.CloseFailure.Outdated -> closeOutdated
                    TvRemoteWatch.CloseFailure.Unreachable -> closeUnreachable
                },
            )
        }
    }
}
