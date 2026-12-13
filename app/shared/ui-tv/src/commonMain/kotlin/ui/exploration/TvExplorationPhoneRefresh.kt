/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.ui.main.touchPhoneHomeHeaderInset
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/*
 * 手机上 (isTouchPhone) 探索页的下拉刷新 (手机没有动作面板, 「刷新本页」「换一批」都在这里): 列表停在最上面时往下拉, 轮播与下面的内容一起往下走,
 * 首页顶栏下面露出一个转圈; 拉开照 iOS 的橡皮筋越拉越沉, 圈按拉开的量画到 [PHONE_REFRESH_TRIGGER] 画满 (内容挪过 110dp, 手机上手指约拉 240dp、
 * 屏高的三成左右才触发, 随手往下带一下不会刷), 这时松手就停在 [PHONE_REFRESH_DETENT] 那一截转, 同时重拉继续观看、推荐换一批; 没画满松手就弹回去;
 * 推荐算完 (或等不到开始算的那一下) 收回。往上推随时收回, 刷新照样在后台做完。
 * 拉开与停住走列表的拉过头 (见 TvExplorationComposeWall 里那个带停靠位的 rememberTvTouchDetentOverscroll)。
 */

/** 停靠位: 刷新中停在拉开这么多的地方, 转圈画在这一截里。 */
internal val PHONE_REFRESH_DETENT = 64.dp

/** 内容拉开过这么多松手才刷新 (过橡皮筋之后的量; 手指要拉的约是它的两倍多, 见文件头)。 */
internal val PHONE_REFRESH_TRIGGER = 110.dp

private val PHONE_REFRESH_INDICATOR = 26.dp
private val PHONE_REFRESH_STROKE = 2.5.dp

/** 刷新起来以后至少转这么久 (太快收回像是没刷)。 */
private val PHONE_REFRESH_MIN_SPIN = 700.milliseconds

/** 等推荐开始重算最多等这么久: 换一批不用重算 (从已有的里换) 时不会开始, 到点就收。 */
private val PHONE_REFRESH_START_WAIT = 1.5.seconds

/** 推荐重算最多等这么久就收回 (重算接着在后台做, 左下角照常报进度)。 */
private val PHONE_REFRESH_MAX_SPIN = 12.seconds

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
                delay(PHONE_REFRESH_MIN_SPIN)
                withTimeoutOrNull(PHONE_REFRESH_MAX_SPIN) {
                    // 推荐开始重算才等它算完; 到点没开始 (不用重算) 就收
                    val started = busy() || withTimeoutOrNull(PHONE_REFRESH_START_WAIT) { snapshotFlow { busy() }.first { it } } != null
                    if (started) snapshotFlow { busy() }.first { !it }
                }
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
 * 下拉刷新的转圈: 画在首页顶栏下面、轮播卡片上面露出来的那一截正中 ([pull] = 拉开了多少 px, 绘制阶段读)。拉开的途中渐显, 弧按拉开的量
 * 画到触发距离 ([PHONE_REFRESH_TRIGGER]) 画满 (画满了松手才刷新); 刷新中一直转; 没拉开、也没在刷时不画。
 */
@Composable
internal fun PhoneHomeRefreshIndicator(refresh: PhoneHomeRefresh, pull: () -> Float, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val detentPx = with(density) { PHONE_REFRESH_DETENT.toPx() }
    val triggerPx = with(density) { PHONE_REFRESH_TRIGGER.toPx() }
    val sizePx = with(density) { PHONE_REFRESH_INDICATOR.toPx() }
    val headerPx = with(density) { touchPhoneHomeHeaderInset().toPx() }
    val color = MaterialTheme.colorScheme.onSurface
    Box(
        modifier
            .fillMaxWidth()
            .offset { IntOffset(0, (headerPx + (pull() - sizePx) / 2).roundToInt()) }
            .graphicsLayer { alpha = if (refresh.refreshing) 1f else (pull() / detentPx).coerceIn(0f, 1f) },
        contentAlignment = Alignment.TopCenter,
    ) {
        if (refresh.refreshing) {
            CircularProgressIndicator(Modifier.size(PHONE_REFRESH_INDICATOR), color = color, strokeWidth = PHONE_REFRESH_STROKE)
        } else {
            CircularProgressIndicator(
                progress = { (pull() / triggerPx).coerceIn(0f, 1f) },
                modifier = Modifier.size(PHONE_REFRESH_INDICATOR),
                color = color,
                strokeWidth = PHONE_REFRESH_STROKE,
                trackColor = color.copy(alpha = 0f),
            )
        }
    }
}
