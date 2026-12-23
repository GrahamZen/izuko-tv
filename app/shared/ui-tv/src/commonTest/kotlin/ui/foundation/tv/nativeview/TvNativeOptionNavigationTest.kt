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
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionZone.BELOW
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionZone.FOOTER
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionZone.HEADER
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionZone.ROWS
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeOptionZone.TABS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 选项框的按键走向 ([tvNativeOptionMove]) 与落哪一颗 ([tvNativeOptionRowEntry] / [tvNativeOptionFirstEntry]).
 */
class TvNativeOptionNavigationTest {
    /** 「说明」1 颗; 三行: 2 颗 (选中第 1 颗)、4 颗 (选中第 2 颗)、1 颗; 下面那一排 2 颗; 底部 1 颗 */
    private val shape = TvNativeOptionShape(header = 1, rows = listOf(2, 4, 1), anchors = listOf(1, 2, 0), below = 2, footer = 1)

    private fun move(
        zone: TvNativeOptionZone,
        index: Int,
        direction: TvNativeDirection,
        row: Int = -1,
        held: Boolean = false,
        shape: TvNativeOptionShape = this.shape,
    ) = tvNativeOptionMove(shape, zone, row, index, direction, held)

    @Test
    fun `left and right stay inside a row and stop at its ends`() {
        assertEquals(TvNativeOptionMove.Row(1, 1), move(ROWS, 0, RIGHT, row = 1))
        assertEquals(TvNativeOptionMove.Row(1, 2), move(ROWS, 3, LEFT, row = 1))
        assertEquals(TvNativeOptionMove.Stay, move(ROWS, 0, LEFT, row = 1), "行首按左不动")
        assertEquals(TvNativeOptionMove.Stay, move(ROWS, 3, RIGHT, row = 1), "行尾按右不动")
        assertEquals(TvNativeOptionMove.Row(1, 1), move(ROWS, 0, RIGHT, row = 1, held = true), "按住在一行里照样走")
    }

    @Test
    fun `up and down land on the selected control of the next row`() {
        assertEquals(TvNativeOptionMove.Row(1, 2), move(ROWS, 0, DOWN, row = 0))
        assertEquals(TvNativeOptionMove.Row(0, 1), move(ROWS, 3, UP, row = 1))
        assertEquals(TvNativeOptionMove.Row(2, 0), move(ROWS, 1, DOWN, row = 1, held = true), "按住在各行之间照样走")
    }

    @Test
    fun `the first row goes up to the help chip and the help chip comes back down to the first row`() {
        assertEquals(TvNativeOptionMove.Header(0), move(ROWS, 0, UP, row = 0))
        assertEquals(TvNativeOptionMove.Row(0, 1), move(HEADER, 0, DOWN))
        assertEquals(TvNativeOptionMove.Stay, move(HEADER, 0, UP))
        assertEquals(TvNativeOptionMove.Stay, move(HEADER, 0, RIGHT))
    }

    @Test
    fun `the last row goes down to the row below and without it to the main button`() {
        assertEquals(TvNativeOptionMove.Below(0), move(ROWS, 0, DOWN, row = 2))
        assertEquals(TvNativeOptionMove.Footer(0), move(ROWS, 0, DOWN, row = 2, shape = shape.copy(below = 0)))
    }

    @Test
    fun `the row below locks left and right and leads up to the last row and down to the main button`() {
        assertEquals(TvNativeOptionMove.Below(1), move(BELOW, 0, RIGHT))
        assertEquals(TvNativeOptionMove.Stay, move(BELOW, 1, RIGHT))
        assertEquals(TvNativeOptionMove.Stay, move(BELOW, 0, LEFT))
        assertEquals(TvNativeOptionMove.Row(2, 0), move(BELOW, 1, UP))
        assertEquals(TvNativeOptionMove.Footer(0), move(BELOW, 1, DOWN))
    }

    @Test
    fun `the main button goes up to the row below and without it to the last row`() {
        assertEquals(TvNativeOptionMove.Below(0), move(FOOTER, 0, UP))
        assertEquals(TvNativeOptionMove.Row(2, 0), move(FOOTER, 0, UP, shape = shape.copy(below = 0)))
        assertEquals(TvNativeOptionMove.Stay, move(FOOTER, 0, DOWN))
        assertEquals(TvNativeOptionMove.Stay, move(FOOTER, 0, RIGHT), "底部一排里到头不动")
        val two = shape.copy(footer = 2)
        assertEquals(TvNativeOptionMove.Footer(1), move(FOOTER, 0, RIGHT, shape = two))
        assertEquals(TvNativeOptionMove.Footer(0), move(FOOTER, 1, LEFT, shape = two))
        // 两颗时主按钮在最右: 从上面下来落它
        assertEquals(TvNativeOptionMove.Footer(1), move(BELOW, 0, DOWN, shape = two))
        assertEquals(TvNativeOptionMove.Footer(1), move(ROWS, 0, DOWN, row = 2, shape = two.copy(below = 0)))
    }

    @Test
    fun `tabs sit between the help chip and the first row and land on the selected tab`() {
        val tabbed = shape.copy(tabs = 2, selectedTab = 1)
        assertEquals(TvNativeOptionMove.Tab(1), move(HEADER, 0, DOWN, shape = tabbed), "「说明」按下落选中的签")
        assertEquals(TvNativeOptionMove.Tab(1), move(ROWS, 0, UP, row = 0, shape = tabbed), "第一行按上落选中的签")
        assertEquals(TvNativeOptionMove.Header(0), move(TABS, 1, UP, shape = tabbed))
        assertEquals(TvNativeOptionMove.Row(0, 1), move(TABS, 1, DOWN, shape = tabbed), "签按下落第一行选中的那颗")
        assertEquals(TvNativeOptionMove.Tab(0), move(TABS, 1, LEFT, shape = tabbed))
        assertEquals(TvNativeOptionMove.Stay, move(TABS, 1, RIGHT, shape = tabbed), "签到头不动")
        assertEquals(TvNativeOptionMove.Stay, move(TABS, 1, DOWN, held = true, shape = tabbed), "跨块要新按下")
        assertEquals(TvNativeOptionMove.Row(0, 1), move(HEADER, 0, DOWN), "没有签时「说明」按下照旧落第一行")
    }

    @Test
    fun `holding a key stops at the edge of a block`() {
        assertEquals(TvNativeOptionMove.Stay, move(ROWS, 0, DOWN, row = 2, held = true), "按住下停在最后一行")
        assertEquals(TvNativeOptionMove.Stay, move(ROWS, 0, UP, row = 0, held = true), "按住上停在第一行")
        assertEquals(TvNativeOptionMove.Stay, move(FOOTER, 0, UP, held = true))
        assertEquals(TvNativeOptionMove.Stay, move(BELOW, 0, DOWN, held = true))
        assertEquals(TvNativeOptionMove.Stay, move(HEADER, 0, DOWN, held = true))
    }

    @Test
    fun `without focusable rows the help chip and the main button reach the row below`() {
        val empty = TvNativeOptionShape(header = 1, rows = emptyList(), anchors = emptyList(), below = 2, footer = 1)
        assertEquals(TvNativeOptionMove.Below(0), move(HEADER, 0, DOWN, shape = empty))
        assertEquals(TvNativeOptionMove.Below(0), move(FOOTER, 0, UP, shape = empty))
        assertEquals(TvNativeOptionMove.Header(0), move(BELOW, 0, UP, shape = empty))
        val bare = empty.copy(below = 0)
        assertEquals(TvNativeOptionMove.Footer(0), move(HEADER, 0, DOWN, shape = bare))
        assertEquals(TvNativeOptionMove.Header(0), move(FOOTER, 0, UP, shape = bare))
    }

    @Test
    fun `a row is entered on its anchor and otherwise on its first focusable control`() {
        val note = TvNativeNote("note", "text")
        val chips = listOf(TvNativeChip("a", "A"), TvNativeChip("b", "B", selected = true))
        assertEquals("b", tvNativeOptionRowEntry(TvNativeOptionItem.Row("r", "R", listOf(note) + chips, anchor = "b")))
        assertEquals("a", tvNativeOptionRowEntry(TvNativeOptionItem.Row("r", "R", listOf(note) + chips)))
        assertEquals("a", tvNativeOptionRowEntry(TvNativeOptionItem.Row("r", "R", chips, anchor = "note")), "一段字不能聚焦, 落第一颗")
        assertNull(tvNativeOptionRowEntry(TvNativeOptionItem.Row("r", "R", listOf(note))))
        val rows = listOf(
            TvNativeOptionItem.GroupTitle("g", "Group"),
            TvNativeOptionItem.Row("loading", "Series", listOf(note)),
            TvNativeOptionItem.Row("future", "Future", chips, anchor = "b"),
        )
        assertEquals("b", tvNativeOptionFirstEntry(rows), "跳过组标题与没有能聚焦控件的行")
    }

    @Test
    fun `a disabled row is not entered and the first entry skips it`() {
        val chips = listOf(TvNativeChip("a", "A"), TvNativeChip("b", "B", selected = true))
        assertNull(tvNativeOptionRowEntry(TvNativeOptionItem.Row("r", "R", chips, anchor = "b", disabled = true)))
        val rows = listOf(
            TvNativeOptionItem.Row("types", "Types", chips, anchor = "b", disabled = true),
            TvNativeOptionItem.Row("future", "Future", listOf(TvNativeCheck("check", "Auto", checked = false))),
        )
        assertEquals("check", tvNativeOptionFirstEntry(rows))
    }
}
