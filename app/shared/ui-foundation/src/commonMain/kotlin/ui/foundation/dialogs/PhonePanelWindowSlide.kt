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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties

/**
 * 手机底部面板 (AniPhoneBottomPanel) 所在弹窗窗口的进出, 在 [androidx.compose.ui.window.Dialog] 的内容里调用:
 * 安卓上把窗口动画换成从底下滑入、往下滑出 (系统输入法窗口那一套), 谁关的 (点外面、返回键、调用方自己收起) 都一样, 返回 true;
 * 别的平台窗口没有可换的动画 (弹窗属性里关掉了自带的缩放淡入淡出, 见 [phonePanelDialogProperties]), 返回 false, 由面板自己滑.
 */
@Composable
expect fun phonePanelWindowSlides(): Boolean

/**
 * 手机底部面板的弹窗属性: 满宽; iOS / 桌面不用自带的转场 (从中间缩放淡入淡出) 与遮罩, 面板自己滑、自己画遮罩 (安卓上这两项不起作用,
 * 窗口动画见 [phonePanelWindowSlides], 遮罩是窗口的压暗). 弹窗铺满整屏 (iOS 不只安全区以内, 安卓铺到系统导航条底下): 不然面板底边停在
 * 主屏指示条 / 导航条上面, 下面那一条露出页面; 面板里自己给指示条 / 导航条让位.
 */
fun phonePanelDialogProperties(dismissOnClickOutside: Boolean = true): DialogProperties = PlatformDialogProperties(
    dismissOnClickOutside = dismissOnClickOutside,
    usePlatformDefaultWidth = false,
    decorFitsSystemWindows = false,
    usePlatformInsets = false,
    scrimColor = Color.Transparent,
    animateTransition = false,
)
