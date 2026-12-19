/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

// 原生面板只有订阅的弹窗用 (见 TvNativePanelHosts), 订阅界面只在安卓上: iOS 与电脑版走不到, 什么都不画.

@Composable
internal actual fun TvNativeConfirmPanel(content: TvNativeConfirmPanelContent, listener: TvNativeDialogListener, modifier: Modifier) {
}

@Composable
internal actual fun TvNativeDialogHeaderBar(header: TvNativeDialogHeader, modifier: Modifier) {
}

@Composable
internal actual fun TvNativeListPanel(
    content: TvNativeListPanelContent,
    listener: TvNativeDialogListener,
    modifier: Modifier,
    onStep: ((forward: Boolean, held: Boolean) -> Unit)?,
) {
}

@Composable
internal actual fun TvNativeOptionPanel(content: TvNativeOptionPanelContent, listener: TvNativeDialogListener, modifier: Modifier) {
}
