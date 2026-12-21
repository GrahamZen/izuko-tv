/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDirection.DOWN
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDirection.LEFT
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDirection.RIGHT
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeDirection.UP
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativePickZone.ABOVE
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativePickZone.FOOTER
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativePickZone.GRID
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativePickZone.TABS
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 勾选网格的列表框的按键走向: 网格里走一步落哪一格、出不出去 ([tvNativeGridStep], 改不了的格跳过)、最后一行按下落哪头 ([tvNativeGridDownToStart])
 * 与各块之间怎么走 ([tvNativePickMove]).
 */
class TvNativePickNavigationTest {
    private fun grid(items: Int, columns: Int, blocked: Set<Int> = emptySet()) = TvNativePickShape(
        header = 0, tabs = 0, selectedTab = -1, above = listOf(1), headRow = 0, headIndex = 0, items = items, columns = columns, footer = 2,
        blocked = blocked,
    )

    /** 7 项三列: 第 0~2、3~5 两整行, 最后一行只有第 6 项 */
    private fun leaving(direction: TvNativeDirection, shape: TvNativePickShape = grid(7, 3)) =
        (0 until shape.items).filter { it !in shape.blocked && tvNativeGridStep(shape, it, direction) == null }

    @Test
    fun `right leaves from the last column and from the last item`() {
        assertEquals(listOf(2, 5, 6), leaving(RIGHT))
    }

    @Test
    fun `down leaves only from the last row even when it is not full`() {
        assertEquals(listOf(6), leaving(DOWN))
        assertEquals(listOf(3, 4, 5), leaving(DOWN, grid(6, 3)))
        assertEquals(6, tvNativeGridStep(grid(7, 3), 5, DOWN), "不满的最后一行下面的按下落那一行的最后一格")
    }

    @Test
    fun `blocked cells are skipped inside a row and the row is left when nothing is open beyond`() {
        // 三列: 第 1 格改不了; 第 4、5 格改不了
        val shape = grid(9, 3, blocked = setOf(1, 4, 5))
        assertEquals(2, tvNativeGridStep(shape, 0, RIGHT))
        assertEquals(0, tvNativeGridStep(shape, 2, LEFT))
        assertEquals(listOf(2, 3, 8), leaving(RIGHT, shape), "第 3 格右边都改不了, 按右出去到主操作")
        assertEquals(listOf(0, 3, 6), leaving(LEFT, shape))
    }

    @Test
    fun `up and down go to the nearest open cell of the next row that has one`() {
        // 两列六行, 同约会大作战: 前十集本机有 (改不了), 第 11、12 集能勾
        val tail = grid(12, 2, blocked = (0 until 10).toSet())
        assertEquals(listOf(10, 11), leaving(UP, tail), "上面几行一格都落不了: 按上出去到「全选」")
        // 两列: 左上、右下能落, 对角也走得到 (照行走, 不漏行)
        val diagonal = grid(4, 2, blocked = setOf(1, 2))
        assertEquals(3, tvNativeGridStep(diagonal, 0, DOWN))
        assertEquals(0, tvNativeGridStep(diagonal, 3, UP))
        // 三列: 下一行同一列改不了, 落横着最近的 (一样近取靠左的); 一整行都改不了的跳过
        val rows = grid(9, 3, blocked = setOf(4, 3, 5))
        assertEquals(7, tvNativeGridStep(rows, 1, DOWN))
        assertEquals(1, tvNativeGridStep(rows, 7, UP))
        val sides = grid(6, 3, blocked = setOf(4))
        assertEquals(3, tvNativeGridStep(sides, 1, DOWN))
    }

    @Test
    fun `down from the last row lands on the nearer end of the row below`() {
        // 两列: 左列落底下那一行的头, 右列落主操作
        assertEquals(listOf(true, false), (0 until 2).map { tvNativeGridDownToStart(it, columns = 2) })
        assertEquals(listOf(true, false), (4 until 6).map { tvNativeGridDownToStart(it, columns = 2) })
        // 三列: 只有最左一列在左半边; 一列的在正中, 落主操作
        assertEquals(listOf(true, false, false), (0 until 3).map { tvNativeGridDownToStart(it, columns = 3) })
        assertEquals(listOf(true, true, false, false), (0 until 4).map { tvNativeGridDownToStart(it, columns = 4) })
        assertEquals(false, tvNativeGridDownToStart(0, columns = 1))
    }

    @Test
    fun `a single column leaves to the right from every item`() {
        assertEquals(listOf(0, 1, 2), leaving(RIGHT, grid(3, 1)))
    }

    @Test
    fun `left leaves from the first column`() {
        assertEquals(listOf(0, 3, 6), leaving(LEFT))
    }

    @Test
    fun `up leaves from every item of the first row`() {
        assertEquals(listOf(0, 1, 2), leaving(UP))
        assertEquals(listOf(0, 1), leaving(UP, grid(2, 3)))
    }

    /** 同导入收藏: 两个签 (选着第 1 个), 上方一排只有「全选」, 30 项三列, 底部两颗 (勾选、主操作) */
    private val batch = TvNativePickShape(
        header = 0, tabs = 2, selectedTab = 1, above = listOf(1), headRow = 0, headIndex = 0, items = 30, columns = 3, footer = 2,
    )

    private fun move(zone: TvNativePickZone, index: Int, direction: TvNativeDirection, held: Boolean = false, row: Int = 0, shape: TvNativePickShape = batch) =
        tvNativePickMove(shape, zone, row, index, direction, held)

    @Test
    fun `inside the grid keys walk rows and columns and holding keeps walking`() {
        assertEquals(TvNativePickMove.Item(5), move(GRID, 4, RIGHT))
        assertEquals(TvNativePickMove.Item(3), move(GRID, 4, LEFT))
        assertEquals(TvNativePickMove.Item(7), move(GRID, 4, DOWN, held = true))
        assertEquals(TvNativePickMove.Item(1), move(GRID, 4, UP, held = true))
        val partial = batch.copy(items = 7)
        assertEquals(TvNativePickMove.Item(6), move(GRID, 4, DOWN, shape = partial), "不满的最后一行下面的按下落最后一项")
    }

    @Test
    fun `leaving the grid on the left or the top goes to select all and only on a fresh press`() {
        assertEquals(TvNativePickMove.Above(0, 0), move(GRID, 3, LEFT))
        assertEquals(TvNativePickMove.Above(0, 0), move(GRID, 1, UP))
        assertEquals(TvNativePickMove.Stay, move(GRID, 1, UP, held = true))
        assertEquals(TvNativePickMove.Stay, move(GRID, 3, LEFT, held = true))
    }

    @Test
    fun `leaving the grid on the right or the bottom goes to the main action or the start of the row below`() {
        assertEquals(TvNativePickMove.Footer(1), move(GRID, 2, RIGHT))
        assertEquals(TvNativePickMove.Stay, move(GRID, 2, RIGHT, held = true))
        assertEquals(TvNativePickMove.Footer(0), move(GRID, 27, DOWN))
        assertEquals(TvNativePickMove.Footer(1), move(GRID, 28, DOWN))
        assertEquals(TvNativePickMove.Footer(1), move(GRID, 29, DOWN))
    }

    @Test
    fun `without select all the grid keeps left and goes up by position`() {
        // 同系列: 一列、上方一排三颗 (没有「全选」)、没有签与底部
        val series = TvNativePickShape(header = 0, tabs = 0, selectedTab = -1, above = listOf(3), headRow = -1, headIndex = -1, items = 5, columns = 1, footer = 0)
        assertEquals(TvNativePickMove.Stay, move(GRID, 2, LEFT, shape = series))
        assertEquals(TvNativePickMove.Stay, move(GRID, 2, RIGHT, shape = series))
        assertEquals(TvNativePickMove.AboveNear(0), move(GRID, 0, UP, shape = series))
        assertEquals(TvNativePickMove.Stay, move(GRID, 4, DOWN, shape = series))
        assertEquals(TvNativePickMove.Back(0), move(ABOVE, 1, DOWN, shape = series))
    }

    @Test
    fun `select all goes up to the selected tab and down back into the grid`() {
        assertEquals(TvNativePickMove.Tab(1), move(ABOVE, 0, UP))
        assertEquals(TvNativePickMove.Tab(1), move(ABOVE, 0, UP, held = true), "同一块里按住也走")
        assertEquals(TvNativePickMove.Back(0), move(ABOVE, 0, DOWN))
        assertEquals(TvNativePickMove.Stay, move(ABOVE, 0, DOWN, held = true))
        assertEquals(TvNativePickMove.Footer(1), move(ABOVE, 0, RIGHT))
        assertEquals(TvNativePickMove.Stay, move(ABOVE, 0, LEFT))
    }

    @Test
    fun `tabs walk inside the row and the last one goes right to the main action`() {
        assertEquals(TvNativePickMove.Stay, move(TABS, 0, LEFT))
        assertEquals(TvNativePickMove.Tab(1), move(TABS, 0, RIGHT))
        assertEquals(TvNativePickMove.Footer(1), move(TABS, 1, RIGHT))
        assertEquals(TvNativePickMove.Stay, move(TABS, 1, RIGHT, held = true))
        assertEquals(TvNativePickMove.AboveNear(0), move(TABS, 0, DOWN))
    }

    @Test
    fun `the footer stays at its ends and goes up back into the grid`() {
        assertEquals(TvNativePickMove.Stay, move(FOOTER, 0, LEFT))
        assertEquals(TvNativePickMove.Stay, move(FOOTER, 1, RIGHT))
        assertEquals(TvNativePickMove.Footer(0), move(FOOTER, 1, LEFT))
        assertEquals(TvNativePickMove.Back(29), move(FOOTER, 1, UP), "主操作: 刚才那一项不在了落最后一项")
        assertEquals(TvNativePickMove.Back(27), move(FOOTER, 0, UP), "底下那一行的头: 落最后一行的头")
        assertEquals(TvNativePickMove.Stay, move(FOOTER, 0, UP, held = true))
    }

    @Test
    fun `rows above the grid go up and down by position and skip rows without controls`() {
        // 同下载管理: 一排勾选 (下面画分隔线), 一排筛选与「全选」(第 5 颗), 没有签
        val downloads = TvNativePickShape(header = 0, tabs = 0, selectedTab = -1, above = listOf(1, 6), headRow = 1, headIndex = 5, items = 12, columns = 2, footer = 2)
        assertEquals(TvNativePickMove.AboveNear(0), move(ABOVE, 5, UP, row = 1, shape = downloads), "没有签时「全选」按上照位置走")
        assertEquals(TvNativePickMove.AboveNear(1), move(ABOVE, 0, DOWN, row = 0, shape = downloads))
        assertEquals(TvNativePickMove.Above(1, 4), move(ABOVE, 5, LEFT, row = 1, shape = downloads), "「全选」左边还有胶囊, 按左照常走")
        assertEquals(TvNativePickMove.Footer(1), move(ABOVE, 0, RIGHT, row = 0, shape = downloads))
        assertEquals(TvNativePickMove.Above(1, 5), move(GRID, 0, LEFT, shape = downloads))
        val gap = downloads.copy(above = listOf(1, 0, 6), headRow = 2)
        assertEquals(TvNativePickMove.AboveNear(2), move(ABOVE, 0, DOWN, row = 0, shape = gap))
        assertEquals(TvNativePickMove.AboveNear(0), move(ABOVE, 3, UP, row = 2, shape = gap))
    }

    @Test
    fun `select all goes up to the second level row before the tabs`() {
        // 同导入收藏的收藏状态标签: 标签下面一排第二层分类 (收藏 / 续作 · TV…), 再一排「全选」
        val nested = TvNativePickShape(header = 0, tabs = 6, selectedTab = 1, above = listOf(3, 1), headRow = 1, headIndex = 0, items = 12, columns = 3, footer = 2)
        assertEquals(TvNativePickMove.AboveNear(0), move(ABOVE, 0, UP, row = 1, shape = nested), "「全选」按上先到第二层那一排")
        assertEquals(TvNativePickMove.Tab(1), move(ABOVE, 1, UP, row = 0, shape = nested), "第二层那一排按上回选着的标签")
        assertEquals(TvNativePickMove.AboveNear(0), move(TABS, 1, DOWN, shape = nested), "标签按下先到第二层")
        // 对照: 没有第二层时「全选」按上直接回标签
        assertEquals(TvNativePickMove.Tab(1), move(ABOVE, 0, UP, row = 0, shape = nested.copy(above = listOf(1), headRow = 0)))
    }

    @Test
    fun `an empty grid sends keys between the rows above and the footer`() {
        val empty = batch.copy(items = 0)
        assertEquals(TvNativePickMove.Footer(1), move(ABOVE, 0, DOWN, shape = empty))
        assertEquals(TvNativePickMove.AboveNear(0), move(FOOTER, 1, UP, shape = empty))
    }

    @Test
    fun `coming into the grid lands on open cells only`() {
        // 两列十二格, 前十格与第 11 格改不了: 只有第 10 格能落
        val one = batch.copy(tabs = 0, selectedTab = -1, items = 12, columns = 2, blocked = (0 until 12).toSet() - 10)
        assertEquals(TvNativePickMove.Back(10), move(ABOVE, 0, DOWN, shape = one), "「全选」按下落能落的第一格")
        assertEquals(TvNativePickMove.Back(10), move(FOOTER, 1, UP, shape = one), "主操作按上落能落的最后一格")
        assertEquals(TvNativePickMove.Back(10), move(FOOTER, 0, UP, shape = one), "底下那一行的头按上落有能落的格的最后一行的头")
        assertEquals(TvNativePickMove.Above(0, 0), move(GRID, 10, UP, shape = one))
        assertEquals(TvNativePickMove.Footer(1), move(GRID, 10, RIGHT, shape = one))
        assertEquals(TvNativePickMove.Footer(0), move(GRID, 10, DOWN, shape = one), "下面再没有能落的行: 左列落底下那一行的头")
        val lastRow = batch.copy(items = 6, columns = 3, blocked = setOf(3, 4))
        assertEquals(TvNativePickMove.Back(5), move(FOOTER, 0, UP, shape = lastRow))
    }

    @Test
    fun `a grid with no open cell is not entered`() {
        val locked = batch.copy(items = 4, columns = 2, blocked = setOf(0, 1, 2, 3))
        assertEquals(TvNativePickMove.Footer(1), move(ABOVE, 0, DOWN, shape = locked))
        assertEquals(TvNativePickMove.AboveNear(0), move(FOOTER, 1, UP, shape = locked))
        assertEquals(TvNativePickMove.Footer(1), move(TABS, 0, DOWN, shape = locked.copy(above = emptyList(), headRow = -1, headIndex = -1)))
    }
}
