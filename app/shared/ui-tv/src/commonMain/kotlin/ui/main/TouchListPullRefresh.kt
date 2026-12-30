/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.ui.foundation.LocalPlatform
import me.him188.ani.app.ui.foundation.tv.TvTouchDetentOverscroll
import me.him188.ani.app.ui.foundation.tv.rememberTvTouchDetentOverscroll
import me.him188.ani.utils.platform.isDesktop
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/*
 * 触屏列表页的下拉刷新 (订阅页的动态、通知页、全部订阅、手机的追番页 (见 TouchPhoneWallRefresh.kt); 首页那份见 TvExplorationPhoneRefresh.kt, 拉开与转圈同这里), 照 B 站与 iOS 的系统做法:
 * 列表停在最上面时往下拉, 整个列表跟着手指往下走 (照 iOS 的橡皮筋越拉越沉), 顶上让出来的那一截正中出一个圈, 按拉开的量画到 [TOUCH_PULL_REFRESH_TRIGGER]
 * 画满 (这时轻震一下), 画满了松手就停在 [TOUCH_PULL_REFRESH_DETENT] 那一截转、开始刷; 没画满松手弹回去。刷完 (页面说不忙了; 至少转一会儿, 最多等一阵)
 * 收回; 往上推随时收回, 刷新照样在后台做完。甩到顶冲出去的那下, 回弹途中按住往下拉从那里接着拉, 同样能刷。
 * 内容不满一屏也能拉 (列表挂上 [touchListShortPull])。拉开与停住走列表的拉过头 ([TouchListPullRefresh.overscroll], 给列表的 overscrollEffect; 带停靠位的 rememberTvTouchDetentOverscroll)。
 */

/** 停靠位: 刷新中停在拉开这么多的地方, 转圈画在这一截里。 */
internal val TOUCH_PULL_REFRESH_DETENT = 64.dp

/** 内容拉开过这么多松手才刷新 (过橡皮筋之后的量; 手机上手指约要拉 240dp、屏高的三成左右, 随手往下带一下不会刷)。 */
internal val TOUCH_PULL_REFRESH_TRIGGER = 110.dp

private val TOUCH_PULL_REFRESH_INDICATOR = 26.dp
private val TOUCH_PULL_REFRESH_STROKE = 2.5.dp

/** 刷新起来以后至少转这么久 (太快收回像是没刷)。 */
private val TOUCH_PULL_REFRESH_MIN_SPIN = 700.milliseconds

/** 等页面开始忙最多等这么久: 不用重拉的 (已经是新的) 到点就收。 */
private val TOUCH_PULL_REFRESH_START_WAIT = 1.5.seconds

/** 页面一直忙最多转这么久就收回 (刷新接着在后台做)。 */
private val TOUCH_PULL_REFRESH_MAX_SPIN = 10.seconds

/** 一个列表页的下拉刷新 (见文件头): [overscroll] 给列表; [refreshing] = 正在刷 (转圈、停在停靠位)。 */
@Stable
internal class TouchListPullRefresh(
    val overscroll: TvTouchDetentOverscroll,
    private val scope: CoroutineScope,
    private val onRefresh: () -> Unit,
    private val busy: () -> Boolean,
) {
    var refreshing by mutableStateOf(false)
        private set

    /**
     * 不经手指刷新 (列表停在最上面时点了底栏那一格, 同 B 站): 列表照拉下来刷新的样子往下走出圈、开始刷, 刷完收回 —— 跟手拉的一样。
     * 已经在刷就不再来一遍。
     */
    suspend fun refreshWithIndicator() {
        if (refreshing) return
        overscroll.expand()
    }

    /** 拉过触发距离松手了 (或 [refreshWithIndicator] 拉开了): 开始刷 (已经在刷就不再来一遍)。 */
    fun start() {
        if (refreshing) return
        refreshing = true
        onRefresh()
        scope.launch {
            try {
                touchPullRefreshWait(busy)
            } finally {
                refreshing = false
            }
        }
    }
}

/**
 * 刷新开始后等到可以收回: 至少转 [TOUCH_PULL_REFRESH_MIN_SPIN] (这段时间里忙完了的到点就收); 页面开始忙了 ([busy]) 等它忙完, 到点没开始就收;
 * 最多 [TOUCH_PULL_REFRESH_MAX_SPIN]。
 */
internal suspend fun touchPullRefreshWait(busy: () -> Boolean) = coroutineScope<Unit> {
    launch { delay(TOUCH_PULL_REFRESH_MIN_SPIN) }
    withTimeoutOrNull(TOUCH_PULL_REFRESH_MAX_SPIN) {
        val started = busy() || withTimeoutOrNull(TOUCH_PULL_REFRESH_START_WAIT) { snapshotFlow { busy() }.first { it } } != null
        if (started) snapshotFlow { busy() }.first { !it }
    }
}

/**
 * 列表页的下拉刷新 (见文件头): 拉过触发距离松手时 [onRefresh], [busy] = 页面此刻在刷。[enabled] 为 false 时 (默认电脑版: 鼠标滚轮、触控板) 没有下拉刷新,
 * 返回 null, 列表照常用平台的拉过头。
 */
@Composable
internal fun rememberTouchListPullRefresh(
    onRefresh: () -> Unit,
    busy: () -> Boolean,
    enabled: Boolean = !LocalPlatform.current.isDesktop(),
): TouchListPullRefresh? {
    if (!enabled) return null
    val density = LocalDensity.current
    val detentPx = with(density) { TOUCH_PULL_REFRESH_DETENT.toPx() }
    val triggerPx = with(density) { TOUCH_PULL_REFRESH_TRIGGER.toPx() }
    val overscroll = rememberTvTouchDetentOverscroll(refreshTrigger = { triggerPx }, startDetent = { detentPx })
    val scope = rememberCoroutineScope()
    val currentRefresh by rememberUpdatedState(onRefresh)
    val currentBusy by rememberUpdatedState(busy)
    val refresh = remember(overscroll, scope) { TouchListPullRefresh(overscroll, scope, { currentRefresh() }, { currentBusy() }) }
    LaunchedEffect(refresh) {
        // 松手时定了停到停靠位: 这一刻就开始刷 (不等弹到位)
        launch { snapshotFlow { overscroll.settlingToDetent || overscroll.restingOnDetent }.collect { if (it) refresh.start() } }
        snapshotFlow { refresh.refreshing }.collect { refreshing ->
            if (!refreshing && overscroll.restingOnDetent) launch { overscroll.collapse() }
        }
    }
    // 拉过触发距离的那一下轻震 (松手就会刷); 往回推再拉过去再震
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(refresh, triggerPx) {
        snapshotFlow { overscroll.pullPx >= triggerPx && !refresh.refreshing }
            .distinctUntilChanged()
            .drop(1)
            .filter { it }
            .collect { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }
    return refresh
}

/** 挂在列表的 modifier 上, 内容不满一屏也能下拉 (见 [TvTouchDetentOverscroll.shortListPull]); [refresh] 为 null (电脑版) 时原样返回。 */
internal fun Modifier.touchListShortPull(refresh: TouchListPullRefresh?): Modifier =
    if (refresh == null) this else nestedScroll(refresh.overscroll.shortListPull)

/**
 * 下拉刷新的圈, 画在列表顶上让出来的那一截正中 ([top] = 列表内容的顶边离这一块顶边多远, 如顶栏的高): 跟着拉开渐显, 往上推回去时跟着淡没;
 * 弧按拉开的量画到触发距离画满; 刷新中一直转。[refresh] 为 null (电脑版) 时不画。
 */
@Composable
internal fun BoxScope.TouchListPullRefreshIndicator(refresh: TouchListPullRefresh?, top: Dp, modifier: Modifier = Modifier) {
    if (refresh == null) return
    val density = LocalDensity.current
    val topPx = with(density) { top.toPx() }
    val detentPx = with(density) { TOUCH_PULL_REFRESH_DETENT.toPx() }
    val pull = { refresh.overscroll.pullPx.coerceAtLeast(0f) }
    TouchPullRefreshSpinner(
        refreshing = refresh.refreshing,
        pull = pull,
        top = { topPx },
        alpha = { (pull() / detentPx).coerceIn(0f, 1f) },
        modifier = modifier.align(Alignment.TopCenter),
    )
}

/**
 * 下拉刷新的圈 (列表页与首页共用): 摆在 [top] 往下、拉开的那一截 ([pull], px) 的正中, 不透明度 [alpha] (都在摆放 / 绘制阶段读);
 * 没在刷时弧按 [pull] 画到 [TOUCH_PULL_REFRESH_TRIGGER] 画满, 刷新中 ([refreshing]) 一直转。
 */
@Composable
internal fun TouchPullRefreshSpinner(
    refreshing: Boolean,
    pull: () -> Float,
    top: () -> Float,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val triggerPx = with(density) { TOUCH_PULL_REFRESH_TRIGGER.toPx() }
    val sizePx = with(density) { TOUCH_PULL_REFRESH_INDICATOR.toPx() }
    val color = MaterialTheme.colorScheme.onSurface
    Box(
        modifier
            .fillMaxWidth()
            .offset { IntOffset(0, (top() + (pull() - sizePx) / 2).roundToInt()) }
            .graphicsLayer { this.alpha = alpha() },
        contentAlignment = Alignment.TopCenter,
    ) {
        if (refreshing) {
            CircularProgressIndicator(Modifier.size(TOUCH_PULL_REFRESH_INDICATOR), color = color, strokeWidth = TOUCH_PULL_REFRESH_STROKE)
        } else {
            CircularProgressIndicator(
                progress = { (pull() / triggerPx).coerceIn(0f, 1f) },
                modifier = Modifier.size(TOUCH_PULL_REFRESH_INDICATOR),
                color = color,
                strokeWidth = TOUCH_PULL_REFRESH_STROKE,
                trackColor = color.copy(alpha = 0f),
            )
        }
    }
}
