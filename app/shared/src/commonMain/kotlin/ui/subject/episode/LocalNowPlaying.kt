/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 这台设备上的本机播放会话 (根上的 [RetainedPlaybackSessionHolder]: 播放页与退出播放页后保留着的那一个), 给系统的「正在播放」用
 * (iOS 的锁屏与控制中心, 见 application iosMain 的 IosLocalNowPlaying): 持有者建起来时登记, 销毁时撤掉。
 * 遥控电视的会话 (播放器是 TvRemotePlayer) 也在持有者里, 但那时系统控件跟着电视 (TvRemoteNowPlaying), 由用的一方自己排除。
 */
object LocalNowPlaying {
    private val _holder = MutableStateFlow<RetainedPlaybackSessionHolder?>(null)

    /** 此刻的会话持有者; 应用界面还没建起来或已销毁时为 null */
    val holder: StateFlow<RetainedPlaybackSessionHolder?> = _holder.asStateFlow()

    internal fun attach(holder: RetainedPlaybackSessionHolder) {
        _holder.value = holder
    }

    internal fun detach(holder: RetainedPlaybackSessionHolder) {
        _holder.update { if (it === holder) null else it }
    }
}
