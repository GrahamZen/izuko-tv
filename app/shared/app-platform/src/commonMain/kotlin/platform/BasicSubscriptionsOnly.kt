/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isIos

/**
 * 这台设备只有基础订阅 (「播出提醒」): iPhone、iPad 与安卓手机, 照设备本身算 (见 [isPhoneDevice]). 安卓平板两种都有, 分屏成窄窗口时也是.
 * 安卓手机切到电视模式时用的是电视那套订阅, 两种都有, 由调用方另看.
 */
val basicSubscriptionsOnly: Boolean get() = currentPlatform().isIos() || isPhoneDevice()
