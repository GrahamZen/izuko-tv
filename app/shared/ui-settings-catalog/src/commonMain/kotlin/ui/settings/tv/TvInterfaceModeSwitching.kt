/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.AppRestarter
import me.him188.ani.app.platform.basicSubscriptionsOnly
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_settings_interface_mode_confirm
import me.him188.ani.app.ui.lang.tv_settings_interface_mode_confirm_downloads
import me.him188.ani.app.ui.lang.tv_settings_rerun_onboarding_restart

/**
 * 换成电视 / 平板界面 ([tvMode]): 先问一次, 确认后换并重启应用. 手机的平板界面只有「播出提醒」, 电视界面里打开了自动下载的,
 * 切过去就关掉下载 (同在「订阅方式」里改成「播出提醒」), 问的时候一起写明.
 */
internal suspend fun switchInterfaceMode(env: TvSettingsEnv, tvMode: Boolean) {
    val subscriptions = if (!tvMode && basicSubscriptionsOnly) GlobalKoin.getOrNull<SubscriptionCommands>() else null
    val downloading = subscriptions?.autoDownloadingCount() ?: 0
    val confirm = TvSettingsConfirm(
        title = null,
        text = if (downloading == 0) tvText(Lang.tv_settings_interface_mode_confirm) else tvText(Lang.tv_settings_interface_mode_confirm_downloads, downloading),
        confirmLabel = tvText(Lang.tv_settings_rerun_onboarding_restart),
    )
    env.ask(confirm) {
        if (downloading > 0) subscriptions?.setAdvanced(false)
        env.deps.platform.interfaceMode?.setTvMode(env.context, tvMode)
        GlobalKoin.get<AppRestarter>().restart()
    }
}
