/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import me.him188.ani.app.platform.Context

/** 这一端有基础订阅 (手机与 iPad 上的订阅入口、订阅页、到点的系统通知); 电脑版没有. */
internal expect val touchBasicSubscriptionsAvailable: Boolean

/** 这台设备只有基础订阅 (手机与 iPad, 设置里没有「订阅方式」); 安卓平板两种都有, 分屏成窄窗口时也是. */
internal expect val touchBasicSubscriptionsOnly: Boolean

/** 打开系统设置里这个应用的通知那一页 (通知关着时「去设置打开」). */
internal expect fun openAppNotificationSettings(context: Context)
