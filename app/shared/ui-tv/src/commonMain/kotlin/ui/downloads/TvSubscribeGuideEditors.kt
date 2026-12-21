/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.SUBSCRIPTION_LATE_WAIT_HOURS
import me.him188.ani.app.domain.subscription.SubscriptionBindings
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.settings_subscribe_bind_subscribe
import me.him188.ani.app.ui.lang.settings_subscribe_bind_subscribe_desc
import me.him188.ani.app.ui.lang.settings_subscribe_bind_subscribe_desc_aired
import me.him188.ani.app.ui.lang.settings_subscribe_bind_unsubscribe
import me.him188.ani.app.ui.lang.settings_subscribe_bind_unsubscribe_desc
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_days
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_description
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_hours
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_pace
import me.him188.ani.app.ui.lang.settings_subscribe_late_wait_pace_description
import me.him188.ani.app.ui.settings.tv.subscribeBindableTypes
import me.him188.ani.app.ui.settings.tv.subscribeBindingLabel
import me.him188.ani.app.ui.settings.tv.subscribeLateWaitCategories
import me.him188.ani.app.ui.settings.tv.subscribeLateWaitCategoryLabel
import me.him188.ani.app.ui.settings.tv.subscribeLateWaitDefault
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/*
 * 引导里按钮开的、第 7 步就地改的两个弹窗 (产品设计 §15「引导」): 断更等待时间、收藏联动的一张清单. 都同设置里那一项: 改了当场存, 返回键关掉.
 * 外框是面板弹窗, 内容是原生的选项框 (同版本偏好弹窗).
 */

/** 断更等待时间一类可选的几档: 几个小时数, 最后是「按以往的更新速度」(null); 同设置里那一项 */
private val TV_GUIDE_LATE_WAIT_OPTIONS: List<Int?> = SUBSCRIPTION_LATE_WAIT_HOURS + null

/** 存着的 [stored] 选中哪一档: 不在几档里的选中 [category] 出厂那档 (同设置里的判法) */
internal fun tvGuideLateWaitSelected(category: SourceCategory, stored: Int?): Int? =
    if (stored in TV_GUIDE_LATE_WAIT_OPTIONS) stored else subscribeLateWaitDefault(category)

/** 一档的字: 整天的写「N 天」, 别的写「N 小时」, null 写「按以往的更新速度」 */
@Composable
internal fun tvGuideLateWaitLabel(hours: Int?): String = when {
    hours == null -> stringResource(Lang.settings_subscribe_late_wait_pace)
    hours >= 24 && hours % 24 == 0 -> pluralStringResource(Res.plurals.settings_subscribe_late_wait_days, hours / 24, hours / 24)
    else -> pluralStringResource(Res.plurals.settings_subscribe_late_wait_hours, hours, hours)
}

/** 「BT 1 天、网盘 1 天、在线 6 小时」(第 7 步那一行行尾) */
@Composable
internal fun tvGuideLateWaitSummary(settings: SubscriptionSettings): String =
    subscribeLateWaitCategories.map { category ->
        stringResource(subscribeLateWaitCategoryLabel(category)) + " " + tvGuideLateWaitLabel(tvGuideLateWaitSelected(category, settings.lateWait.of(category)))
    }.joinToString("、")

/**
 * 断更等待时间: BT、网盘、在线各一行, 一档一颗; 右边写聚焦那一档的意思 (「按以往的更新速度」写它怎么算). 按了当场存 ([TvSubscribeModel.setLateWait]).
 */
@Composable
internal fun TvSubscribeLateWaitDialog(model: TvSubscribeModel, onDismiss: () -> Unit) {
    val config by model.config.collectAsState()
    val settings = config ?: return
    val scope = rememberCoroutineScope()
    val description = stringResource(Lang.settings_subscribe_late_wait_description)
    val rows = subscribeLateWaitCategories.map { category ->
        val selected = tvGuideLateWaitSelected(category, settings.lateWait.of(category))
        val chips = TV_GUIDE_LATE_WAIT_OPTIONS.map { hours ->
            TvNativeChip(tvGuideLateWaitId(category, hours), tvGuideLateWaitLabel(hours), selected = hours == selected)
        }
        val pace = stringResource(
            Lang.settings_subscribe_late_wait_pace_description,
            tvGuideLateWaitLabel(subscribeLateWaitDefault(category)),
        )
        tvPrefsRow(
            "late-${category.name}", stringResource(subscribeLateWaitCategoryLabel(category)), chips,
            TvOptionInfo(text = if (selected == null) "$description\n$pace" else description),
        ).copy(scrollable = true)
    }
    val content = TvNativeOptionPanelContent(
        header = TvNativeDialogHeader(stringResource(Lang.settings_subscribe_late_wait), description),
        rows = rows,
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            for (category in subscribeLateWaitCategories) {
                for (hours in TV_GUIDE_LATE_WAIT_OPTIONS) {
                    if (tvGuideLateWaitId(category, hours) != id) continue
                    scope.launch { model.setLateWait(category, hours) }
                    return
                }
            }
        }
    }
    AniCenteredPanelDialog(onDismissRequest = onDismiss, title = null, maxWidth = TV_SUBSCRIBE_DIALOG_WIDE) {
        TvNativeOptionPanel(content, listener)
    }
}

private fun tvGuideLateWaitId(category: SourceCategory, hours: Int?): String = "late-${category.name}-${hours ?: "pace"}"

/** 联动清单 [subscribe] (提示订阅 / 提示取消订阅) 里能勾的状态: 另一张勾了的不列 (两张互斥, 同设置) */
internal fun tvGuideBindableTypes(bindings: SubscriptionBindings, subscribe: Boolean, local: Boolean): List<UnifiedCollectionType> {
    val other = if (subscribe) bindings.unsubscribeOn else bindings.subscribeOn
    return subscribeBindableTypes(local, subscribe).filter { it !in other }
}

/** 联动清单 [subscribe] 勾着的 */
internal fun tvGuideBound(bindings: SubscriptionBindings, subscribe: Boolean): Set<UnifiedCollectionType> =
    (if (subscribe) bindings.subscribeOn else bindings.unsubscribeOn).keys

/**
 * 收藏联动的一张清单 ([subscribe]: 提示订阅的收藏状态 / 提示取消订阅的收藏状态): 一行, 一个状态一颗, 可多选; 按了当场勾上或去掉
 * ([TvSubscribeModel.setBinding]). 右边写这一张的意思 (同设置里那一项的小字; 播出提醒时提示订阅那张写在这台设备上直接订阅).
 */
@Composable
internal fun TvSubscribeBindingDialog(model: TvSubscribeModel, subscribe: Boolean, onDismiss: () -> Unit) {
    val bindingsFlow = remember { model.bindings }
    val bindings by bindingsFlow.collectAsState(null)
    val current = bindings ?: return
    val scope = rememberCoroutineScope()
    val local = UserProfiles.current.isLocal
    val bound = tvGuideBound(current, subscribe)
    val title = stringResource(if (subscribe) Lang.settings_subscribe_bind_subscribe else Lang.settings_subscribe_bind_unsubscribe)
    val basic = model.rememberBasicSubscription()
    val description = stringResource(
        when {
            !subscribe -> Lang.settings_subscribe_bind_unsubscribe_desc
            basic -> Lang.settings_subscribe_bind_subscribe_desc_aired
            else -> Lang.settings_subscribe_bind_subscribe_desc
        },
    )
    val types = tvGuideBindableTypes(current, subscribe, local)
    val chips = types.map { type -> TvNativeChip(tvGuideBindingId(type), stringResource(subscribeBindingLabel(type)), selected = type in bound) }
    val content = TvNativeOptionPanelContent(
        header = TvNativeDialogHeader(title, description),
        rows = listOf(tvPrefsRow("bind", title, chips, TvOptionInfo(text = description))),
    )
    val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            val type = types.firstOrNull { tvGuideBindingId(it) == id } ?: return
            scope.launch { model.setBinding(type, subscribe, checked = type !in bound) }
        }
    }
    AniCenteredPanelDialog(onDismissRequest = onDismiss, title = null, maxWidth = TV_SUBSCRIBE_DIALOG_WIDE) {
        TvNativeOptionPanel(content, listener)
    }
}

private fun tvGuideBindingId(type: UnifiedCollectionType): String = "bind-${type.name}"
