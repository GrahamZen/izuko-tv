/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.uikit.LocalUIViewController
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIViewController

/** 从最上面那一层 (菜单、面板之上) 弹出系统的分享面板 (手机上从底下升起, 不用指定锚点)。 */
@Composable
internal actual fun rememberTouchPhoneShareText(): (text: String) -> Unit {
    val host = LocalUIViewController.current
    return remember(host) {
        { text ->
            val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
            var top: UIViewController = host
            while (true) {
                top = top.presentedViewController ?: break
            }
            top.presentViewController(sheet, animated = true, completion = null)
        }
    }
}
