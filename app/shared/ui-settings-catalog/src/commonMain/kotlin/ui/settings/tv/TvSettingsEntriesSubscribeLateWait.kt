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
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.SUBSCRIPTION_LATE_WAIT_HOURS
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_days
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_description
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_hours
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_pace
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_pace_description
import me.him188.ani.app.ui.lang.tv_source_group_drive
import me.him188.ani.app.ui.lang.tv_source_kind_bt
import me.him188.ani.app.ui.lang.tv_source_kind_web
import org.jetbrains.compose.resources.StringResource

/*
 * 设置「订阅」里的「断更等待时间」(产品设计 §15 S2、T10; 整机一份, 见 SubscriptionSettings.lateWait): 用的那一路过了播出时刻加这个时间还没有这一集,
 * 算断更 (J4). BT、网盘、在线各一档: 几个小时数 ([SUBSCRIPTION_LATE_WAIT_HOURS]) 或「按以往的更新速度」(null).
 * 电视、触屏的设置页照这一组画: 一行点进去, BT、网盘、在线各一行单选; Web 控制台的卡片读写同一份 (见 ui-tv RemoteSubscribeSettings).
 */

/** 「断更等待时间」里一类的一档: [hours] 小时; null = 按以往的更新速度 */
@Immutable
internal data class SubscribeLateWait(val hours: Int?)

/** 此刻的「断更等待时间」: 跟着订阅设置的流读 */
internal val subscribeLateWaitKey = TvSettingKey.Live<LateWaits>("subscribeLateWait") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.settingsFlow?.map { it.lateWait } ?: emptyFlow()
}

/** 「断更等待时间」里的几类, 照设置页的先后: BT、网盘、在线 */
val subscribeLateWaitCategories: List<SourceCategory> = listOf(SourceCategory.BT, SourceCategory.DRIVE, SourceCategory.WEB)

/** 一类列出来的几档: 领域层的几个小时数, 最后是「按以往的更新速度」 */
internal val subscribeLateWaitOptions: List<SubscribeLateWait> = SUBSCRIPTION_LATE_WAIT_HOURS.map(::SubscribeLateWait) + SubscribeLateWait(null)

/** [category] 那一类出厂的一档 (「按以往的更新速度」还不知道这一路多快时照它) */
fun subscribeLateWaitDefault(category: SourceCategory): Int = LateWaits().of(category) ?: SUBSCRIPTION_LATE_WAIT_HOURS.first()

/** 存着的 [stored] 选中哪一档: 不在几档里的 (领域层照出厂的判) 选中 [category] 出厂那档 */
internal fun subscribeLateWaitSelected(category: SourceCategory, stored: Int?): SubscribeLateWait =
    SubscribeLateWait(stored).takeIf { it in subscribeLateWaitOptions } ?: SubscribeLateWait(subscribeLateWaitDefault(category))

/** 一个时长的字: 整天的写「N 天」, 别的写「N 小时」(分单复数) */
internal fun subscribeLateWaitHoursText(hours: Int): TvText =
    if (hours >= 24 && hours % 24 == 0) {
        tvPluralText(Res.plurals.settings_subscribe_late_wait_days, hours / 24, hours / 24)
    } else {
        tvPluralText(Res.plurals.settings_subscribe_late_wait_hours, hours, hours)
    }

/** 一档的字: 时长 ([subscribeLateWaitHoursText]) 或「按以往的更新速度」 */
internal fun subscribeLateWaitLabel(option: SubscribeLateWait): TvText =
    option.hours?.let(::subscribeLateWaitHoursText) ?: tvText(Lang.settings_subscribe_late_wait_pace)

/** 一类的名字: BT / 网盘 / 在线 (同「数据源类型的先后」) */
fun subscribeLateWaitCategoryLabel(category: SourceCategory): StringResource = when (category) {
    SourceCategory.BT -> Lang.tv_source_kind_bt
    SourceCategory.DRIVE -> Lang.tv_source_group_drive
    SourceCategory.WEB -> Lang.tv_source_kind_web
}

/** 「断更等待时间」那一行行尾写的: 「BT 1 天、网盘 1 天、在线 6 小时」 */
internal fun subscribeLateWaitSummary(waits: LateWaits): TvText =
    TvText.Join(
        subscribeLateWaitCategories.map { category ->
            TvText.Join(listOf(tvText(subscribeLateWaitCategoryLabel(category)), subscribeLateWaitLabel(subscribeLateWaitSelected(category, waits.of(category)))), " ")
        },
        "、",
    )

/**
 * 「断更等待时间」: 行尾写三类各是哪一档 ([subscribeLateWaitSummary]), 点进去 BT、网盘、在线各一行单选 (行尾写选着的那档);
 * 「按以往的更新速度」下面一句说明 (还不知道时照那一类出厂的一档). 改了当场存; 「播出提醒」时不列.
 */
internal fun TvSettingsItemsBuilder.subscribeLateWaitItem() {
    val key = subscribeLateWaitKey
    group(
        Lang.settings_subscribe_late_wait,
        details = { tvText(Lang.settings_subscribe_late_wait_description) },
        visible = { values -> values.has(key) && subscriptionsAdvanced(values) },
        value = { values -> values[key]?.let(::subscribeLateWaitSummary) },
    ) {
        for (category in subscribeLateWaitCategories) {
            choiceOf(
                listOf(key), subscribeLateWaitCategoryLabel(category),
                description = Lang.settings_subscribe_late_wait_description,
                options = { subscribeLateWaitOptions },
                label = ::subscribeLateWaitLabel,
                optionDescription = { option ->
                    if (option.hours == null) {
                        tvText(Lang.settings_subscribe_late_wait_pace_description, subscribeLateWaitHoursText(subscribeLateWaitDefault(category)))
                    } else {
                        null
                    }
                },
                read = { values -> values[key]?.let { subscribeLateWaitSelected(category, it.of(category)) } },
                write = { option ->
                    listOf(TvSettingsEdit.Run { GlobalKoin.get<SubscriptionCommands>().updateSettings { it.copy(lateWait = it.lateWait.with(category, option.hours)) } })
                },
            )
        }
    }
}
