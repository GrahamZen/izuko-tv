/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.PermissionManager
import me.him188.ani.app.platform.SystemNotificationAuthorization
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_system_notifications
import me.him188.ani.app.ui.lang.settings_system_notifications_denied
import me.him188.ani.app.ui.lang.settings_system_notifications_denied_android
import me.him188.ani.app.ui.lang.settings_system_notifications_description
import me.him188.ani.app.ui.lang.settings_system_notifications_description_android
import me.him188.ani.app.ui.lang.settings_system_notifications_description_phone
import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isAndroid

/**
 * 设置「系统通知」(接在「有新通知时弹出提示」后面): 只有有系统通知的平台列 (Koin 里有 [SystemNotifier]: iPad 与平板模式的安卓).
 * 打开时向系统要权限: 系统不允许 (用户拒绝过) 时不打开 —— iPad 提示去系统设置里开; 安卓直接打开系统里这个应用的通知设置页, 再提示一句.
 * 说明也分平台: 退出应用后多久查一次, iPad 由系统定, 安卓要开着「后台保持连接」.
 */
internal fun TvSettingsItemsBuilder.systemNotificationsItem() {
    val theme = TvSettingKeys.theme
    val notifier = TvSettingKey.Platform("systemNotifier") { _ -> systemNotifier() }
    val android = currentPlatform().isAndroid()
    toggleOf(
        listOf(theme, notifier), Lang.settings_system_notifications,
        description = {
            tvText(
                when {
                    !android -> Lang.settings_system_notifications_description
                    isPhoneDevice() -> Lang.settings_system_notifications_description_phone
                    else -> Lang.settings_system_notifications_description_android
                },
            )
        },
        visible = { it[notifier] != null },
        read = { it[theme]?.systemNotifications ?: false },
        write = { on ->
            if (!on) {
                listOf(TvSettingsEdit.Update(theme) { it.copy(systemNotifications = false) })
            } else {
                listOf(
                    TvSettingsEdit.Run { env ->
                        val n = systemNotifier() ?: return@Run
                        val granted = when (n.authorization()) {
                            SystemNotificationAuthorization.Granted -> true
                            SystemNotificationAuthorization.NotDetermined -> n.requestAuthorization()
                            SystemNotificationAuthorization.Denied -> false
                        }
                        when {
                            granted -> env.repository.themeSettings.update { copy(systemNotifications = true) }
                            android -> {
                                runCatching { GlobalKoin.get<PermissionManager>().openSystemNotificationSettings(env.context) }
                                env.toast(getStringOffMain(Lang.settings_system_notifications_denied_android))
                            }

                            else -> env.toast(getStringOffMain(Lang.settings_system_notifications_denied))
                        }
                    },
                )
            }
        },
    )
}

private fun systemNotifier(): SystemNotifier? = runCatching { GlobalKoin.get<SystemNotifier>() }.getOrNull()
