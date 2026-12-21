/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import android.content.Context
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/**
 * 安卓手机: 手机的物理方向 (方向传感器, 界面锁着方向时也照报, 换算见 [tabletTiltOfDegrees]); 平放、倒拿、斜着时保持上一个。
 * 系统关着自动旋转时不跟 (同 iPhone 的竖屏锁定)。平板 (最短边 600dp 起) 上 null: 界面本来就跟着转。
 */
@Composable
internal actual fun rememberTabletDeviceTilt(): State<TabletTilt?>? {
    if (LocalConfiguration.current.smallestScreenWidthDp >= 600) return null
    val context = LocalContext.current
    val tilt: MutableState<TabletTilt?> = remember { mutableStateOf(null) }
    DisposableEffect(context) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                val now = tabletTiltOfDegrees(degrees) ?: return
                // 传感器一秒报好几次: 方向变了才去读系统设置
                if (now == tilt.value || !autoRotateOn(context)) return
                tilt.value = now
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }
    return tilt
}

private fun autoRotateOn(context: Context): Boolean =
    Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
