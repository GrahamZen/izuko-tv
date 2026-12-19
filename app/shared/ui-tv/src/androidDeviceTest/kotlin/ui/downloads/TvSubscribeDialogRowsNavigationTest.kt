/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeButtonSpec
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeChipView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogHeader
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDialogListener
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeLanding
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanel
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelContent
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionPanelView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionRowView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 订阅弹窗的几行 ([tvSubscribeDialogRows]) 画在原生选项框里, 宿主照 [TvSubscribePicks.click] 改、照报上来的焦点换行下小字 (同 [TvSubscribeDialogContent]):
 * 上下按行走、落那一行登记的那颗, 行下小字跟着焦点; 按一部换选中、焦点不动; 按「有新作时通知我」换勾、焦点不动、弹窗不变高;
 * 长按一部报给宿主 (开简介), 不换选中.
 */
class TvSubscribeDialogRowsNavigationTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    private val works = listOf(
        TvSubscribePickWork(1, "S2", "Show S2 · TV · 2024"),
        TvSubscribePickWork(2, "Movie", "Show Movie · Movie · 2025"),
        TvSubscribePickWork(3, "S3", "Show S3 · TV · 2026"),
    )
    private val base = TvSubscribeBaseline(works, subscribed = setOf(3), newWorks = false, newWorksByDefault = true, subscribesSelf = true)
    private val texts = TvSubscribeDialogTexts(
        seriesRow = "Series", newWorksRow = "New works", reading = "Reading", seriesNone = "None",
        seriesHint = "Hint", newWorksCheck = "Tell me", newWorksCaption = "Caption",
    )

    private var picks by mutableStateOf(TvSubscribePicks())
    private var focused by mutableStateOf<String?>(null)
    private val longClicked = mutableListOf<String>()

    private val listener = object : TvNativeDialogListener {
        override fun onClick(id: String) {
            picks.click(id, base)?.let { picks = it }
        }

        override fun onLongClick(id: String) {
            longClicked += id
        }

        override fun onFocused(id: String?) {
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
                        Box(Modifier.width(720.dp)) {
                            TvNativeOptionPanel(
                                TvNativeOptionPanelContent(
                                    header = TvNativeDialogHeader("Subscribe"),
                                    rows = tvSubscribeDialogRows(base, picks, focused, texts, chipMaxWidthPx = 400),
                                    summary = "What happens",
                                    buttons = listOf(TvNativeButtonSpec(CONFIRM, "Confirm")),
                                    landing = TvNativeLanding(CONFIRM, token = 0),
                                ),
                                listener,
                            )
                        }
                    }
                }
            }
        }
        host.waitUntil("一打开焦点在主按钮 (现在在 ${focusedText()})") { focusedText() == "Confirm" }
    }

    @Test
    fun `up from the main button lands on each row and the caption under the series follows the focus`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Tell me")
        host.waitUntil("焦点不在同系列那一排时写提示") { seriesRow().captionForTest == "Hint" }
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "S2")
        host.waitUntil("写聚焦那一部的全名与几样") { seriesRow().captionForTest == "Show S2 · TV · 2024" }
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Movie")
        host.waitUntil("跟着换") { seriesRow().captionForTest == "Show Movie · Movie · 2025" }
        press(KeyEvent.KEYCODE_DPAD_DOWN, expect = "Tell me")
        host.waitUntil("离开这一排写回提示") { seriesRow().captionForTest == "Hint" }
    }

    @Test
    fun `pressing a work flips its selection and keeps the focus on it`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Tell me")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "S2")
        press(KeyEvent.KEYCODE_DPAD_CENTER, expect = "S2")
        host.waitUntil("选中了") { chip(tvSubscribePickWorkId(1)).chip?.selected == true }
        assertEquals(setOf(1, 3), picks.selected(base))
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Movie")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "S3")
        press(KeyEvent.KEYCODE_DPAD_CENTER, expect = "S3")
        host.waitUntil("订阅着的去掉了") { chip(tvSubscribePickWorkId(3)).chip?.selected == false }
        assertEquals(setOf(1), picks.selected(base))
        assertEquals(TvSubscribeOutcome(true, listOf(1), listOf(3), TvNewWorksChange.TURN_ON), tvSubscribeOutcomeOf(base, picks))
    }

    @Test
    fun `the new works checkbox flips in place`() {
        show()
        assertEquals(listOf(TV_SUBSCRIBE_PICK_ROW_SERIES, TV_SUBSCRIBE_PICK_ROW_NEW_WORKS), host.onMain { rowIds() })
        assertTrue(picks.newWorksOn(base), "订阅时没开过的系列一打开就勾着")
        val height = host.onMain { panel().height }
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Tell me")
        press(KeyEvent.KEYCODE_DPAD_CENTER, expect = "Tell me")
        host.waitUntil("去掉了勾") { !picks.newWorksOn(base) }
        // 默认勾着的去掉了: 记下关过 (新作通知三态)
        assertEquals(TvNewWorksChange.DECLINE, tvSubscribeOutcomeOf(base, picks).newWorks)
        assertEquals(height, host.onMain { panel().height }, "换勾前后弹窗一样高")
        press(KeyEvent.KEYCODE_DPAD_CENTER, expect = "Tell me")
        host.waitUntil("又勾上了") { picks.newWorksOn(base) }
    }

    @Test
    fun `holding OK on a work reports a long press and does not flip it`() {
        show()
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "Tell me")
        press(KeyEvent.KEYCODE_DPAD_UP, expect = "S2")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, expect = "Movie")
        // 遥控器按住确定键: 按下、过了阈值再来几发连发、抬起 (同 TvNativeConfirmPanelTest)
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER)
        SystemClock.sleep(450)
        for (i in 1..4) host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = i)
        host.keyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("报了长按 ($longClicked)") { longClicked.contains(tvSubscribePickWorkId(2)) }
        assertTrue(2 !in picks.wanted, "长按不换选中: $picks")
    }

    private fun press(keyCode: Int, expect: String) {
        host.press(keyCode)
        host.waitUntil("按键后焦点在 $expect (现在在 ${focusedText()})") { focusedText() == expect }
    }

    private fun panel(): TvNativeOptionPanelView = assertNotNull(compose.findChild<TvNativeOptionPanelView>(), "没有画出选项框")

    private fun rows(): List<TvNativeOptionRowView> = allViews(panel()).filterIsInstance<TvNativeOptionRowView>()

    private fun rowIds(): List<String?> = rows().filter { it.isShown }.map { it.item?.id }

    private fun seriesRow(): TvNativeOptionRowView =
        assertNotNull(rows().firstOrNull { it.item?.id == TV_SUBSCRIBE_PICK_ROW_SERIES }, "没有同系列那一行")

    private fun chip(id: String): TvNativeChipView =
        assertNotNull(allViews(panel()).filterIsInstance<TvNativeChipView>().firstOrNull { it.chip?.id == id }, "没有 $id 那一颗")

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
