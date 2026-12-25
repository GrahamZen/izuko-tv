/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import me.him188.ani.app.ui.foundation.layout.ShellScreenOrientation

/**
 * 改 Activity 的屏幕方向 (锁成随重力转的横向); 没有哪一处要横屏了 (见 [LandscapeHolds]) 就回到平时该有的 ([ShellScreenOrientation.idle]).
 * 只改屏幕方向, 不碰保持亮屏 (上游的 setRequestFullScreen 退出时会清掉 FLAG_KEEP_SCREEN_ON, 分栏播放时屏幕就会按系统超时熄掉).
 */
@Composable
internal actual fun TabletLandscapeLock(locked: Boolean) {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity, locked) {
        if (!locked) return@DisposableEffect onDispose {}
        LandscapeHolds.app.acquire()
        activity.requestedOrientation = shellRequestedOrientation()
        onDispose {
            LandscapeHolds.app.release()
            activity.requestedOrientation = shellRequestedOrientation()
        }
    }
}

/** 此刻 Activity 该请求的方向: 有播放页在全屏就是横的, 否则照 [ShellScreenOrientation.idle]. */
internal fun shellRequestedOrientation(): Int =
    if (LandscapeHolds.app.held) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ShellScreenOrientation.idle

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
