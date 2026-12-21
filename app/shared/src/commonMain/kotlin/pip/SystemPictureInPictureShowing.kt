/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.pip

import kotlinx.coroutines.flow.MutableStateFlow

/** 系统小窗正开着的控制器有几个 (开始 +1, 收起 -1). 只有 iOS 的控制器会记 (小窗只接走视频图层, 应用仍算退到后台); 安卓的小窗是应用窗口本身, 恒为 0. */
internal val systemPictureInPictureShowing = MutableStateFlow(0)
