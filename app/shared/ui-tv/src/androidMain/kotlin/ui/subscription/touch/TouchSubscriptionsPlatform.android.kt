/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.PermissionManager
import me.him188.ani.app.platform.isPhoneDevice

internal actual val touchBasicSubscriptionsAvailable: Boolean get() = true

internal actual val touchBasicSubscriptionsOnly: Boolean get() = isPhoneDevice()

internal actual fun openAppNotificationSettings(context: Context) {
    runCatching { GlobalKoin.get<PermissionManager>().openSystemNotificationSettings(context) }
}
