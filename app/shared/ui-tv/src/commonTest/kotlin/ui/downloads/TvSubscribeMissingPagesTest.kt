/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 「暂无符合版本偏好的版本」里「选择版本…」的翻页 ([TvSubscribeMissingPages]): 几部、看着哪一部、选好一部转到下一部、离开这一条的不再列.
 */
class TvSubscribeMissingPagesTest {
    private fun item(id: Int) = TvSubscribeMissingItem(id, "Work $id", atMillis = 0)

    private fun pages(start: Int, vararg ids: Int) = TvSubscribeMissingPages(start).also { it.onItems(ids.map(::item)) }

    @Test
    fun `opens on the given work and the dots follow the notice order`() {
        val pages = pages(2, 1, 2, 3)
        assertEquals(2, pages.current)
        assertEquals(3, pages.dots().count)
        assertEquals(1, pages.dots().current)
        assertEquals(TV_SUBSCRIBE_MISSING_DOTS, pages.dots().id)
    }

    @Test
    fun `a start no longer in the notice opens on the first work`() {
        assertEquals(1, pages(9, 1, 2).current)
    }

    @Test
    fun `left and right step to the neighbour and wrap around at the ends`() {
        val pages = pages(1, 1, 2, 3)
        pages.step(forward = false, held = true)
        assertEquals(1, pages.current, "按住的连发在第一部往前不动")
        pages.step(forward = false)
        assertEquals(3, pages.current, "新按下的从第一部往前到最后一部")
        pages.step(forward = true, held = true)
        assertEquals(3, pages.current, "按住的连发在最后一部往后不动")
        pages.step(forward = true)
        assertEquals(1, pages.current, "新按下的从最后一部往后回到第一部")
        pages.step(forward = true, held = true)
        assertEquals(2, pages.current, "按住的连发接着换")
        pages.stepTo(0)
        assertEquals(1, pages.current, "点了第一个点")
        pages.stepTo(7)
        assertEquals(1, pages.current, "没有那个点不动")
    }

    @Test
    fun `picking a version drops the work and moves to the one after it`() {
        val pages = pages(2, 1, 2, 3)
        pages.picked(2)
        assertEquals(3, pages.current, "转到它后面那一部")
        assertEquals(listOf(1, 3), pages.items.map { it.subjectId }, "圆点少一个")
        // 数据层还没把它拿出这一条时也不再列
        pages.onItems(listOf(item(1), item(2), item(3)))
        assertEquals(listOf(1, 3), pages.items.map { it.subjectId })
        pages.picked(3)
        assertEquals(1, pages.current, "到底从头找")
        assertFalse(pages.finished)
        pages.picked(1)
        assertTrue(pages.finished, "一部都不剩了关掉")
    }

    @Test
    fun `coming back from the list lands on the works chip until another work is shown`() {
        val pages = pages(1, 1, 2, 3)
        pages.openList()
        assertEquals(TvSubscribeMissingLayer.LIST, pages.layer)
        pages.stepTo(2)
        pages.back()
        assertEquals(3, pages.current)
        assertTrue(pages.fromList, "从列表回来: 版本列表落「N 部作品 ›」")
        pages.step(forward = false)
        assertFalse(pages.fromList, "换了一部就不落「N 部作品 ›」")
        pages.openList()
        pages.back()
        pages.layer = TvSubscribeMissingLayer.PREFS
        pages.back()
        assertFalse(pages.fromList, "从版本偏好回来照常落")
    }

    @Test
    fun `works leaving the notice elsewhere are dropped and new ones join at the end`() {
        val pages = pages(2, 1, 2, 3)
        pages.onItems(listOf(item(1), item(3), item(4)))
        assertEquals(3, pages.current, "看着的那一部离开了: 转到它后面那一部")
        assertEquals(listOf(1, 3, 4), pages.items.map { it.subjectId }, "新进来的接在后面")
        pages.onItems(emptyList())
        assertTrue(pages.finished)
    }
}
