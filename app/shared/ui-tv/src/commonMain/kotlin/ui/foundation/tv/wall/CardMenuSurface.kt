/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.runtime.Composable

/**
 * 此处的内容画在哪一层上 (iOS 上是那一层的 UIView): 主界面是一层, 弹窗都画在它上面另一层, 各层分别收触摸。
 * 长按菜单按层分开认卡 (见 [TvWallCardSystemMenu.Entry])。平台没有系统的长按菜单时为 null。
 */
@Composable
internal expect fun cardMenuSurface(): Any?
