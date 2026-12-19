/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 确认框的按键 ([TvNativeConfirmPanelView], 经 Compose 宿主 [TvNativeConfirmPanel] 挂上; 取消订阅、删除下载这类确认用它):
 * 落点; 按钮排一行左右走、勾选一个一行在上面、到头不动、最后一个勾选按下到最右那颗、按住不跨块; 按勾选报点、换勾焦点不动; 只认在这里新按下的确定键;
 * 按钮靠右、换字不挪; 勾选与几句靠左; 触屏上不拿焦点、点了就做, 读屏读得到字与勾没勾.
 */
class TvNativeConfirmPanelTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    private val clicked = mutableListOf<String>()

    private var touch by mutableStateOf(false)
    private var withChecks by mutableStateOf(true)
    private var series by mutableStateOf(false)
    private var delete by mutableStateOf(false)
    private var landingTarget by mutableStateOf<String?>(CONFIRM)

    private val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            clicked += id
            when (id) {
                SERIES -> series = !series
                DELETE -> delete = !delete
            }
        }
    }

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    /** 挂上确认框; 电视上等焦点落好 */
    private fun show(touchMode: Boolean = false, expect: String? = "Unsubscribe") {
        touch = touchMode
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides touch, LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(720.dp)) { TvNativeConfirmPanel(content(), listener) }
                    }
                }
            }
        }
        if (expect != null) host.waitUntil("一打开焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    private fun content() = TvNativeConfirmPanelContent(
        header = TvNativeDialogHeader("Unsubscribe from it?"),
        lines = listOf("Two episodes stop downloading.", "Other users also subscribe."),
        checks = if (!withChecks) emptyList() else listOf(
            TvNativeCheck(SERIES, "Also the other work in the series", checked = series),
            TvNativeCheck(DELETE, "Also delete 3 downloaded episodes", checked = delete),
        ),
        note = if (delete) "3 episodes will be deleted." else "Downloads are kept.",
        buttons = listOf(
            TvNativeButtonSpec(CANCEL, "Cancel"),
            TvNativeButtonSpec(CONFIRM, if (delete) "Unsubscribe and delete" else "Unsubscribe", danger = delete, widthLabels = listOf("Unsubscribe", "Unsubscribe and delete")),
        ),
        landing = TvNativeLanding(landingTarget, token = Unit),
    )

    @Test
    fun `buttons walk left and right and the checks sit above them`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Unsubscribe")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Unsubscribe")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Cancel")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Cancel")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Also delete 3 downloaded episodes")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Also the other work in the series")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Also the other work in the series")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Also the other work in the series")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Also delete 3 downloaded episodes")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Unsubscribe")
        assertEquals(emptyList(), clicked)
    }

    @Test
    fun `holding down stops on the last check and does not reach the buttons`() {
        landingTarget = SERIES
        show(expect = "Also the other work in the series")
        hold(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("Also delete 3 downloaded episodes", host.onMain { focusedText() }, "按住下停在最后一个勾选")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Unsubscribe")
    }

    @Test
    fun `a landing on a check lands there`() {
        landingTarget = DELETE
        show(expect = "Also delete 3 downloaded episodes")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Unsubscribe")
    }

    @Test
    fun `without a target the first button is the landing`() {
        landingTarget = null
        show(expect = "Cancel")
    }

    @Test
    fun `buttons without checks stop at the ends`() {
        withChecks = false
        landingTarget = CANCEL
        show(expect = "Cancel")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Cancel")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Cancel")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Cancel")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Unsubscribe")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Unsubscribe")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Cancel")
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按了「取消」") { clicked == listOf(CANCEL) }
    }

    @Test
    fun `ok on a check flips it in place and the main button follows`() {
        landingTarget = DELETE
        show(expect = "Also delete 3 downloaded episodes")
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("勾上了, 读屏认 isChecked") { panel().checksForTest[1].isChecked }
        assertEquals(listOf(DELETE), clicked)
        assertEquals("Also delete 3 downloaded episodes", focusedTextOnMain(), "焦点留在那一个上")
        host.waitUntil("主按钮换成「并删除」, 下面一句跟着换") {
            panel().buttonsForTest.buttons[1].text == "Unsubscribe and delete" && "3 episodes will be deleted." in panel().linesForTest
        }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("再按去掉勾") { !panel().checksForTest[1].isChecked }
    }

    @Test
    fun `checks line up as one column on the left`() {
        show()
        host.waitUntil("排好") { !panel().isLayoutRequested }
        host.onMain {
            val (a, b) = panel().checksForTest
            val inset = (24 * host.activity.resources.displayMetrics.density).toInt()
            assertEquals(a.left, b.left, "勾选框上下对齐")
            assertTrue(abs(a.left - inset) <= 1, "靠左, 同几句缩进: ${a.left}")
            assertTrue(b.top > a.bottom, "一个一行")
        }
    }

    @Test
    fun `ok counts only when it was pressed here`() {
        show()
        // 打开弹窗的那次确定键: 只收到抬起
        host.keyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        // 在别处按住、连发进来的
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 3)
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 4)
        host.keyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(emptyList(), clicked, "不是在这里新按下的确定键不算")
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("新按下的确定键算一次") { clicked == listOf(CONFIRM) }
    }

    @Test
    fun `buttons sit in one row at the end and stay put when the label changes`() {
        show()
        host.waitUntil("排好") { !panel().isLayoutRequested }
        val before = host.onMain {
            val group = panel().buttonsForTest
            val inset = (24 * host.activity.resources.displayMetrics.density).toInt()
            assertTrue(abs(panel().width - inset - group.right) <= 1, "靠右, 右缘内缩: ${group.right} / ${panel().width}")
            assertEquals(group.buttons[0].top, group.buttons[1].top, "排一行")
            assertTrue(group.buttons[0].right <= group.buttons[1].left, "「取消」在左, 要做的那件事在右")
            group.buttons.map { it.left to it.width }
        }
        host.onMain { delete = true }
        host.waitUntil("换成「并删除」") { panel().buttonsForTest.buttons[1].text == "Unsubscribe and delete" }
        host.waitUntil("排好") { !panel().isLayoutRequested }
        assertEquals(before, host.onMain { panel().buttonsForTest.buttons.map { it.left to it.width } }, "换字整排不挪")
        assertEquals("Unsubscribe and delete", focusedTextOnMain(), "焦点留在那一颗上")
    }

    @Test
    fun `touch mode leaves focus alone and taps act at once`() {
        show(touchMode = true, expect = null)
        host.waitUntil("排出来了") { panel().checksForTest.firstOrNull()?.isLaidOut == true }
        host.onMain {
            assertNull(panel().findFocus(), "触屏上不落焦点")
            assertTrue(panel().checksForTest.none { it.isFocusable }, "勾选不能聚焦")
            assertTrue(panel().buttonsForTest.buttons.none { it.isFocusable }, "按钮不能聚焦")
        }
        host.onMain { panel().checksForTest[0].performClick() }
        host.waitUntil("勾上了, 读屏认 isChecked") { panel().checksForTest[0].isChecked }
        host.onMain { panel().buttonsForTest.buttons[0].performClick() }
        assertEquals(listOf(SERIES, CANCEL), clicked)
    }

    @Test
    fun `the console reads the title the lines the checks and the note`() {
        show()
        val texts = host.onMain { allViews(panel()).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.map { it.text.toString() } }
        assertTrue("Unsubscribe from it?" in texts, "标题: $texts")
        assertEquals(listOf("Two episodes stop downloading.", "Other users also subscribe.", "Downloads are kept."), host.onMain { panel().linesForTest })
        assertTrue("Also the other work in the series" in texts && "Also delete 3 downloaded episodes" in texts, "勾选上的字: $texts")
        assertFalse(host.onMain { panel().checksForTest.any { it.isChecked } })
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    /** 按住 [keyCode]: 按下, 连发五次, 抬起 */
    private fun hold(keyCode: Int) {
        host.keyDown(keyCode)
        for (i in 1..5) host.keyDown(keyCode, repeatCount = i)
        host.keyUp(keyCode)
    }

    private fun panel(): TvNativeConfirmPanelView = assertNotNull(compose.findChild<TvNativeConfirmPanelView>(), "没有画出确认框")

    /** 焦点所在那一颗的字; 在主线程上调 */
    private fun focusedText(): String? = compose.findChild<TvNativeConfirmPanelView>()?.focusedText()

    private fun focusedTextOnMain(): String? = host.onMain { focusedText() }

    private inline fun <reified T : View> View.findChild(): T? = allViews(this).firstOrNull { it is T } as T?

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
        const val SERIES = "series"
        const val DELETE = "delete"
        const val CONFIRM = "confirm"
        const val CANCEL = "cancel"
    }
}
