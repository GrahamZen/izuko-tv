/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 一行一项的列表框 (版本列表) 的翻页圆点 ([TvNativeListPanelContent.dots], 宿主给了 onStep 外面包 [TvNativeEdgeStepView]):
 * 在列表下面正中, 不能聚焦 (签上按上直接到标题行的「更改版本偏好」); 签与列表里左右先换签, 签到头再按换部; 多于 10 部时右边接「第几 / 共几」;
 * 触屏上点别的点报第几个, 点当前那个不做事.
 */
class TvNativeListPanelDotsTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView
    private val clicked = mutableListOf<String>()
    private val steps = mutableListOf<Pair<Boolean, Boolean>>()
    private val pages = mutableListOf<Int>()
    private var touch by mutableStateOf(false)
    private var count by mutableIntStateOf(4)
    private var current by mutableIntStateOf(0)
    private var tab by mutableStateOf("tab-a")

    private val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            clicked += id
        }

        override fun onTabSelected(id: String) {
            tab = id
        }

        override fun onPage(id: String, index: Int) {
            pages += index
            current = index
        }
    }

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    private fun show(touchMode: Boolean = false, works: Int = 4) {
        touch = touchMode
        count = works
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides touch, LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(880.dp).height(520.dp)) {
                            TvNativeListPanel(content(), listener, Modifier.fillMaxHeight(), onStep = { forward, held ->
                                steps += forward to held
                                current = (current + if (forward) 1 else -1).coerceIn(0, count - 1)
                            })
                        }
                    }
                }
            }
        }
        if (touchMode) {
            host.waitUntil("画出圆点") { panel()?.dotsForTest?.isShown == true }
        } else {
            host.waitUntil("一打开焦点在第一行 (现在在 ${focused()})") { focusedOnMain() == "Row 1" }
        }
    }

    private fun content() = TvNativeListPanelContent(
        header = TvNativeDialogHeader("Versions", "Work ${current + 1}", trailing = listOf(TvNativeChip(PREFS, "Prefs", role = TvNativeChipRole.OPENS))),
        items = (1..3).map { TvNativeListItem.Choice("row-$it", "Row $it") },
        tabs = listOf(TvNativeGlassTab("tab-a", "A"), TvNativeGlassTab("tab-b", "B")),
        selectedTab = tab,
        landing = TvNativeLanding(target = "row-1", token = 0),
        dots = TvPagerDots(DOTS, count = count, current = current),
    )

    @Test
    fun `the dots sit below the list in the middle and do not take focus`() {
        show()
        host.onMain {
            val panel = panel()!!
            val dots = panel.dotsForTest
            assertFalse(dots.isFocusable, "圆点不能聚焦")
            assertEquals("1 / 4", dots.contentDescription)
            val grid = allViews(panel).first { it is TvNativePanelGridView }
            val panelBox = IntArray(2).also { panel.getLocationOnScreen(it) }
            val gridBox = IntArray(2).also { grid.getLocationOnScreen(it) }
            val dotsBox = IntArray(2).also { dots.getLocationOnScreen(it) }
            assertTrue(dotsBox[1] >= gridBox[1] + grid.height, "圆点在列表下面")
            assertTrue(dotsBox[1] + dots.height <= panelBox[1] + panel.height, "圆点在面板里")
            assertTrue(abs(dotsBox[0] + dots.width / 2f - (panelBox[0] + panel.width / 2f)) <= 1f, "圆点照面板居中")
        }
        press(KeyEvent.KEYCODE_DPAD_UP, "A")
        press(KeyEvent.KEYCODE_DPAD_UP, "Prefs")
        press(KeyEvent.KEYCODE_DPAD_DOWN, "A")
    }

    @Test
    fun `left and right walk the tabs first and step works at their ends`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_RIGHT, "B")
        assertTrue(steps.isEmpty(), "还能往右换签: 先换签, 不换部")
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("签到头再按右换到下一部") { steps == listOf(true to false) }
        assertEquals("B", focused(), "换部时焦点不动")
        host.waitUntil("圆点的当前那个跟着换") { panel()?.dotsForTest?.dots?.current == 1 }
        host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        for (i in 1..4) host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = i)
        host.keyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("新按下的一下与四下连发都报了") { steps.size == 6 }
        assertEquals(listOf(true to false, true to false) + List(4) { true to true }, steps, "签到头起手的按住: 连发接着换部, 标着是连发")
    }

    @Test
    fun `the counter joins the dots above ten works`() {
        show(works = 12)
        host.onMain {
            val dots = panel()!!.dotsForTest
            assertEquals("1 / 12", dots.contentDescription)
            val geometry = TvPagerDotsGeometry.of(Density(host.activity))
            assertTrue(dots.width > geometry.width(12), "圆点右边接「第几 / 共几」")
        }
    }

    @Test
    fun `on touch a tap on another dot reports it and a tap on the current one does nothing`() {
        show(touchMode = true)
        assertFalse(host.onMain { panel()!!.dotsForTest.isFocusable })
        tapDot(2)
        host.waitUntil("点第三个点报 2") { pages == listOf(2) }
        // 圆点换上新的当前那个以后再点
        host.waitUntil("圆点的当前那个换成第三个") { panel()?.dotsForTest?.dots?.current == 2 }
        tapDot(2)
        host.onMain { }
        assertEquals(listOf(2), host.onMain { pages.toList() }, "点当前那个不报")
        assertTrue(host.onMain { clicked.isEmpty() }, "点圆点不按别的")
    }

    private fun tapDot(index: Int) = host.onMain {
        val view = panel()!!.dotsForTest
        val dots = assertNotNull(view.dots)
        val geometry = TvPagerDotsGeometry.of(Density(host.activity))
        val dot = tvPagerDotsLayout(dots.count, dots.current, geometry).first { it.index == index }
        val x = (view.width - geometry.width(dots.count)) / 2f + dot.centerX
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, view.height / 2f, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focused()})") { focusedOnMain() == expect }
    }

    private fun panel(): TvNativeListPanelView? = allViews(compose).firstOrNull { it is TvNativeListPanelView } as TvNativeListPanelView?

    /** 焦点所在那一个的字; 在主线程上调 (waitUntil 里) */
    private fun focusedOnMain(): String? = panel()?.focusedText()

    /** 焦点所在那一个的字; 在测试线程上调 */
    private fun focused(): String? = host.onMain { focusedOnMain() }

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
        const val DOTS = "dots"
        const val PREFS = "prefs"
    }
}
