/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.graphics.Color
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.geometry.Rect
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 探索页海报墙的横版行 ([TvNativeExploreItem.Row.wide], 继续观看的下一集剧照): 卡宽是竖海报的 1.5 倍、16:9, 比竖海报矮, 行高按它; 这一行不进 hero 态,
 * 按确定直接交给页面, 从 hero 态里的下一行移上来就退出; 上下换行落在横向重叠最多的那张; 钉死锚点版式的聚焦框跟着聚焦行的卡.
 *
 * 列表: [hero 占位] [继续观看标题] 横版 6 张 [推荐标题] 推荐 12 张. 竖海报一步 297 px (卡 257 + 间距 40), 横版卡 385 × 216, 一步 425 px.
 */
class TvNativeExploreWideRowTest {
    private val host = TvNativeTestHost()
    private val scope = MainScope()
    private lateinit var view: TvNativeExploreView
    private val style = testWallStyle()
    private val wideStyle = (style.cardWidthPx * 3 / 2).let { width -> style.copy(cardWidthPx = width, cardHeightPx = width * 9 / 16) }
    private val clicks = mutableListOf<Pair<String, Int>>()

    private val listener = object : TvNativeExploreListener {
        override fun onCardFocused(rowKey: String, index: Int, column: Int) = Unit
        override fun onCardClick(rowKey: String, index: Int) {
            clicks += rowKey to index
        }

        override fun onCardLongPress(rowKey: String, index: Int, anchor: Rect) = Unit
        override fun onBindCard(rowKey: String, index: Int) = Unit
        override fun onHeroButtonFocused(button: Int) = Unit
        override fun onHeroButtonClick(button: Int) = Unit
        override fun onSwitchCarousel(delta: Int): Boolean = false
        override fun onExitLeft() = Unit
        override fun onHeroActiveChanged(active: Boolean) = Unit
        override fun onCardAreaFocusChanged(hasFocus: Boolean) = Unit
        override fun onToneChanged(tone: Float, splitY: Float) = Unit
        override fun onScrollingChanged(scrolling: Boolean) = Unit
    }

    /** [wide] = 横版卡样式, [wideColumns] = 页面给的横版一排张数 (0 = 按卡宽现算). */
    private fun launch(fixedAnchor: Boolean = false, wide: TvNativeWallStyle = wideStyle, wideColumns: Int = 0) {
        host.launch()
        host.onMain {
            val metrics = testExploreMetrics(style).copy(wideRowPx = wide.cardBlockHeightPx + style.rowSpacingPx, wideColumns = wideColumns)
            view = TvNativeExploreView(host.activity, host.sketch, scope, style, metrics, testHeroTextStyle(), testHeroButtonStyle(), testTextStyle(32f, 44))
            if (fixedAnchor) {
                view.fixedAnchor = true
                view.anchorRingStyle = TvNativeAnchorRingStyle(strokePx = 4f, cornerPx = 12f, startColor = Color.WHITE, endColor = Color.WHITE)
            }
            view.update(style, metrics, testHeroTextStyle(), testHeroButtonStyle(), wide)
            view.transitions = false
            view.animatedScroll = false
            view.listener = listener
            view.setButtons("立即观看", null, "新番时间表", null)
            view.setCarousel(3, 0, Color.WHITE)
            val empty = TvNativeHeroSource(backdrop = null, dimming = false, rawSubjectId = null, text = null)
            view.setSources(empty, empty)
            view.setItems(
                listOf(
                    TvNativeExploreItem.Spacer("spacer"),
                    TvNativeExploreItem.Header("followed-header", "继续观看"),
                    TvNativeExploreItem.Row(WIDE, testCards(6, "下一集"), wide = true),
                    TvNativeExploreItem.Header("rec-header", "推荐"),
                    TvNativeExploreItem.Row(REC, testCards(12, "推荐")),
                ),
            )
            host.root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        host.waitUntil("页面排好") { view.isLaidOut }
        host.onMain { view.focusHeroButton(0) }
        host.waitUntil("焦点在立即观看") { view.findFocus() != null && !view.cardAreaHasFocus }
        press(KeyEvent.KEYCODE_DPAD_DOWN, 2)
        waitCard(WIDE, 0)
    }

    @AfterTest
    fun tearDown() {
        // 在主线程上取消: 原生视图的动画在取消回调里停 ValueAnimator, 只能在主线程上停
        host.onMain { scope.cancel() }
        host.close()
    }

    private fun press(keyCode: Int, times: Int = 1) = repeat(times) { host.press(keyCode) }

    private fun waitCard(rowKey: String, index: Int) =
        host.waitUntil("焦点到 $rowKey 第 $index 张") { view.cardAreaHasFocus && view.focusedRowKey == rowKey && view.focusedCardIndex == index }

    /** 聚焦那张卡的宽与高 (px, 连同下面的番名那一块) */
    private fun focusedCardSize(): Pair<Int, Int> = host.onMain { view.findFocus()!!.let { it.width to it.height } }

    /** 聚焦那张卡所在的行视图的高 (px) */
    private fun focusedRowHeight(): Int = host.onMain { (view.findFocus()!!.parent as View).height }

    @Test
    fun `wide cards are wider and shorter than posters and their row is shorter too`() {
        launch()
        assertEquals(wideStyle.cardWidthPx to wideStyle.cardBlockHeightPx, focusedCardSize())
        assertEquals(wideStyle.cardBlockHeightPx + style.rowSpacingPx, focusedRowHeight())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(REC, 0)
        assertEquals(style.cardWidthPx to style.cardBlockHeightPx, focusedCardSize())
        assertEquals(style.cardBlockHeightPx + style.rowSpacingPx, focusedRowHeight())
    }

    @Test
    fun `confirm on the wide row goes straight to the page without the hero state`() {
        launch()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitCard(WIDE, 1)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("交给页面") { clicks == listOf(WIDE to 1) }
        assertFalse(host.onMain { view.heroActive })
    }

    @Test
    fun `moving up from a row in the hero state onto the wide row leaves the hero state`() {
        launch()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(REC, 0)
        // 竖海报行照旧: 按确定先进 hero 态
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("进了 hero 态") { view.heroActive }
        assertTrue(clicks.isEmpty())
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitCard(WIDE, 0)
        host.waitUntil("退出了 hero 态") { !view.heroActive }
    }

    @Test
    fun `up and down land on the card at the same place on screen`() {
        launch()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(REC, 0)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 4)
        waitCard(REC, 4)
        // 推荐第 5 张 (1188..1445) 与横版第 3 张 (850..1235) 重叠 47, 与第 4 张 (1275..1660) 重叠 170
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitCard(WIDE, 3)
        // 横版第 4 张与推荐第 5 张重叠 170, 与第 6 张 (1485..1742) 重叠 175
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(REC, 5)
        // 横版第一张 (0..385) 与推荐第 1 张整张重叠, 与第 2 张 (297..554) 只重叠 88
        press(KeyEvent.KEYCODE_DPAD_LEFT, 5)
        waitCard(REC, 0)
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitCard(WIDE, 0)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(REC, 0)
    }

    /** 聚焦那张卡所在的横滑行停稳之后, 第 [index] 张的左缘离行首停靠线多远 (px); 0 = 贴在停靠线上. */
    private fun cardOffsetFromStart(rowKey: String, index: Int): Int {
        host.waitUntil("$rowKey 停稳") { rowView(rowKey).scrollState == RecyclerView.SCROLL_STATE_IDLE }
        return host.onMain {
            val row = rowView(rowKey)
            row.findViewHolderForAdapterPosition(index)!!.itemView.left - row.paddingLeft
        }
    }

    private fun rowView(rowKey: String): TvNativeRowView {
        var found: TvNativeRowView? = null
        fun visit(v: View) {
            if (v is TvNativeRowView && v.tag == rowKey) found = v
            if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i))
        }
        visit(view)
        return found!!
    }

    @Test
    fun `moving right past the last whole wide card moves the row by whole cards`() {
        launch()
        // 一屏完整放得下 4 张横版卡 (行首 128 起到右边距 48 前一共 1744, 4 × 425 − 40 = 1660, 还剩 84 排不下第 5 张)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 3)
        waitCard(WIDE, 3)
        assertEquals(0, cardOffsetFromStart(WIDE, 0))
        // 第 5 张露一截: 走过去整行挪一格, 第 2 张贴到行首停靠线上 (停下时不再另挪一截对齐)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitCard(WIDE, 4)
        assertEquals(0, cardOffsetFromStart(WIDE, 1))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitCard(WIDE, 5)
        assertEquals(0, cardOffsetFromStart(WIDE, 2))
        // 往回走到屏上最左那张之前, 同样整格挪
        press(KeyEvent.KEYCODE_DPAD_LEFT, 4)
        waitCard(WIDE, 1)
        assertEquals(0, cardOffsetFromStart(WIDE, 1))
    }

    @Test
    fun `wide cards sized to fill the row keep the given count even when rounding overshoots`() {
        // 页面按铺满一排定卡宽: 4 张正好是 (1744 + 40) / 4 − 40 = 406, 取整多出 1 像素成 407; 照卡宽现算只放得下 3 张
        val filling = style.copy(cardWidthPx = 407, cardHeightPx = 407 * 9 / 16)
        launch(wide = filling, wideColumns = 4)
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 3)
        waitCard(WIDE, 3)
        // 第 4 张算完整露出, 行不挪
        assertEquals(0, cardOffsetFromStart(WIDE, 0))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitCard(WIDE, 4)
        assertEquals(0, cardOffsetFromStart(WIDE, 1))
        // 屏上第 4 列 (1341..1748) 往下: 与推荐第 5 张 (1188..1445) 重叠 104, 与第 6 张 (1485..1742) 重叠 257
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(REC, 5)
        assertEquals(0, cardOffsetFromStart(REC, 0))
    }

    @Test
    fun `down from a wide card the row has moved to lands on the poster under it`() {
        launch()
        press(KeyEvent.KEYCODE_DPAD_RIGHT, 4)
        waitCard(WIDE, 4)
        // 横版行挪了一格, 第 5 张在屏上第 4 列 (1275..1660): 与推荐第 5 张 (1188..1445) 重叠 170, 与第 6 张 (1485..1742) 重叠 175
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(REC, 5)
        // 第 6 张是屏上完整露出的最后一张, 推荐行不挪
        assertEquals(0, cardOffsetFromStart(REC, 0))
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitCard(WIDE, 4)
        assertEquals(0, cardOffsetFromStart(WIDE, 1))
    }

    @Test
    fun `the fixed focus ring takes the width of the focused row`() {
        launch(fixedAnchor = true)
        host.waitUntil("框是横版卡的宽") { view.anchorRingView.width == wideStyle.cardWidthPx }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitCard(REC, 0)
        host.waitUntil("框是竖海报的宽") { view.anchorRingView.width == style.cardWidthPx }
        // 钉死锚点的 hero 一直在; 横版行按确定照样直接交给页面
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitCard(WIDE, 0)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        host.waitUntil("交给页面") { clicks == listOf(WIDE to 0) }
    }

    private companion object {
        const val WIDE = "followed-row"
        const val REC = "rec-row-0"
    }
}
