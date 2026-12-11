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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIDevice
import platform.UIKit.UIDeviceOrientation
import platform.UIKit.UIDeviceOrientationDidChangeNotification
import platform.UIKit.UIUserInterfaceIdiomPhone

/**
 * iPhone: 手机的物理方向 (界面锁着竖屏时也照报), 只认竖着与左右横着; 平放、倒扣、倒拿时保持上一个 (不然手机往桌上一放就退出全屏)。
 * 控制中心开着竖屏锁定时系统不报变化。iPad 上 null (界面本来就跟着转)。
 */
@Composable
internal actual fun rememberTabletDeviceTilt(): State<TabletTilt?>? {
    if (UIDevice.currentDevice.userInterfaceIdiom != UIUserInterfaceIdiomPhone) return null
    val tilt: MutableState<TabletTilt?> = remember { mutableStateOf(currentTilt()) }
    DisposableEffect(Unit) {
        UIDevice.currentDevice.beginGeneratingDeviceOrientationNotifications()
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIDeviceOrientationDidChangeNotification,
            `object` = null,
            queue = null,
        ) { _ ->
            currentTilt()?.let { tilt.value = it }
        }
        onDispose {
            NSNotificationCenter.defaultCenter.removeObserver(observer)
            UIDevice.currentDevice.endGeneratingDeviceOrientationNotifications()
        }
    }
    return tilt
}

private fun currentTilt(): TabletTilt? = when (UIDevice.currentDevice.orientation) {
    UIDeviceOrientation.UIDeviceOrientationPortrait -> TabletTilt.PORTRAIT
    UIDeviceOrientation.UIDeviceOrientationLandscapeLeft,
    UIDeviceOrientation.UIDeviceOrientationLandscapeRight -> TabletTilt.LANDSCAPE

    else -> null
}
