/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.dialogs

import android.view.Choreographer
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/**
 * 窗口动画是 WindowManager 照窗口参数里的 `windowAnimations` 播的: 换进来的在第一次组合时 (窗口加上了、第一帧还没画, 进场动画在第一帧画完后才定)
 * 改成 0, 换走的在撤之前改成 0; 平常照窗口一开始的 (主题给的), 所以换进来的之后再最后关掉照样有退场动画.
 * 换进来的第一帧画完的下一帧 (那一帧已经经 WindowManager 显示出来) 把换走的那个窗口的内容设成透明 (窗口与压暗还在, 不空一下), 再下一帧报画出来了,
 * 宿主这时撤掉换走的窗口.
 */
@Composable
internal actual fun DialogWindowSwitchTransition(role: DialogSwitchRole) {
    val view = LocalView.current
    val window = remember(view) { view.dialogWindow() }
    // 窗口一开始的动画 (主题给的): 平常照它
    val original = remember(window) { window?.attributes?.windowAnimations }
    SideEffect {
        window ?: return@SideEffect
        val wanted = if (role == DialogSwitchRole.Normal) original ?: return@SideEffect else 0
        if (window.attributes.windowAnimations != wanted) window.setWindowAnimations(wanted)
        // 换走时藏起的面板, 换回来 (还没撤掉又换成开着的那一个) 时画回来
        if (role !is DialogSwitchRole.Leaving) window.decorView.alpha = 1f
    }
    if (role is DialogSwitchRole.Leaving) {
        DisposableEffect(window, role) {
            val decor = window?.decorView
            val hide = { decor?.alpha = 0f }
            role.handoff.hideLeaving = hide
            onDispose { if (role.handoff.hideLeaving === hide) role.handoff.hideLeaving = null }
        }
    }
    if (role is DialogSwitchRole.Entering) {
        DisposableEffect(window, role) {
            val decor = window?.decorView
            if (decor == null) {
                role.onShown()
                return@DisposableEffect onDispose {}
            }
            var disposed = false
            val choreographer = Choreographer.getInstance()
            // 画出来了: 下一帧 (这一帧显示出来) 藏起换走的面板, 再下一帧报
            val afterFrame = Choreographer.FrameCallback {
                if (!disposed) role.handoff.hideLeaving?.invoke()
                choreographer.postFrameCallback { if (!disposed) role.onShown() }
            }
            val listener = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    decor.viewTreeObserver.removeOnPreDrawListener(this)
                    choreographer.postFrameCallback(afterFrame)
                    return true
                }
            }
            // 已经画过的 (换回还留着的那一个): 下一帧就算画出来了
            if (decor.isLaidOut) choreographer.postFrameCallback(afterFrame) else decor.viewTreeObserver.addOnPreDrawListener(listener)
            onDispose {
                disposed = true
                if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnPreDrawListener(listener)
                choreographer.removeFrameCallback(afterFrame)
            }
        }
    }
}

/** 这个弹窗内容视图所在的窗口: 某级祖先实现了 [DialogWindowProvider] (compose 的 DialogLayout); 不在弹窗里为 null (同 DialogWindowDimAmount) */
private fun View.dialogWindow(): Window? {
    var node: View? = this
    while (node != null) {
        (node as? DialogWindowProvider)?.let { return it.window }
        node = node.parent as? View
    }
    return null
}
