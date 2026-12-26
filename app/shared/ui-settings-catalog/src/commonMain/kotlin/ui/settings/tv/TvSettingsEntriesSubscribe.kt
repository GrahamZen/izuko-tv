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
import me.him188.ani.app.domain.subscription.CollectionBindings
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.data.models.preference.TvPlayNextAction
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.SubscribeConfirmKind
import me.him188.ani.app.domain.subscription.SubscribeConfirms
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_subscribe_bind_none
import me.him188.ani.app.ui.lang.settings_subscribe_bind_subscribe
import me.him188.ani.app.ui.lang.settings_subscribe_bind_subscribe_desc
import me.him188.ani.app.ui.lang.settings_subscribe_bind_subscribe_desc_aired
import me.him188.ani.app.ui.lang.settings_subscribe_bind_uncollect
import me.him188.ani.app.ui.lang.settings_subscribe_bind_unsubscribe
import me.him188.ani.app.ui.lang.settings_subscribe_bind_unsubscribe_desc
import me.him188.ani.app.ui.lang.settings_subscribe_confirm
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_all
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_delete
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_delete_description
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_desc
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_none
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_restore
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_restore_description
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_unsubscribe
import me.him188.ani.app.ui.lang.settings_subscribe_confirm_unsubscribe_desc
import me.him188.ani.app.ui.lang.settings_subscribe_import
import me.him188.ani.app.ui.lang.settings_subscribe_import_description
import me.him188.ani.app.ui.lang.settings_subscribe_play_next_subscribe_desc
import me.him188.ani.app.ui.lang.settings_subscribe_prefs_description
import me.him188.ani.app.ui.lang.settings_theme_tv_play_next_action
import me.him188.ani.app.ui.lang.settings_theme_tv_play_next_action_description
import me.him188.ani.app.ui.lang.settings_theme_tv_play_next_action_doing
import me.him188.ani.app.ui.lang.settings_theme_tv_play_next_action_doing_description
import me.him188.ani.app.ui.lang.settings_theme_tv_play_next_action_subscribe
import me.him188.ani.app.ui.lang.subject_collection_doing
import me.him188.ani.app.ui.lang.subject_collection_done
import me.him188.ani.app.ui.lang.subject_collection_dropped
import me.him188.ani.app.ui.lang.subject_collection_on_hold
import me.him188.ani.app.ui.lang.subject_collection_wish
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_title
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.StringResource

/**
 * 左栏「订阅」这一类 (产品设计 §15「设置与引导」): 订阅的设置都在这里 (订阅一直开着, 没有总开关), 从上到下 —— 订阅方式 (播出提醒 / 跟踪版本, 见 TvSettingsEntriesSubscribeStyle.kt)、两类作品的默认设置
 * (未完结作品 / 已完结作品: 不下载 / 自动下载) 与新集通知时间 (见 TvSettingsEntriesSubscribeDownloads.kt)、
 * 收藏联动两张清单、主屏操作、操作前确认 (点进去一类一个开关)、版本偏好、断更等待时间 (点进去计时起点、BT、网盘、在线各一行)、当前版本断更时 (都见 TvSettingsEntriesSubscribeLateWait.kt)、
 * BT 下载停滞时限 (见 TvSettingsEntriesSubscribeBtStall.kt)、导入收藏. 「播出提醒」时只列订阅方式、收藏联动两张清单、主屏操作、操作前确认与导入收藏.
 */
internal fun TvSettingsItemsBuilder.subscriptionItems() {
    subscribeStyleItem()
    subscribeDefaultItems()
    subscribeBindingItems()
    subscribePlayNextItem()
    subscribeConfirmItem()
    subscribePrefsItem()
    subscribeLateWaitItem()
    subscribeLateActionItem()
    subscribeBtStallItem()
    subscribeImportItem()
}

/** 订阅的默认设置 (整机一份, 见 [SubscriptionReads.defaultsFlow]): 存在订阅设置里, 跟着它的流读. */
internal val subscribeDefaultsKey = TvSettingKey.Live<SubscribeDefaults>("subscribeDefaults") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.defaultsFlow ?: emptyFlow()
}

/** 改默认设置: 照存着的那份改 (见 [SubscriptionCommands.updateDefaults]) */
internal suspend fun updateSubscribeDefaults(transform: (SubscribeDefaults) -> SubscribeDefaults) =
    GlobalKoin.get<SubscriptionCommands>().updateDefaults(transform)

/** 「主屏操作」(整机一份, 见 [SubscriptionReads.playNextActionFlow]): 存在订阅设置里, 跟着它的流读. */
internal val subscribePlayNextKey = TvSettingKey.Live<TvPlayNextAction>("subscribePlayNext") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.playNextActionFlow ?: emptyFlow()
}

/**
 * 「主屏操作」: 在系统主屏「继续观看」里添加、移除作品时改收藏还是订阅 (整机一份, 见 [TvPlayNextAction]).
 * 有触摸屏的 (平板装了 TV 包) 没有电视主屏的「继续观看」, 不列.
 */
internal fun TvSettingsItemsBuilder.subscribePlayNextItem() {
    val key = subscribePlayNextKey
    choiceOf(
        listOf(key, TvSettingKeys.touchscreen), Lang.settings_theme_tv_play_next_action, Lang.settings_theme_tv_play_next_action_description,
        options = { TvPlayNextAction.entries },
        label = {
            tvText(
                when (it) {
                    TvPlayNextAction.Doing -> Lang.settings_theme_tv_play_next_action_doing
                    TvPlayNextAction.Subscribe -> Lang.settings_theme_tv_play_next_action_subscribe
                },
            )
        },
        optionDescription = {
            tvText(
                when (it) {
                    TvPlayNextAction.Doing -> Lang.settings_theme_tv_play_next_action_doing_description
                    TvPlayNextAction.Subscribe -> Lang.settings_subscribe_play_next_subscribe_desc
                },
            )
        },
        read = { values -> values[key] },
        write = { action -> listOf(TvSettingsEdit.Run { GlobalKoin.get<SubscriptionCommands>().setPlayNextAction(action) }) },
        visible = { values -> values.has(key) && values[TvSettingKeys.touchscreen] != true },
    )
}

/** 「操作前确认」(整机一份, 见 [SubscriptionReads.confirmsFlow]): 存在订阅设置里, 跟着它的流读. */
internal val subscribeConfirmsKey = TvSettingKey.Live<SubscribeConfirms>("subscribeConfirms") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.confirmsFlow ?: emptyFlow()
}

private fun confirmKindLabel(kind: SubscribeConfirmKind): StringResource = when (kind) {
    SubscribeConfirmKind.UNSUBSCRIBE -> Lang.settings_subscribe_confirm_unsubscribe
    SubscribeConfirmKind.DELETE -> Lang.settings_subscribe_confirm_delete
}

private fun confirmKindDescription(kind: SubscribeConfirmKind): StringResource = when (kind) {
    SubscribeConfirmKind.UNSUBSCRIBE -> Lang.settings_subscribe_confirm_unsubscribe_desc
    SubscribeConfirmKind.DELETE -> Lang.settings_subscribe_confirm_delete_description
}

/** 「操作前确认」那一行行尾写的: 各类都开着「已全部开启」, 都关着「已全部关闭」, 否则开着的几类 */
internal fun subscribeConfirmSummary(confirms: SubscribeConfirms): TvText {
    val enabled = confirms.enabled
    return when {
        enabled.size == SubscribeConfirmKind.entries.size -> tvText(Lang.settings_subscribe_confirm_all)
        enabled.isEmpty() -> tvText(Lang.settings_subscribe_confirm_none)
        else -> TvText.Join(enabled.map { tvText(confirmKindLabel(it)) }, "、")
    }
}

/**
 * 「操作前确认」: 行尾写现在哪几类先确认 ([subscribeConfirmSummary]), 点进去一类一个开关 (取消订阅 / 删除下载 / 订阅全部, 见 [SubscribeConfirmKind]),
 * 聚焦哪一个右边写它开着和关着各怎么办; 最后一行「全部开启」把关掉的都打开. 这两类确认上没有「不再询问」, 只在这里关.
 */
internal fun TvSettingsItemsBuilder.subscribeConfirmItem() {
    val key = subscribeConfirmsKey
    group(
        Lang.settings_subscribe_confirm,
        details = { tvText(Lang.settings_subscribe_confirm_desc) },
        visible = { values -> values.has(key) },
        value = { values -> values[key]?.let(::subscribeConfirmSummary) },
    ) {
        for (kind in SubscribeConfirmKind.entries) {
            toggleOf(
                listOf(key), confirmKindLabel(kind),
                description = { tvText(confirmKindDescription(kind)) },
                read = { values -> values[key]?.get(kind) != false },
                write = { on -> listOf(TvSettingsEdit.Run { GlobalKoin.get<SubscriptionCommands>().setConfirm(kind, on) }) },
            )
        }
        run(Lang.settings_subscribe_confirm_restore, Lang.settings_subscribe_confirm_restore_description, keys = listOf(key)) {
            GlobalKoin.get<SubscriptionCommands>().updateSettings { it.copy(confirms = SubscribeConfirms.All) }
        }
    }
}

/**
 * 「版本偏好」: 订阅的版本偏好弹窗 (整机一份; 盖在设置页上, 改了当场存), 里面另有「下载」那一组.
 */
internal fun TvSettingsItemsBuilder.subscribePrefsItem() {
    action(
        Lang.tv_subscribe_prefs_title,
        keys = listOf(TvSettingKeys.platform),
        details = { tvText(Lang.settings_subscribe_prefs_description) },
        visible = { subscriptionsAdvanced(it) && it[TvSettingKeys.platform]?.subscribePrefs != null },
    ) {
        listOf(
            TvSettingsEdit.Run { env ->
                val page = env.deps.platform.subscribePrefs ?: return@Run
                env.show(TvSettingsOverlay.Dialog { dismiss -> page(dismiss) })
            },
        )
    }
}

/** 「导入收藏」: 把收藏里已有的作品一次订上 (盖在设置页上的列表, 默认勾「提示订阅的收藏状态」里的; 订上的进待确认, 查到版本后在通知里确认). */
internal fun TvSettingsItemsBuilder.subscribeImportItem() {
    run(
        Lang.settings_subscribe_import, Lang.settings_subscribe_import_description,
        keys = listOf(TvSettingKeys.platform),
        visible = { it[TvSettingKeys.platform]?.subscribeImport != null },
    ) { env ->
        val page = env.deps.platform.subscribeImport ?: return@run
        env.show(TvSettingsOverlay.Dialog { dismiss -> page(dismiss) })
    }
}

/** 收藏联动 (整机一份, 见 [SubscriptionBindings]; 照当前用户档的收藏办): 存在订阅设置里, 跟着它的流读. */
internal val subscriptionBindingsKey = TvSettingKey.Live<SubscriptionBindings>("subscriptionBindings") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.bindingsFlow ?: emptyFlow()
}

/**
 * 一张联动清单里能勾的收藏状态, 按收藏菜单的先后: 提示订阅 ([subscribe]) 与提示取消订阅两张都有想看、在看、看过、搁置、抛弃;
 * 提示取消订阅那张本地档多一个「取消收藏」(Bangumi 上取消不了收藏). 提示订阅那张没有它: 取消了收藏的作品不在导入收藏里, 通知里订不了.
 */
fun subscribeBindableTypes(local: Boolean, subscribe: Boolean): List<UnifiedCollectionType> = buildList {
    addAll(listOf(UnifiedCollectionType.WISH, UnifiedCollectionType.DOING, UnifiedCollectionType.DONE, UnifiedCollectionType.ON_HOLD, UnifiedCollectionType.DROPPED))
    if (local && !subscribe) add(UnifiedCollectionType.NOT_COLLECTED)
}

/** 收藏状态在联动清单里的名字 */
fun subscribeBindingLabel(type: UnifiedCollectionType): StringResource = when (type) {
    UnifiedCollectionType.WISH -> Lang.subject_collection_wish
    UnifiedCollectionType.DOING -> Lang.subject_collection_doing
    UnifiedCollectionType.DONE -> Lang.subject_collection_done
    UnifiedCollectionType.ON_HOLD -> Lang.subject_collection_on_hold
    UnifiedCollectionType.DROPPED -> Lang.subject_collection_dropped
    UnifiedCollectionType.NOT_COLLECTED -> Lang.settings_subscribe_bind_uncollect
}

/**
 * 收藏联动: 两组 (提示订阅的收藏状态 / 提示取消订阅的收藏状态), 每组里一个状态一个开关, 可多选. 两组互斥: 一边勾上的状态另一边不列. 播出提醒、跟踪版本都列
 * (播出提醒里这台设备上改成提示订阅的状态直接订上, 小字跟着换).
 * 收藏改成勾上的状态时: 这台设备上改的当场接上 (跟踪版本弹订阅弹窗、播出提醒直接订上; 取消那一侧弹确认), 别处改的记进收藏通知, 订不订由用户在通知里定;
 * 只对勾上之后改的生效.
 */
internal fun TvSettingsItemsBuilder.subscribeBindingItems() {
    val key = subscriptionBindingsKey
    for (subscribe in listOf(true, false)) {
        val checked: (SubscriptionBindings) -> Map<UnifiedCollectionType, Long> = { if (subscribe) it.subscribeOn else it.unsubscribeOn }
        val other: (SubscriptionBindings) -> Map<UnifiedCollectionType, Long> = { if (subscribe) it.unsubscribeOn else it.subscribeOn }
        // 提示订阅那张: 播出提醒里这台设备上改的直接订上 (一按就订), 跟踪版本里打开订阅弹窗
        val description: (TvSettingsValues) -> StringResource = { values ->
            when {
                !subscribe -> Lang.settings_subscribe_bind_unsubscribe_desc
                values[subscribeStyleKey] == SubscribeStyle.AIRED -> Lang.settings_subscribe_bind_subscribe_desc_aired
                else -> Lang.settings_subscribe_bind_subscribe_desc
            }
        }
        group(
            if (subscribe) Lang.settings_subscribe_bind_subscribe else Lang.settings_subscribe_bind_unsubscribe,
            details = { values -> tvText(description(values)) },
            visible = { values -> values.has(key) },
            value = { values ->
                val types = values[key]?.let(checked)?.keys.orEmpty()
                val listed = subscribeBindableTypes(UserProfiles.current.isLocal, subscribe).filter { it in types }
                if (listed.isEmpty()) tvText(Lang.settings_subscribe_bind_none) else TvText.Join(listed.map { tvText(subscribeBindingLabel(it)) }, "、")
            },
        ) {
            for (type in subscribeBindableTypes(UserProfiles.current.isLocal, subscribe)) {
                toggleOf(
                    listOf(key), subscribeBindingLabel(type),
                    description = { values -> tvText(description(values)) },
                    visible = { values -> values[key]?.let { type !in other(it) } == true },
                    read = { values -> values[key]?.let { type in checked(it) } == true },
                    write = { on -> listOf(TvSettingsEdit.Run { GlobalKoin.get<CollectionBindings>().setBinding(type, subscribe, on) }) },
                )
            }
        }
    }
}
