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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 选项框一行下面的那行淡字 ([TvNativeOptionItem.Row.caption]) 与聚焦报给宿主 ([TvNativeDialogListener.onFocused]):
 * 淡字同控件那一列对齐、有它时这一行变高; 焦点在一排胶囊里走时逐颗报给宿主, 宿主照焦点换字时持焦的那颗不丢焦点; 离开这一排也报.
 */
class TvNativeOptionCaptionTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    private val reported = mutableListOf<String?>()
    private var focused by mutableStateOf<String?>(null)
    private var withCaption by mutableStateOf(true)

    private val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {}
        override fun onFocused(id: String?) {
            reported += id
            focused = id
        }
    }

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    private fun show() {
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides false, LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(720.dp)) { TvNativeOptionPanel(content(), listener) }
                    }
                }
            }
        }
        host.waitUntil("一打开焦点在主按钮 (现在在 ${focusedText()})") { focusedText() == "Confirm" }
    }

    /** 宿主照焦点写那行淡字: 在这一排的某一颗上写它的全名, 不在这一排写一句提示 */
    private fun captionFor(id: String?): String = when (id) {
        "w1" -> "Work one full name"
        "w2" -> "Work two full name"
        else -> "Pick the ones to subscribe"
    }

    private fun content() = TvNativeOptionPanelContent(
        header = TvNativeDialogHeader("Options"),
        rows = listOf(
            TvNativeOptionItem.Row(
                "series", "Series", listOf(TvNativeChip("w1", "One"), TvNativeChip("w2", "Two")),
                scrollable = true, caption = if (withCaption) captionFor(focused) else "",
            ),
            TvNativeOptionItem.Row("future", "Future", listOf(TvNativeChip("f1", "On", selected = true)), anchor = "f1"),
        ),
        summary = "What happens",
        buttons = listOf(TvNativeButtonSpec(CONFIRM, "Confirm")),
        landing = TvNativeLanding(CONFIRM, token = 0),
    )

    @Test
    fun `the caption sits under the controls aligned with them and makes the row taller`() {
        show()
        val (left, controlsLeft, height) = host.onMain { seriesRow().let { Triple(it.captionLeftForTest, it.controlsLeftForTest, it.height) } }
        assertEquals(controlsLeft, left, "那行淡字同控件那一列对齐")
        assertEquals("Pick the ones to subscribe", host.onMain { seriesRow().captionForTest })
        host.onMain { withCaption = false }
        host.waitUntil("去掉淡字后这一行变矮") { seriesRow().height < height }
        assertEquals("", host.onMain { seriesRow().captionForTest })
    }

    @Test
    fun `moving along the chips reports each one and the caption follows without losing focus`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "On")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "One")
        host.waitUntil("淡字写聚焦那一颗") { seriesRow().captionForTest == "Work one full name" }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Two")
        host.waitUntil("淡字跟着换") { seriesRow().captionForTest == "Work two full name" }
        assertEquals("Two", host.onMain { focusedText() }, "换字时焦点留在那一颗上")
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "On")
        host.waitUntil("离开这一排写提示") { seriesRow().captionForTest == "Pick the ones to subscribe" }
        assertTrue(reported.containsAll(listOf(CONFIRM, "f1", "w1", "w2")), "逐颗报给宿主: $reported")
        assertTrue(reported.none { it == null }, "焦点一直在选项框里, 没报过离开: $reported")
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    private fun panel(): TvNativeOptionPanelView = assertNotNull(compose.findChild<TvNativeOptionPanelView>(), "没有画出选项框")

    private fun seriesRow(): TvNativeOptionRowView =
        assertNotNull(allViews(panel()).filterIsInstance<TvNativeOptionRowView>().firstOrNull { it.item?.id == "series" }, "没有同系列那一行")

    /** 焦点所在那一颗的字; 在主线程上调 */
    private fun focusedText(): String? = compose.findChild<TvNativeOptionPanelView>()?.focusedText()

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
        const val CONFIRM = "confirm"
    }
}
