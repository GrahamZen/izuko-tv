/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 安卓手机与平板上应用里的提示: Material 的 Snackbar, 带动作的右边一个按钮 (点了先收起再做).
 * 应用不在屏幕上 ([visible] 为 false) 时交给 [system] (系统 Toast), 那时按钮没处点, 只显示文字.
 * 一次只显示一条, 新的来了旧的就淡出. [scope] 要跑在主线程上; [toast] 从哪个线程调都行.
 */
@Stable
class SnackbarToaster(
    private val system: Toaster,
    private val scope: CoroutineScope,
    private val visible: () -> Boolean,
    private val onShow: (text: String) -> Unit = {},
) : ActionToaster {
    /** 在屏上的: 最后一条, 与它前面正在淡出的 */
    internal val snackbars = mutableStateListOf<ShownSnackbar>()

    override fun toast(text: String) = show(text, null, null)

    override fun toast(text: String, onClick: () -> Unit) = show(text, null, onClick)

    override fun toast(text: String, message: String, actionLabel: String, onClick: () -> Unit) = show(message, actionLabel, onClick)

    private fun show(message: String, actionLabel: String?, onClick: (() -> Unit)?) {
        scope.launch {
            if (!visible()) {
                system.toast(message)
                return@launch
            }
            onShow(message)
            snackbars.forEach { it.host.currentSnackbarData?.dismiss() }
            val snackbar = ShownSnackbar()
            // 先排上再加进列表: 画它的那层窗口第一次量大小时内容已经在了
            launch {
                val result = snackbar.host.showSnackbar(message, actionLabel, duration = snackbarDuration(message, actionLabel != null))
                if (result == SnackbarResult.ActionPerformed) onClick?.invoke()
                delay(SNACKBAR_EXIT_MILLIS)
                snackbars.remove(snackbar)
            }
            snackbars.add(snackbar)
        }
    }
}

/** 一条 Snackbar. 每条单独一个 [host]: 各画在自己的一层窗口里 (见安卓的 SnackbarToastHost). */
@Stable
internal class ShownSnackbar {
    val host = SnackbarHostState()
}

/** 4 秒; 带按钮的、字多的 10 秒 (Material 的两档, 开着无障碍服务时系统再延长). */
internal fun snackbarDuration(message: String, hasAction: Boolean): SnackbarDuration =
    if (hasAction || message.length > LONG_MESSAGE_CHARS) SnackbarDuration.Long else SnackbarDuration.Short

private const val LONG_MESSAGE_CHARS = 30

/** 留给 SnackbarHost 的淡出 */
private const val SNACKBAR_EXIT_MILLIS = 200L
