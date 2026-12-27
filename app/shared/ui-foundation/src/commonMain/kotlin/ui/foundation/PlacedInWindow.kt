/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * 一块内容此刻在窗口里的框, 给不在组合里取位置的地方用 (系统的长按菜单、从哪一块长出来的面板). 挂在那块上用 [trackPlacement].
 *
 * 框在用的时候现取 ([bounds]), 不记摆放那一刻的: 跟着图层平移挪动的内容 (轮播里的一页) 摆放回调不报, 记下的框会停在原处.
 */
@Stable
class PlacedInWindow {
    private var coordinates: LayoutCoordinates? = null

    /** px; 还没摆出来或已经撤掉时是 [Rect.Zero] */
    val bounds: Rect get() = coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero

    /** 手指按在窗口里的 [windowPoint] (px) 上时, 这一下交不交得到这一块 (上面盖着别的东西时不算); 没摆出来时 false */
    fun receivesTouchAt(windowPoint: Offset): Boolean = coordinates?.receivesTouchAt(windowPoint) == true

    /** 摆放回调里交来的位置; 平常用 [trackPlacement], 自己写 Modifier.Node 的直接调它 */
    fun place(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }
}

@Composable
fun rememberPlacedInWindow(): PlacedInWindow = remember { PlacedInWindow() }

fun Modifier.trackPlacement(placed: PlacedInWindow): Modifier = onGloballyPositioned { placed.place(it) }
