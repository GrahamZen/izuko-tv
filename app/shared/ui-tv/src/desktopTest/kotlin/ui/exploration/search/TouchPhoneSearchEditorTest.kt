/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.main.TouchPhoneDeepLink
import me.him188.ani.app.ui.main.TouchPhoneDeepLinks
import kotlin.test.Test
import kotlin.test.assertEquals

/** 手机搜索框 ([TouchPhoneSearchEditor]) 与页面之间: 打的字、选区报给页面, 页面改的字、选区照着显示; 选区只在编辑中有. */
class TouchPhoneSearchEditorTest {
    private var query by mutableStateOf(TextFieldValue("abc", TextRange(3)))
    private var editing by mutableStateOf(true)
    private val submitted = mutableListOf<String>()
    private val editor = FocusRequester()
    private val elsewhere = FocusRequester()

    private fun AniComposeUiTest.setEditor() {
        setContent {
            Column {
                TouchPhoneSearchEditor(
                    query = query,
                    onQueryChange = { query = it },
                    editing = editing,
                    onSubmit = { submitted += it },
                    textStyle = TextStyle.Default,
                    hint = {},
                    modifier = Modifier.testTag(EDITOR).focusRequester(editor),
                )
                Box(Modifier.size(10.dp).focusRequester(elsewhere).focusable())
            }
        }
        waitForIdle()
    }

    private fun AniComposeUiTest.focus(target: FocusRequester) {
        runOnIdle { target.requestFocus() }
        waitForIdle()
    }

    @Test
    fun `typed text is reported and submitted`() = runAniComposeUiTest {
        setEditor()
        focus(editor)
        onNodeWithTag(EDITOR).performTextInput("d")
        onNodeWithTag(EDITOR).performTextInput("e")
        waitForIdle()
        assertEquals("abcde", query.text)
        onNodeWithTag(EDITOR).performImeAction()
        assertEquals(listOf("abcde"), submitted)
    }

    @Test
    fun `a pasted link is opened and the words stay`() = runAniComposeUiTest {
        setEditor()
        focus(editor)
        runOnIdle { query = query.selectAll() }
        waitForIdle()
        onNodeWithTag(EDITOR).performTextInput("https://bgm.tv/subject/12")
        waitForIdle()
        assertEquals("abc", query.text)
        assertEquals(TouchPhoneDeepLink.Subject(12), TouchPhoneDeepLinks.pending.value)
        TouchPhoneDeepLinks.pending.value = null
    }

    @Test
    fun `typing after select all replaces the words`() = runAniComposeUiTest {
        setEditor()
        focus(editor)
        runOnIdle { query = query.selectAll() }
        waitForIdle()
        onNodeWithTag(EDITOR).performTextInput("x")
        waitForIdle()
        assertEquals(TextFieldValue("x", TextRange(1)), query)
    }

    @Test
    fun `selecting all from the page shows both handles`() = runAniComposeUiTest {
        setEditor()
        // 桌面上默认的输入方式是键盘, 触屏界面的根上也请求成键盘: 拖柄照样画
        focus(editor)
        onAllNodes(selectionHandle).assertCountEquals(0)
        runOnIdle { query = query.selectAll() }
        waitForIdle()
        onAllNodes(selectionHandle).assertCountEquals(2)
    }

    @Test
    fun `text changed by the page is shown`() = runAniComposeUiTest {
        setEditor()
        focus(editor)
        runOnIdle { query = TextFieldValue("") }
        waitForIdle()
        onNodeWithTag(EDITOR).assertTextEquals("")
        onNodeWithTag(EDITOR).performTextInput("new")
        waitForIdle()
        assertEquals("new", query.text)
    }

    @Test
    fun `losing focus drops the selection`() = runAniComposeUiTest {
        setEditor()
        focus(editor)
        runOnIdle { query = query.selectAll() }
        waitForIdle()
        assertEquals(TextRange(0, 3), query.selection)
        focus(elsewhere)
        assertEquals(TextFieldValue("abc", TextRange(3)), query)
    }

    @Test
    fun `composed without editing keeps the words but no selection`() = runAniComposeUiTest {
        query = query.selectAll()
        editing = false
        setEditor()
        assertEquals(TextFieldValue("abc", TextRange(3)), query)
    }

    /** 选区两头的拖柄: Compose 给它们挂的语义键是内部的, 按名字找; 只有光标时的那一颗不算 */
    private val selectionHandle = SemanticsMatcher("is a selection handle") { node ->
        node.config.any { (key, value) -> key.name == "SelectionHandleInfo" && "Selection" in value.toString() && "handle=Cursor" !in value.toString() }
    }

    private companion object {
        const val EDITOR = "editor"
    }
}
