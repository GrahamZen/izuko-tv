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
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.basicSubscriptionsOnly
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_subscribe_style
import me.him188.ani.app.ui.lang.settings_subscribe_style_aired
import me.him188.ani.app.ui.lang.settings_subscribe_style_aired_confirm
import me.him188.ani.app.ui.lang.settings_subscribe_style_aired_confirm_action
import me.him188.ani.app.ui.lang.settings_subscribe_style_aired_description
import me.him188.ani.app.ui.lang.settings_subscribe_style_description
import me.him188.ani.app.ui.lang.settings_subscribe_style_tracked
import me.him188.ani.app.ui.lang.settings_subscribe_style_tracked_description

/**
 * 「订阅方式」的两档 (产品设计 4a): [AIRED]「播出提醒」= 基础订阅 (一按就订、每集播出就提醒、不查资源、不下载),
 * [TRACKED]「跟踪版本」= 高级订阅 (订阅时定版本与下载方式). 存的是 [SubscriptionSettings.advanced].
 */
internal enum class SubscribeStyle { AIRED, TRACKED }

/** 订阅方式 (整机一份, 照 [SubscriptionSettings.advancedOn]): 跟着订阅设置的流读. */
internal val subscribeStyleKey = TvSettingKey.Live<SubscribeStyle>("subscribeStyle") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.settingsFlow?.map { if (it.advancedOn) SubscribeStyle.TRACKED else SubscribeStyle.AIRED }
        ?: emptyFlow()
}

/** 这台设备只有「播出提醒」, 不列「订阅方式」 (产品设计 4a B0.1). 安卓手机切到电视模式时用电视那套订阅, 照列 */
internal val onlyAiredKey = TvSettingKey.Platform("onlyAired") { deps ->
    basicSubscriptionsOnly && deps.platform.interfaceMode?.isTvMode(deps.context) != true
}

/** 是「跟踪版本」: 只属于高级订阅的设置项只在这时列出 (产品设计 4a B0.8) */
internal fun subscriptionsAdvanced(values: TvSettingsValues): Boolean = values[subscribeStyleKey] == SubscribeStyle.TRACKED

/**
 * 「订阅方式」(产品设计 4a、15): 播出提醒 / 跟踪版本二选一, 各档下面一句写后果. 「播出提醒」时订阅这一类只列它、收藏联动两张清单、主屏操作、操作前确认与导入收藏.
 * 改成「播出提醒」时有打开了自动下载的订阅先确认 (按「改为播出提醒」这些订阅的下载一并关掉, 已下载的剧集留着); 改成「跟踪版本」时没走完过订阅引导的接上引导.
 */
internal fun TvSettingsItemsBuilder.subscribeStyleItem() {
    val key = subscribeStyleKey
    choiceOf(
        listOf(key, onlyAiredKey), Lang.settings_subscribe_style, Lang.settings_subscribe_style_description,
        options = { SubscribeStyle.entries },
        label = { style ->
            tvText(
                when (style) {
                    SubscribeStyle.AIRED -> Lang.settings_subscribe_style_aired
                    SubscribeStyle.TRACKED -> Lang.settings_subscribe_style_tracked
                },
            )
        },
        optionDescription = { style ->
            tvText(
                when (style) {
                    SubscribeStyle.AIRED -> Lang.settings_subscribe_style_aired_description
                    SubscribeStyle.TRACKED -> Lang.settings_subscribe_style_tracked_description
                },
            )
        },
        read = { values -> values[key] },
        write = { style -> listOf(TvSettingsEdit.Run { env -> switchSubscribeStyle(env, style) }) },
        visible = { values -> values.has(key) && values[onlyAiredKey] != true },
    )
}

private suspend fun switchSubscribeStyle(env: TvSettingsEnv, style: SubscribeStyle) {
    val commands = GlobalKoin.get<SubscriptionCommands>()
    if (style == SubscribeStyle.TRACKED) {
        if (commands.setAdvanced(true)) env.deps.platform.introAdvancedSubscription?.invoke()
        return
    }
    val downloading = commands.autoDownloadingCount()
    if (downloading == 0) {
        commands.setAdvanced(false)
        return
    }
    val confirm = TvSettingsConfirm(
        title = null,
        text = tvText(Lang.settings_subscribe_style_aired_confirm, downloading),
        confirmLabel = tvText(Lang.settings_subscribe_style_aired_confirm_action),
    )
    env.ask(confirm) { commands.setAdvanced(false) }
}
