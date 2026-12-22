/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.layout

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import me.him188.ani.app.platform.isPhoneDevice

/**
 * 沉浸式外壳 (TV 形态) 里状态栏此刻显不显示: 安卓手机上一直显示, 只在播放页全屏时藏 (同 iPhone); 平板上恒藏 (背景是整屏大图).
 * 外壳、播放页与铺满全屏的对话框都照这里设, 三处才不会一个藏一个显.
 */
object PhoneStatusBar {
    /** 播放页正在全屏 (由平板 / 手机的播放页写, 离开时改回 false). */
    var playerFullScreen: Boolean by mutableStateOf(false)

    val visible: Boolean get() = isPhoneDevice() && !playerFullScreen
}
