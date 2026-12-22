/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.uikit.LocalUIView
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPoint
import platform.UIKit.UIEvent
import platform.UIKit.UIScreen
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

@Composable
internal actual fun PopupTouchBounds(bounds: () -> Rect) {
    // 弹层里的 LocalUIView 是这一层接触摸的那个视图 (铺满窗口)
    val input = LocalUIView.current
    val currentBounds by rememberUpdatedState(bounds)
    DisposableEffect(input) {
        val gate = PopupTouchGate(input) { currentBounds() }
        input.superview?.insertSubview(gate, aboveSubview = input)
        onDispose { gate.removeFromSuperview() }
    }
}

/**
 * 透明的一层, 紧挨着盖在弹层接触摸的视图 [input] 上面, 自己不接触摸. 系统派触摸之前从上往下逐个视图问「点在不在你这里」, 先问到它:
 * 点在 [touchBounds] 外面时这一次让系统跳过 [input], 接着问底下的页面与底栏, 问完就恢复.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private class PopupTouchGate(
    private val input: UIView,
    private val touchBounds: () -> Rect,
) : UIView(frame = input.bounds) {
    init {
        autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
    }

    override fun hitTest(point: CValue<CGPoint>, withEvent: UIEvent?): UIView? {
        val scale = UIScreen.mainScreen.scale
        val position = point.useContents { Offset((x * scale).toFloat(), (y * scale).toFloat()) }
        if (!touchBounds().contains(position) && input.userInteractionEnabled) {
            input.userInteractionEnabled = false
            dispatch_async(dispatch_get_main_queue()) { input.userInteractionEnabled = true }
        }
        return null
    }
}
