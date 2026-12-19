/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.graphics.Rect
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.CENTERED_PANEL_WINDOW_DIM
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 面板弹窗叠面板弹窗的规矩 (AniPanelStack.kt): 下面那层给了 stackSameFrame 时, 在它内容里开的面板与它同宽同位置; 确认框照自己的大小;
 * 没给时照各自的大小. 叠上来的那层照常压暗 (不归零), 关掉回到下面那层.
 */
class TvPanelStackTest {
    private val host = TvNativeTestHost()
    private var child by mutableStateOf<Child?>(null)
    private val rects = HashMap<String, Rect>()
    private val windows = HashMap<String, View>()

    private enum class Child { PANEL, CONFIRM }

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    private fun show(sameFrame: Boolean) {
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    AniCenteredPanelDialog(onDismissRequest = {}, maxWidth = 900.dp, heightFraction = null, stackSameFrame = sameFrame) {
                        Tracked(PARENT, 300)
                        when (child) {
                            Child.PANEL -> AniCenteredPanelDialog(onDismissRequest = { child = null }, maxWidth = 600.dp, heightFraction = null) {
                                Tracked(CHILD, 100)
                            }

                            Child.CONFIRM -> AniCenteredPanelDialog(onDismissRequest = { child = null }, maxWidth = 600.dp, heightFraction = null, confirm = true) {
                                Tracked(CHILD, 100)
                            }

                            null -> {}
                        }
                    }
                }
            }
        }
        host.waitUntil("画出下面那层") { PARENT in rects }
    }

    /** 一块撑满面板宽、[heightDp] 高的内容, 记下它在屏幕上的框与所在的窗口 */
    @Composable
    private fun Tracked(name: String, heightDp: Int) {
        val view = LocalView.current
        Box(
            Modifier.fillMaxWidth().height(heightDp.dp).onGloballyPositioned { c ->
                val b = c.boundsInWindow()
                val at = IntArray(2).also { view.rootView.getLocationOnScreen(it) }
                rects[name] = Rect(at[0] + b.left.toInt(), at[1] + b.top.toInt(), at[0] + b.right.toInt(), at[1] + b.bottom.toInt())
                windows[name] = view.rootView
            },
        )
    }

    private fun open(which: Child) {
        rects.remove(CHILD)
        host.onMain { child = which }
        host.waitUntil("叠上来的那层拿到窗口焦点") { windows[CHILD]?.hasWindowFocus() == true && CHILD in rects }
    }

    private fun dimOf(name: String): Float? = host.onMain { (windows[name]?.layoutParams as? WindowManager.LayoutParams)?.dimAmount }

    @Test
    fun `a panel opened in a same frame panel takes its width and position and still dims`() {
        show(sameFrame = true)
        open(Child.PANEL)
        val parent = assertNotNull(rects[PARENT])
        val stacked = assertNotNull(rects[CHILD])
        assertEquals(parent.left, stacked.left, "同宽同位置: 左边对齐")
        assertEquals(parent.width(), stacked.width(), "同宽 (不照自己的 600dp)")
        assertEquals(parent.top, stacked.top, "同位置: 内容从同一处起")
        assertEquals(CENTERED_PANEL_WINDOW_DIM, dimOf(CHILD), "叠上来的照常压暗 (下面那层跟着被压暗)")
        host.press(KeyEvent.KEYCODE_BACK)
        host.waitUntil("返回关掉叠上来的, 回到下面那层") { child == null && windows[PARENT]?.hasWindowFocus() == true }
    }

    @Test
    fun `a confirm keeps its own size on a same frame panel`() {
        show(sameFrame = true)
        open(Child.CONFIRM)
        val parent = assertNotNull(rects[PARENT])
        val confirm = assertNotNull(rects[CHILD])
        assertTrue(confirm.width() < parent.width(), "确认框照自己的大小: ${confirm.width()} / ${parent.width()}")
        assertEquals(CENTERED_PANEL_WINDOW_DIM, dimOf(CHILD))
    }

    @Test
    fun `without same frame a panel opened inside keeps its own size`() {
        show(sameFrame = false)
        open(Child.PANEL)
        val parent = assertNotNull(rects[PARENT])
        val stacked = assertNotNull(rects[CHILD])
        assertTrue(stacked.width() < parent.width(), "照自己的 600dp: ${stacked.width()} / ${parent.width()}")
        assertEquals(CENTERED_PANEL_WINDOW_DIM, dimOf(CHILD))
    }

    private companion object {
        const val PARENT = "parent"
        const val CHILD = "child"
    }
}
