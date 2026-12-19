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
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 选项框的按键 ([TvNativeOptionPanelView], 经 Compose 宿主 [TvNativeOptionPanel] 挂上; 订阅弹窗、版本偏好用它): 一打开落主按钮;
 * 一行里左右到头不动; 上下按行走落那一行选中的那颗、跳过没有能选的行; 第一行按上到「说明」、「说明」按下回第一行; 最后一行按下到下面那一排、
 * 那一排按下到主按钮、主按钮按上回那一排; 按住下停在最后一行; 落点给了一行的那颗时落它; 触屏上不拿焦点、点了就做, 勾选与选中写进读屏认的状态.
 */
class TvNativeOptionPanelNavigationTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    private val clicked = mutableListOf<String>()

    private var touch by mutableStateOf(false)
    private var details by mutableStateOf(false)
    private var direct by mutableStateOf(true)
    private var below by mutableStateOf(true)
    private var landingTarget by mutableStateOf<String?>(CONFIRM)
    private var landingSeq by mutableIntStateOf(0)
    private var withTabs by mutableStateOf(false)
    private var selectedTab by mutableStateOf("t1")
    private val tabSelections = mutableListOf<String>()

    private val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            clicked += id
            when (id) {
                HELP -> details = !details
                DIRECT -> direct = !direct
            }
        }

        override fun onTabSelected(id: String) {
            tabSelections += id
            selectedTab = id
        }
    }

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    /** 挂上选项框; 电视上等焦点落好 */
    private fun show(touchMode: Boolean = false, expect: String? = "Confirm") {
        touch = touchMode
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides touch, LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(720.dp)) { TvNativeOptionPanel(content(), listener) }
                    }
                }
            }
        }
        if (expect != null) host.waitUntil("一打开焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    private fun content() = TvNativeOptionPanelContent(
        header = TvNativeDialogHeader("Options", "Subject", trailing = listOf(TvNativeChip(HELP, "Help", selected = details))),
        rows = listOf(
            TvNativeOptionItem.Row(
                "r1", "First", listOf(TvNativeChip("a1", "A1"), TvNativeChip("a2", "A2", selected = true)),
                anchor = "a2", info = TvNativeOptionInfo(text = "first row"),
            ),
            // 没有能选的: 上下走时跳过
            TvNativeOptionItem.Row("r2", "Reading", listOf(TvNativeNote("note", "Reading", look = TvNativeNoteLook.CHIP))),
            TvNativeOptionItem.Row(
                "r3", "Third", listOf(TvNativeChip("b1", "B1"), TvNativeChip("b2", "B2", selected = true), TvNativeChip("b3", "B3")),
                anchor = "b2",
                info = TvNativeOptionInfo(listOf(TvNativeOptionInfoItem("B1", "one"), TvNativeOptionInfoItem("B2", "two"), TvNativeOptionInfoItem("B3", "three")), 1),
            ),
            TvNativeOptionItem.Row("r4", "Last", listOf(TvNativeChip("c1", "C1", selected = true)), anchor = "c1"),
        ),
        details = details,
        below = if (!below) emptyList() else listOf(TvNativeCheck(DIRECT, "Direct", checked = direct), TvNativeChip(PRESET, "Preset", role = TvNativeChipRole.OPENS)),
        summary = "What happens",
        buttons = listOf(TvNativeButtonSpec(CONFIRM, "Confirm")),
        landing = TvNativeLanding(landingTarget, fallback = listOf("a2"), token = landingSeq),
        tabs = if (withTabs) listOf(TvNativeGlassTab("t1", "Tab 1"), TvNativeGlassTab("t2", "Tab 2")) else emptyList(),
        selectedTab = selectedTab.takeIf { withTabs },
    )

    @Test
    fun `the main button goes up through the row below and the rows to the help chip and back down`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Direct")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "C1")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "B2")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "A2")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Help")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Help")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "A2")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "B2")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "C1")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Direct")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Confirm")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Confirm")
        assertEquals(emptyList(), clicked)
    }

    @Test
    fun `tabs sit under the title and the one the focus stays on is selected`() {
        withTabs = true
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Direct")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "C1")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "B2")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "A2")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Tab 1")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Help")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Tab 1")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Tab 2")
        host.waitUntil("焦点停在第二个签上一会儿就换过去") { tabSelections == listOf("t2") }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Tab 2")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "A2")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Tab 2")
        assertEquals(emptyList(), clicked)
    }

    @Test
    fun `left and right stay inside a row and inside the row below and the footer`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Confirm")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Confirm")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Direct")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Direct")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Preset")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Preset")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "C1")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "C1")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "B2")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "B3")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "B3")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "B2")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "B1")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "B1")
        // 离开这一行再回来落选中的那颗, 不落刚才那颗
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "A2")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "B2")
    }

    @Test
    fun `without the row below the last row goes down to the main button and the main button up to the last row`() {
        below = false
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "C1")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Confirm")
    }

    @Test
    fun `holding down walks the rows and stops on the last one`() {
        landingTarget = "a2"
        show(expect = "A2")
        host.keyDown(KeyEvent.KEYCODE_DPAD_DOWN)
        for (i in 1..6) host.keyDown(KeyEvent.KEYCODE_DPAD_DOWN, repeatCount = i)
        host.keyUp(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("C1", host.onMain { focusedText() }, "按住下停在最后一行, 不冲到下面那一排与主按钮")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Direct")
        host.keyDown(KeyEvent.KEYCODE_DPAD_UP)
        for (i in 1..6) host.keyDown(KeyEvent.KEYCODE_DPAD_UP, repeatCount = i)
        host.keyUp(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("A2", host.onMain { focusedText() }, "按住上回到最后一行后一路走到第一行停住, 不上到「说明」")
    }

    @Test
    fun `a landing on a row control lands there and a new token lands again`() {
        landingTarget = "b2"
        show(expect = "B2")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "C1")
        host.onMain {
            landingTarget = "a2"
            landingSeq++
        }
        host.waitUntil("换了令牌再落一次 (现在在 ${focusedText()})") { focusedText() == "A2" }
    }

    @Test
    fun `ok on the help chip toggles the comparison card`() {
        show()
        assertEquals(View.GONE, host.onMain { panel().infoForTest.visibility }, "收着时没有对比卡")
        repeat(5) { host.press(KeyEvent.KEYCODE_DPAD_UP) }
        host.waitUntil("走到「说明」") { focusedText() == "Help" }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("点开对比卡") { panel().infoForTest.visibility == View.VISIBLE }
        assertEquals(listOf(HELP), clicked)
        assertEquals("Help", host.onMain { focusedText() }, "焦点留在「说明」上")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "A2")
        assertEquals(listOf("first row"), host.onMain { panel().infoForTest.linesForTest })
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "B2")
        host.waitUntil("对比卡写第三行的各档") { panel().infoForTest.linesForTest.size == 3 }
    }

    @Test
    fun `ok on the check toggles it and the console reads checked and selected`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Direct")
        assertTrue(host.onMain { panel().childrenOf<TvNativeCheckView>().single().isChecked })
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("去掉了勾") { !panel().childrenOf<TvNativeCheckView>().single().isChecked }
        assertEquals(listOf(DIRECT), clicked)
        val selected = host.onMain { panel().childrenOf<TvNativeChipView>().filter { it.isSelected }.map { it.chip?.id } }
        assertEquals(listOf("a2", "b2", "c1"), selected, "选中的胶囊标了 isSelected (控制台读屏认它)")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Confirm")
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按了主按钮") { clicked == listOf(DIRECT, CONFIRM) }
    }

    @Test
    fun `touch mode leaves focus alone and taps act at once`() {
        show(touchMode = true, expect = null)
        host.waitUntil("行排出来了") { panel().childrenOf<TvNativeChipView>().any { it.chip?.id == "b3" && it.isLaidOut } }
        SystemClock.sleep(200)
        host.onMain {
            assertNull(panel().findFocus(), "触屏上不落焦点")
            assertTrue(panel().childrenOf<TvNativeChipView>().none { it.isFocusable }, "胶囊不能聚焦")
            assertTrue(panel().childrenOf<TvNativeCheckView>().none { it.isFocusable }, "勾选不能聚焦")
            assertTrue(panel().childrenOf<TvNativeButtonView>().none { it.isFocusable }, "按钮不能聚焦")
        }
        host.onMain { panel().childrenOf<TvNativeChipView>().first { it.chip?.id == "b3" }.performClick() }
        host.onMain { panel().childrenOf<TvNativeCheckView>().single().performClick() }
        host.onMain { panel().childrenOf<TvNativeButtonView>().single().performClick() }
        assertEquals(listOf("b3", DIRECT, CONFIRM), clicked)
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    private fun panel(): TvNativeOptionPanelView = assertNotNull(compose.findChild<TvNativeOptionPanelView>(), "没有画出选项框")

    /** 焦点所在那一颗的字; 在主线程上调 */
    private fun focusedText(): String? = compose.findChild<TvNativeOptionPanelView>()?.focusedText()

    private inline fun <reified T : View> View.findChild(): T? = allViews(this).firstOrNull { it is T } as T?

    private inline fun <reified T : View> View.childrenOf(): List<T> = allViews(this).filterIsInstance<T>()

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
        const val HELP = "help"
        const val DIRECT = "direct"
        const val PRESET = "preset"
        const val CONFIRM = "confirm"
    }
}
