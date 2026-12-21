/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect

/**
 * 写在弹层 (Popup) 的内容里: 这个弹层只接落在 [bounds] (窗口里的位置, px) 里的触摸, 别处照样落到底下的页面与底栏上.
 *
 * iOS 上要它: 弹层里有原生视图 (视频) 时, 每挪一下弹层, 原生视图就重新排一次, Compose 随之把弹层「接触摸的范围」重设成整个屏幕
 * (ComposeSceneMediator.updateLayout), 弹层外面就全都点不动、滑不动. 别的平台弹层本来就只有内容那么大, 什么也不做.
 */
@Composable
internal expect fun PopupTouchBounds(bounds: () -> Rect)
