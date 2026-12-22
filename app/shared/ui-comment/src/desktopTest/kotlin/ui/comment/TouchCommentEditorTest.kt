/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.comment

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import me.him188.ani.app.domain.comment.CommentContext
import me.him188.ani.app.domain.comment.CommentSendResult
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 触屏写评论的面板 ([TouchCommentEditor]): 打开就在输入, 有字才能发, 表情与格式插进输入框. */
class TouchCommentEditorTest {
    private val sent = mutableListOf<String>()

    private fun editor(result: CommentSendResult = CommentSendResult.Ok): CommentEditorState = CommentEditorState(
        showExpandEditCommentButton = true,
        initialEditExpanded = false,
        panelTitle = mutableStateOf(null),
        stickers = mutableStateOf(listOf(1, 23, 24, 38).map { EditCommentSticker(it, null) }),
        richTextRenderer = { UIRichText(emptyList()) },
        onSend = { _, text ->
            sent += text
            result
        },
        backgroundScope = CoroutineScope(Dispatchers.Default),
    ).apply { startEdit(CommentContext.Episode(0, 1)) }

    @Test
    fun `the input is focused as soon as the editor opens`() = runAniComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalAniUiBehavior provides AniUiBehavior(focusDrivenNavigation = true)) {
                TouchCommentEditor(editor(), onSendComplete = {})
            }
        }
        waitForIdle()
        onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun `send is enabled once something is written`() = runAniComposeUiTest {
        val state = editor()
        var completed = 0
        setContent { TouchCommentEditor(state, onSendComplete = { completed++ }) }
        onNodeWithText("Send").assertIsNotEnabled()
        onNode(hasSetTextAction()).performTextInput("hello")
        onNodeWithText("Send").assertIsEnabled().performClick()
        waitUntil { completed == 1 }
        assertEquals(listOf("hello"), sent)
    }

    @Test
    fun `stickers and formats go into the text and keep the input focused`() = runAniComposeUiTest {
        val state = editor()
        setContent { TouchCommentEditor(state, onSendComplete = {}) }
        onNodeWithContentDescription("(bgm38)").performClick()
        runOnIdle { assertEquals("(bgm38)", state.content.text) }
        onNodeWithContentDescription("More comment editor actions").performClick()
        onNodeWithContentDescription("Bold").performClick()
        runOnIdle { assertEquals("(bgm38)[b][/b]", state.content.text) }
        onNode(hasSetTextAction()).assertIsFocused()
    }

    @Test
    fun `the preview takes the place of the input and editing comes back to it`() = runAniComposeUiTest {
        val state = editor()
        setContent { TouchCommentEditor(state, onSendComplete = {}) }
        onNode(hasSetTextAction()).performTextInput("hello")
        onNodeWithContentDescription("More comment editor actions").performClick()
        onNodeWithText("Preview").performClick()
        onNode(hasSetTextAction()).assertDoesNotExist()
        onNodeWithText("Edit").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).assertIsFocused()
        runOnIdle { assertEquals("hello", state.content.text) }
    }

    @Test
    fun `the hint names who is being replied to`() = runAniComposeUiTest {
        val state = editor()
        state.inputHint = "Alice"
        setContent { TouchCommentEditor(state, onSendComplete = {}) }
        onNodeWithText("Alice", substring = true).assertExists()
    }

    @Test
    fun `tv stickers come before the oldest ones`() {
        val ids = listOf(1, 23, 24, 38).map { EditCommentSticker(it, null) }
        assertEquals(listOf(24, 38, 1, 23), commentStickersInOrder(ids).map { it.id })
    }
}
