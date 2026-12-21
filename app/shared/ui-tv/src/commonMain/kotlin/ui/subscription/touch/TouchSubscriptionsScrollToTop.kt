/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */


package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks

/**
 * 「订阅」页的动态滚回顶上. 点状态栏: 只滚. 已在这一页时再点一下「订阅」(手机的底栏、平板的侧边栏): 不在顶上先滚回顶上,
 * 已在顶上就刷新 ([refresh], 照拉下来刷新的样子出圈, 同 B 站动态).
 */
@Composable
internal fun TouchSubscriptionsScrollToTopEffect(listState: LazyListState, refresh: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    val currentRefresh by rememberUpdatedState(refresh)
    val toTop: () -> Unit = { scope.launch { listState.animateScrollToItem(0) } }
    val refreshing = remember { mutableStateOf<Job?>(null) }
    val onReselect: () -> Unit = {
        when {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 -> toTop()
            // 圈还在拉开时又点了一下: 不重来
            refreshing.value?.isActive != true -> refreshing.value = scope.launch { currentRefresh() }
        }
    }
    TouchPhoneStatusBarScrollToTop(onReselect = onReselect, onScrollToTop = toTop)
    val tab = LocalTouchPhoneTab.current ?: return
    LaunchedEffect(tab, listState) {
        TouchPhoneTabStacks.scrollToTop.collect { if (it == tab) onReselect() }
    }
}
