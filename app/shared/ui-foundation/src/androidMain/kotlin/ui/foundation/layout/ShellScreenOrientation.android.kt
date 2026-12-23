/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.layout

import android.content.pm.ActivityInfo

/**
 * 没在全屏播放时 Activity 该请求的屏幕方向. 手机锁成竖屏 (见 `PhonePortraitLock`), 其余设备不指定.
 * 主界面出现时会调一次「退出全屏」([setRequestFullScreen]), 照这里的值还原, 才不会把手机的竖屏锁清掉.
 */
object ShellScreenOrientation {
    @Volatile
    var idle: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
}
