/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isAndroid

/*
 * 安卓平板: 点屏幕最上面那一条, 在看的那一页滚回顶上 (同 iPad 点状态栏, 信号也是同一个, 见 TouchPhoneStatusBar).
 *
 * 平板上状态栏恒藏 (见 PhoneStatusBar), 那一条归应用, 点得到. 安卓手机的状态栏一直显示, 点它的事件系统不给应用; iPhone、iPad 由系统报.
 * 从屏幕顶端往下滑叫出状态栏不受影响: 滑动不是点按, 系统接走手势时这一下也作废.
 */

/** 那一条的高: 平板状态栏的高 */
private val TOP_EDGE_HEIGHT = 24.dp

/** 这台设备上点屏幕最上面那一条由应用自己认 (安卓平板) */
@Composable
private fun touchTopEdgeTapEnabled(): Boolean =
    LocalTvTouchInputEnabled.current && currentPlatform().isAndroid() && !isPhoneDevice()

/**
 * 点屏幕最上面那一条滚回顶上, 挂在整个应用的内容上: 只认没有别人要的点按, 点到那里的按钮照常是点按钮.
 * 滚动时会铺到那一条底下的列表另外挂 [rememberTouchTopEdgeTapOverList].
 */
@Composable
fun rememberTouchTopEdgeTap(enabled: Boolean = touchTopEdgeTapEnabled()): Modifier = rememberTopEdgeTap(enabled, overList = false)

/**
 * 点屏幕最上面那一条滚回顶上, 挂在滚动时会铺到那一条底下的列表上 (作品详情): 点在滚到那里的卡片上也是回顶, 不打开卡片 (同 iPad). 海报墙不挂, 点到海报就是打开.
 * 盖在列表上面的按钮不归列表, 照常点得到.
 */
@Composable
fun rememberTouchTopEdgeTapOverList(enabled: Boolean = touchTopEdgeTapEnabled()): Modifier = rememberTopEdgeTap(enabled, overList = true)

@Composable
private fun rememberTopEdgeTap(enabled: Boolean, overList: Boolean): Modifier {
    if (!enabled) return Modifier
    return remember(overList) {
        // 挂着的那一块离窗口顶多远: 点按的坐标是相对它的
        var top = 0f
        Modifier
            .onGloballyPositioned { top = it.positionInWindow().y }
            .pointerInput(overList) {
                // 列表上抢在卡片前面认 (Initial); 别处等里面的都看过再认 (Main), 外面的「点空白处收起键盘」
                // (clearFocusOnUnhandledTap) 在这之后才轮到, 它会把这一下吃掉
                val pass = if (overList) PointerEventPass.Initial else PointerEventPass.Main
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = !overList, pass = pass)
                    if (top + down.position.y >= TOP_EDGE_HEIGHT.toPx()) return@awaitEachGesture
                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitTapUp(down, pass) } ?: return@awaitEachGesture
                    // 吃掉抬起, 卡片那边这一下就作废
                    if (overList) up.consume()
                    TouchPhoneStatusBar.tap()
                }
            }
    }
}

/** 等到 [down] 那根手指在原地抬起; 中途挪开、又按下一根手指或被别人要走 (滚动、系统手势) 时为 null */
private suspend fun AwaitPointerEventScope.awaitTapUp(down: PointerInputChange, pass: PointerEventPass): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent(pass).changes.singleOrNull() ?: return null
        if (change.isConsumed) return null
        if (change.changedToUp()) return change
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return null
    }
}
