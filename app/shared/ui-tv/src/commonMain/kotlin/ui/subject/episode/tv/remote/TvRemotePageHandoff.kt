/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import me.him188.ani.app.domain.tvremote.TvRemoteHandoff
import me.him188.ani.app.domain.tvremote.TvRemotePlayer
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel

/**
 * 播放页在场期间登记到 [TvRemoteHandoff]: 开着播放页切换了「播放到电视」时这一页按新模式重建, 新页从这里拿走旧页播到哪 (并停下旧页).
 * 遥控模式的播放页打开时, 电视退出了播放页的话把它拉回来 ([TvRemotePlayer.bringBackIfLeft]).
 */
@Composable
internal fun TvRemoteHandoffEffect(vm: EpisodeViewModel) {
    DisposableEffect(vm) {
        val page = TvRemoteHandoff.Page(vm.subjectId, vm.player) { vm.episodeSelectorState.current?.episodeId }
        TvRemoteHandoff.attach(page)
        onDispose { TvRemoteHandoff.detach(page) }
    }
    // 手机上打开 / 回到遥控模式的播放页 (动作面板的播放卡片、小窗展开回来): 电视退出了播放页的话把它拉回来.
    // 播放页开着时电视上按返回退出的不拉 (这一页不重新组合), 视频框写「电视已退出播放页」给按钮
    val player = vm.player as? TvRemotePlayer ?: return
    // 只在点开这一页时拉一次: 界面重建 (深浅色、分屏、进程被回收后恢复)、从别的页退回来都不是用户要播
    var broughtBack by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(player) {
        if (broughtBack) return@LaunchedEffect
        broughtBack = true
        player.bringBackIfLeft()
    }
}
