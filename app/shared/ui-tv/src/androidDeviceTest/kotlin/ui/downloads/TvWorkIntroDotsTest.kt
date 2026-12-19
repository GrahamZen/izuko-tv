/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.data.models.subject.RatingInfo
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_series_intro_details
import me.him188.ani.app.ui.lang.tv_subscribe_series_intro_pick
import org.jetbrains.compose.resources.getString
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 简介弹窗 ([TvWorkIntroDialog]) 的换部与翻页圆点: 上下键换部 (按住的连发接着报, 标着是连发; 首尾循环、到头停住由调用方照 [tvCarouselTarget] 换),
 * 左右只在底下那一排里走、到头不动; 圆点竖在面板右边, 只指示 (不能聚焦); 一打开焦点直接落「选择」, 不先落「查看详情」.
 * 按键送进弹窗的窗口 (弹窗是单独的窗口, 焦点在它里面); 只看报出来的换部.
 */
class TvWorkIntroDotsTest {
    private val host = TvNativeTestHost()
    private val steps = mutableListOf<Pair<Int, Boolean>>()
    private var toggles = 0
    private val pickLabel = runBlocking { getString(Lang.tv_subscribe_series_intro_pick) }
    private val detailsLabel = runBlocking { getString(Lang.tv_subscribe_series_intro_details) }

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    /** 开弹窗, 等焦点落定; 给了 [frames] 时从开之前起每一帧记下焦点在哪一颗 (落定后停) */
    private fun show(frames: MutableList<String?>? = null) {
        var landed = false
        if (frames != null) {
            host.onMain {
                Choreographer.getInstance().postFrameCallback(object : Choreographer.FrameCallback {
                    override fun doFrame(frameTimeNanos: Long) {
                        frames += focusedOnMain()
                        if (!landed) Choreographer.getInstance().postFrameCallback(this)
                    }
                })
            }
        }
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    TvWorkIntroDialog(
                        TvSeriesEntry(2, "Work 2", SeriesWorkFormat.TV, AiringState.FINISHED, PackedDate(2022, 4, 9), 12),
                        pager = TvWorkIntroPager(3, 1, onStep = { by, held -> steps += by to held }),
                        content = TvWorkIntroContent.Loaded("Summary", RatingInfo.Empty),
                        focusDetails = false,
                        onDetails = {},
                        pick = TvWorkIntroPick(selected = false) { toggles++ },
                        onDismiss = {},
                    )
                }
            }
        }
        // 一打开焦点在「选择」(弹窗是单独的窗口, 等它拿到焦点)
        host.waitUntil("一打开焦点在「$pickLabel」(现在在 ${focused()})", timeoutMillis = 5000) { !host.activity.hasWindowFocus() && focusedOnMain() == pickLabel }
        // 再多记几帧: 落定以后不该再挪
        SystemClock.sleep(300)
        host.onMain { landed = true }
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在「$expect」(现在在 ${focused()})") { focusedOnMain() == expect }
    }

    /** 弹窗里焦点所在那个节点的字 (按钮的字); 在主线程上调 (waitUntil 里) */
    private fun focusedOnMain(): String? {
        for (window in WindowInspector.getGlobalWindowViews()) {
            val root = allViews(window).firstOrNull { it is ViewRootForTest } as ViewRootForTest? ?: continue
            val node = focusedNode(root.semanticsOwner.unmergedRootSemanticsNode) ?: continue
            return labelOf(node)
        }
        return null
    }

    private fun focused(): String? = host.onMain { focusedOnMain() }

    private fun focusedNode(node: SemanticsNode): SemanticsNode? {
        if (node.config.getOrNull(SemanticsProperties.Focused) == true) return node
        for (child in node.children) focusedNode(child)?.let { return it }
        return null
    }

    private fun labelOf(node: SemanticsNode): String {
        val parts = ArrayList<String>()
        fun collect(n: SemanticsNode) {
            n.config.getOrNull(SemanticsProperties.Text)?.forEach { parts += it.text }
            n.config.getOrNull(SemanticsProperties.ContentDescription)?.let { parts += it }
            n.children.forEach(::collect)
        }
        collect(node)
        return parts.joinToString(" ")
    }

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }

    // 验收 B4
    @Test
    fun `down and up step the works and the focus stays on its button`() {
        show()
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("按下换到后一部") { steps == listOf(1 to false) }
        assertEquals(pickLabel, focused(), "换部时焦点不动")
        host.press(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("按上换到前一部") { steps == listOf(1 to false, -1 to false) }
        assertEquals(pickLabel, focused())
        assertEquals(0, toggles, "上下不按下按钮")
    }

    // 验收 B4
    @Test
    fun `left and right only walk the buttons and stop at the ends`() {
        show()
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        SystemClock.sleep(300)
        assertEquals(pickLabel, focused(), "「选择」在最右: 再按右不动")
        press(KeyEvent.KEYCODE_DPAD_LEFT, detailsLabel)
        host.press(KeyEvent.KEYCODE_DPAD_LEFT)
        SystemClock.sleep(300)
        assertEquals(detailsLabel, focused(), "「查看详情」在最左: 再按左不动")
        assertTrue(steps.isEmpty(), "左右不换部")
        assertEquals(0, toggles, "左右不按下按钮")
    }

    @Test
    fun `holding down keeps stepping and reports the repeats as held`() {
        show()
        host.keyDown(KeyEvent.KEYCODE_DPAD_DOWN)
        for (i in 1..4) host.keyDown(KeyEvent.KEYCODE_DPAD_DOWN, repeatCount = i)
        host.keyUp(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("新按下的一下与四下连发都报了") { steps.size == 5 }
        assertEquals(listOf(1 to false) + List(4) { 1 to true }, steps, "按住的连发接着换, 标着是连发")
        assertEquals(pickLabel, focused(), "换部时焦点不动")
    }

    // 验收 B4
    @Test
    fun `opening lands on pick without passing details first`() {
        val frames = mutableListOf<String?>()
        show(frames)
        val seen = host.onMain { frames.toList() }
        assertTrue(seen.contains(pickLabel), "记到了落定的那一帧: $seen")
        assertFalse(seen.contains(detailsLabel), "一打开焦点不先落「$detailsLabel」: $seen")
    }

    // 验收 B4
    @Test
    fun `the dots stand on the right of the buttons and only show which work is open`() {
        show()
        host.onMain {
            val node = assertNotNull(dotsNode(), "画出圆点「2 / 3」")
            assertFalse(node.config.contains(SemanticsProperties.Focused), "圆点不能聚焦")
            val dots = node.boundsInRoot
            assertTrue(dots.height > dots.width, "竖着一排 ($dots)")
            val pick = assertNotNull(textNode(pickLabel), "「选择」那一颗").boundsInRoot
            assertTrue(dots.left >= pick.right, "在按钮右边 (圆点 $dots, 「选择」$pick)")
        }
    }

    /** 弹窗里字是 [text] 的那个节点; 在主线程上调 */
    private fun textNode(text: String): SemanticsNode? {
        fun find(node: SemanticsNode): SemanticsNode? {
            if (node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true) return node
            for (child in node.children) find(child)?.let { return it }
            return null
        }
        for (window in WindowInspector.getGlobalWindowViews()) {
            val root = allViews(window).firstOrNull { it is ViewRootForTest } as ViewRootForTest? ?: continue
            find(root.semanticsOwner.unmergedRootSemanticsNode)?.let { return it }
        }
        return null
    }

    /** 弹窗里描述是「2 / 3」的那个节点 (翻页圆点); 在主线程上调 */
    private fun dotsNode(): SemanticsNode? {
        fun find(node: SemanticsNode): SemanticsNode? {
            if (node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("2 / 3") == true) return node
            for (child in node.children) find(child)?.let { return it }
            return null
        }
        for (window in WindowInspector.getGlobalWindowViews()) {
            val root = allViews(window).firstOrNull { it is ViewRootForTest } as ViewRootForTest? ?: continue
            find(root.semanticsOwner.unmergedRootSemanticsNode)?.let { return it }
        }
        return null
    }
}
