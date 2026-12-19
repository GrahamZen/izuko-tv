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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 列表框的一行一项导航 ([TvNativeListPanelView], [TvNativeListNav.CHOOSE]; 版本列表用它), 经 Compose 宿主 ([TvNativeListPanel]) 挂上:
 * 签上面的「自动」一行、按住上停在第一行、松开再按到签、再按到签上面那一行、再按到标题行的胶囊; 签上按住上停住; 条目上左右到相邻的签、
 * 停一下列表才换、到头不动; 一行几颗胶囊里左右在胶囊间走、到头再到相邻的签, 上下落横着最近的那颗, 按了、长按报胶囊的 id;
 * 换批数据焦点留在同键那一行; 列表还空着时先落后备、行来了再落、按了键就不再挪; 点开折叠落到展开的第一行; 确定键抬起才算、长按报长按;
 * 触屏上不拿焦点、点了就做.
 */
class TvNativeListPanelChooseNavigationTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    private val clicked = mutableListOf<String>()
    private val longClicked = mutableListOf<String>()
    private val tabSelections = mutableListOf<String>()

    private var touch by mutableStateOf(false)
    private var kind by mutableStateOf(BT)
    private var showBelow by mutableStateOf(false)
    private var empty by mutableStateOf(false)
    private var btRows by mutableStateOf((1..6).map { choice("bt-$it", "BT $it") })
    private var landingSeq by mutableIntStateOf(0)
    private var landingTarget by mutableStateOf<String?>(null)

    private val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            clicked += id
            if (id == MORE) {
                showBelow = true
                landingTarget = "below-1"
                landingSeq++
            }
        }

        override fun onLongClick(id: String) {
            longClicked += id
        }

        override fun onTabSelected(id: String) {
            tabSelections += id
            kind = id
        }
    }

    @BeforeTest
    fun setUp() {
        host.launch()
    }

    @AfterTest
    fun tearDown() = host.close()

    /** 挂上列表框; 电视上等焦点落在签上面的「自动」 */
    private fun show(touchMode: Boolean = false) {
        touch = touchMode
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides touch, LocalThemeSettings provides ThemeSettings.Default) {
                    Body()
                }
            }
        }
        if (!touchMode) host.waitUntil("一打开焦点在「自动」(现在在 ${focusedText()})") { focusedText() == "Auto" }
    }

    @Composable
    private fun Body() {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.width(880.dp).height(520.dp)) {
                TvNativeListPanel(content(), listener, Modifier.fillMaxHeight())
            }
        }
    }

    /** 同版本列表的宿主: 「自动」在签上面; 签只有各类, 列表只留选着的那一类 (在线一个源一行几颗胶囊); 折起来的点开换成两行 */
    private fun content(): TvNativeListPanelContent {
        val items = if (empty) emptyList() else buildList {
            when (kind) {
                BT -> addAll(btRows)
                DRIVE -> addAll((1..3).map { choice("drive-$it", "Drive $it") })
                WEB -> {
                    add(TvNativeListItem.Chips("w-giri", "giri", "ep 8", listOf(chip("giri-1", "Line 1"), chip("giri-2", "Line 2"), chip("giri-3", "Line 3"))))
                    add(TvNativeListItem.Chips("w-sakura", "sakura", "ep 8", listOf(chip("sakura-1", "Main"))))
                }
            }
            if (showBelow) addAll((1..2).map { choice("below-$it", "Below $it", dim = true) }) else add(choice(MORE, "More 2", dim = true))
        }
        return TvNativeListPanelContent(
            header = TvNativeDialogHeader(
                title = "Versions",
                subtitle = "Subject",
                trailing = listOf(TvNativeNote("note", "By prefs"), TvNativeChip(PREFS, "Prefs", role = TvNativeChipRole.OPENS)),
            ),
            items = items,
            pinned = if (empty) emptyList() else listOf(choice("lead", "Auto")),
            tabs = listOf(TvNativeGlassTab(BT, "BT", "6"), TvNativeGlassTab(DRIVE, "Drive", "3"), TvNativeGlassTab(WEB, "Web", "4")),
            selectedTab = kind,
            landing = TvNativeLanding(landingTarget, listOf(kind, PREFS), token = landingSeq),
        )
    }

    private fun choice(key: String, label: String, dim: Boolean = false) =
        TvNativeListItem.Choice(key, label, detail = "$label detail", dim = dim, longClickable = key.startsWith("bt-"))

    private fun chip(id: String, label: String) = TvNativeChip(id, label, longClickable = true)

    @Test
    fun `holding up stops on the first row and fresh presses go to the tab the auto row and the prefs chip`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 1")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 2")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 3")
        holdThenRelease(KeyEvent.KEYCODE_DPAD_UP, repeats = 6)
        assertEquals("BT 1", host.onMain { focusedText() }, "按住上停在第一行, 不出列表")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "BT")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Auto")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Prefs")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Prefs")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Auto")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 1")
        assertEquals(emptyList(), clicked)
    }

    @Test
    fun `holding up on the tab stays there and a fresh press goes on to the auto row`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 1")
        host.keyDown(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("新按下到签 (现在在 ${focusedText()})") { focusedText() == "BT" }
        host.keyDown(KeyEvent.KEYCODE_DPAD_UP, repeatCount = 1)
        host.keyDown(KeyEvent.KEYCODE_DPAD_UP, repeatCount = 2)
        host.keyUp(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("BT", host.onMain { focusedText() }, "签上按住上停住")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Auto")
    }

    @Test
    fun `left and right on a row go to the tab next to the selected one and the list follows after a pause`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 1")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "BT 1")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Drive")
        host.waitUntil("停一下换到 Drive") { kind == DRIVE && panel().selectedTabForTest == DRIVE }
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Drive 1")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "BT")
        host.waitUntil("停一下换回 BT") { kind == BT }
        // 连着按过去时路过的不换: 两下右键紧挨着发 (中间不等, 不到 200ms)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 1")
        host.instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("焦点到 Web (现在在 ${focusedText()})") { focusedText() == "Web" }
        host.waitUntil("停在 Web 上换到 Web") { kind == WEB }
        assertEquals(listOf(DRIVE, BT, WEB), tabSelections, "路过的 Drive 不换")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Web")
        assertEquals(WEB, kind, "选着的是最后一个签时按右不动")
    }

    @Test
    fun `chips walk sideways inside a row and up and down land on the nearest chip`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Drive")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Web")
        host.waitUntil("换到 Web") { kind == WEB && panel().childrenOf<TvNativeChipRowView>().isNotEmpty() }
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Line 1")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Line 2")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Line 3")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Line 3")
        assertEquals(WEB, kind, "最后一颗按右, 右边没有签了不动")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Line 2")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Line 1")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Main")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Line 1")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Line 2")
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("按了报胶囊的 id") { clicked == listOf("giri-2") }
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER)
        SystemClock.sleep(450)
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 2)
        host.keyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("giri-2"), longClicked, "长按报胶囊的 id")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Web")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Line 1")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "Drive")
    }

    @Test
    fun `a new batch of rows keeps focus on the row with the same key`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT")
        repeat(3) { host.press(KeyEvent.KEYCODE_DPAD_DOWN) }
        host.waitUntil("焦点在 BT 3") { focusedText() == "BT 3" }
        host.onMain {
            btRows = listOf(choice("bt-0", "BT 0")) + btRows.map { if (it.key == "bt-3") it.copy(detail = "updated", tag = "faster") else it }
        }
        host.waitUntil("这一批交到列表上了 (持焦那一行换了小字)") {
            panel().childrenOf<TvNativeChoiceRowView>().any { (it.item as? TvNativeListItem.Choice)?.detail == "updated" }
        }
        assertEquals("BT 3", host.onMain { focusedText() })
        assertFalse(host.onMain { panel().parkedForTest })
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "BT 2")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "BT 1")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "BT 0")
    }

    @Test
    fun `an empty list lands on the fallback first and moves to the first row when rows arrive`() {
        show()
        host.onMain {
            empty = true
            landingSeq++
        }
        host.waitUntil("列表空着先落选着的签 (现在在 ${focusedText()})") { focusedText() == "BT" }
        host.onMain { empty = false }
        host.waitUntil("行来了落第一行 (现在在 ${focusedText()})") { focusedText() == "Auto" }
    }

    @Test
    fun `a key press while the list is empty cancels the landing`() {
        show()
        host.onMain {
            empty = true
            landingSeq++
        }
        host.waitUntil("列表空着先落选着的签") { focusedText() == "BT" }
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = "BT")
        host.onMain { empty = false }
        host.waitUntil("行来了") { panel().childrenOf<TvNativeChoiceRowView>().any { it.key == "lead" } }
        SystemClock.sleep(300)
        assertEquals("BT", host.onMain { focusedText() }, "按过键的不再挪")
    }

    @Test
    fun `ok on the folded row lands on the first expanded row`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 1")
        holdThenRelease(KeyEvent.KEYCODE_DPAD_DOWN, repeats = 14)
        host.waitUntil("走到折起来的那一行 (现在在 ${focusedText()})") { focusedText() == "More 2" }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("落到展开的第一行 (现在在 ${focusedText()})") { focusedText() == "Below 1" }
        assertEquals(listOf(MORE), clicked)
        assertFalse(host.onMain { panel().parkedForTest })
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Below 2")
    }

    @Test
    fun `ok counts on release from a press made here and a long press reports instead of a click`() {
        show()
        // 打开弹窗的那次确定键: 只收到抬起
        host.keyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(emptyList(), clicked, "不是在这里按下的确定键不算")
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("确定选了签上面的「自动」") { clicked == listOf("lead") }
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "BT 1")
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER)
        SystemClock.sleep(450)
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 2)
        host.keyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("bt-1"), longClicked)
        assertEquals(listOf("lead"), clicked, "长按不再算一次点")
    }

    @Test
    fun `touch mode leaves focus alone and taps act at once`() {
        show(touchMode = true)
        host.waitUntil("行排出来了") { panel().childrenOf<TvNativeChoiceRowView>().any { it.key == "bt-1" } }
        SystemClock.sleep(200)
        host.onMain {
            assertNull(panel().findFocus(), "触屏上不落焦点")
            assertTrue(panel().childrenOf<TvNativeChoiceRowView>().none { it.isFocusable }, "行与签上面那一行不能聚焦")
            assertTrue(panel().childrenOf<TvNativeGlassTabView>().none { it.isFocusable }, "签不能聚焦")
            assertTrue(panel().childrenOf<TvNativeChipView>().none { it.isFocusable }, "胶囊不能聚焦")
        }
        host.onMain { panel().childrenOf<TvNativeChoiceRowView>().first { it.key == "bt-1" }.performClick() }
        assertEquals(listOf("bt-1"), clicked)
        host.onMain { panel().childrenOf<TvNativeChoiceRowView>().first { it.key == "lead" }.performClick() }
        assertEquals(listOf("bt-1", "lead"), clicked, "点签上面那一行也报")
        host.onMain { panel().childrenOf<TvNativeChipView>().first().performClick() }
        assertEquals(listOf("bt-1", "lead", PREFS), clicked)
        host.onMain { panel().childrenOf<TvNativeGlassTabView>().first { it.tab?.id == DRIVE }.performClick() }
        assertEquals(listOf(DRIVE), tabSelections, "点签立刻换")
        host.waitUntil("列表换成 Drive 的") { panel().childrenOf<TvNativeChoiceRowView>().none { it.key == "bt-1" } }
        val selected = host.onMain { panel().childrenOf<TvNativeGlassTabView>().filter { it.isSelected }.map { it.tab?.id } }
        assertEquals(listOf(DRIVE), selected, "选中的签标了 isSelected (控制台读屏认它)")
    }

    /** 按住 [keyCode]: 一下新按下, 再 [repeats] 下连发, 最后松开 */
    private fun holdThenRelease(keyCode: Int, repeats: Int) {
        host.keyDown(keyCode)
        for (i in 1..repeats) host.keyDown(keyCode, repeatCount = i)
        host.keyUp(keyCode)
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    private fun panel(): TvNativeListPanelView = assertNotNull(compose.findChild<TvNativeListPanelView>(), "没有画出列表框")

    /** 焦点所在那一项的字; 在主线程上调 */
    private fun focusedText(): String? = compose.findChild<TvNativeListPanelView>()?.focusedText()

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
        const val BT = "bt"
        const val DRIVE = "drive"
        const val WEB = "web"
        const val MORE = "more"
        const val PREFS = "prefs"
    }
}
