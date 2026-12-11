/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State

/** 安卓上不跟着转手机进出全屏 (界面方向由系统按设置转, 全屏另由 TabletLandscapeLock 锁横屏)。 */
@Composable
internal actual fun rememberTabletDeviceTilt(): State<TabletTilt?>? = null
