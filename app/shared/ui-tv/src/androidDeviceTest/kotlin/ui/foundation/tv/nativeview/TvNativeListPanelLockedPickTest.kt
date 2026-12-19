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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 勾选网格里改不了的项 ([TvNativeListItem.Check.locked]): 占着格子 (照样排出来), 焦点不落, 按键走的时候跳过 ([tvNativeGridStep]);
 * 一打开落能勾的第一项; 一项都勾不了时落「全选」, 网格不进 (按下直接到主操作). 排法同选集弹窗: 一排「全选」、网格、底下两颗按钮.
 */
class TvNativeListPanelLockedPickTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    @AfterTest
    fun tearDown() = host.close()

    /** 挂上 [count] 项 [columns] 列的网格, [locked] 那几项改不了; 等落点落到 [landing] */
    private fun open(count: Int, columns: Int, locked: Set<Int>, landing: String) {
        host.launch()
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(900.dp).height(600.dp)) { TvNativeListPanel(content(count, columns, locked), NoopListener) }
                    }
                }
            }
        }
        host.waitUntil("落点在 $landing (现在在 ${focusedText()})") { focusedText() == landing }
    }

    private fun content(count: Int, columns: Int, locked: Set<Int>) = TvNativeListPanelContent(
        header = TvNativeDialogHeader("Pick", "Subtitle"),
        items = (0 until count).map { TvNativeListItem.Check(item(it), item(it), checked = it in locked, locked = it in locked) },
        above = listOf(
            TvNativeListRow("head-row", listOf(TvNativeCheck(HEAD, HEAD, checked = false), TvNativeGap("gap"), TvNativeNote("count", "0 / $count"))),
        ),
        head = HEAD,
        columns = columns,
        // 紧凑行: 几行都放得下, 不滚
        look = TvNativeCheckItemLook.DENSE,
        summary = "footer",
        buttons = listOf(TvNativeButtonSpec(CHECK, CHECK), TvNativeButtonSpec(EXIT, EXIT)),
        landing = TvNativeLanding(target = null, fallback = listOf(HEAD), token = Unit),
        nav = TvNativeListNav.PICK,
    )

    @Test
    fun `opening lands on the only item that can be picked even when it is near the end`() {
        // 同约会大作战: 12 集两列, 只有第 11 集 (下标 10) 能勾
        open(count = 12, columns = 2, locked = (0 until 12).toSet() - 10, landing = item(10))
        assertEquals((0 until 12).map { item(it) }.toSet(), host.onMain { placedItems() }, "改不了的也排出来占着格子")
        assertTrue(host.onMain { checkViews().filter { it.key != item(10) }.none { it.isFocusable } }, "改不了的项不能聚焦")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(10))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = EXIT)
        press(KeyEvent.KEYCODE_DPAD_UP, expect = item(10))
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = HEAD)
    }

    @Test
    fun `keys skip locked items inside the grid`() {
        // 三列: 第 0 项改不了, 第 2 行中间那一项改不了
        open(count = 9, columns = 3, locked = setOf(0, 4), landing = item(1))
        press(KeyEvent.KEYCODE_DPAD_LEFT, expect = HEAD)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(1))
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(3))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = item(5))
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = item(8))
        press(KeyEvent.KEYCODE_DPAD_UP, expect = item(5))
        press(KeyEvent.KEYCODE_DPAD_UP, expect = item(2))
    }

    @Test
    fun `a grid where nothing can be picked is not entered`() {
        open(count = 6, columns = 2, locked = (0 until 6).toSet(), landing = HEAD)
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = EXIT)
        press(KeyEvent.KEYCODE_DPAD_UP, expect = HEAD)
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    /** 网格里此刻排着的项; 在主线程上调 */
    private fun checkViews(): List<TvNativeCheckItemView> = allViews(compose).filterIsInstance<TvNativeCheckItemView>()

    private fun placedItems(): Set<String> = checkViews().mapNotNull { it.key }.toSet()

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

    private object NoopListener : TvNativeDialogListener {
        override fun onClick(id: String) {}
    }

    private companion object {
        const val HEAD = "head"
        const val EXIT = "exit"
        const val CHECK = "check"
    }
}
