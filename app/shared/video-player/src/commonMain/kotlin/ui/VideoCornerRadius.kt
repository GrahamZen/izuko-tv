/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 外面把 [VideoPlayer] 裁成多大的圆角 (应用内小窗), 默认不裁.
 *
 * iOS 的视频是垫在 Compose 画布下面的原生视图, 画布上的裁剪只管画布自己: 底下是 Compose 画的页面时, 四个角被页面盖住, 看着是圆的;
 * 底下也是原生视图的页面 (全部订阅、网页控制台) 画布那里是透的, 视频方的四角就露出来. 所以原生视图照这个自己也裁一次.
 */
val LocalVideoCornerRadius = compositionLocalOf<Dp> { 0.dp }
