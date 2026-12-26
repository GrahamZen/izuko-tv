/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_player_jump_go
import me.him188.ani.app.ui.lang.touch_player_jump_hint
import me.him188.ani.app.ui.lang.touch_player_jump_invalid
import me.him188.ani.app.ui.lang.touch_player_jump_title
import me.him188.ani.app.ui.lang.touch_player_jump_too_long
import me.him188.ani.app.ui.lang.tv_source_cancel
import me.him188.ani.app.ui.subject.episode.tv.renderTvPlayerTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds

/**
 * 「跳转到」: 点进度条两端的时间打开, 输入要跳到的时间 (写法同网页版控制台, 见 [parsePlayerTime]).
 * 打开时填着此刻的位置 [positionMillis] 并全选、键盘已经弹出, 直接打字就替换; 写得不对、超过片长 [totalMillis] 时在输入框下面写出来, 不关窗.
 */
@Composable
internal fun TabletJumpToTimeDialog(
    positionMillis: Long,
    totalMillis: Long,
    onJump: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember {
        val current = renderTvPlayerTime(positionMillis)
        mutableStateOf(TextFieldValue(current, TextRange(0, current.length)))
    }
    var error by remember { mutableStateOf<String?>(null) }
    val invalid = stringResource(Lang.touch_player_jump_invalid)
    val tooLong = stringResource(Lang.touch_player_jump_too_long, renderTvPlayerTime(totalMillis))
    val confirm = {
        val target = parsePlayerTime(input.text)
        when {
            target == null -> error = invalid
            target > totalMillis -> error = tooLong
            else -> {
                onDismiss()
                onJump(target)
            }
        }
    }
    AniAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Lang.touch_player_jump_title)) },
        text = {
            val focus = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            // 弹窗自己的窗口还没拿到焦点时弹键盘会被系统忽略, 先等它
            val window = LocalWindowInfo.current
            LaunchedEffect(Unit) {
                window.awaitFocus()
                focus.requestFocus()
                keyboard?.show()
            }
            OutlinedTextField(
                value = input,
                onValueChange = {
                    if (it.text != input.text) error = null
                    input = it
                },
                singleLine = true,
                isError = error != null,
                supportingText = { Text(error ?: stringResource(Lang.touch_player_jump_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions { confirm() },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { AniTextButton(onClick = confirm) { Text(stringResource(Lang.touch_player_jump_go)) } },
        dismissButton = { AniTextButton(onClick = onDismiss) { Text(stringResource(Lang.tv_source_cancel)) } },
    )
}

/**
 * 输入的时间 (毫秒): `21:30`、`1:05:10`; 数字键盘上没有冒号, 点号、逗号、空格也当分隔. 只有一个数时是分钟. 认不出时为 null.
 */
internal fun parsePlayerTime(text: String): Long? {
    val parts = text.split(TIME_SEPARATORS).filter { it.isNotEmpty() }
    if (parts.isEmpty() || parts.size > 3) return null
    val numbers = parts.map { part -> part.toLongOrNull()?.takeIf { it in 0..99_999 } ?: return null }
    val seconds = if (numbers.size == 1) numbers.single() * 60 else numbers.fold(0L) { total, number -> total * 60 + number }
    return seconds * 1000
}

private val WINDOW_FOCUS_TIMEOUT = 500.milliseconds

/** 等这一层窗口拿到焦点 (至多等 [WINDOW_FOCUS_TIMEOUT]): 之前弹键盘会被系统忽略. */
internal suspend fun WindowInfo.awaitFocus() {
    withTimeoutOrNull(WINDOW_FOCUS_TIMEOUT) { snapshotFlow { isWindowFocused }.first { it } }
}
private val TIME_SEPARATORS = Regex("[:：.。,，\\s]+")
