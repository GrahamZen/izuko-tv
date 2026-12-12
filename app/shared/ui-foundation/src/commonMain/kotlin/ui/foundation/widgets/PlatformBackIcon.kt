/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.vector.ImageVector
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.utils.platform.isIos

/**
 * 「返回 / 上一层」按钮的图标按平台取: iOS 上是向左的尖角「‹」(同系统导航栏的返回), 其余平台用调用方给的 [other]
 * (各处原本的 Material 箭头). 只换字形, 按钮的大小、底与点按区照旧.
 */
@Composable
@ReadOnlyComposable
fun platformBackIcon(other: ImageVector): ImageVector =
    if (LocalPlatform.current.isIos()) Icons.Rounded.ArrowBackIosNew else other
