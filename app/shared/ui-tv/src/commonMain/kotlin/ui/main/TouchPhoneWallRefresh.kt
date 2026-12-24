/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import me.him188.ani.app.ui.foundation.tv.isTouchPhone

/*
 * 手机追番页的下拉刷新: 样子与手感同订阅、通知那几页 (见 TouchListPullRefresh), 刷的是这一页的「刷新本页」. 网格与电视共用 (TvWallGridPage),
 * 页面用 [TouchPhoneWallRefreshable] 说要刷什么, 网格那一头每个分类各起一份 [rememberTouchPhoneWallPull] (拉过头只能挂在一个列表上).
 */

/** 页面交给网格的: 怎么刷、刷完没有 (见 [TouchPhoneWallRefreshable]). */
@Stable
internal class TouchPhoneWallRefresh(val onRefresh: () -> Unit, val busy: () -> Boolean)

internal val LocalTouchPhoneWallRefresh = staticCompositionLocalOf<TouchPhoneWallRefresh?> { null }

/** 手机上 [content] 里的海报墙能下拉刷新: 松手时 [onRefresh], 转到 [busy] 变 false. 不是手机时没有. */
@Composable
internal fun TouchPhoneWallRefreshable(onRefresh: () -> Unit, busy: () -> Boolean, content: @Composable () -> Unit) {
    val currentRefresh by rememberUpdatedState(onRefresh)
    val currentBusy by rememberUpdatedState(busy)
    val refresh = remember { TouchPhoneWallRefresh({ currentRefresh() }, { currentBusy() }) }
    CompositionLocalProvider(LocalTouchPhoneWallRefresh provides refresh.takeIf { isTouchPhone() }, content)
}

/** 海报墙的一份网格的下拉刷新; 页面没说要刷新 (或不是手机) 时为 null. */
@Composable
internal fun rememberTouchPhoneWallPull(): TouchListPullRefresh? {
    val refresh = LocalTouchPhoneWallRefresh.current ?: return null
    return rememberTouchListPullRefresh(onRefresh = refresh.onRefresh, busy = refresh.busy)
}

/** 网格的拉过头: 能下拉刷新时用它的, 否则照平台默认. */
@Composable
internal fun TouchListPullRefresh?.wallOverscroll(): OverscrollEffect? = this?.overscroll ?: rememberOverscrollEffect()
