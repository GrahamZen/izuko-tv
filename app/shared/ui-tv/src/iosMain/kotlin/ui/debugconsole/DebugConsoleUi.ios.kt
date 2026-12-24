/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(ExperimentalForeignApi::class)

package me.him188.ani.app.ui.debugconsole

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.UIKit.UIAccessibilityScrollDirectionDown
import platform.UIKit.UIAccessibilityScrollDirectionLeft
import platform.UIKit.UIAccessibilityScrollDirectionRight
import platform.UIKit.UIAccessibilityScrollDirectionUp
import platform.UIKit.UIAccessibilityTraitButton
import platform.UIKit.UIAccessibilityTraitNotEnabled
import platform.UIKit.UIAccessibilityTraitSelected
import platform.UIKit.UIControl
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIScreen
import platform.UIKit.UIView
import platform.UIKit.accessibilityActivate
import platform.UIKit.accessibilityElementAtIndex
import platform.UIKit.accessibilityElementCount
import platform.UIKit.accessibilityElements
import platform.UIKit.accessibilityFrame
import platform.UIKit.accessibilityLabel
import platform.UIKit.accessibilityScroll
import platform.UIKit.accessibilityTraits
import platform.UIKit.accessibilityValue
import platform.UIKit.accessibilityViewIsModal
import platform.UIKit.isAccessibilityElement
import platform.darwin.NSObject
import kotlin.math.roundToInt

/**
 * 调试控制台的 `api/ui`: 照读屏软件的走法把屏上的元素列出来 —— Compose 画的 (它读到这棵树时现建, 一会儿没人读就拆掉)、SwiftUI 与 UIKit 的都在里面.
 * 点按也走读屏软件的那一下; UIKit 的控件不认时直接发它的点按事件.
 */
internal fun iosDebugUiElements(): List<DebugUiElement> {
    val found = mutableListOf<DebugUiElement>()
    for (window in appWindows().filter { !it.hidden }.sortedByDescending { it.windowLevel }) collect(window, scrollers = emptyList(), found)
    return found
}

private const val MAX_CHILDREN = 2000L

private fun collect(element: NSObject, scrollers: List<NSObject>, into: MutableList<DebugUiElement>) {
    if (element is UIView && (element.hidden || element.alpha <= 0.01)) return
    if (element.isAccessibilityElement) {
        into += describe(element, scrollers + element)
        return
    }
    val chain = scrollers + element
    val listed = element.accessibilityElements?.filterIsInstance<NSObject>().orEmpty()
    if (listed.isNotEmpty()) {
        listed.forEach { collect(it, chain, into) }
        return
    }
    val count = element.accessibilityElementCount()
    if (count in 1..MAX_CHILDREN) {
        for (index in 0 until count) (element.accessibilityElementAtIndex(index) as? NSObject)?.let { collect(it, chain, into) }
        return
    }
    if (element !is UIView) return
    // 后加的在上面; 模态的 (弹窗) 在时只看它
    val children = element.subviews.filterIsInstance<UIView>().asReversed()
    val modal = children.firstOrNull { !it.hidden && it.accessibilityViewIsModal }
    (modal?.let(::listOf) ?: children).forEach { collect(it, chain, into) }
}

private fun describe(element: NSObject, scrollers: List<NSObject>): DebugUiElement {
    val traits = element.accessibilityTraits
    val (screenWidth, screenHeight) = UIScreen.mainScreen.bounds.useContents { size.width to size.height }
    return element.accessibilityFrame.useContents {
        DebugUiElement(
            label = element.accessibilityLabel.orEmpty(),
            value = element.accessibilityValue,
            button = traits and UIAccessibilityTraitButton != 0uL || element is UIControl,
            selected = traits and UIAccessibilityTraitSelected != 0uL,
            disabled = traits and UIAccessibilityTraitNotEnabled != 0uL,
            x = origin.x.roundToInt(),
            y = origin.y.roundToInt(),
            width = size.width.roundToInt(),
            height = size.height.roundToInt(),
            onScreen = size.width > 0 && size.height > 0 && origin.x < screenWidth && origin.y < screenHeight &&
                    origin.x + size.width > 0 && origin.y + size.height > 0,
            activate = {
                element.accessibilityActivate() ||
                        (element as? UIControl)?.takeIf { it.enabled }?.also { it.sendActionsForControlEvents(UIControlEventTouchUpInside) } != null
            },
            // 自己滚不了就问外面一层一层的
            scroll = { direction -> scrollers.asReversed().any { it.accessibilityScroll(direction.native) } },
        )
    }
}

/** Compose 照它的: Down = 看下面的内容, Left = 看右边的内容 */
private val DebugScrollDirection.native
    get() = when (this) {
        DebugScrollDirection.Up -> UIAccessibilityScrollDirectionUp
        DebugScrollDirection.Down -> UIAccessibilityScrollDirectionDown
        DebugScrollDirection.Left -> UIAccessibilityScrollDirectionRight
        DebugScrollDirection.Right -> UIAccessibilityScrollDirectionLeft
    }
