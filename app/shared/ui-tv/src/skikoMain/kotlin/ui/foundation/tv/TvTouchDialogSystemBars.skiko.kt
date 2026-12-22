/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.runtime.Composable

/** iOS 与电脑版上对话框不是独立的系统窗口 (iPad 的状态栏跟着外壳, 电脑没有系统栏), 这里不用设. */
@Composable
internal actual fun TvTouchDialogSystemBars() {
}
