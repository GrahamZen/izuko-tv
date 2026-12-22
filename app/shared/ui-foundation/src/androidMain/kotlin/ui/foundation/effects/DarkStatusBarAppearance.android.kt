/*
 * Copyright (C) 2024 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.effects

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import me.him188.ani.app.platform.LocalContext

@Composable
actual fun DarkStatusBarAppearance() {
    val context = LocalContext.current
    // 转屏时 SystemBarColorEffect 会重设一遍, 跟着重设
    DisposableEffect(context, LocalConfiguration.current) {
        val window = (context as? Activity)?.window ?: return@DisposableEffect onDispose {}
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        // 换页时两页会同时在 (新页先来, 旧页后走): 记第一个来时的样子, 最后一个走了才还原
        if (holders++ == 0) appearanceBeforeHold = insetsController.isAppearanceLightStatusBars
        insetsController.isAppearanceLightStatusBars = false

        onDispose {
            if (--holders == 0) insetsController.isAppearanceLightStatusBars = appearanceBeforeHold
        }
    }
}

/** 此刻有几处要白图标 (只在主线程读写). */
private var holders = 0

private var appearanceBeforeHold = false
