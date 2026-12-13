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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.NavRoutes
import kotlin.random.Random

/**
 * 播放页此刻接哪台电视: 开着「播放到电视」时是那台的控制台地址, 否则 null (在手机上播). 播放页的会话与 ViewModel 带上它:
 * 播放页开着时切换了「播放到电视」或换了一台电视, 这一页就按新的重建, 旧页的进度交给新页 (见 TvRemoteHandoff 与
 * docs/contributing/code/tv-remote.md「中途切换」).
 */
@Composable
fun rememberTvRemotePageMode(): String? {
    val link = remember { GlobalKoin.getOrNull<TvRemoteLink>() } ?: return null
    val target by link.target.collectAsState()
    return target?.takeIf { it.enabled }?.root
}

/**
 * 没开保留会话时播放页的 ViewModel (挂在导航条目上), 按此刻接哪台 ([mode], 见 [rememberTvRemotePageMode]) 取:
 * 每切换一次「播放到电视」或换一台电视就是新的一个 —— 同一页里切回之前接过的那台 (电视 A → 手机 → 电视 A) 不能拿回那时的,
 * 它的遥控播放器在交接时已经关掉 (见 TvRemoteHandoff); 转屏重建界面时还是同一个。
 * 播放器里换了集报给 [onEpisode] (同保留会话那一支, 切换时新的从这一集建)。
 */
@Composable
fun tvRemotePageViewModel(
    route: NavRoutes.EpisodeDetail,
    mode: String?,
    onEpisode: (episodeId: Int) -> Unit,
    initializer: CreationExtras.() -> EpisodeViewModel,
): EpisodeViewModel {
    val generation = rememberSaveable(mode) { Random.nextLong() }
    val vm = viewModel<EpisodeViewModel>(key = "$route$mode#$generation", initializer = initializer)
    val currentOnEpisode by rememberUpdatedState(onEpisode)
    LaunchedEffect(vm) {
        vm.pageState
            .mapNotNull { state -> state?.episodePresentation?.episodeId?.takeIf { it > 0 } }
            .distinctUntilChanged()
            .collect { currentOnEpisode(it) }
    }
    return vm
}
