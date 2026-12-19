/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 翻页圆点的排法 ([tvPagerDotsLayout]): 画哪几个、多宽、多了怎么缩. */
class TvPagerDotsTest {
    /** 点 6、当前 20、间距 8 */
    private val g = TvPagerDotsGeometry(dot = 6f, selected = 20f, gap = 8f)

    @Test
    fun `up to twenty dots are all drawn with the current one as a pill`() {
        val dots = tvPagerDotsLayout(count = 5, current = 2, g)
        assertEquals((0..4).toList(), dots.map { it.index })
        assertEquals(listOf(6f, 6f, 20f, 6f, 6f), dots.map { it.width })
        assertTrue(dots.all { it.height == 6f }, "不到 20 个不缩")
        assertEquals(0f, dots.first().x, "照最多个数定的宽里居中: 不缩时从 0 起")
        assertEquals(g.width(5), dots.last().x + dots.last().width)
        assertEquals(listOf(8f), dots.zipWithNext { a, b -> b.x - (a.x + a.width) }.distinct(), "间距一样")
        assertEquals(listOf(false, false, true, false, false), dots.map { it.current })
    }

    @Test
    fun `fewer than two dots are not drawn`() {
        assertTrue(tvPagerDotsLayout(count = 1, current = 0, g).isEmpty())
        assertTrue(tvPagerDotsLayout(count = 0, current = 0, g).isEmpty())
        assertEquals(0f, g.width(1))
    }

    @Test
    fun `more than twenty dots show twenty around the current one and taper towards the hidden side`() {
        val middle = tvPagerDotsLayout(count = 40, current = 20, g)
        assertEquals(20, middle.size)
        assertEquals(10..29, middle.first().index..middle.last().index, "当前的在中间")
        assertEquals(listOf(0.4f * 6f, 0.7f * 6f), middle.take(2).map { it.width }, "前面还有: 最外两个缩小")
        assertEquals(listOf(0.7f * 6f, 0.4f * 6f), middle.takeLast(2).map { it.width }, "后面还有: 最外两个缩小")

        val start = tvPagerDotsLayout(count = 40, current = 0, g)
        assertEquals(0..19, start.first().index..start.last().index, "到头贴着那一头")
        assertEquals(20f, start.first().width, "前面没有了: 不缩")
        assertEquals(0.4f * 6f, start.last().width)

        val end = tvPagerDotsLayout(count = 40, current = 39, g)
        assertEquals(20..39, end.first().index..end.last().index)
        assertEquals(6f * 0.4f, end.first().width)
        assertEquals(20f, end.last().width)
    }

    @Test
    fun `the row keeps one width while the current dot moves`() {
        val width = g.width(40)
        for (current in listOf(0, 5, 20, 39)) {
            val dots = tvPagerDotsLayout(count = 40, current = current, g)
            assertTrue(dots.first().x >= 0f && dots.last().x + dots.last().width <= width + 0.01f, "第 $current 个时画在定宽里")
        }
        assertEquals(g.width(20), width, "多于 20 个时照 20 个的宽")
    }

    @Test
    fun `a narrow row shows fewer dots and keeps within its width`() {
        assertEquals(20, tvPagerDotsFit(available = 1000f, extra = 0f, g), "放得下: 照上限")
        // 20 + 8 * 14 = 132, 再加一个要 146
        assertEquals(9, tvPagerDotsFit(available = 140f, extra = 0f, g))
        assertEquals(9, tvPagerDotsFit(available = 190f, extra = 50f, g), "右边那句另占的宽先扣掉")
        assertEquals(5, tvPagerDotsFit(available = 30f, extra = 0f, g), "再窄也留 5 个")
        val narrow = g.copy(maxShown = tvPagerDotsFit(available = 140f, extra = 0f, g))
        assertTrue(narrow.width(29) <= 140f)
        assertEquals(9, tvPagerDotsLayout(count = 29, current = 14, narrow).size)
    }

    @Test
    fun `an out of range current falls on the nearest end`() {
        assertEquals(4, tvPagerDotsLayout(count = 5, current = 9, g).single { it.current }.index)
        assertEquals(0, tvPagerDotsLayout(count = 5, current = -1, g).single { it.current }.index)
    }
}
