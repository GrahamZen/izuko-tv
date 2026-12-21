/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 手机底栏 (标签栏 + 常驻条) 此刻占着的地方, 由根上的手机外壳写: 浮在页面上的东西 (应用内小窗) 照它停在底栏上面, 底栏收起 / 展开时跟着走.
 * 页面内容在底部让开多少看 [LocalTouchPhoneBarInset] (一直按展开时算, 收起时列表不跳).
 *
 * 底栏画在整个应用外面, 应用里画的东西都在它下面; 要盖住它的放进 [AboveTouchPhoneBar].
 */
@Stable
class TouchPhoneBarArea {
    /** 顶边离屏幕底多远 (px): 展开时是标签栏与常驻条两排, 收起时一排; 最上面那一页没有底栏时为 0. */
    var top: Int by mutableIntStateOf(0)

    /** 底边离屏幕底多远 (px). */
    var bottom: Int by mutableIntStateOf(0)

    /** 外壳画在底栏后面 (盖在它上面) 的那一层, 见 [AboveTouchPhoneBar]. */
    var above: (@Composable () -> Unit)? by mutableStateOf(null)
        internal set
}

/** 没有外壳 (电视、单独的测试) 时为 null. */
val LocalTouchPhoneBarArea: ProvidableCompositionLocal<TouchPhoneBarArea?> = staticCompositionLocalOf { null }

/**
 * 把 [content] 画在手机底栏上面 (铺满整屏的一层, 同 content 原来的 CompositionLocal); 没有外壳时就地画.
 * 盖得住的是 Compose 画的底栏; iPhone 上系统画的底栏叠在整个 Compose 画面上面, 还要自己放进弹层 (见 MiniPlayerFrame).
 */
@Composable
fun AboveTouchPhoneBar(content: @Composable () -> Unit) {
    val area = LocalTouchPhoneBarArea.current
    if (area == null) {
        content()
        return
    }
    val locals by rememberUpdatedState(currentCompositionLocalContext)
    val currentContent by rememberUpdatedState(content)
    DisposableEffect(area) {
        area.above = { CompositionLocalProvider(locals) { currentContent() } }
        onDispose { area.above = null }
    }
}
