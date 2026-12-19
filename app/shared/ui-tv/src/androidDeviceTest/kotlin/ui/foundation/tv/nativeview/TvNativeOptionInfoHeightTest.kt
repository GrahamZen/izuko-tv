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
import android.view.ViewTreeObserver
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
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 选项框下面的对比卡 ([TvNativeOptionInfoView]) 照这一组里说明最高的那一行留高, 弹窗打开画出来的第一帧就是这个高: 焦点在说明只有一句的那一行上
 * 也留着五档那一行的高, 焦点换到五档那一行、再换到别的行都不变高 (居中的弹窗不跟着上下跳).
 */
class TvNativeOptionInfoHeightTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView
    private var shown by mutableStateOf(false)

    /** 对比卡每一帧画出来的高 (从它第一次画出来起) */
    private val heights = mutableListOf<Int>()

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `the comparison card has the height of the tallest row from the first frame on`() {
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        if (shown) Box(Modifier.width(720.dp)) { TvNativeOptionPanel(content(), object : TvNativeDialogListener { override fun onClick(id: String) {} }) }
                    }
                }
            }
        }
        host.waitUntil("空内容先画出来") { compose.width > 0 && compose.isLaidOut }
        // 同弹窗: 某一帧里随状态变化才出现; 从那一帧起每一帧都记下对比卡的高
        host.onMain {
            host.root.viewTreeObserver.addOnPreDrawListener(
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        info()?.takeIf { it.isLaidOut }?.let { heights += it.height }
                        return true
                    }
                },
            )
            shown = true
        }
        host.waitUntil("一打开落在第一行 (说明只有一句)") { focusedText() == "A1" }
        val first = host.onMain { heights.first() }
        val density = host.onMain { host.activity.resources.displayMetrics.density }
        // 五档那一行: 至少五行的高, 加上卡的上下内边距
        val tallest = (TALL_OPTIONS * 28 * density).roundToInt() + (2 * 6 * density).roundToInt()
        assertTrue(first >= tallest, "第一帧就照五档那一行留高 (第一帧 $first, 至少 $tallest)")
        assertEquals(listOf("one line"), host.onMain { info()?.linesForTest }, "写的是第一行那一句")

        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "B1")
        host.waitUntil("对比卡写五档那一行") { info()?.linesForTest?.size == TALL_OPTIONS }
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "C1")
        host.waitUntil("对比卡写最后一行") { info()?.linesForTest == listOf("last") }
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "B1")
        val seen = host.onMain { heights.toList() }
        assertEquals(listOf(first), seen.distinct(), "对比卡的高一直不变 (各帧的高: ${seen.distinct()})")
    }

    private fun content() = TvNativeOptionPanelContent(
        header = TvNativeDialogHeader("Options", "Subject"),
        rows = listOf(
            TvNativeOptionItem.Row("r1", "First", listOf(TvNativeChip("a1", "A1", selected = true)), info = TvNativeOptionInfo(text = "one line")),
            TvNativeOptionItem.Row(
                "r2", "Tall",
                List(TALL_OPTIONS) { TvNativeChip("b${it + 1}", "B${it + 1}", selected = it == 0) },
                info = TvNativeOptionInfo(List(TALL_OPTIONS) { TvNativeOptionInfoItem("B${it + 1}", "what option ${it + 1} does") }, selected = 0),
            ),
            TvNativeOptionItem.Row("r3", "Last", listOf(TvNativeChip("c1", "C1", selected = true)), info = TvNativeOptionInfo(text = "last")),
        ),
        details = true,
        buttons = listOf(TvNativeButtonSpec("confirm", "Confirm")),
        landing = TvNativeLanding("a1", token = Unit),
    )

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    private fun panel(): TvNativeOptionPanelView? = allViews(compose).firstOrNull { it is TvNativeOptionPanelView } as TvNativeOptionPanelView?

    private fun info(): TvNativeOptionInfoView? = panel()?.infoForTest

    private fun focusedText(): String? = panel()?.focusedText()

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
        const val TALL_OPTIONS = 5
    }
}
