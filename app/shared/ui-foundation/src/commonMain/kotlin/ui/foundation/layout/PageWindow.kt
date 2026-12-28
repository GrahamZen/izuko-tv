/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import me.him188.ani.app.ui.foundation.LocalWindowDensity
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 页面那一层的窗口: 容器大小 [containerSize] (像素) 与 [density]。装配根上记下 ([LocalPageWindow]), 弹窗、弹层里照它, 不读它们自己那一层的 ——
 * iOS 上 Compose 的弹窗那一层自己的窗口尺寸跟页面那一层的对不上 (iPad 分屏时), 按那一层算的话页面是手机的排法、弹窗却按平板排。
 */
@Immutable
class PageWindow(val containerSize: IntSize, val density: Density) {
    val width: Dp get() = with(density) { containerSize.width.toDp() }
    val height: Dp get() = with(density) { containerSize.height.toDp() }
}

/** 装配根上记下的页面那一层的窗口 (见 me.him188.ani.app.ui.foundation.tv.pageLayoutValues) */
internal val LocalPageWindow = staticCompositionLocalOf<PageWindow?> { null }

/** 当前这一层的窗口 (装配根上调就是页面那一层的) */
@Composable
internal fun rememberLayerWindow(): PageWindow {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    return remember(size, density) { PageWindow(size, density) }
}

/** 开新层的入口让每一层都按页面的 density 排 (iOS, 见 ProvideBoundedLayers) */
internal val LocalLayersFollowPageDensity = staticCompositionLocalOf { false }

/**
 * 从这里开出来的弹窗、菜单、底部面板那一层按多大的 density 排: iOS 上是页面的 (乘过界面缩放); 别的平台是窗口本身的
 * ([LocalWindowDensity]; 安卓的窗口已经乘过界面缩放, 只有在设置里调着、还没对齐时跟页面差一截, 见 UiScaleApplier)。
 * 在页面里算好、交给那一层去排的 dp 按它折。
 */
@Composable
internal fun layerDensity(): Density =
    if (LocalLayersFollowPageDensity.current) LocalPageWindow.current?.density ?: LocalDensity.current else LocalWindowDensity.current

/**
 * 页面那一层的窗口 (见 [PageWindow]): 大小 (像素) 是页面那一层的, 折成 dp 用当前这一层的 density —— 弹窗那一层的 density 可能跟页面的不一样
 * (见 [layerDensity]), 照页面的 dp 当弹窗的 dp 用的话只铺到两者之比那么宽。没有记下的地方 (预览、测试) 是当前这一层的。
 * 在弹窗那一层里调到、而那一层的尺寸跟页面的不一样时记一行 (同一对尺寸只记一次), 弹窗排得不对时看。
 */
@Composable
fun pageWindow(): PageWindow {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val page = LocalPageWindow.current ?: return rememberLayerWindow()
    if (size != page.containerSize || density.density != page.density.density) {
        LaunchedEffect(size, density, page) { PageWindowLog.mismatch(page, size, density) }
    }
    if (density == page.density) return page
    return remember(page, density) { PageWindow(page.containerSize, density) }
}

private object PageWindowLog {
    private val logger = logger("PageWindow")
    private val reported = mutableSetOf<String>()

    fun mismatch(page: PageWindow, layerSize: IntSize, layerDensity: Density) {
        val key = "${page.containerSize}@${page.density.density} / $layerSize@${layerDensity.density}"
        if (!reported.add(key)) return
        logger.info {
            "Layer window differs from the page: page ${page.containerSize} px at density ${page.density.density} " +
                "(${page.width} x ${page.height}), layer $layerSize px at density ${layerDensity.density}"
        }
    }
}
