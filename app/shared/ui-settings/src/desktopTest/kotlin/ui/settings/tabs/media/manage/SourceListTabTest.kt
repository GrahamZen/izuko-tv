/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.datasources.api.source.MediaSourceInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SourceListTabTest {
    private val sources = mutableStateOf(
        listOf(
            source("own", subscription = null),
            source("sub1", subscription = "x"),
            source("sub2", subscription = "x", enabled = false),
        ),
    )
    private val state = SourceListState()
    private val opened = mutableListOf<String>()
    private val deleted = mutableListOf<String>()

    private fun source(id: String, subscription: String?, enabled: Boolean = true) =
        ManagedSource(id, MediaSourceInfo(id), ManagedSourceType.ONLINE, enabled, subscription, subscription?.let { "Sub" })

    private fun setEnabled(ids: List<String>, enabled: Boolean) {
        sources.value = sources.value.map { if (it.id in ids) it.copy(enabled = enabled) else it }
    }

    private fun test(block: AniComposeUiTest.() -> Unit) = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                SourceListTab(
                    sources.value, state, testerOf = { null }, onSetEnabled = ::setEnabled, onOpen = { opened += it.id }, onReorder = {},
                    contentPadding = PaddingValues(),
                )
                val selected = state.selected
                if (selected != null) SourceSelectionBar(
                    sources.value.filter { it.id in selected },
                    onSetEnabled = { on -> setEnabled(selected.toList(), on) },
                    onTest = {},
                    onExport = {},
                    onDelete = { deleted += selected },
                )
            }
        }
        block()
    }

    private fun AniComposeUiTest.row(id: String) = onNodeWithTag(SourceListTestTags.row(id))
    private fun AniComposeUiTest.switch(id: String) = onNodeWithTag(SourceListTestTags.switch(id), useUnmergedTree = true)

    @Test
    fun `the switch turns a source off without opening it`() = test {
        switch("own").assertIsOn().performClick()
        switch("own").assertIsOff()
        runOnIdle { assertEquals(emptyList(), opened) }
        row("own").performClick()
        runOnIdle { assertEquals(listOf("own"), opened) }
    }

    @Test
    fun `a group is turned on and off as a whole and can be folded`() = test {
        runOnIdle { state.grouping = ManagedSourceGrouping.ORIGIN }
        val group = SourceListTestTags.group(ManagedSourceGroupKey.Origin("x", "Sub"))
        val checkbox = onNode(isToggleable() and hasAnyAncestor(hasTestTag(group)), useUnmergedTree = true)
        // 开着一半: 先全部打开
        checkbox.performClick()
        runOnIdle { assertEquals(listOf(true, true, true), sources.value.map { it.enabled }) }
        checkbox.performClick()
        runOnIdle { assertEquals(listOf(true, false, false), sources.value.map { it.enabled }) }

        onNodeWithTag(group).performClick()
        row("sub1").assertDoesNotExist()
        row("own").assertExists()
        // 搜索时都展开
        onNodeWithTag(SourceListTestTags.SEARCH).performClick()
        onNodeWithTag(SourceListTestTags.SEARCH).performTextInput("sub")
        row("sub1").assertExists()
        row("own").assertDoesNotExist()
    }

    // 收起菜单时系统会替页面找焦点, 落到搜索框键盘就弹出来
    @Test
    fun `the search field takes focus only when it is touched`() = test {
        val search = onNodeWithTag(SourceListTestTags.SEARCH)
        search.performSemanticsAction(SemanticsActions.RequestFocus)
        search.assertIsNotFocused()
        search.performClick()
        search.assertIsFocused()
    }

    @Test
    fun `long press selects and the bar works on what is selected`() = test {
        row("sub2").performTouchInput { longClick() }
        runOnIdle { assertEquals(setOf("sub2"), state.selected) }
        // 选中的都停用着: 没有可停用的
        onNodeWithTag(SourceSelectionBarTestTags.DISABLE).assertIsNotEnabled()
        row("sub1").performClick()
        runOnIdle {
            assertEquals(setOf("sub1", "sub2"), state.selected)
            assertEquals(emptyList(), opened)
        }
        onNodeWithTag(SourceSelectionBarTestTags.ENABLE).performClick()
        runOnIdle { assertEquals(listOf(true, true, true), sources.value.map { it.enabled }) }
        onNodeWithTag(SourceSelectionBarTestTags.DELETE).performClick()
        runOnIdle {
            assertEquals(listOf("sub1", "sub2"), deleted.sorted())
            state.stopSelecting()
        }
        switch("own").assertExists()
        runOnIdle { assertNull(state.selected) }
    }
}
