/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground

/**
 * 点了状态栏 (iOS 的惯例: 在看的那一页滚回顶上)。iPhone 的原生外壳接到点按后调 [tap] (见 PlatformPhoneTabBarListener.onStatusBarTap),
 * 没有系统底栏的 (iPad、iOS 26 之前的 iPhone) 由 Swift 直接报 (见 iosMain 的 onIosStatusBarTap); 安卓平板的状态栏恒藏, 点屏幕最上面那一条由应用认
 * (见 [rememberTouchTopEdgeTap]);
 * 页面的主列表用 [TouchPhoneStatusBarScrollToTop] 接, 只有在前台 ([LocalPageIsForeground]) 的那一页接。
 */
object TouchPhoneStatusBar {
    private val taps = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** 每点一下状态栏发一次。 */
    val tapped: SharedFlow<Unit> = taps.asSharedFlow()

    fun tap() {
        taps.tryEmit(Unit)
    }
}

/**
 * 点了状态栏时, 本页在前台 (栈顶那一页、外壳里当前那个标签) 就调 [onScrollToTop] 把主列表滚回顶上。
 * 平板上点侧边栏里当前这一页那一项 (见 [TouchSidebarReselect]) 调 [onReselect], 默认同样滚回顶上。
 * 一页挂一处, 挂在页面竖着滚的那个主列表上 (横着的行、弹窗里的列表不挂)。
 */
@Composable
fun TouchPhoneStatusBarScrollToTop(onReselect: (() -> Unit)? = null, onScrollToTop: () -> Unit) {
    val foreground = LocalPageIsForeground.current
    val currentScrollToTop by rememberUpdatedState(onScrollToTop)
    val currentReselect by rememberUpdatedState(onReselect ?: onScrollToTop)
    LaunchedEffect(foreground) {
        launch { TouchPhoneStatusBar.tapped.collect { if (foreground.value) currentScrollToTop() } }
        launch { TouchSidebarReselect.reselected.collect { if (foreground.value) currentReselect() } }
    }
}

/** [TouchPhoneStatusBarScrollToTop]: 点了状态栏, [state] 那个列表动画滚回第一项。 */
@Composable
fun TouchPhoneStatusBarScrollToTop(state: LazyListState) {
    val scope = rememberCoroutineScope()
    TouchPhoneStatusBarScrollToTop { scope.launch { state.animateScrollToItem(0) } }
}

/** [TouchPhoneStatusBarScrollToTop]: 点了状态栏, [state] 那个网格动画滚回第一项。 */
@Composable
fun TouchPhoneStatusBarScrollToTop(state: LazyGridState) {
    val scope = rememberCoroutineScope()
    TouchPhoneStatusBarScrollToTop { scope.launch { state.animateScrollToItem(0) } }
}

/** [TouchPhoneStatusBarScrollToTop]: 点了状态栏, [state] 那个滚动区动画滚回顶上。 */
@Composable
fun TouchPhoneStatusBarScrollToTop(state: ScrollState) {
    val scope = rememberCoroutineScope()
    TouchPhoneStatusBarScrollToTop { scope.launch { state.animateScrollTo(0) } }
}
