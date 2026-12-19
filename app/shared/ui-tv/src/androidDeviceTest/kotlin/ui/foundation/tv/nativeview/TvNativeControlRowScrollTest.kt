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
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 选项框里横着滚的一排 ([TvNativeControlRowView], 订阅弹窗「同系列」那一行): 每颗最宽 [CHIP_MAX_WIDTH], 长名字没聚焦时截在里面、聚焦时整串排开
 * (走马灯); 一排放不下时整行横着滚, 按右一路走到最后一部, 每次聚焦的那颗整颗在行里.
 */
class TvNativeControlRowScrollTest {
    private val host = TvNativeTestHost()
    private lateinit var compose: ComposeView

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    private fun show() {
        val maxWidthPx = px(CHIP_MAX_WIDTH)
        host.onMain {
            compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(LocalThemeSettings provides ThemeSettings.Default) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.width(PANEL_WIDTH)) { TvNativeOptionPanel(content(maxWidthPx), object : TvNativeDialogListener { override fun onClick(id: String) {} }) }
                    }
                }
            }
        }
        host.waitUntil("一打开落在这一排第一颗 (现在在 ${focusedText()})") { focusedText() == "Finished 3" }
    }

    private fun content(maxWidthPx: Int) = TvNativeOptionPanelContent(
        header = TvNativeDialogHeader("Subscribe", "Subject"),
        rows = listOf(
            TvNativeOptionItem.Row(
                "series", "Series",
                listOf(TvNativeChip(LIST, "Finished 3", role = TvNativeChipRole.OPENS, maxWidthPx = maxWidthPx)) +
                    WORKS.map { (id, name) -> TvNativeChip(id, name, role = TvNativeChipRole.OPENS, maxWidthPx = maxWidthPx, longClickable = true) },
                anchor = LIST,
                scrollable = true,
            ),
        ),
        buttons = listOf(TvNativeButtonSpec("confirm", "Confirm")),
        landing = TvNativeLanding(LIST, token = Unit),
    )

    @Test
    fun `a long name is cut to the chip limit and laid out in full while focused`() {
        show()
        val limit = px(CHIP_MAX_WIDTH)
        host.waitUntil("没聚焦时名字截在胶囊里") {
            val chip = chip(LONG_ID)
            val label = labelOf(chip)
            chip.isLaidOut && chip.width <= limit && (label.layout?.getEllipsisCount(0) ?: 0) > 0
        }
        // 聚焦的那颗在走马灯: 按键直接交给选项框 (主线程一直有帧要画, 等主线程空闲的按法会一直等)
        pressRight()
        pressRight()
        host.waitUntil("焦点到长名字那一颗 (现在在 ${focusedText()})") { focusedText() == LONG }
        host.waitUntil("聚焦时整串排开") { (labelOf(chip(LONG_ID)).layout?.getLineWidth(0) ?: 0f) > limit }
        assertTrue(host.onMain { chip(LONG_ID).width } <= limit, "胶囊本身还是最宽那么宽")
    }

    @Test
    fun `right along a row wider than the dialog scrolls each focused chip fully into view`() {
        show()
        val row = host.onMain { assertNotNull(chip(LIST).parent?.parent as? TvNativeControlRowView, "胶囊不在横滚的一排里") }
        for (i in WORKS.indices) {
            pressRight()
            val expect = WORKS[i].second
            host.waitUntil("焦点到 ${expect.take(8)} (现在在 ${focusedText()?.take(8)})") { focusedText() == expect }
            host.waitUntil("${expect.take(8)} 整颗在行里 (行滚到 ${row.scrollX})") {
                val chip = chip(WORKS[i].first)
                chip.left - row.scrollX >= 0 && chip.right - row.scrollX <= row.width
            }
        }
        assertTrue(host.onMain { row.scrollX } > 0, "整行滚过去了")
        // 到头再按右不动
        pressRight()
        SystemClock.sleep(100)
        host.waitUntil("最后一颗还在焦点上") { focusedText() == WORKS.last().second }
    }

    /** 往右按一下: 直接交给选项框 */
    private fun pressRight() = host.onMain {
        val now = SystemClock.uptimeMillis()
        panel().dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0))
        panel().dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, 0))
    }

    private fun px(dp: Dp): Int = host.onMain { (dp.value * host.activity.resources.displayMetrics.density).roundToInt() }

    private fun panel(): TvNativeOptionPanelView = assertNotNull(allViews(compose).firstOrNull { it is TvNativeOptionPanelView } as TvNativeOptionPanelView?)

    private fun chip(id: String): TvNativeChipView = allViews(compose).filterIsInstance<TvNativeChipView>().first { it.chip?.id == id }

    /** 胶囊里那段字 (第一个子视图) */
    private fun labelOf(chip: TvNativeChipView): TextView = chip.getChildAt(0) as TextView

    private fun focusedText(): String? = (allViews(compose).firstOrNull { it is TvNativeOptionPanelView } as TvNativeOptionPanelView?)?.focusedText()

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
        val PANEL_WIDTH = 520.dp
        val CHIP_MAX_WIDTH = 220.dp
        const val LIST = "series-list"
        const val LONG_ID = "series-12"
        val LONG = "很长的番名".repeat(12)
        val WORKS = listOf(
            "series-11" to "第二季",
            LONG_ID to LONG,
            "series-13" to "第三季",
            "series-14" to "特别篇",
            "series-15" to "剧场版 完结篇",
        )
    }
}
