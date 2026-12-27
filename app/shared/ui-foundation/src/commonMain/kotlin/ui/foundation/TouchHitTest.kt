/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package me.him188.ani.app.ui.foundation

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.node.HitTestResult
import androidx.compose.ui.node.LayoutNode
import androidx.compose.ui.node.NodeCoordinator
import androidx.compose.ui.node.requireLayoutNode

/**
 * 手指按在窗口里的 [windowPoint] (px) 上时, 这一下交不交得到这一块。直接问 Compose 分派触摸用的那套判断, 谁叠在上面、谁接手指都由它算,
 * 浮在上面的东西不用另外登记。给要在 Compose 收到触摸之前就知道结果的地方用 (系统的长按菜单与拖放: 先问这一点上有没有卡片, 再派触摸)。
 *
 * 算交到这一块的两种:
 * - 它自己或里面的东西接到;
 * - 接到的最里面那一个包着它 (图自己不接点按, 接的是包着图的整张卡片)。
 *
 * 上面盖着接手指的东西 (能点、能拖, 或挂了 [blockTouchBelow]) 时, 接到的是那一个, 它与这一块互不包含, 不算。
 */
internal fun LayoutCoordinates.receivesTouchAt(windowPoint: Offset): Boolean {
    if (!isAttached) return false
    val target = (this as? NodeCoordinator)?.layoutNode ?: return false
    val root = target.owner?.root ?: return false
    val hits = HitTestResult()
    root.hitTest(findRootCoordinates().windowToLocal(windowPoint), hits, PointerType.Touch)
    val receivers = hits.map { it.requireLayoutNode() }
    return receivers.any { it.isWithin(target) } || receivers.lastOrNull()?.let { target.isWithin(it) } == true
}

/** 就是 [other], 或在它里面 */
private fun LayoutNode.isWithin(other: LayoutNode): Boolean = generateSequence(this) { it.parent }.any { it === other }

/**
 * 这一块接住手指: 按在它的空白处 (按钮之间的缝、没有按钮的那一截) 不落到底下的页面上, 点按与长按都是 (同 Material 的 Surface)。
 * 给自己画底、里面放几颗按钮的浮层用; 整块都能点的不用挂。
 */
fun Modifier.blockTouchBelow(): Modifier = pointerInput(Unit) {}
