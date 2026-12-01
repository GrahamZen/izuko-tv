/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos

/** 桌面 / iOS 的弹窗没有窗口动画可关: 换进来的画过一帧就算画出来了 */
@Composable
internal actual fun DialogWindowSwitchTransition(role: DialogSwitchRole) {
    if (role is DialogSwitchRole.Entering) {
        LaunchedEffect(role) {
            withFrameNanos {}
            role.handoff.hideLeaving?.invoke()
            role.onShown()
        }
    }
}
