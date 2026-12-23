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
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_subscribe_finished_description
import me.him188.ani.app.ui.lang.settings_subscribe_new_episode_notice_timing
import me.him188.ani.app.ui.lang.settings_subscribe_new_episode_notice_timing_description
import me.him188.ani.app.ui.lang.settings_subscribe_no_download_notice
import me.him188.ani.app.ui.lang.settings_subscribe_no_download_notice_description
import me.him188.ani.app.ui.lang.settings_subscribe_unfinished_description

/*
 * 订阅的下载在设置「订阅」这一类里的那一处: 两类作品的默认设置 (不下载 / 自动下载)、「新集通知时间」与「不下载作品的新集通知」. 「操作前确认」里的「删除下载」
 * 与版本偏好弹窗里「下载」那一组的说明在它们各自那一项里.
 */

/** 两类作品的默认设置 (订阅连载中的作品 / 订阅已完结的作品, [subscribeDefaultItem]), 后面接「新集通知时间」「不下载作品的新集通知」 */
internal fun TvSettingsItemsBuilder.subscribeDefaultItems() {
    subscribeDefaultItem(finished = false)
    subscribeDefaultItem(finished = true)
    subscribeNewEpisodeNoticeTimingItem()
    subscribeNoDownloadNoticeItem()
}

/**
 * 一类作品 ([finished]: 已完结 / 连载中) 的默认设置: 一行二选一 (不下载 / 自动下载, [subscribeDownloadModes]), 行尾写选着的那档, 各档下面写选了的后果.
 * 改了当场存, 只定之后订上的作品下载开关的初始值 (产品设计 O13), 已经订着的不变.
 */
private fun TvSettingsItemsBuilder.subscribeDefaultItem(finished: Boolean) {
    val key = subscribeDefaultsKey
    choiceOf(
        listOf(key), subscribeDefaultClassLabel(finished),
        description = if (finished) Lang.settings_subscribe_finished_description else Lang.settings_subscribe_unfinished_description,
        options = { subscribeDownloadModes },
        label = { tvText(subscribeDownloadModeLabel(it)) },
        optionDescription = { tvText(subscribeDownloadModeDescription(it)) },
        read = { values -> values[key]?.of(finished) },
        write = { mode -> listOf(TvSettingsEdit.Run { updateSubscribeDefaults { it.with(finished, mode) } }) },
        visible = { values -> values.has(key) && subscriptionsAdvanced(values) },
    )
}

/** 「新集通知时间」(整机一份, 见 [NewEpisodeNoticeTiming]): 跟着订阅设置的流读 */
internal val subscribeNewEpisodeNoticeTimingKey = TvSettingKey.Live<NewEpisodeNoticeTiming>("subscribeNewEpisodeNoticeTiming") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.settingsFlow?.map { it.newEpisodeNoticeTiming } ?: emptyFlow()
}

/**
 * 「新集通知时间」: 自动下载的作品出了新集, 下载完成后 (出厂) 还是开始下载时发新剧集通知 (产品设计 11.1); 一行二选一, 各档下面写后果.
 * 只管新剧集通知, 卡片与订阅详情照旧. 引导第 4 步同一份.
 */
private fun TvSettingsItemsBuilder.subscribeNewEpisodeNoticeTimingItem() {
    val key = subscribeNewEpisodeNoticeTimingKey
    choiceOf(
        listOf(key, subscribeStyleKey), Lang.settings_subscribe_new_episode_notice_timing,
        description = Lang.settings_subscribe_new_episode_notice_timing_description,
        options = { NewEpisodeNoticeTiming.entries },
        label = { tvText(subscribeNoticeTimingLabel(it)) },
        optionDescription = { tvText(subscribeNoticeTimingDescription(it)) },
        read = { values -> values[key] },
        write = { timing -> listOf(TvSettingsEdit.Run { GlobalKoin.get<SubscriptionCommands>().updateSettings { it.copy(newEpisodeNoticeTiming = timing) } }) },
        visible = { values -> subscriptionsAdvanced(values) },
    )
}

/** 「不下载作品的新集通知」(整机一份, 见 [NoDownloadNotice]): 跟着订阅设置的流读 */
internal val subscribeNoDownloadNoticeKey = TvSettingKey.Live<NoDownloadNotice>("subscribeNoDownloadNotice") {
    GlobalKoin.getOrNull<SubscriptionReads>()?.settingsFlow?.map { it.noDownloadNotice } ?: emptyFlow()
}

/**
 * 「不下载作品的新集通知」: 下载关着的作品找到资源后 (出厂) 还是播出后就发新剧集通知 (产品设计 11.1); 一行二选一, 各档下面写后果
 * (播出后: 不在后台查找资源, 通知时可能还不能播). 引导第 4 步「只在线播放」路线同一份.
 */
private fun TvSettingsItemsBuilder.subscribeNoDownloadNoticeItem() {
    val key = subscribeNoDownloadNoticeKey
    choiceOf(
        listOf(key, subscribeStyleKey), Lang.settings_subscribe_no_download_notice,
        description = Lang.settings_subscribe_no_download_notice_description,
        options = { NoDownloadNotice.entries },
        label = { tvText(subscribeNoDownloadNoticeLabel(it)) },
        optionDescription = { tvText(subscribeNoDownloadNoticeDescription(it)) },
        read = { values -> values[key] },
        write = { notice -> listOf(TvSettingsEdit.Run { GlobalKoin.get<SubscriptionCommands>().updateSettings { it.copy(noDownloadNotice = notice) } }) },
        visible = { values -> subscriptionsAdvanced(values) },
    )
}
