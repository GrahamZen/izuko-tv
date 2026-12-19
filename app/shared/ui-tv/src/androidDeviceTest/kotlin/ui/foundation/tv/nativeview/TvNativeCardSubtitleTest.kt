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
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 卡片的小字 ([TvNativeCard.subtitle]): 只排一行, 放不下末尾省略号 (人物行「角色 · 声优」这类长的); 跑马灯档 ([TvNativeWallStyle.marquee])
 * 聚焦时同番名一起跑马灯, 失焦停; 流畅档不滚.
 */
class TvNativeCardSubtitleTest {
    private val host = TvNativeTestHost()
    private lateinit var grid: TvNativeGridView

    private fun show(marquee: Boolean) {
        host.onMain {
            val metrics = TvNativeGridMetrics(
                columns = 6,
                startPx = 128,
                endPx = 48,
                topBleedPx = 0,
                bottomBleedPx = 0,
                endMarginPx = 60,
                heroLinePx = 0,
                fadeDistancePx = 128f,
            )
            grid = TvNativeGridView(host.activity, testWallStyle().copy(marquee = marquee), host.sketch, metrics)
            grid.animatedScroll = false
            host.root.addView(grid, FrameLayout.LayoutParams(1920, 1000))
            grid.cards.submit(
                listOf(
                    TvNativeCard(imageUrl = null, title = "Long", subtitle = LONG),
                    TvNativeCard(imageUrl = null, title = "Short", subtitle = SHORT),
                ),
            ) { it.toLong() }
        }
        host.waitUntil("卡片排出来") { grid.childCount == 2 }
        host.waitUntil("小字排好") { subtitleOf(0).layout != null && subtitleOf(1).layout != null }
    }

    @BeforeTest
    fun setUp() = host.launch()

    @AfterTest
    fun tearDown() = host.close()

    @Test
    fun `a long subtitle takes one line and ends with an ellipsis`() {
        show(marquee = false)
        host.onMain {
            val line = subtitleOf(0)
            assertEquals(1, line.lineCount, "只排一行")
            assertTrue(line.layout.getEllipsisCount(0) > 0, "放不下的截断加省略号")
            assertEquals(TextUtils.TruncateAt.END, line.ellipsize)
            val block = line.parent as View
            assertTrue(line.bottom <= block.height, "整行在番名块里: 行底 ${line.bottom}, 块高 ${block.height}")
            val short = subtitleOf(1)
            assertEquals(1, short.lineCount)
            assertEquals(0, short.layout.getEllipsisCount(0), "放得下的不截")
        }
    }

    @Test
    fun `with marquee on the focused card scrolls its subtitle and stops when the focus leaves`() {
        show(marquee = true)
        host.onMain { cardAt(0).requestFocus() }
        host.waitUntil("第一张拿到焦点") { cardAt(0).isFocused }
        host.onMain {
            val line = subtitleOf(0)
            assertEquals(TextUtils.TruncateAt.MARQUEE, line.ellipsize, "聚焦时跑马灯")
            assertTrue(line.isSelected)
            assertEquals(1, line.lineCount, "跑马灯时整行横着排开, 不折行")
            assertTrue(line.layout.getLineWidth(0) > line.width, "这一行比视图宽: 滚得起来")
            val title = titleOf(0)
            assertEquals(TextUtils.TruncateAt.MARQUEE, title.ellipsize, "番名同一起跑马灯")
            assertEquals(1, title.lineCount)
        }
        host.onMain { cardAt(1).requestFocus() }
        host.waitUntil("焦点到第二张") { cardAt(1).isFocused }
        host.onMain {
            val line = subtitleOf(0)
            assertEquals(TextUtils.TruncateAt.END, line.ellipsize, "失焦停, 回到省略号")
            assertFalse(line.isSelected)
        }
        host.waitUntil("失焦后照宽折行, 只留一行、末尾省略号") { subtitleOf(0).layout.let { it != null && it.getEllipsisCount(0) > 0 } }
    }

    @Test
    fun `without marquee the focused card keeps the ellipsis`() {
        show(marquee = false)
        host.onMain { cardAt(0).requestFocus() }
        host.waitUntil("第一张拿到焦点") { cardAt(0).isFocused }
        host.onMain {
            assertEquals(TextUtils.TruncateAt.END, subtitleOf(0).ellipsize, "流畅档不滚")
            assertFalse(subtitleOf(0).isSelected)
        }
    }

    /** 第 [index] 张卡; 在主线程上调 */
    private fun cardAt(index: Int): TvNativeCardView = grid.findViewHolderForAdapterPosition(index)!!.itemView as TvNativeCardView

    /** 第 [index] 张卡的小字 (番名下面那一行); 在主线程上调 */
    private fun subtitleOf(index: Int): TvNativeTextView = textOf(index, if (index == 0) LONG else SHORT)

    /** 第 [index] 张卡的番名; 在主线程上调 */
    private fun titleOf(index: Int): TvNativeTextView = textOf(index, if (index == 0) "Long" else "Short")

    private fun textOf(index: Int, text: String): TvNativeTextView {
        val texts = ArrayList<TvNativeTextView>()
        fun collect(v: View) {
            if (v is TvNativeTextView) texts += v
            if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i))
        }
        collect(cardAt(index))
        return texts.first { it.text.toString() == text }
    }

    private companion object {
        /** 人物行那样的长小字: 卡宽里放不下 */
        const val LONG = "Main character name · Voice actor with a very long name"

        /** 放得下的短小字 (时间表的时刻) */
        const val SHORT = "12:30"
    }
}
