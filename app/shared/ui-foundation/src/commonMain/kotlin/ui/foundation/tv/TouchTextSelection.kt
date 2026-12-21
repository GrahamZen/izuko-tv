/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.util.fastAll
import androidx.compose.ui.util.fastFirstOrNull

/**
 * 触屏上能长按选中、复制的一块文字 (见 [me.him188.ani.app.ui.foundation.AniSelectionContainer], 只在 [LocalTvTouchInputEnabled] 时用):
 * 长按选中一个词, 拖两头的把手改范围, 系统菜单里拷贝 / 全选. 在 [SelectionContainer] 上补四件:
 * - 有选中时在字上点一下只收掉选中: 字本身能点的 (简介点了展开、点了开全文) 这一下不算点它;
 * - 点别处也收掉选中, 由页面与弹窗根部的 [touchTextSelectionHost] 办;
 * - 长按选中后按着接着拖是改选区, 外面的列表不跟着滚 (见 [claimSelectionDrag]);
 * - 接着键盘时方向键不在这块字上停: 手指 (或鼠标) 按过它才拿得到焦点, [SelectionContainer] 选中时要靠焦点出把手与菜单.
 */
@Composable
internal fun TouchTextSelection(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val state = remember { SelectionState() }
    val focus = remember { TouchTextFocusGate() }
    DisposableEffect(state) {
        onDispose { TouchTextSelections.forget(state) }
    }
    SelectionContainer(
        state,
        modifier
            .focusProperties { canFocus = focus.allowed }
            .onFocusChanged { if (!it.hasFocus) focus.allowed = false }
            .pointerInput(state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    focus.allowed = true
                    TouchTextSelections.pressed = state
                    if (!state.hasSelectedText) return@awaitEachGesture
                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitTapUp(down) }
                    up?.consume()
                }
            }
            .pointerInput(Unit) { claimSelectionDrag() },
    ) {
        // 按着这块字时里面能点的 (简介、链接) 不拿焦点: 电脑版上 clickable 一按下就拿焦点, 选中后焦点从它移到选区那一下会算成「失去焦点」, 刚选上的当场被清掉
        Box(Modifier.focusProperties { canFocus = !focus.allowed }, propagateMinConstraints = true) { content() }
    }
}

/**
 * 长按之后的拖动归选字: 外面的列表、往右滑返回都不接. Compose 在 iOS 上的选字只跟着手指改选区, 不消费拖动; 安卓与桌面上它自己消费, 这里等于没做.
 * 排在里面的字后面收到事件, 不耽误它改选区.
 */
private suspend fun PointerInputScope.claimSelectionDrag() = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val longPress = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
    drag(longPress.id) { it.consume() }
}

/**
 * 挂在页面根部与每个弹窗的内容上: 点一下选中文字以外的地方就收掉选中 (滚动、长按不收), 点按照常交给点到的东西.
 * 只在触屏上起作用.
 */
@Composable
fun Modifier.touchTextSelectionHost(): Modifier {
    if (!LocalTvTouchInputEnabled.current) return this
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // 按下先到根部, 再到字上 (字上记下 pressed)
            val before = TouchTextSelections.selected
            TouchTextSelections.pressed = null
            val tapped = awaitTapUp(down) != null
            val pressed = TouchTextSelections.pressed
            if (tapped && before != null && before !== pressed) before.clear()
            // 没松手就滑开的 (滚动、鼠标划选) 等抬起再看按着的那块选中了没有
            if (!tapped) awaitAllUp()
            TouchTextSelections.selected = listOf(pressed, before).firstOrNull { it?.hasSelectedText == true }
        }
    }
}

/** 整个应用里一次只有一处选中的文字 */
internal object TouchTextSelections {
    /** 有选中的那一块 */
    var selected: SelectionState? = null

    /** 这一下按在哪一块字上; 按在别处为 null */
    var pressed: SelectionState? = null

    fun forget(state: SelectionState) {
        if (selected === state) selected = null
        if (pressed === state) pressed = null
    }
}

/** 这一块字此刻能不能拿焦点 (见 [TouchTextSelection]); 不进快照: 变成不能时不必当场让出焦点 */
private class TouchTextFocusGate {
    var allowed = false
}

private val SelectionState.hasSelectedText: Boolean
    get() = selectedTexts.any { it.isNotEmpty() }

/** 等 [down] 原地抬起, 返回抬起的那一下; 中途滑开或被取消返回 null. 不管有没有被别人消费. */
private suspend fun AwaitPointerEventScope.awaitTapUp(down: PointerInputChange): PointerInputChange? {
    while (true) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.fastFirstOrNull { it.id == down.id } ?: return null
        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return null
        if (change.changedToUpIgnoreConsumed()) return change
        if (!change.pressed) return null
    }
}

private suspend fun AwaitPointerEventScope.awaitAllUp() {
    while (!currentEvent.changes.fastAll { !it.pressed }) awaitPointerEvent(PointerEventPass.Initial)
}
