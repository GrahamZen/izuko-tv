/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * 手机上 ([isTouchPhone]) 新番时间表的下拉刷新 (首页那份接在轮播的拉过头上, 见 TvExplorationPhoneRefresh; 追番页见 TouchPhoneWallRefresh.kt):
 * 列表停在最上面时往下拉, 顶上出转圈; 拉过触发距离时轻震一下, 这时松手就刷新 (同动作面板「刷新本页」), 没拉够松手弹回去。
 * 刷新起来后至少转 [MIN_SPIN] (太快收回像是没刷), 之后等页面说刷完了 (`busy` 变 false) 再收, 最多转 [MAX_SPIN] (刷新接着在后台做)。
 * 页面根上挂 [touchPhonePullRefresh], 里面最后画 [TouchPhonePullRefreshIndicator]; 不是手机时两者都什么也不做。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class TouchPhonePullRefresh(
    val state: PullToRefreshState,
    private val onRefresh: () -> Unit,
) {
    /** 正在刷 (转圈停在顶上) */
    var refreshing by mutableStateOf(false)
        internal set

    fun refresh() {
        if (refreshing) return
        refreshing = true
        onRefresh()
    }
}

/** 手机上的下拉刷新 (见 [TouchPhonePullRefresh]); 不是手机时 null。[busy] = 页面此刻还在刷。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberTouchPhonePullRefresh(onRefresh: () -> Unit, busy: () -> Boolean): TouchPhonePullRefresh? {
    if (!isTouchPhone()) return null
    val state = rememberPullToRefreshState()
    val currentRefresh by rememberUpdatedState(onRefresh)
    val currentBusy by rememberUpdatedState(busy)
    val refresh = remember(state) { TouchPhonePullRefresh(state) { currentRefresh() } }
    val haptic = LocalHapticFeedback.current
    // 拉过触发距离的那一下轻震 (松手就会刷); 往回推再拉过去再震
    LaunchedEffect(refresh) {
        snapshotFlow { refresh.state.distanceFraction >= 1f && !refresh.refreshing }
            .distinctUntilChanged()
            .drop(1)
            .filter { it }
            .collect { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }
    LaunchedEffect(refresh.refreshing) {
        if (!refresh.refreshing) return@LaunchedEffect
        delay(MIN_SPIN)
        withTimeoutOrNull(MAX_SPIN) { snapshotFlow { currentBusy() }.first { !it } }
        refresh.refreshing = false
    }
    return refresh
}

/** 页面根上挂的下拉手势 (见 [TouchPhonePullRefresh]); [refresh] 为 null (不是手机) 时原样返回。 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun Modifier.touchPhonePullRefresh(refresh: TouchPhonePullRefresh?): Modifier =
    if (refresh == null) this else pullToRefresh(isRefreshing = refresh.refreshing, state = refresh.state, onRefresh = refresh::refresh)

/** 下拉刷新的转圈, 画在页面顶上正中; [refresh] 为 null (不是手机) 时不画。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BoxScope.TouchPhonePullRefreshIndicator(refresh: TouchPhonePullRefresh?, modifier: Modifier = Modifier) {
    if (refresh == null) return
    PullToRefreshDefaults.Indicator(state = refresh.state, isRefreshing = refresh.refreshing, modifier = modifier.align(Alignment.TopCenter))
}

private val MIN_SPIN = 800.milliseconds
private val MAX_SPIN = 10.seconds
