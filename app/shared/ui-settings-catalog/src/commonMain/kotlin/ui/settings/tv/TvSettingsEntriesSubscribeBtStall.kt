/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import me.him188.ani.app.domain.subscription.SUBSCRIPTION_BT_STALL_HOURS
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall_description
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall_hours
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall_never
import me.him188.ani.app.ui.lang.settings_subscribe_bt_stall_never_description

/*
 * 设置「订阅」里的「BT 下载停滞时限」(整机一份, 见 [SubscriptionSettings.btStallHours]): 订阅下的 BT 多久没有进度判为下载失败, 几档小时数
 * ([SUBSCRIPTION_BT_STALL_HOURS]) 加「不限」(永不判). 只管订阅下的 BT 没进度; 拿不到种子信息、网盘与在线、手动下载的时限都不归它.
 * 电视、触屏的设置页照这一行画; Web 控制台的卡片读写同一份 (见 ui-tv RemoteSubscribeSettings).
 */

/** 「BT 下载停滞时限」的一档: [hours] 小时没有进度判为下载失败; null = 不限 */
@Immutable
internal data class SubscribeBtStall(val hours: Int?)

/** 此刻的「BT 下载停滞时限」: 跟着订阅设置的流读 */
internal val subscribeBtStallKey = TvSettingKey.Live<SubscribeBtStall>("subscribeBtStall") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.settingsFlow?.map { SubscribeBtStall(it.btStallHours) } ?: emptyFlow()
}

/** 列出来的几档: 领域层的几个小时数, 最后是「不限」 */
internal val subscribeBtStallOptions: List<SubscribeBtStall> = SUBSCRIPTION_BT_STALL_HOURS.map(::SubscribeBtStall) + SubscribeBtStall(null)

/** 存着的 [stored] 选中哪一档: 不在几档里的 (领域层照默认判) 选中默认那档 */
internal fun subscribeBtStallSelected(stored: SubscribeBtStall): SubscribeBtStall =
    stored.takeIf { it in subscribeBtStallOptions } ?: SubscribeBtStall(SubscriptionSettings().btStallHours)

/** 一档的字: 「N 小时」(分单复数) 或「不限」 */
internal fun subscribeBtStallLabel(option: SubscribeBtStall): TvText =
    option.hours?.let { tvPluralText(Res.plurals.settings_subscribe_bt_stall_hours, it, it) } ?: tvText(Lang.settings_subscribe_bt_stall_never)

/** 「BT 下载停滞时限」一行: 单选, 行尾写选着的那档, 「不限」下面一句说明; 改了当场存. 「播出提醒」时不列 */
internal fun TvSettingsItemsBuilder.subscribeBtStallItem() {
    val key = subscribeBtStallKey
    choiceOf(
        listOf(key), Lang.settings_subscribe_bt_stall,
        description = Lang.settings_subscribe_bt_stall_description,
        options = { subscribeBtStallOptions },
        label = ::subscribeBtStallLabel,
        optionDescription = { option -> if (option.hours == null) tvText(Lang.settings_subscribe_bt_stall_never_description) else null },
        read = { values -> values[key]?.let(::subscribeBtStallSelected) },
        write = { option -> listOf(TvSettingsEdit.Run { GlobalKoin.get<SubscriptionCommands>().updateSettings { it.copy(btStallHours = option.hours) } }) },
        visible = { values -> subscriptionsAdvanced(values) },
    )
}
