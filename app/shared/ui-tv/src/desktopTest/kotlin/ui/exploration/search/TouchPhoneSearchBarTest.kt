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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneSearchTabRoot
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTabStacks
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.search_tv_clear_history
import me.him188.ani.app.ui.lang.search_tv_results_all
import me.him188.ani.app.ui.lang.touch_phone_search_clear
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 手机搜索框 ([TouchPhoneSearchBar]): 点进去、全选时下面的搜索结果留着, 字改了才换成候选; 不打字了焦点交给框. */
class TouchPhoneSearchBarTest {
    private var query by mutableStateOf(TextFieldValue("abc", TextRange(3)))
    private var results by mutableStateOf(true)
    private val submitted = mutableListOf<String>()
    private var historyClears = 0
    private val state = TouchPhoneSearchBarState(FocusRequester())
    private val card = FocusRequester()

    private fun AniComposeUiTest.setBar() {
        setContent {
            CompositionLocalProvider(
                LocalTvTouchInputEnabled provides true,
                LocalTouchPhoneSearchTabRoot provides true,
                LocalThemeSettings provides ThemeSettings.Default,
            ) {
                TouchPhoneSearchReselectEffect {
                    query = query.selectAll()
                    state.startEditing()
                }
                Column {
                    TouchPhoneSearchBar(
                        state = state,
                        query = query,
                        onQueryChange = { query = it },
                        onEdited = { results = false },
                        onSubmit = { submitted += it },
                        onResults = results,
                        hasFilters = false,
                        onOpenFilter = {},
                        onClearHistory = { historyClears++ },
                    )
                    Box(Modifier.size(10.dp).focusRequester(card).focusable().testTag(CARD))
                }
            }
        }
        waitForIdle()
    }

    // 没在打字时输入框只读, 没有「可写字」那个动作, 按可编辑文本找
    private val AniComposeUiTest.editor get() = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))

    @Test
    fun `tapping the box starts typing over the results`() = runAniComposeUiTest {
        setBar()
        editor.assertIsNotFocused()
        editor.performTouchInput { click() }
        waitForIdle()
        editor.assertIsFocused()
        assertTrue(state.editing)
        assertTrue(results, "只是点进去: 结果留着")
        editor.performTextInput("d")
        waitForIdle()
        assertEquals("abcd", query.text)
        assertFalse(results, "字改了: 换成候选")
        editor.assertIsFocused()
    }

    @Test
    fun `tapping the search tab again selects the words over the results`() = runAniComposeUiTest {
        val navigator = AniNavigator().apply { setBackStack(mutableStateListOf<NavRoutes>(NavRoutes.Main(MainScreenPage.Exploration))) }
        TouchPhoneTabStacks.selectRoot(TouchPhoneTab.Search, navigator)
        setBar()
        assertFalse(state.editing, "刚切到搜索标签不打字")
        runOnIdle { TouchPhoneTabStacks.select(TouchPhoneTab.Search, navigator) }
        waitForIdle()
        editor.assertIsFocused()
        assertEquals(TextFieldValue("abc", TextRange(0, 3)), query)
        assertTrue(results, "全选: 结果留着")
        editor.performTextInput("x")
        waitForIdle()
        assertEquals("x", query.text)
        assertFalse(results)
    }

    @Test
    fun `clear button empties the words and keeps typing`() = runAniComposeUiTest {
        setBar()
        onNodeWithContentDescription(label(Lang.touch_phone_search_clear)).performTouchInput { click() }
        waitForIdle()
        assertEquals("", query.text)
        assertFalse(results)
        editor.assertIsFocused()
        onNodeWithContentDescription(label(Lang.touch_phone_search_clear)).assertDoesNotExist()
    }

    @Test
    fun `clearing the history does not start typing`() = runAniComposeUiTest {
        query = TextFieldValue()
        results = false
        state.showsHistory = true
        setBar()
        onNodeWithContentDescription(label(Lang.search_tv_clear_history)).performTouchInput { click() }
        waitForIdle()
        assertEquals(1, historyClears)
        assertFalse(state.editing)
    }

    @Test
    fun `submitting reports the words and stopping leaves the focus on the box`() = runAniComposeUiTest {
        setBar()
        editor.performTouchInput { click() }
        waitForIdle()
        editor.performImeAction()
        assertEquals(listOf("abc"), submitted)
        runOnIdle { state.stopEditing() }
        waitForIdle()
        editor.assertIsNotFocused()
        assertTrue(results)
        // 焦点在框上: 再要一次还进得去输入框
        runOnIdle { state.startEditing() }
        waitForIdle()
        editor.assertIsFocused()
    }

    @Test
    fun `focus taken by a card ends typing`() = runAniComposeUiTest {
        setBar()
        editor.performTouchInput { click() }
        waitForIdle()
        runOnIdle { card.requestFocus() }
        waitForIdle()
        onNodeWithTag(CARD).assertIsFocused()
        assertFalse(state.editing)
        assertTrue(results)
    }

    @Test
    fun `results without words say so`() = runAniComposeUiTest {
        query = TextFieldValue()
        setBar()
        onNodeWithText(label(Lang.search_tv_results_all)).assertExists()
    }

    private fun label(resource: StringResource) = runBlocking { getString(resource) }

    private companion object {
        const val CARD = "card"
    }
}
