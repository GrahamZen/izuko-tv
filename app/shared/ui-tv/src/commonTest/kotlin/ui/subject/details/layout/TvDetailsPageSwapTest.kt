/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 详情页换页途中各页画在哪、多透明 ([TvDetailsPageSwap]). 五页, 起点 0 / 1008 / 1936 / 2792 / 3681, 视口 1080.
 * 页在屏幕上的纵坐标 = 起点 - [TvDetailsPageSwap.scrollOf].
 */
class TvDetailsPageSwapTest {
    private val starts = intArrayOf(0, 1008, 1936, 2792, 3681)
    private val swap = TvDetailsPageSwap(starts.size)
    private val steps = (0..100).map { it / 100f }

    private fun begin(from: Int, to: Int, scroll: Int = starts[from], interruptedAt: Float? = null) =
        swap.begin(from, to, scroll, starts[to], viewport = 1080, rise = 24f, interruptedAt = interruptedAt)

    private fun topOf(page: Int, progress: Float) = starts[page] - swap.scrollOf(page, progress)

    @Test
    fun `next page slides up opaque while the previous one fades in place`() {
        begin(from = 0, to = 1)
        assertTrue(swap.slides(1))
        assertFalse(swap.slides(0))
        // 从静止时露着的位置起步, 停在屏幕顶上
        assertEquals(1008f, topOf(1, 0f), 0.01f)
        assertEquals(0f, topOf(1, 1f), 0.01f)
        steps.forEach { assertEquals(1f, swap.alphaOf(1, it), "progress $it") }
        steps.zipWithNext { a, b -> assertTrue(topOf(1, b) <= topOf(1, a), "progress $b") }
        // 上一页几乎不动, 先淡没
        assertEquals(1f, swap.alphaOf(0, 0f))
        assertEquals(0f, swap.alphaOf(0, 0.4f), 0.001f)
        assertEquals(0f, topOf(0, 0f), 0.01f)
        assertEquals(-24f, topOf(0, 1f), 0.01f)
    }

    @Test
    fun `pages below the next one move together with it`() {
        begin(from = 0, to = 1)
        steps.forEach { assertEquals(928f, topOf(2, it) - topOf(1, it), 0.01f, "progress $it") }
    }

    @Test
    fun `going back slides the page out of the bottom and fades the previous one in`() {
        begin(from = 1, to = 0)
        assertTrue(swap.slides(1))
        assertFalse(swap.slides(0))
        assertEquals(0f, topOf(1, 0f), 0.01f)
        assertEquals(1008f, topOf(1, 1f), 0.01f)
        steps.forEach { assertEquals(1f, swap.alphaOf(1, it), "progress $it") }
        assertEquals(0f, swap.alphaOf(0, 0f))
        assertEquals(1f, swap.alphaOf(0, 1f))
        assertEquals(-24f, topOf(0, 0f), 0.01f)
        assertEquals(0f, topOf(0, 1f), 0.01f)
    }

    @Test
    fun `jumping over pages slides at most one screen and skipped pages stay out of sight`() {
        begin(from = 0, to = 3)
        assertEquals(1080f, topOf(3, 0f), 0.01f)
        assertEquals(0f, topOf(3, 1f), 0.01f)
        // 中间的页按起步时的滚动量摆: 选集页露着的那一截随首屏一起淡, 人物页一直在屏外
        steps.forEach {
            assertTrue(topOf(1, it) >= 1008f - 24.01f, "progress $it")
            assertTrue(topOf(2, it) >= 1080f, "progress $it")
        }

        begin(from = 3, to = 0)
        assertEquals(0f, topOf(3, 0f), 0.01f)
        assertEquals(1080f, topOf(3, 1f), 0.01f)
        steps.forEach { assertTrue(topOf(2, it) >= 1080f, "progress $it") }
    }

    @Test
    fun `still page stays at its own place in both directions`() {
        swap.begin(0, 1, scroll = 0, target = 1008, viewport = 1080, rise = 24f, stillPage = 1)
        steps.forEach { assertEquals(0f, topOf(1, it), 0.01f, "progress $it") }
        swap.begin(1, 0, scroll = 1008, target = 0, viewport = 1080, rise = 24f, stillPage = 1)
        steps.forEach {
            assertEquals(0f, topOf(1, it), 0.01f, "progress $it")
            assertEquals(1f, swap.alphaOf(1, it), "progress $it")
        }
    }

    @Test
    fun `interrupted swap continues from what is on screen`() {
        val at = 0.3f
        // 往下翻到一半: 折返 / 接着往下; 往上翻到一半: 折返 / 接着往上
        listOf(Triple(1, 2, 1), Triple(1, 2, 3), Triple(2, 1, 2), Triple(2, 1, 0)).forEach { (first, second, third) ->
            begin(from = first, to = second)
            val tops = starts.indices.map { topOf(it, at) }
            val alphas = starts.indices.map { swap.alphaOf(it, at) }
            begin(from = second, to = third, interruptedAt = at)
            for (page in starts.indices) {
                val visible = tops[page] < 1080f && tops[page] + 928f > 0f && alphas[page] > 0f
                if (!visible) continue
                val name = "$first-$second-$third page $page"
                assertEquals(alphas[page], swap.alphaOf(page, 0f), 0.001f, name)
                assertTrue(abs(tops[page] - topOf(page, 0f)) <= 24.01f, "$name: ${tops[page]} -> ${topOf(page, 0f)}")
            }
        }
    }

    @Test
    fun `interrupted swap still ends in place and opaque`() {
        begin(from = 0, to = 1)
        begin(from = 1, to = 2, interruptedAt = 0.5f)
        assertEquals(0f, topOf(2, 1f), 0.01f)
        assertEquals(1f, swap.alphaOf(2, 1f))
        begin(from = 2, to = 1, interruptedAt = 0.2f)
        assertEquals(0f, topOf(1, 1f), 0.01f)
        assertEquals(1f, swap.alphaOf(1, 1f))
    }

    @Test
    fun `retargeting moves the pages by the same amount as the scroll`() {
        begin(from = 0, to = 1)
        val before = swap.scrollOf(1, 0.5f)
        swap.retarget(starts[1] + 60)
        assertEquals(before + 60f, swap.scrollOf(1, 0.5f), 0.01f)
        // 离开的页按起步时的滚动量摆, 不受影响
        assertEquals(0f, topOf(0, 0f), 0.01f)
    }
}
