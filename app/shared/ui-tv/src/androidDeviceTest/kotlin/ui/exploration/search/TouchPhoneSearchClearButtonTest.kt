/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.paging.PagingData
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.search_tv_results_all
import me.him188.ani.app.ui.lang.touch_phone_search_clear
import org.jetbrains.compose.resources.getString
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 手机搜索框的清除钮 ([TouchPhoneSearchClearButton]): 框里有字才出现; 结果态搜索词胶囊里点它只算清除, 不连带「点胶囊回去改词」;
 * 输入态点它清空输入并进编辑态 (输入框持焦, 接着打字). 要在竖屏手机模拟器上跑 (窄屏 + 触屏才是手机布局).
 */
class TouchPhoneSearchClearButtonTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView
    private val clearLabel = runBlocking { getString(Lang.touch_phone_search_clear) }
    private val allResultsLabel = runBlocking { getString(Lang.search_tv_results_all) }

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `results header clear button clears without editing the old query`() {
        var clears = 0
        var edits = 0
        show {
            TouchPhoneSearchResultsHeader(
                keywords = "孤独摇滚",
                hasFilters = false,
                titleFocusRequester = FocusRequester(),
                onEditQuery = { edits++ },
                onClearQuery = { clears++ },
                onOpenFilter = {},
                onFallbackFocused = {},
            )
        }
        host.waitUntil("清除钮出现") { clearNode() != null }
        tap { clearNode()!! }
        host.waitUntil("点清除钮算一次清除") { clears == 1 }
        assertEquals(0, host.onMain { edits }, "点清除钮不连带点到外面的搜索词胶囊")
    }

    @Test
    fun `results header without keywords has no clear button`() {
        show {
            TouchPhoneSearchResultsHeader(
                keywords = "",
                hasFilters = true,
                titleFocusRequester = FocusRequester(),
                onEditQuery = {},
                onClearQuery = {},
                onOpenFilter = {},
                onFallbackFocused = {},
            )
        }
        host.waitUntil("只按筛选浏览时写搜索结果") { nodes().any { allResultsLabel in it.texts() } }
        assertTrue(host.onMain { clearNode() == null })
    }

    @Test
    fun `input clear button empties the query and starts editing`() {
        val query = mutableStateOf(TextFieldValue("葬送的芙莉莲"))
        show {
            TvSearchInputPane(
                query = query.value,
                onQueryChange = { query.value = it },
                historyPager = flowOf(PagingData.empty()),
                suggestionsPager = { flowOf(PagingData.empty()) },
                onSubmit = {},
                fieldFocusRequester = FocusRequester(),
                onOpenFilter = {},
                hasFilters = false,
                remoteInputUrl = null,
                remotePhoneConnected = false,
                remoteKnownHost = null,
                remoteHostChanged = false,
                onResetRemoteAddress = {},
                onRemoveHistory = {},
                onClearHistory = {},
            )
        }
        host.waitUntil("框里有字时出现清除钮") { clearNode() != null }
        tap { clearNode()!! }
        host.waitUntil("输入清空, 输入框持焦") { query.value.text.isEmpty() && editorFocused() }
        host.waitUntil("清空后清除钮消失") { clearNode() == null }
    }

    @Test
    fun `input pane composed with startEditing focuses the editor`() {
        show {
            TvSearchInputPane(
                query = TextFieldValue(),
                onQueryChange = {},
                historyPager = flowOf(PagingData.empty()),
                suggestionsPager = { flowOf(PagingData.empty()) },
                onSubmit = {},
                fieldFocusRequester = FocusRequester(),
                onOpenFilter = {},
                hasFilters = false,
                remoteInputUrl = null,
                remotePhoneConnected = false,
                remoteKnownHost = null,
                remoteHostChanged = false,
                onResetRemoteAddress = {},
                onRemoveHistory = {},
                onClearHistory = {},
                startEditing = true,
            )
        }
        host.waitUntil("一组合出来输入框就持焦 (结果态点清除钮回来接着打字)") { editorFocused() }
    }

    private fun show(content: @Composable () -> Unit) {
        host.launch()
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(
                    LocalThemeSettings provides ThemeSettings.Default,
                    LocalTvTouchInputEnabled provides true,
                ) {
                    // 搜索框一行往上溢出一截 (见 TouchPhoneSearchResultsHeader), 离页顶留出地方
                    Box(Modifier.fillMaxSize().padding(top = 24.dp)) { content() }
                }
            }
        }
    }

    /**
     * 点一下语义节点的中心: 触屏的按下 / 抬起直接派给 ComposeView (坐标在它自己里面), 不经系统注入 —— 注入要按屏幕坐标找窗口,
     * 测试窗口与状态栏的位置随模拟器而变. [node] 在主线程上取.
     */
    private fun tap(node: () -> SemanticsNode) {
        host.onMain {
            val center = node().boundsInRoot.center
            val down = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, center.x, center.y, 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                compose.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        host.instrumentation.waitForIdleSync()
    }

    /** 整棵语义树 (未合并), 在主线程上调. */
    private fun nodes(): List<SemanticsNode> {
        val root = (compose.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
        return listOf(root) + root.descendants()
    }

    private fun SemanticsNode.descendants(): List<SemanticsNode> = children.flatMap { listOf(it) + it.descendants() }

    private fun SemanticsNode.texts(): List<String> = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** 清除钮那一项: 带清除描述的图标. */
    private fun clearNode(): SemanticsNode? =
        nodes().firstOrNull { clearLabel in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }

    private fun editorFocused(): Boolean = nodes().any {
        it.config.getOrNull(SemanticsProperties.Focused) == true && it.config.getOrNull(SemanticsProperties.EditableText) != null
    }
}
