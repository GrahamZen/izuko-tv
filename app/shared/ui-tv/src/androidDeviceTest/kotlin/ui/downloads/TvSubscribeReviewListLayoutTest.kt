/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCellItemView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativePanelGridView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 「这几部作品」那一页 ([TvSubscribeReviewListBody], 挂法同逐部查看里作品列表那个窗口: 宽档、照最大高) 的排版: 面板高度固定 (几部都一样高); 部数少时格子从上往下排, 每一格完整露出、
 * 互不重叠; 打开时焦点落在看着的那一部, 放得下时不滚 (前面的照样看得见); 部数多了在固定的高里滚, 露出来的都是整行 (不裁半行);
 * 底下那一行贴底 (边距同面板的下边距), 多出来的高留在网格与它之间.
 */
class TvSubscribeReviewListLayoutTest {
    private val host = TvNativeTestHost()
    private lateinit var state: TvSubscribeReviewState

    /** 面板里给这一页的高 (撑满面板的那一层) */
    @Volatile
    private var hostHeight = 0

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    /** 挂上 [count] 部的列表弹窗, 看着的是第 [current] 部; 等焦点落在它上面 */
    private fun show(count: Int, current: Int) {
        val ids = (1..count).toList()
        state = TvSubscribeReviewState(ids, current).also { s ->
            for (id in ids) s.details[id] = detailsOf(id)
            s.onWorks(ids.map { TvSubscribeReviewWork(it) })
        }
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    // 同逐部查看里作品列表那个窗口: 一个面板, 照最大高定高
                    AniCenteredPanelDialog(onDismissRequest = {}, maxWidth = TV_SUBSCRIBE_DIALOG_WIDE) {
                        Box(Modifier.fillMaxHeight().onGloballyPositioned { hostHeight = it.size.height }) { TvSubscribeReviewListBody(state) }
                    }
                }
            }
        }
        host.waitUntil("打开时焦点落在第 $current 部 (现在在 ${focused()})", timeoutMillis = 8000) { focused() == "Work $current" }
        // 滚动停下来再量
        host.waitUntil("列表停稳") { grid()?.scrollState == 0 }
    }

    @Test
    fun `two works show both cells whole and the focus on the current one`() {
        show(count = 2, current = 2)
        assertWholeRows(expected = listOf("Work 1", "Work 2"))
    }

    @Test
    fun `five works show every cell whole`() {
        show(count = 5, current = 4)
        assertWholeRows(expected = (1..5).map { "Work $it" })
    }

    @Test
    fun `the dialog keeps one height whatever the number of works`() {
        show(count = 2, current = 1)
        val few = host.onMain { panel()!!.height }
        host.onMain { host.root.removeAllViews() }
        show(count = 30, current = 1)
        val many = host.onMain { panel()!!.height }
        assertEquals(many, few, "部数少时弹窗也照部数多时的高")
    }

    @Test
    fun `the line at the bottom keeps to the bottom edge and the spare height stays above it`() {
        show(count = 2, current = 1)
        host.onMain {
            val panel = panel()!!
            assertEquals(hostHeight, panel.height, "列表框取面板给的整个高")
            val line = bottomLine()
            val panelBox = screenRect(panel)
            val lineBox = screenRect(line)
            assertEquals(panel.pickBottomPaddingForTest, panelBox.bottom - lineBox.bottom, "底下那一行贴底, 边距同面板的下边距")
            assertTrue(lineBox.top > screenRect(grid()!!).bottom, "多出来的高留在网格与底下那一行之间")
        }
    }

    @Test
    fun `many works scroll inside the fixed height by whole rows`() {
        show(count = 30, current = 1)
        assertWholeRows(expected = null)
        // 一路按下走到底: 每一步露出来的都是整行
        repeat(12) {
            host.press(KeyEvent.KEYCODE_DPAD_DOWN)
            host.waitUntil("列表停稳") { grid()?.scrollState == 0 }
            assertWholeRows(expected = null)
        }
    }

    /** 列表里露出来的格子 (露出来一点的也算) 都整格在列表框里、互不重叠; 给了 [expected] 时露出来的正好是这几部 */
    private fun assertWholeRows(expected: List<String>?) = host.onMain {
        val grid = grid()!!
        // 都按屏幕坐标比 (弹窗是单独的窗口)
        val box = screenRect(grid)
        val shown = cells().filter { cell -> cell.isShown && Rect.intersects(screenRect(cell), box) }
        assertTrue(shown.isNotEmpty(), "列表里一格都没露出来")
        val rects = shown.map(::screenRect)
        for ((cell, rect) in shown.zip(rects)) {
            assertTrue(rect.top >= box.top && rect.bottom <= box.bottom, "「${cell.item?.label}」没有整格露出来: $rect, 列表框 $box")
        }
        for (i in rects.indices) for (j in i + 1 until rects.size) {
            assertTrue(!Rect.intersects(rects[i], rects[j]), "「${shown[i].item?.label}」与「${shown[j].item?.label}」重叠: ${rects[i]} / ${rects[j]}")
        }
        if (expected != null) assertEquals(expected.toSet(), shown.mapNotNull { it.item?.label }.toSet())
    }

    /** [view] 在屏幕上占的框 (连平移) */
    private fun screenRect(view: View): Rect {
        val at = IntArray(2).also { view.getLocationOnScreen(it) }
        return Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
    }

    /**
     * 弹窗里的列表框, 只认拿着窗口焦点的窗口: 弹窗里先有焦点、窗口焦点后到, 这之间按的键送进下面的活动窗口, 弹窗收不到;
     * 前一条测试没关的弹窗 (活动还在退) 也不会被量到. 窗口焦点到了才算打开好; 没有为 null
     */
    private fun panel(): TvNativeListPanelView? =
        WindowInspector.getGlobalWindowViews().filter { it.hasWindowFocus() }
            .firstNotNullOfOrNull { window -> allViews(window).firstOrNull { it is TvNativeListPanelView } } as TvNativeListPanelView?

    private fun grid(): TvNativePanelGridView? = panel()?.let { allViews(it).firstOrNull { v -> v is TvNativePanelGridView } as TvNativePanelGridView? }

    private fun cells(): List<TvNativeCellItemView> = grid()?.let { allViews(it).filterIsInstance<TvNativeCellItemView>() }.orEmpty()

    /** 底下那一行 (焦点那一部订成了什么样: 「Work 1 · …」), 在网格外面 */
    private fun bottomLine(): TextView {
        val inGrid = allViews(grid()!!).toSet()
        return allViews(panel()!!).filterIsInstance<TextView>().first { it !in inGrid && it.isShown && it.text.startsWith("Work ") }
    }

    private fun focused(): String? = panel()?.focusedText()

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }

    private companion object {
        fun detailsOf(id: Int) = TvSubscribeReviewDetails(
            title = "Work $id",
            headline = TvSubscribeHeadline.Finished(total = 12),
            options = TvSubscribeOptions(finished = true, hasAired = true),
            initialDownload = TvDownloadPick.Off,
            versions = TvSubscribeReviewVersions(VersionMode.AUTO, auto = testPicked("ANi 1080P", "bt")),
        )
    }
}
