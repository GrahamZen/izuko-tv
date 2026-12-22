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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 勾选网格的列表框的导航 ([TvNativeListPanelView], [TvNativeListNav.PICK]; 按键走向见 [tvNativePickMove]), 经 Compose 宿主 ([TvNativeListPanel]) 挂上,
 * 照导入收藏弹窗排: 上面两个签 (右边那个选着), 下面一排「全选」(网格左边、上边出去落它), 再下面 30 项三列的网格 (放不下, 会滚), 最下面两颗按钮:
 * 左边一颗 (底下那一行的头)、右边主操作.
 * 网格里往右是往前 (走到头去主操作), 往左是往回 (走到头去「全选」), 别的情况不跨行:
 * 第一行按上、最左一列按左都到「全选」(不照位置挑正上方更宽的签), 那里按下回到刚才那一项、按右去主操作、按左不动,
 * 按上落选着的那个签 (不落正上方的那个);
 * 签那一行按右去主操作; 最右一列按右到主操作, 最后一行按下就近 (最左一列落底下那一行的头, 别的落主操作), 那两处按上回到刚才那一项;
 * 主操作按右不动, 底下那一行的头按左不动;
 * 按住方向键只在本块里走 (上方、网格、下方各一块): 到边停下, 松手再按才跨块.
 * 网格换了一批 (换分类标签) 后刚才那一项不在了: 「全选」按下、主操作按上照位置进网格, 不停在原地.
 */
class TvNativeListPanelPickNavigationTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView
    private var items by mutableStateOf((0 until ITEM_COUNT).toList())
    private var selectedTab by mutableStateOf(TABS)

    private val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {}

        override fun onTabSelected(id: String) {
            selectedTab = id
        }
    }

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                // 聚焦的那项名字走马灯, 按视觉效果的档位
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(900.dp).height(480.dp)) { TvNativeListPanel(content(), listener) }
                    }
                }
            }
        }
        host.waitUntil("焦点落到第一项 (现在在 ${focusedText()})") { focusedText() == item(0) }
    }

    @AfterTest
    fun tearDown() = host.close()

    private fun content() = TvNativeListPanelContent(
        header = TvNativeDialogHeader("Pick", "Subtitle"),
        items = items.map { TvNativeListItem.Check(item(it), item(it), checked = false) },
        tabs = listOf(TvNativeGlassTab(TAB_FIRST, TAB_FIRST, "1"), TvNativeGlassTab(TABS, TABS, "$ITEM_COUNT")),
        selectedTab = selectedTab,
        above = listOf(
            TvNativeListRow("head-row", listOf(TvNativeCheck(HEAD, HEAD, checked = false), TvNativeGap("gap"), TvNativeNote("count", "0 / $ITEM_COUNT"))),
        ),
        head = HEAD,
        columns = COLUMNS,
        look = TvNativeCheckItemLook.DENSE,
        summary = "footer",
        buttons = listOf(TvNativeButtonSpec(CHECK, CHECK), TvNativeButtonSpec(EXIT, EXIT)),
        landing = TvNativeLanding(target = null, fallback = listOf(HEAD), token = Unit),
        nav = TvNativeListNav.PICK,
    )

    @Test
    fun `up from the middle of the first row goes to select all instead of the wide row above`() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(1))
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(1))
    }

    @Test
    fun `up from the right column of the first row goes to select all`() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(1))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(2))
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
    }

    @Test
    fun `left from the first column goes to select all and down comes back to the same item`() {
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(3))
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(6))
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = HEAD)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(6))
    }

    @Test
    fun `right on select all goes to the main action and left stays put`() {
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
        host.press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(HEAD, host.onMain { focusedText() }, "全选那一排没有别的能聚焦的, 按左不动, 不斜着跳到别的行")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = EXIT)
    }

    @Test
    fun `up from select all goes to the selected tab instead of the one right above it`() {
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
        // 「全选」靠左, 正上方是第一个签; 选着的是右边那个
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TABS)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = HEAD)
    }

    @Test
    fun `right at the end of a row above the grid goes to the main action`() {
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
        press(KeyEvent.KEYCODE_DPAD_UP, expect = TABS)
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = TAB_FIRST)
        host.press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(TAB_FIRST, host.onMain { focusedText() }, "上方一排的头按左不动")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = TABS)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = EXIT)
    }

    @Test
    fun `left at the start of the row below the grid and right on the main action stay put`() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(1))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(2))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = EXIT)
        host.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(EXIT, host.onMain { focusedText() }, "主操作在最右, 按右不动")
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = CHECK)
        host.press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(CHECK, host.onMain { focusedText() }, "底下那一行的头按左不动, 不往上跳到「全选」")
    }

    @Test
    fun `right from the last column goes to the main action and up comes back`() {
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(3))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(4))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(5))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = EXIT)
        press(KeyEvent.KEYCODE_DPAD_UP, expect = item(5))
    }

    @Test
    fun `down from the left of the last row goes to the start of the row below and up comes back after the grid scrolled`() {
        for (row in 1 until ITEM_COUNT / COLUMNS) press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(row * COLUMNS))
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = CHECK)
        press(KeyEvent.KEYCODE_DPAD_UP, expect = item(ITEM_COUNT - COLUMNS))
    }

    @Test
    fun `down from the right of the last row goes to the main action and up comes back`() {
        for (row in 1 until ITEM_COUNT / COLUMNS) press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(row * COLUMNS))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(ITEM_COUNT - COLUMNS + 1))
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = EXIT)
        press(KeyEvent.KEYCODE_DPAD_UP, expect = item(ITEM_COUNT - COLUMNS + 1))
    }

    @Test
    fun `holding up walks row by row to the first row and stops there until a fresh press goes to select all`() {
        for (row in 1..3) press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(row * COLUMNS))
        for (repeat in 0..5) host.keyDown(KeyEvent.KEYCODE_DPAD_UP, repeatCount = repeat)
        host.keyUp(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("按住上: 三行回到第一行, 再连发也停在第一行 (现在在 ${focusedText()})") { focusedText() == item(0) }
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
    }

    @Test
    fun `holding right walks to the end of the row and stops there until a fresh press goes to the main action`() {
        for (repeat in 0..4) host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = repeat)
        host.keyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("按住右: 走到这一行最右, 再连发也停在那 (现在在 ${focusedText()})") { focusedText() == item(COLUMNS - 1) }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = EXIT)
    }

    @Test
    fun `holding down from select all goes into the grid once and then walks the grid`() {
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
        for (repeat in 0..2) host.keyDown(KeyEvent.KEYCODE_DPAD_DOWN, repeatCount = repeat)
        host.keyUp(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("按住下: 第一下 (新按下) 回到网格, 之后的连发在网格里往下走 (现在在 ${focusedText()})") { focusedText() == item(2 * COLUMNS) }
    }

    @Test
    fun `after the grid changed down from select all goes into the new items`() {
        // 刚才那一项 (3) 不在新的一批里
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(3))
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = HEAD)
        swapItems()
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(NEW_FIRST))
    }

    @Test
    fun `after the grid changed up from the main action goes into the new items`() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(1))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(2))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = EXIT)
        swapItems()
        host.press(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("主操作按上进新的一批 (现在在 ${focusedText()})") { focusedText() in newItems().map { item(it) } }
    }

    /** 换成一批新的 (同换分类标签), 键都不跟原来的重; 等新的排出来、旧的拆掉 */
    private fun swapItems() {
        host.onMain { items = newItems() }
        host.waitUntil("网格换成新的一批") { placedItems() == newItems().map { item(it) }.toSet() }
        host.instrumentation.waitForIdleSync()
    }

    private fun newItems() = (NEW_FIRST until NEW_FIRST + 4).toList()

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    /** 网格里此刻排着的项; 在主线程上调 */
    private fun placedItems(): Set<String> = allViews(compose).filterIsInstance<TvNativeCheckItemView>().mapNotNull { it.key }.toSet()

    /** 焦点所在那一项的字; 在主线程上调 */
    private fun focusedText(): String? = (allViews(compose).firstOrNull { it is TvNativeListPanelView } as TvNativeListPanelView?)?.focusedText()

    private fun allViews(root: View): List<View> {
        val found = ArrayList<View>()
        fun walk(v: View) {
            found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return found
    }

    private fun item(index: Int) = "item-$index"

    private companion object {
        const val ITEM_COUNT = 30
        const val COLUMNS = 3
        const val NEW_FIRST = 100
        const val TABS = "tabs"
        const val TAB_FIRST = "tab-first"
        const val HEAD = "head"
        const val EXIT = "exit"
        const val CHECK = "check"
    }
}
