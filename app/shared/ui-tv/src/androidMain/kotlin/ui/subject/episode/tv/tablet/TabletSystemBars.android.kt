/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import me.him188.ani.app.platform.LocalContext
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.app.ui.foundation.layout.LocalPlatformWindow
import me.him188.ani.app.ui.foundation.layout.PhoneStatusBar
import me.him188.ani.app.ui.foundation.layout.setSystemBarsVisible

/** 安卓平板上系统栏由沉浸式外壳管 (状态栏一直藏着), 不做事. 手机上状态栏只在全屏时藏, 导航栏在播放页里一直藏着. */
@Composable
internal actual fun TabletSystemBarsEffect(fullScreen: Boolean, controlsShown: () -> Boolean) {
    if (!isPhoneDevice()) return
    val context = LocalContext.current
    val window = LocalPlatformWindow.current
    DisposableEffect(context, window, fullScreen) {
        PhoneStatusBar.playerFullScreen = fullScreen
        context.setSystemBarsVisible(window, statusBar = PhoneStatusBar.visible, navigationBar = false)
        onDispose { PhoneStatusBar.playerFullScreen = false }
    }
}
