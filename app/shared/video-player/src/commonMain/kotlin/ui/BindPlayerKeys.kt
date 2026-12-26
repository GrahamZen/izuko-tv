/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.videoplayer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent

/**
 * 不用 `PlayerGestureHost` 的播放页 (触屏那一套) 把自己的按键处理登记给外层的 [PlayerKeyboardScope]: 打字时不分发、按下与抬起配对、
 * 按住 Ctrl / Alt / ⌘ 时放行, 都由它管.
 *
 * [onKey] 只收按下 (返回认不认这个键) 与认过的键的抬起; [onCancel] 是按到一半作废 (开始打字、换了处理器), 不会再有抬起.
 */
@Composable
fun BindPlayerKeys(controllerState: PlayerControllerState, onKey: (KeyEvent) -> Boolean, onCancel: () -> Unit) {
    val currentOnKey by rememberUpdatedState(onKey)
    val currentOnCancel by rememberUpdatedState(onCancel)
    DisposableEffect(controllerState) {
        val handler = object : PlayerKeyboardHandler {
            override fun invoke(event: KeyEvent): Boolean = currentOnKey(event)
            override fun cancel() = currentOnCancel()
        }
        controllerState.keyboard.register(handler)
        onDispose { controllerState.keyboard.unregister(handler) }
    }
}

/** 画面作为键盘的落点 (挂在可聚焦的画面节点上): 刚进页面、或页面里的焦点被清掉时 (点了空白处、关了输入框) 焦点回到这里, 按键才有人收. */
@Composable
fun Modifier.playerKeyFocusHost(controllerState: PlayerControllerState): Modifier = playerFocusHost(controllerState.focusState)
