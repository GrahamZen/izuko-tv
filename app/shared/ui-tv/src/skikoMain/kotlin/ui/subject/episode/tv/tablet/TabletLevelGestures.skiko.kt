/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

// 设回调之前的值 (iOS 的 UIScreen.brightness 是整块屏幕的亮度; 电脑版没有调亮度的手势)
internal actual fun tabletBrightnessRestoreLevel(before: Float): Float = before
