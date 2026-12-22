/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.layout.LocalPageWindow

/**
 * 下拉菜单那一列的高度上限: 不超过窗口高度 (页面那一层的窗口, 见 [pageWindow][me.him188.ani.app.ui.foundation.layout.pageWindow]).
 * 给 Material `DropdownMenu` 的 `modifier` 用 (它加在菜单那一列的最外面).
 *
 * iOS 上转屏那一下, 开着的菜单会拿到不限高的约束; 菜单那一列能竖着滚, 不限高时直接抛异常, 整个应用退出.
 * 有了上限照常量出来, 转屏后菜单接着开着. 平时窗口给菜单的高度本来就不超过窗口, 加了没有区别.
 *
 * 上限在排的时候按像素取 (见 [WindowSizeCapNode]), 不在建修饰的地方折成 dp: 这个修饰常在页面里建好、交给弹窗那一层去排
 * (`DropdownMenu` / `ModalBottomSheet` 的 `modifier`), 两层的 density 不一样 (iOS 上页面乘了界面缩放, 弹窗那一层没乘),
 * 按页面折的 dp 拿到弹窗里用, 弹窗只铺到两者之比那么大.
 */
fun Modifier.menuHeightCap(): Modifier = this then WindowSizeCapElement(capWidth = false)

/**
 * 弹窗 (Dialog、底部或侧边弹层) 那一层的尺寸上限: 宽高都不超过窗口 (页面那一层的窗口). 加在弹窗面板最外面, 在按比例定宽高 (`fillMaxWidth(比例)`、
 * [fillMaxHeightAtMost]) 之前.
 *
 * 同 [menuHeightCap]: iOS 转屏那一下, 开着的弹窗会拿到不限宽或不限高的约束, 按比例定的宽高这时不起作用, 里面可以滚的
 * (列表、网格、`verticalScroll`) 收到无限大就抛异常, 整个应用退出. 有了上限照常量出来; 平时窗口给的本来就不超过窗口, 加了没有区别.
 * 上限同样在排的时候按像素取, 在页面里建好交给弹窗也对.
 */
fun Modifier.windowSizeCap(): Modifier = this then WindowSizeCapElement(capWidth = true)

private data class WindowSizeCapElement(val capWidth: Boolean) : ModifierNodeElement<WindowSizeCapNode>() {
    override fun create(): WindowSizeCapNode = WindowSizeCapNode(capWidth)

    override fun update(node: WindowSizeCapNode) {
        node.capWidth = capWidth
    }
}

/**
 * 排的时候把约束的最大宽 ([capWidth] 时) 与最大高压到窗口以内: 窗口取页面那一层的 (像素; 弹窗那一层自己的窗口尺寸 iOS 上分屏时跟页面的对不上,
 * 见 PageWindow), 没记下的地方 (预览、测试) 取当前这一层的; 还不知道窗口多大时压到 [FALLBACK_MAX]。不压过外面给的最小值。
 */
private class WindowSizeCapNode(var capWidth: Boolean) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val window = currentValueOf(LocalPageWindow)?.containerSize ?: currentValueOf(LocalWindowInfo).containerSize
        val fallback = FALLBACK_MAX.roundToPx()
        val maxWidth = if (capWidth) cap(constraints.maxWidth, window.width, fallback, constraints.minWidth) else constraints.maxWidth
        val maxHeight = cap(constraints.maxHeight, window.height, fallback, constraints.minHeight)
        val placeable = measurable.measure(constraints.copy(maxWidth = maxWidth, maxHeight = maxHeight))
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    /** 最大值 [max] 压到窗口那一边 [window] (像素, 0 = 还不知道, 用 [fallback]) 以内, 不小于最小值 [min] */
    private fun cap(max: Int, window: Int, fallback: Int, min: Int): Int =
        minOf(max, if (window > 0) window else fallback).coerceAtLeast(min)
}

/** 窗口尺寸还不知道时的上限 */
private val FALLBACK_MAX = 2000.dp
