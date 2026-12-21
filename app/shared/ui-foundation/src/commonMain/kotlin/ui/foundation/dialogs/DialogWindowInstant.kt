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

/**
 * 在 [androidx.compose.ui.window.Dialog] 的内容里调用: 弹窗窗口不用系统的进出动画与压暗, 内容自己画进出与遮罩 (如从常驻条长出来的动作面板).
 * 安卓上关掉窗口动画、去掉窗口的压暗; 别的平台窗口没有这两样 (弹窗属性里 scrimColor 透明、animateTransition 关掉即可), 什么也不做.
 */
@Composable
expect fun DialogWindowInstant()
