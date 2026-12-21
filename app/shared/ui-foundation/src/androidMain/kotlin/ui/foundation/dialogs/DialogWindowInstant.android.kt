/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.dialogs

import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

@Composable
actual fun DialogWindowInstant() {
    val view = LocalView.current
    // 同 DialogWindowDimAmount: 沿视图链往上找弹窗窗口, 找不到就保持系统默认
    val window = remember(view) {
        var node: View? = view
        while (node != null) {
            (node as? DialogWindowProvider)?.let { return@remember it.window }
            node = node.parent as? View
        }
        null
    }
    // 第一次组合在窗口第一次画出来之前, 这时去掉的动画进场就不放
    SideEffect {
        window ?: return@SideEffect
        window.setWindowAnimations(0)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }
}
