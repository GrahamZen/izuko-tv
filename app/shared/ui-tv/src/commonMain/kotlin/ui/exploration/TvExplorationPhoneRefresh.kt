/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.main.TOUCH_PULL_REFRESH_DETENT
import me.him188.ani.app.ui.main.TouchPullRefreshSpinner
import me.him188.ani.app.ui.main.touchPhoneHomeHeaderInset
import me.him188.ani.app.ui.main.touchPullRefreshWait

/*
 * 手机上 (isTouchPhone) 探索页的下拉刷新 (手机没有动作面板, 「刷新本页」「换一批」都在这里): 列表停在最上面时往下拉, 轮播与下面的内容一起往下走,
 * 首页顶栏下面露出一个转圈; 拉开、触发与停住同列表页的下拉刷新 (见 TouchListPullRefresh.kt), 刷新时重拉继续观看、推荐换一批; 推荐算完
 * (或等不到开始算的那一下) 收回。往上推随时收回, 刷新照样在后台做完。
 * 拉开与停住走列表的拉过头 (见 TvExplorationComposeWall 里那个带停靠位的 rememberTvTouchDetentOverscroll)。
 */

/** 首页下拉刷新的状态: [refreshing] = 正在刷 (转圈、停在停靠位)。 */
@Stable
internal class PhoneHomeRefresh(
    private val scope: CoroutineScope,
    private val onRefresh: () -> Unit,
    private val busy: () -> Boolean,
) {
    var refreshing by mutableStateOf(false)
        private set

    /** 拉过停靠位松手了: 开始刷 (已经在刷就不再来一遍)。 */
    fun start() {
        if (refreshing) return
        refreshing = true
        onRefresh()
        scope.launch {
            try {
                // 推荐开始重算才等它算完; 到点没开始 (不用重算) 就收
                touchPullRefreshWait(busy)
            } finally {
                refreshing = false
            }
        }
    }
}

/** 探索页给海报墙的下拉刷新 (见 [PhoneHomeRefresh]); 别处与不是手机时为空 (没有下拉刷新)。 */
internal val LocalPhoneHomeRefresh = staticCompositionLocalOf<PhoneHomeRefresh?> { null }

/** 首页下拉刷新: 拉到停靠位松手时 [onRefresh] (重拉继续观看、推荐换一批), [busy] = 推荐此刻在重算。 */
@Composable
internal fun rememberPhoneHomeRefresh(onRefresh: () -> Unit, busy: () -> Boolean): PhoneHomeRefresh {
    val scope = rememberCoroutineScope()
    val currentRefresh by rememberUpdatedState(onRefresh)
    val currentBusy by rememberUpdatedState(busy)
    return remember(scope) { PhoneHomeRefresh(scope, { currentRefresh() }, { currentBusy() }) }
}

/**
 * 下拉刷新的转圈: 画在首页顶栏下面、轮播卡片上面露出来的那一截正中 ([pull] = 拉开了多少 px, 绘制阶段读), 画法同列表页 (见 TouchPullRefreshSpinner);
 * 拉开的途中渐显, 刷新中一直显示; 没拉开、也没在刷时不画。
 */
@Composable
internal fun PhoneHomeRefreshIndicator(refresh: PhoneHomeRefresh, pull: () -> Float, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val detentPx = with(density) { TOUCH_PULL_REFRESH_DETENT.toPx() }
    val headerPx = with(density) { touchPhoneHomeHeaderInset().toPx() }
    TouchPullRefreshSpinner(
        refreshing = refresh.refreshing,
        pull = pull,
        top = { headerPx },
        alpha = { if (refresh.refreshing) 1f else (pull() / detentPx).coerceIn(0f, 1f) },
        modifier = modifier,
    )
}
