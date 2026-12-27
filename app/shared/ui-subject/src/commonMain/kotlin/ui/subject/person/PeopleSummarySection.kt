/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.person

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import me.him188.ani.app.ui.richtext.parseBBCodeSummary
import me.him188.ani.app.ui.subject.details.sections.SubjectSummarySection

/**
 * 角色、人物的简介: 同条目的简介 ([SubjectSummarySection]: 折叠、展开、选中复制), 另认 Bangumi 上写的 BBCode, 不露出记号.
 *
 * 剧透遮罩 (`[mask]`) 盖着的几段: 手指或鼠标点一下揭开那一段, 点别处照旧是展开 / 收起; 遥控器与键盘点不到某一段字,
 * 看得见的字里还有盖着的时, 按确定把几段一起揭开, 之后按确定才是展开 / 收起.
 */
@Composable
internal fun PeopleSummarySection(summary: String, modifier: Modifier = Modifier) {
    val parsed = remember(summary) { parseBBCodeSummary(summary) }
    var revealed by rememberSaveable(summary) { mutableStateOf(emptyList<Int>()) }
    // 同评论里的遮罩 (RichTextDefaults.AnnotatedText)
    val colors = MaterialTheme.colorScheme
    val maskColor = colors.onPrimaryContainer.copy(alpha = 0.12f).compositeOver(colors.surfaceContainerHigh)
    val layout = remember { arrayOfNulls<TextLayoutResult>(1) }
    SubjectSummarySection(
        remember(parsed, maskColor, revealed) { parsed.toAnnotatedString(maskColor) { it !in revealed } },
        modifier,
        textModifier = if (parsed.masks.isEmpty()) {
            Modifier
        } else {
            Modifier.pointerInput(parsed) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val mask = layout[0]?.getOffsetForPosition(down.position)?.let(parsed::maskAt) ?: return@awaitEachGesture
                    if (mask in revealed) return@awaitEachGesture
                    down.consume()
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    up.consume()
                    revealed = revealed + mask
                }
            }.confirmKeyFirst {
                val shown = layout[0] ?: return@confirmKeyFirst false
                val end = shown.getLineEnd(shown.lineCount - 1, visibleEnd = true)
                val covered = parsed.masks.withIndex().any { (index, range) -> index !in revealed && range.first < end }
                if (covered) revealed = parsed.masks.indices.toList()
                covered
            }
        },
        onTextLayout = { layout[0] = it },
    )
}

/** 按确定时先问 [onConfirm], 它处理了 (返回 true) 就不再算点一下: 从按下到抬起都拦住, 按住时重复来的也是. */
private fun Modifier.confirmKeyFirst(onConfirm: () -> Boolean): Modifier = composed {
    val handling = remember { booleanArrayOf(false) }
    val currentOnConfirm by rememberUpdatedState(onConfirm)
    onPreviewKeyEvent { event ->
        if (event.key != Key.DirectionCenter && event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
        when (event.type) {
            KeyEventType.KeyDown -> {
                if (!handling[0]) handling[0] = currentOnConfirm()
                handling[0]
            }

            KeyEventType.KeyUp -> handling[0].also { handling[0] = false }
            else -> false
        }
    }
}
