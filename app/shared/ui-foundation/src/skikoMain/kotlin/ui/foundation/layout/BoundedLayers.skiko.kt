/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
@file:OptIn(InternalComposeUiApi::class)

package me.him188.ani.app.ui.foundation.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.scene.ComposeSceneLayer
import androidx.compose.ui.scene.LocalComposeSceneContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * [content] 里开出来的每一层 (菜单、弹窗、底部面板, 第三方组件自己弹的, 连同它们里面再开的) 都照页面的窗口来: 拿不到无限的宽高,
 * 按页面的 density 排. 装在 iOS 的界面根上, 各处不用自己管.
 *
 * 大小: iOS 上 Compose 给每一层单独一个场景, 尺寸等系统排过版才知道. 在那之前画了一帧 (转屏时; 已经有一层开着, 又从页面开一层时),
 * 里面的东西就按不限宽高去量, 能滚的 (`verticalScroll`、列表、网格) 收到无限大直接抛异常, 整个应用退出.
 *
 * density: 界面缩放乘在页面的 `LocalDensity` 上, 每一层是单独的场景, 里面的 density 回到窗口本身的, 不换的话弹窗里的字不跟着界面缩放变大.
 *
 * 这里接在 Compose 开新层的入口 ([LocalComposeSceneContext]) 上, 给每一层最外面套一个 [BoundedLayer].
 *
 * [LocalComposeSceneContext] 是 Compose 的内部接口, 升级 Compose 后编译不过时照新的接.
 */
@Composable
fun ProvideBoundedLayers(content: @Composable () -> Unit) {
    val context = LocalComposeSceneContext.current
    val bounded = remember(context) { if (context == null || context is BoundedLayersContext) context else BoundedLayersContext(context) }
    CompositionLocalProvider(LocalComposeSceneContext provides bounded, LocalLayersFollowPageDensity provides true, content = content)
}

private class BoundedLayersContext(private val delegate: ComposeSceneContext) : ComposeSceneContext by delegate {
    override fun createLayer(
        density: Density,
        layoutDirection: LayoutDirection,
        focusable: Boolean,
        consumePointerInputOutside: Boolean,
    ): ComposeSceneLayer = BoundedSceneLayer(delegate.createLayer(density, layoutDirection, focusable, consumePointerInputOutside))
}

private class BoundedSceneLayer(private val delegate: ComposeSceneLayer) : ComposeSceneLayer by delegate {
    override fun setContent(parentCompositionContext: CompositionContext, content: @Composable () -> Unit) =
        delegate.setContent(parentCompositionContext) {
            // 每一层是单独的场景, 开新层的入口在里面重新给过一遍: 这一层里再开的也要接
            ProvideBoundedLayers { BoundedLayer(content) }
        }
}

/** 里面按页面的 density 排 (见 [layerDensity]); 只把无限的那一边换成页面窗口那么大, 有限的原样往里传. */
@Composable
private fun BoundedLayer(content: @Composable () -> Unit) {
    val window = LocalPageWindow.current?.containerSize ?: LocalWindowInfo.current.containerSize
    val density = layerDensity()
    Layout({ CompositionLocalProvider(LocalDensity provides density, content = content) }) { measurables, constraints ->
        val bounded = constraints.boundedBy(window, fallback = FALLBACK_MAX.roundToPx())
        val placeables = measurables.map { it.measure(bounded) }
        layout(
            placeables.maxOfOrNull { it.width } ?: bounded.minWidth,
            placeables.maxOfOrNull { it.height } ?: bounded.minHeight,
        ) {
            placeables.forEach { it.place(0, 0) }
        }
    }
}

/** 无限的那一边换成 [window] (像素; 还不知道时为 0, 用 [fallback]), 不小于最小值. */
private fun Constraints.boundedBy(window: IntSize, fallback: Int): Constraints {
    if (hasBoundedWidth && hasBoundedHeight) return this
    fun bound(window: Int, min: Int) = (if (window > 0) window else fallback).coerceAtLeast(min)
    return copy(
        maxWidth = if (hasBoundedWidth) maxWidth else bound(window.width, minWidth),
        maxHeight = if (hasBoundedHeight) maxHeight else bound(window.height, minHeight),
    )
}

/** 窗口尺寸还不知道时的上限 */
private val FALLBACK_MAX = 2000.dp
