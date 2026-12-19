/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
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
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 列表框一行的单行排法 ([TvNativeListItem.Choice.aside], 版本列表): 名字一行、放不下截断; 小字挪到右边折成至多两行、右对齐、不压名字
 * (写了 `\n` 的照它分行, 没写的照宽度折); 行比名字加一行小字的排法矮; 聚焦时名字跑马灯, 移走截断. 原来的排法照旧 (小字在名字底下).
 */
class TvNativeChoiceRowAsideTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(880.dp).height(520.dp)) {
                            TvNativeListPanel(content(), NoClicks, Modifier.fillMaxHeight())
                        }
                    }
                }
            }
        }
        host.waitUntil("几行排出来") { rowOf(VERSION) != null && rowOf(STACKED) != null && rowOf(VERSION)!!.height > 0 }
    }

    @AfterTest
    fun tearDown() = host.close()

    private fun content() = TvNativeListPanelContent(
        header = TvNativeDialogHeader(title = "Versions", subtitle = "Subject"),
        items = listOf(
            TvNativeListItem.Choice(VERSION, LONG_NAME, detail = "$UP_TO\n$SIZE", aside = true),
            TvNativeListItem.Choice(SENTENCE, "Auto", detail = LONG_SENTENCE, aside = true),
            TvNativeListItem.Choice(STACKED, LONG_NAME, detail = "$UP_TO · $SIZE"),
        ),
        landing = TvNativeLanding(target = STACKED, token = Unit),
    )

    @Test
    fun `the name keeps one line and the detail sits on the right in two right aligned lines`() {
        host.onMain {
            val row = rowOf(VERSION)!!
            val name = textIn(row, LONG_NAME)
            val detail = textIn(row, "$UP_TO\n$SIZE")
            assertEquals(1, name.lineCount, "名字一行")
            assertTrue(name.layout.getEllipsisCount(0) > 0, "放不下的名字截断")
            assertEquals(2, detail.lineCount, "小字照 \\n 分两行")
            assertEquals(Gravity.RIGHT, Gravity.getAbsoluteGravity(detail.gravity, detail.layoutDirection) and Gravity.HORIZONTAL_GRAVITY_MASK, "小字右对齐")
            assertTrue(detail.right > row.width * 3 / 4, "小字贴着右边: 右缘 ${detail.right}, 行宽 ${row.width}")
            assertTrue(name.right <= detail.left, "小字不压名字: 名字右缘 ${name.right}, 小字左缘 ${detail.left}")
            val stacked = rowOf(STACKED)!!
            assertTrue(row.height < stacked.height, "单行排法比名字加一行小字矮: ${row.height} / ${stacked.height}")
        }
    }

    @Test
    fun `a sentence without a line break wraps into two lines within the right column`() {
        host.onMain {
            val row = rowOf(SENTENCE)!!
            val detail = textIn(row, LONG_SENTENCE)
            assertEquals(2, detail.lineCount, "一句话折成两行")
            assertTrue(detail.width <= row.width * TV_NATIVE_CHOICE_ASIDE_MAX_FRACTION + 1, "最宽占一行的 ${TV_NATIVE_CHOICE_ASIDE_MAX_FRACTION}: ${detail.width} / ${row.width}")
        }
    }

    @Test
    fun `the stacked layout keeps the detail under the name`() {
        host.onMain {
            val row = rowOf(STACKED)!!
            val name = textIn(row, LONG_NAME)
            val detail = textIn(row, "$UP_TO · $SIZE")
            assertTrue(detail.top >= name.bottom, "小字在名字底下")
            assertEquals(name.left, detail.left)
        }
    }

    @Test
    fun `a focused one line row runs its name as a marquee and cuts it again when focus leaves`() {
        host.waitUntil("一打开焦点在原来排法那一行") { rowOf(STACKED)?.isFocused == true }
        host.press(KeyEvent.KEYCODE_DPAD_UP)
        host.press(KeyEvent.KEYCODE_DPAD_UP)
        host.waitUntil("焦点到单行排法那一行") { rowOf(VERSION)?.isFocused == true }
        host.waitUntil("聚焦时名字走马灯") { textIn(rowOf(VERSION)!!, LONG_NAME).let { it.ellipsize == TextUtils.TruncateAt.MARQUEE && it.isSelected } }
        host.press(KeyEvent.KEYCODE_DPAD_DOWN)
        host.waitUntil("移走后截断") { textIn(rowOf(VERSION)!!, LONG_NAME).let { it.ellipsize == TextUtils.TruncateAt.END && !it.isSelected } }
    }

    private fun rowOf(key: String): TvNativeChoiceRowView? = allViews(compose).filterIsInstance<TvNativeChoiceRowView>().firstOrNull { it.key == key }

    private fun textIn(row: View, text: String): TvNativeTextView =
        allViews(row).filterIsInstance<TvNativeTextView>().firstOrNull { it.text.toString() == text } ?: error("「$text」不在这一行里")

    private fun allViews(root: View): List<View> = buildList {
        add(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) addAll(allViews(root.getChildAt(i)))
    }

    private object NoClicks : TvNativeDialogListener {
        override fun onClick(id: String) = Unit
    }

    private companion object {
        const val VERSION = "v-1"
        const val SENTENCE = "lead-auto"
        const val STACKED = "v-2"
        const val LONG_NAME = "TV版&完全无修版 1080P 简中繁中 · 这一个版本的名字很长很长很长很长很长很长很长很长很长"
        const val UP_TO = "更新至第 08 集"
        const val SIZE = "约 885.7 MB / 集 · 通常在电视播出后 1 天更新"
        const val LONG_SENTENCE = "按版本偏好选择版本并用于后续剧集；断更或失效时自动重新选择。按版本偏好选择版本并用于后续剧集。"
    }
}
