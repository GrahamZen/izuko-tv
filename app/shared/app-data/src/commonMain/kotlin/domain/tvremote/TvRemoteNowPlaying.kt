/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 此刻接着电视的那个播放器 (遥控模式的播放页, 包括退出播放页后留着的保留会话): 系统的媒体控件 (安卓的媒体通知与锁屏控件) 跟着它.
 * 新建的播放器顶替旧的; 关掉的只在它还是当前那个时清空.
 */
object TvRemoteNowPlaying {
    private val _player = MutableStateFlow<TvRemotePlayer?>(null)
    val player: StateFlow<TvRemotePlayer?> = _player.asStateFlow()

    internal fun opened(player: TvRemotePlayer) {
        _player.value = player
    }

    internal fun closed(player: TvRemotePlayer) {
        _player.update { if (it === player) null else it }
    }
}
