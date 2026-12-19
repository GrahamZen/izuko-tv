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
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCheck
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionItem
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_onboarding_active
import me.him188.ani.app.ui.lang.tv_subscribe_onboarding_active_info
import me.him188.ani.app.ui.lang.tv_subscribe_onboarding_watched_info
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_group_download
import me.him188.ani.app.ui.lang.tv_subscribe_prefs_watched_download
import org.jetbrains.compose.resources.stringResource

/*
 * 订阅的下载在设置里的那几项 (下载的界面在哪些文件, 见 docs/contributing/code/tv/tv-subscribe-ui.md): 版本偏好弹窗 ([TvSubscribeVersionPrefsDialog])
 * 里「下载」那一组 —— 同时下几集、下载已看剧集 (一颗勾, 出厂不勾). 本机已有下好的一份 (谁下的都算) 的集订阅不再下 (产品设计 J2.3), 没有另一项.
 * 设置列表里的那几项见 ui-settings-catalog TvSettingsEntriesSubscribeDownloads.kt.
 */

/** 版本偏好弹窗里「下载」那一组的各行 (小字组标题接两行); 各颗的 id 见 [tvSubscribeDownloadPrefsPick] */
@Composable
internal fun tvSubscribeDownloadPrefsRows(prefs: TvSubscribePrefs): List<TvNativeOptionItem> {
    val active = TV_SUBSCRIBE_PREFS_ACTIVE.map { count ->
        TvNativeChip(tvSubscribePrefsActiveId(count), "$count", selected = prefs.maxActiveDownloads == count)
    }
    return listOf(
        TvNativeOptionItem.GroupTitle("group-download", stringResource(Lang.tv_subscribe_prefs_group_download)),
        tvPrefsRow("row-active", stringResource(Lang.tv_subscribe_onboarding_active), active, tvPrefsInfo(Lang.tv_subscribe_onboarding_active_info)),
        TvNativeOptionItem.Row(
            "row-watched", "",
            listOf(TvNativeCheck(TV_SUBSCRIBE_PREFS_WATCHED, stringResource(Lang.tv_subscribe_prefs_watched_download), prefs.downloadWatched)),
            anchor = TV_SUBSCRIBE_PREFS_WATCHED,
            info = tvPrefsInfo(Lang.tv_subscribe_onboarding_watched_info),
        ),
    )
}

/** 版本偏好弹窗里「下载」那一组按了 [id] 那一颗之后的偏好; 不是这一组的为 null */
internal fun tvSubscribeDownloadPrefsPick(prefs: TvSubscribePrefs, id: String): TvSubscribePrefs? {
    TV_SUBSCRIBE_PREFS_ACTIVE.firstOrNull { tvSubscribePrefsActiveId(it) == id }?.let { return prefs.copy(maxActiveDownloads = it) }
    return when (id) {
        TV_SUBSCRIBE_PREFS_WATCHED -> prefs.copy(downloadWatched = !prefs.downloadWatched)
        else -> null
    }
}

/** 同时下几集的几档 */
internal val TV_SUBSCRIBE_PREFS_ACTIVE = listOf(1, 2, 3, 4)

private fun tvSubscribePrefsActiveId(count: Int): String = "active-$count"

private const val TV_SUBSCRIBE_PREFS_WATCHED = "download-watched"
