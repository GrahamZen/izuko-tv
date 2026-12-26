/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import me.him188.ani.app.ui.main.openPastedLink

/**
 * 手机搜索框里打字的那一块。选中的字两头带拖柄: 代码选中的 (再点一下底栏的「搜索」, 见 [TouchPhoneSearchReselectEffect]) 也带, 同手指选的
 * (按值传的 BasicTextField 只在手指选中时才画拖柄)。
 *
 * 字与选区归页面 ([query] / [onQueryChange]), 这里的输入状态跟着它: 页面改了 (清除、全选、换词) 就照着改, 打字与选字报给页面。
 * 选区只在编辑中 ([editing]) 有: 失焦时收成光标, 重新组合出来时没在编辑也只有光标。
 */
@Composable
internal fun TouchPhoneSearchEditor(
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    editing: Boolean,
    onSubmit: (String) -> Unit,
    textStyle: TextStyle,
    hint: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = remember {
        TextFieldState(query.text, if (editing) query.selection else TextRange(query.selection.max))
    }
    // 两头最后一致的那一份: 页面拿来的不是它, 才是页面自己改的. 只比输入状态的话, 打得快时会拿慢一步的旧字盖掉刚打的
    var synced by remember { mutableStateOf(query) }
    val report by rememberUpdatedState(onQueryChange)
    LaunchedEffect(query) {
        if (query == synced) return@LaunchedEffect
        synced = query
        state.edit {
            replace(0, length, query.text)
            selection = query.selection
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { TextFieldValue(state.text.toString(), state.selection) }.collect {
            if (it != synced) {
                synced = it
                report(it)
            }
        }
    }

    CompositionLocalProvider(LocalInputModeManager provides AlwaysTouch) {
        BasicTextField(
            state = state,
            modifier = modifier,
            readOnly = !editing,
            // 粘贴进来的是 Bangumi 链接: 打开它, 框里留着原来的词
            inputTransformation = OpenPastedLink,
            textStyle = textStyle,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            onKeyboardAction = { onSubmit(state.text.toString()) },
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = SolidColor(textStyle.color),
            decorator = { innerTextField ->
                Box {
                    when {
                        state.text.isEmpty() -> hint()
                        // 没在打字: 长的词从头写起、末尾省略 (输入框自己会停在光标那一头), 读屏读输入框那一份
                        !editing -> Text(
                            state.text.toString(),
                            Modifier.clearAndSetSemantics {},
                            style = textStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(if (editing) Modifier else Modifier.alpha(0f)) { innerTextField() }
                }
            },
        )
    }
}

private val OpenPastedLink = InputTransformation {
    if (openPastedLink(originalText.toString(), asCharSequence().toString())) revertAllChanges()
}

/**
 * 手机上打字总是用手指: 触屏界面的根上每次按下都把输入模式请求成 Keyboard (见 tvTouchKeyboardMode), 照那个的话输入框拿到焦点就按键盘来, 不画拖柄.
 */
private object AlwaysTouch : InputModeManager {
    override val inputMode: InputMode get() = InputMode.Touch

    @ExperimentalComposeUiApi
    override fun requestInputMode(inputMode: InputMode): Boolean = inputMode == InputMode.Touch
}
