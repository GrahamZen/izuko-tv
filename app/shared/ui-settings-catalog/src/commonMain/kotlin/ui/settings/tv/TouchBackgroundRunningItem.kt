/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import kotlinx.coroutines.flow.emptyFlow
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.app.ui.foundation.lan.TvRemoteSettingsBridge
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_tablet_background_running
import me.him188.ani.app.ui.lang.settings_tablet_background_running_description
import me.him188.ani.app.ui.lang.settings_tablet_background_running_description_phone
import me.him188.ani.app.ui.lang.settings_tablet_background_running_restricted

/**
 * 设置「后台运行」(接在「系统通知」后面, 只有平板模式列: 登记了 [TvRemoteSettingsBridge.backgroundRunning] 才有值): 同网页设置的「后台保持连接」,
 * 开着时退出应用后进程留着 (系统通知、Web 控制台照常). 打开时系统还限制着应用在后台运行, 就打开系统里这个应用的设置页, 提示去放开.
 */
internal fun TvSettingsItemsBuilder.backgroundRunningItem() {
    val running = TvSettingKey.Live("backgroundRunning") { _ -> TvRemoteSettingsBridge.backgroundRunning?.enabled ?: emptyFlow() }
    toggleOf(
        listOf(running), Lang.settings_tablet_background_running,
        // 手机的订阅只提醒 (系统闹钟, 不靠进程留着), 说明另写
        description = { tvText(if (isPhoneDevice()) Lang.settings_tablet_background_running_description_phone else Lang.settings_tablet_background_running_description) },
        read = { it[running] ?: false },
        write = { on ->
            listOf(
                TvSettingsEdit.Run { env ->
                    val switch = TvRemoteSettingsBridge.backgroundRunning ?: return@Run
                    switch.set(on)
                    if (on && switch.restricted()) {
                        switch.openSystemSettings()
                        env.toast(getStringOffMain(Lang.settings_tablet_background_running_restricted))
                    }
                },
            )
        },
    )
}
