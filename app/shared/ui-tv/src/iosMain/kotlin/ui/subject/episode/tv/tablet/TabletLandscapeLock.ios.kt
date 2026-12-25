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
import me.him188.ani.app.platform.SwiftBridge
import me.him188.ani.app.ui.foundation.layout.LocalPlatformWindow
import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPhone

/**
 * iPad 上不锁方向: 全屏照设备当前的方向铺. iPhone 上全屏转成横屏 (经 Swift 外壳锁成横向, 同上游手机版的全屏),
 * [locked] 变 false 或离开播放页时转回竖屏 (还有别的播放页在全屏就不转, 见 [LandscapeHolds]).
 */
@Composable
internal actual fun TabletLandscapeLock(locked: Boolean) {
    if (UIDevice.currentDevice.userInterfaceIdiom != UIUserInterfaceIdiomPhone) return
    val window = LocalPlatformWindow.current
    DisposableEffect(window, locked) {
        if (!locked) return@DisposableEffect onDispose {}
        if (LandscapeHolds.app.acquire()) SwiftBridge.setDeviceOrientation(window.uiViewController, fullscreen = true)
        onDispose { if (LandscapeHolds.app.release()) SwiftBridge.setDeviceOrientation(window.uiViewController, fullscreen = false) }
    }
}
