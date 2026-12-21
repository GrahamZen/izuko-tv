/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import me.him188.ani.app.platform.findActivity
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.app.ui.foundation.layout.ShellScreenOrientation

/**
 * 手机 (触屏, 最短边窄于 600dp) 上界面锁成竖屏, 同 iPhone: 横过来宽过 600dp, 会换成平板的排法, 高却只有三四百 dp.
 * 播放页全屏时由 [TabletLandscapeLock] 换成横屏, 退出全屏还原成这里锁的; 把手机横过来进全屏看的是传感器 (见 [rememberTabletDeviceTilt]), 锁着照样认.
 * 折叠屏展开后不窄了就不锁; 平板分屏分到的窄窗口也不锁 (见 [isPhoneDevice]). 挂在应用界面的根部, [touchInput] = 不是电视的界面.
 */
@Composable
fun PhonePortraitLock(touchInput: Boolean) {
    val activity = LocalContext.current.findActivity() ?: return
    val phone = touchInput && LocalConfiguration.current.smallestScreenWidthDp < 600 && isPhoneDevice()
    DisposableEffect(activity, phone) {
        if (!phone) return@DisposableEffect onDispose {}
        ShellScreenOrientation.idle = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        activity.requestedOrientation = ShellScreenOrientation.idle
        onDispose {
            ShellScreenOrientation.idle = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity.requestedOrientation = ShellScreenOrientation.idle
        }
    }
}
