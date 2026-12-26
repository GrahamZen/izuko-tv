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
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.LateWaitFrom
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.SUBSCRIPTION_LATE_WAIT_HOURS
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.settings_subscribe_late_action
import me.him188.ani.app.ui.lang.settings_subscribe_late_action_description
import me.him188.ani.app.ui.lang.settings_subscribe_late_action_notify
import me.him188.ani.app.ui.lang.settings_subscribe_late_action_notify_description
import me.him188.ani.app.ui.lang.settings_subscribe_late_action_replace
import me.him188.ani.app.ui.lang.settings_subscribe_late_action_replace_description
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_after_aired
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_after_usual
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_days
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_description
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_from
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_from_aired
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_from_aired_description
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_from_usual
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_from_usual_description
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_hours
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_summary_aired
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_summary_usual
import me.him188.ani.app.ui.lang.tv_source_group_drive
import me.him188.ani.app.ui.lang.tv_source_kind_bt
import me.him188.ani.app.ui.lang.tv_source_kind_web
import org.jetbrains.compose.resources.StringResource

/*
 * 设置「订阅」里的「断更等待时间」(产品设计 §15 S2、T10; 整机一份, 见 SubscriptionSettings.lateWait): 用的那一路过了计时起点再加这个时间还没有这一集,
 * 算断更 (J4). 计时起点二选一 ([LateWaitFrom]); BT、网盘、在线各选一个小时数 ([SUBSCRIPTION_LATE_WAIT_HOURS]).
 * 电视、触屏的设置页照这一组画: 一行点进去, 计时起点、BT、网盘、在线各一行单选; Web 控制台不列.
 * 紧接着一行「当前版本断更时」(J5, 见 SubscriptionSettings.lateAction): 自动下载的作品为断更的那一集换其他版本, 还是只通知.
 */

/** 此刻的「断更等待时间」: 跟着订阅设置的流读 */
internal val subscribeLateWaitKey = TvSettingKey.Live<LateWaits>("subscribeLateWait") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.settingsFlow?.map { it.lateWait } ?: emptyFlow()
}

/** 「断更等待时间」里的几类, 照设置页的先后: BT、网盘、在线 */
val subscribeLateWaitCategories: List<SourceCategory> = listOf(SourceCategory.BT, SourceCategory.DRIVE, SourceCategory.WEB)

/** 一个时长的字: 整天的写「N 天」, 别的写「N 小时」(分单复数) */
internal fun subscribeLateWaitHoursText(hours: Int): TvText =
    if (hours >= 24 && hours % 24 == 0) {
        tvPluralText(Res.plurals.settings_subscribe_late_wait_days, hours / 24, hours / 24)
    } else {
        tvPluralText(Res.plurals.settings_subscribe_late_wait_hours, hours, hours)
    }

/** 一类的名字: BT / 网盘 / 在线 (同「数据源类型的先后」) */
fun subscribeLateWaitCategoryLabel(category: SourceCategory): StringResource = when (category) {
    SourceCategory.BT -> Lang.tv_source_kind_bt
    SourceCategory.DRIVE -> Lang.tv_source_group_drive
    SourceCategory.WEB -> Lang.tv_source_kind_web
}

/** 计时起点一档的名字: 平时的更新时间 / 播出时间 */
fun subscribeLateWaitFromLabel(from: LateWaitFrom): StringResource = when (from) {
    LateWaitFrom.USUAL -> Lang.settings_subscribe_late_wait_from_usual
    LateWaitFrom.AIRED -> Lang.settings_subscribe_late_wait_from_aired
}

/** 计时起点一档的说明: 从哪一刻算、对平时更新得晚的字幕组意味着什么 */
fun subscribeLateWaitFromDescription(from: LateWaitFrom): StringResource = when (from) {
    LateWaitFrom.USUAL -> Lang.settings_subscribe_late_wait_from_usual_description
    LateWaitFrom.AIRED -> Lang.settings_subscribe_late_wait_from_aired_description
}

/** 三类各等多久前面那半句 (「平时更新时间后 …」「播出后 …」), 参数是三类那一串 */
fun subscribeLateWaitSummaryFormat(from: LateWaitFrom): StringResource = when (from) {
    LateWaitFrom.USUAL -> Lang.settings_subscribe_late_wait_summary_usual
    LateWaitFrom.AIRED -> Lang.settings_subscribe_late_wait_summary_aired
}

/** 「断更等待时间」那一行行尾写的: 从哪算起 (「从平时更新时间起」「从播出时间起」). 三类各等多久在说明里 ([subscribeLateWaitDetails]), 行尾放不下 */
private fun subscribeLateWaitStartText(from: LateWaitFrom): TvText = tvText(
    when (from) {
        LateWaitFrom.USUAL -> Lang.settings_subscribe_late_wait_after_usual
        LateWaitFrom.AIRED -> Lang.settings_subscribe_late_wait_after_aired
    },
)

/** 「断更等待时间」的说明: 到了时间会怎样, 下面 BT、网盘、在线各等多久, 一类一行 */
private fun subscribeLateWaitDetails(waits: LateWaits?): TvText {
    val description = tvText(Lang.settings_subscribe_late_wait_description)
    if (waits == null) return description
    val categories = subscribeLateWaitCategories.map { category ->
        TvText.Join(listOf(tvText(subscribeLateWaitCategoryLabel(category)), subscribeLateWaitHoursText(waits.of(category))), " ")
    }
    return TvText.Join(listOf(description) + categories, "\n")
}

/**
 * 「断更等待时间」: 行尾写从哪算起, 说明里写三类各等多久 ([subscribeLateWaitDetails]), 点进去计时起点一行、BT、网盘、在线各一行单选 (行尾写选着的那档).
 * 改了当场存; 「播出提醒」时不列.
 */
internal fun TvSettingsItemsBuilder.subscribeLateWaitItem() {
    val key = subscribeLateWaitKey
    fun update(transform: (LateWaits) -> LateWaits) =
        listOf(TvSettingsEdit.Run { GlobalKoin.get<SubscriptionCommands>().updateSettings { it.copy(lateWait = transform(it.lateWait)) } })
    group(
        Lang.settings_subscribe_late_wait,
        details = { values -> subscribeLateWaitDetails(values[key]) },
        visible = { values -> values.has(key) && subscriptionsAdvanced(values) },
        value = { values -> values[key]?.let { subscribeLateWaitStartText(it.startsFrom) } },
    ) {
        choiceOf(
            listOf(key), Lang.settings_subscribe_late_wait_from,
            description = Lang.settings_subscribe_late_wait_description,
            options = { LateWaitFrom.entries },
            label = { tvText(subscribeLateWaitFromLabel(it)) },
            optionDescription = { tvText(subscribeLateWaitFromDescription(it)) },
            read = { values -> values[key]?.startsFrom },
            write = { from -> update { it.startingFrom(from) } },
        )
        for (category in subscribeLateWaitCategories) {
            choiceOf(
                listOf(key), subscribeLateWaitCategoryLabel(category),
                description = Lang.settings_subscribe_late_wait_description,
                options = { SUBSCRIPTION_LATE_WAIT_HOURS },
                label = ::subscribeLateWaitHoursText,
                read = { values -> values[key]?.of(category) },
                write = { hours -> update { it.with(category, hours) } },
            )
        }
    }
}

/** 此刻的「当前版本断更时」: 跟着订阅设置的流读 */
internal val subscribeLateActionKey = TvSettingKey.Live<LateAction>("subscribeLateAction") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.settingsFlow?.map { it.lateAction } ?: emptyFlow()
}

/** 「当前版本断更时」一档的名字: 为本集换其他版本 / 只通知 */
fun subscribeLateActionLabel(action: LateAction): StringResource = when (action) {
    LateAction.REPLACE -> Lang.settings_subscribe_late_action_replace
    LateAction.NOTIFY -> Lang.settings_subscribe_late_action_notify
}

/** 「当前版本断更时」一档的说明: 这一集怎么办、之后的集怎么办 */
fun subscribeLateActionDescription(action: LateAction): StringResource = when (action) {
    LateAction.REPLACE -> Lang.settings_subscribe_late_action_replace_description
    LateAction.NOTIFY -> Lang.settings_subscribe_late_action_notify_description
}

/** 「当前版本断更时」: 一行二选一, 各档下面写后果; 只管自动下载的作品. 改了当场存; 「播出提醒」时不列 */
internal fun TvSettingsItemsBuilder.subscribeLateActionItem() {
    val key = subscribeLateActionKey
    choiceOf(
        listOf(key), Lang.settings_subscribe_late_action,
        description = Lang.settings_subscribe_late_action_description,
        options = { LateAction.entries },
        label = { tvText(subscribeLateActionLabel(it)) },
        optionDescription = { tvText(subscribeLateActionDescription(it)) },
        read = { values -> values[key] },
        write = { action -> listOf(TvSettingsEdit.Run { GlobalKoin.get<SubscriptionCommands>().updateSettings { it.copy(lateAction = action) } }) },
        visible = { values -> values.has(key) && subscriptionsAdvanced(values) },
    )
}
