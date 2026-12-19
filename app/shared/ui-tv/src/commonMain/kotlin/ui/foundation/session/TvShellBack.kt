/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled

/**
 * 主界面侧边栏左上角的「返回」(触屏, 见 [TvTouchBackButton]): 主界面的页面里有一层要退的 (订阅页的订阅详情) 时由页面登记 ([TvShellBackEffect]),
 * 侧边栏照 [onBack] 显示. 没有登记时不显示 (主界面的各页是顶层, 没有可返回的).
 */
class TvShellBack {
    var onBack: (() -> Unit)? by mutableStateOf(null)
        private set

    internal fun register(action: () -> Unit) {
        onBack = action
    }

    internal fun unregister(action: () -> Unit) {
        if (onBack === action) onBack = null
    }
}

/** 主界面给的 [TvShellBack]; 不在主界面里 (单独一页) 时为 null */
val LocalTvShellBack = staticCompositionLocalOf<TvShellBack?> { null }

/** 触屏上 [enabled] 时在主界面侧边栏左上角放「返回」, 点了调 [onBack]; 电视上、不在主界面里时什么都不做. */
@Composable
internal fun TvShellBackEffect(enabled: Boolean, onBack: () -> Unit) {
    val shell = LocalTvShellBack.current ?: return
    if (!LocalTvTouchInputEnabled.current) return
    val current by rememberUpdatedState(onBack)
    DisposableEffect(shell, enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        val action: () -> Unit = { current() }
        shell.register(action)
        onDispose { shell.unregister(action) }
    }
}
