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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.setClipEntryText
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_build_info_copied
import org.jetbrains.compose.resources.stringResource

/** 电脑上没有系统的分享面板: 复制到剪贴板, 提示「已复制」. */
@Composable
internal actual fun rememberTouchPhoneShareText(): (text: String) -> Unit {
    val clipboard = LocalClipboard.current
    val toaster = LocalToaster.current
    val copied = stringResource(Lang.settings_build_info_copied)
    val scope = rememberCoroutineScope()
    return remember(clipboard, toaster, copied, scope) {
        { text ->
            scope.launch {
                clipboard.setClipEntryText(text)
                toaster.toast(copied)
            }
        }
    }
}
