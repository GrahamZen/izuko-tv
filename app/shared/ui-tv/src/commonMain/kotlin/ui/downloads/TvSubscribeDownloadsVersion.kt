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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChip
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipRole
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_dl_version_none
import org.jetbrains.compose.resources.stringResource

/**
 * 下载管理标题行右边那一颗 (样子同确认弹窗的「N 部作品 ›」): 写这一部此刻用的那一路 ([version]: 「自动 · BT · ANi 1080P 繁中 ›」「指定 · … ›」;
 * 还没有为「暂无版本 ›」, 版本名里的番名 [title] 去掉), 长的聚焦时走马灯.
 * 按下开版本列表 (另一个窗口), 关掉回下载管理、焦点落回它.
 */
@Composable
internal fun tvDownloadsVersionChip(version: SubscribedVersion, title: String): TvNativeChip {
    val inUse = version.inUse
    val label = if (inUse == null) {
        stringResource(Lang.tv_subscribe_dl_version_none)
    } else {
        tvSubscribeReviewRouteText(TvSubscribeReviewRoute.Using(inUse, pinned = version.mode == VersionMode.PINNED), listOf(title))
    }
    val maxWidthPx = with(LocalDensity.current) { TV_DOWNLOADS_VERSION_MAX_WIDTH.roundToPx() }
    return TvNativeChip(TV_DOWNLOADS_VERSION, label, role = TvNativeChipRole.OPENS, maxWidthPx = maxWidthPx)
}

/** 版本那一颗最宽多少 (标题「下载管理「名字」」还要占左边那一截) */
private val TV_DOWNLOADS_VERSION_MAX_WIDTH = 320.dp

/** 下载管理标题行右边版本那一颗的 id */
internal const val TV_DOWNLOADS_VERSION = "version"
