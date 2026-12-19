/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.domain.subscription.DownloadMode
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_subscribe_finished
import me.him188.ani.app.ui.lang.settings_subscribe_mode_auto
import me.him188.ani.app.ui.lang.settings_subscribe_mode_auto_desc
import me.him188.ani.app.ui.lang.settings_subscribe_mode_off
import me.him188.ani.app.ui.lang.settings_subscribe_mode_off_desc
import me.him188.ani.app.ui.lang.settings_subscribe_new_episode_notice_downloaded
import me.him188.ani.app.ui.lang.settings_subscribe_new_episode_notice_downloaded_desc
import me.him188.ani.app.ui.lang.settings_subscribe_new_episode_notice_started
import me.him188.ani.app.ui.lang.settings_subscribe_new_episode_notice_started_desc
import me.him188.ani.app.ui.lang.settings_subscribe_no_download_notice_aired
import me.him188.ani.app.ui.lang.settings_subscribe_no_download_notice_aired_desc
import me.him188.ani.app.ui.lang.settings_subscribe_no_download_notice_found
import me.him188.ani.app.ui.lang.settings_subscribe_no_download_notice_found_desc
import me.him188.ani.app.ui.lang.settings_subscribe_unfinished
import org.jetbrains.compose.resources.StringResource

/*
 * 订阅的默认设置 (产品设计 §15「设置与引导」, T9) 各项各档的字: 电视的设置列表、引导、Web 控制台共用, 各自照自己的取字方式拼,
 * 几处写出来的一样.
 */

/** 一类作品默认设置二选一的先后: 不下载 / 自动下载 */
val subscribeDownloadModes: List<DownloadMode> = listOf(DownloadMode.OFF, DownloadMode.AUTO)

/** 一档的字: 不下载 / 自动下载 */
fun subscribeDownloadModeLabel(mode: DownloadMode): StringResource = when (mode) {
    DownloadMode.OFF -> Lang.settings_subscribe_mode_off
    DownloadMode.AUTO -> Lang.settings_subscribe_mode_auto
}

/** 那一档下面的小字: 选了以后下的是谁挑的版本 (自动下载: 照偏好自动挑、挑好直接下; 不下载: 只通知, 可以在通知里自己挑版本再开下载) */
fun subscribeDownloadModeDescription(mode: DownloadMode): StringResource = when (mode) {
    DownloadMode.OFF -> Lang.settings_subscribe_mode_off_desc
    DownloadMode.AUTO -> Lang.settings_subscribe_mode_auto_desc
}

/** 「新集通知时间」一档的字: 下载完成后 / 开始下载时 (设置页、控制台、引导共用) */
fun subscribeNoticeTimingLabel(timing: NewEpisodeNoticeTiming): StringResource = when (timing) {
    NewEpisodeNoticeTiming.DOWNLOADED -> Lang.settings_subscribe_new_episode_notice_downloaded
    NewEpisodeNoticeTiming.DOWNLOAD_STARTED -> Lang.settings_subscribe_new_episode_notice_started
}

/** 那一档下面的小字 (开始下载时: 提前收到, 播放可能要等缓冲) */
fun subscribeNoticeTimingDescription(timing: NewEpisodeNoticeTiming): StringResource = when (timing) {
    NewEpisodeNoticeTiming.DOWNLOADED -> Lang.settings_subscribe_new_episode_notice_downloaded_desc
    NewEpisodeNoticeTiming.DOWNLOAD_STARTED -> Lang.settings_subscribe_new_episode_notice_started_desc
}

/** 「不下载作品的新集通知」一档的字: 找到资源后 / 播出后 (设置页、控制台、引导共用) */
fun subscribeNoDownloadNoticeLabel(notice: NoDownloadNotice): StringResource = when (notice) {
    NoDownloadNotice.FOUND -> Lang.settings_subscribe_no_download_notice_found
    NoDownloadNotice.AIRED -> Lang.settings_subscribe_no_download_notice_aired
}

/** 那一档下面的小字 (播出后: 不在后台查找资源, 通知时可能还不能播) */
fun subscribeNoDownloadNoticeDescription(notice: NoDownloadNotice): StringResource = when (notice) {
    NoDownloadNotice.FOUND -> Lang.settings_subscribe_no_download_notice_found_desc
    NoDownloadNotice.AIRED -> Lang.settings_subscribe_no_download_notice_aired_desc
}

/** 一类作品的名字: 订阅连载中的作品 / 订阅已完结的作品 ([finished]) */
fun subscribeDefaultClassLabel(finished: Boolean): StringResource =
    if (finished) Lang.settings_subscribe_finished else Lang.settings_subscribe_unfinished
