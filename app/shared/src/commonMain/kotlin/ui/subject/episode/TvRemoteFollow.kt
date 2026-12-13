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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNowPlaying
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

private val logger = logger("TvRemoteFollow")

/**
 * 保留会话与播放页跟着电视那边变 (docs/contributing/code/tv-remote.md), 两件事:
 *
 * 遥控模式下手机跟着电视换番, 同网页控制台「电视播什么就是什么」: 电视换到别的番
 * (电视上另点了一部、网页控制台上换的、自动连播到续作…) 时 TvRemoteExtension 报给播放器 ([me.him188.ani.app.domain.tvremote.TvRemotePlayer.tvMovedTo]),
 * 这里接着换:
 * - 手机正开着播放页: 退掉这一页、开电视在播的那一页 (返回时回到进播放页之前那一页);
 * - 不在播放页 (小窗、动作面板上的保留会话): 保留会话换成那一集 (同动作面板的「在后台准备」).
 * 电视本来就在播那一集, 新的一页 / 会话不会再叫它. 同一部番里换集播放页自己就地跟, 不走这里.
 *
 * 「播放到电视」开关或接的电视变了 (不管在哪儿拨的: 改的都是 [TvRemoteLink]): 退在后台的会话当场按新模式重建、进度交过去
 * ([RetainedPlaybackSessionHolder.followRemoteMode]); 播放页开着时那一页自己重建.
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
                        navigator.popBackStack()
                        navigator.navigateEpisodeDetails(subjectId, episodeId, force = true)
                    }

                    retained != null && retained.currentViewModel?.player === player -> {
                        logger.info { "Following the TV to subject $subjectId episode $episodeId: replacing the retained session" }
                        retained.startInBackground(subjectId, episodeId, context)
                    }
                }
            }
    }
    LaunchedEffect(navigator) {
        val link = GlobalKoin.getOrNull<TvRemoteLink>() ?: return@LaunchedEffect
        // 此刻接哪台 (控制台地址, null = 在手机上播): 开关、换电视、断开都会变它
        link.target.map { it?.takeIf { t -> t.enabled }?.root }.distinctUntilChanged().collect { root ->
            currentHolder?.followRemoteMode(toTv = root != null, context)
        }
    }
}
