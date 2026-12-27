/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus
import me.him188.ani.app.platform.findActivity
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneBarArea

/** 配 [SnackbarToastHost]. 应用不在屏幕上或在画中画里 (小窗放不下) 时交给 [system]. */
@Composable
fun rememberSnackbarToaster(system: Toaster): SnackbarToaster {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    return remember(system, context, lifecycle, scope) {
        SnackbarToaster(
            system,
            scope + Dispatchers.Main.immediate,
            visible = { lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && context.findActivity()?.isInPictureInPictureMode != true },
            onShow = ToastHistory::record,
        )
    }
}

/**
 * 画 [toaster] 的 Snackbar, 位置照 Material: 手机在底部正中、标签栏与正在播放条上面; 平板 ([startInset] 不为 null) 在左下, 从 [startInset] 起
 * (让开侧边栏). 平板不放正中: 系统自己的提示在那里 (应用读了别处复制的内容时系统一定弹一条, 应用关不掉). 键盘开着时在键盘上面.
 * 读 [LocalTouchPhoneBarArea], 所以放在手机外壳的里面.
 *
 * 每条单独一层窗口, 后来的在最上面: 弹窗、面板各是一个窗口, 画在页面里会被它们盖住. 窗口不拿焦点, Snackbar 以外的点按照常落到下面.
 */
@Composable
fun SnackbarToastHost(toaster: SnackbarToaster, startInset: Dp?) {
    if (toaster.snackbars.isEmpty()) return
    val density = LocalDensity.current
    val insets = WindowInsets.navigationBars.union(WindowInsets.ime).getBottom(density)
    val bottom = maxOf(insets, LocalTouchPhoneBarArea.current?.top ?: 0)
    val start = startInset?.let { with(density) { it.roundToPx() } }
    val maxWidth = with(density) { (if (start == null) CENTERED_MAX_WIDTH else START_MAX_WIDTH).roundToPx() }
    val area = SnackbarArea(start, bottom, width = minOf(LocalWindowInfo.current.containerSize.width - (start ?: 0), maxWidth))
    toaster.snackbars.forEach { snackbar ->
        key(snackbar) { SnackbarWindow(snackbar.host, area) }
    }
}

/** 窗口摆在哪 (px): 离左边 [start] (null = 左右居中), 离屏幕底 [bottom]. 宽度要写死: 按内容算的窗口系统先照弹窗的宽度量, 窄屏上铺不满 */
private data class SnackbarArea(val start: Int?, val bottom: Int, val width: Int)

/** 离开应用时撤掉: 那时界面停着不更新, 留着的话回来会先看到一眼早该收起的那条. */
@Composable
private fun SnackbarWindow(state: SnackbarHostState, area: SnackbarArea) {
    val host = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val composition = rememberCompositionContext()
    val view = remember(host, composition) {
        ComposeView(host.context).apply {
            setViewTreeLifecycleOwner(host.findViewTreeLifecycleOwner())
            setViewTreeSavedStateRegistryOwner(host.findViewTreeSavedStateRegistryOwner())
            setParentCompositionContext(composition)
            setContent { SnackbarHost(state) }
        }
    }
    DisposableEffect(view, lifecycle) {
        val manager = host.context.findActivity()?.takeUnless { it.isFinishing }?.windowManager
        manager?.addView(view, snackbarWindowParams(area))
        fun remove() {
            if (view.isAttachedToWindow) manager?.removeViewImmediate(view)
        }

        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) remove() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            remove()
            view.disposeComposition()
        }
    }
    // 底栏收起、键盘出来时跟着挪
    DisposableEffect(view, area) {
        if (view.isAttachedToWindow) host.context.findActivity()?.windowManager?.updateViewLayout(view, snackbarWindowParams(area))
        onDispose { }
    }
}

private fun snackbarWindowParams(area: SnackbarArea) = WindowManager.LayoutParams(
    area.width,
    WindowManager.LayoutParams.WRAP_CONTENT,
    WindowManager.LayoutParams.TYPE_APPLICATION,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    PixelFormat.TRANSLUCENT,
).apply {
    gravity = Gravity.BOTTOM or if (area.start == null) Gravity.CENTER_HORIZONTAL else Gravity.START
    x = area.start ?: 0
    // 从屏幕最底下算起, 让开导航条由 bottom 自己做
    y = area.bottom
    title = "Snackbar"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
}

/** 手机横屏时别拉满 */
private val CENTERED_MAX_WIDTH = 600.dp

/** 平板横屏时右边到不了屏幕正中系统提示的位置 */
private val START_MAX_WIDTH = 320.dp
