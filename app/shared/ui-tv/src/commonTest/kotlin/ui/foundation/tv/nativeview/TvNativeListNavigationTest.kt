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
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListZone.HEADER
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListZone.LIST
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListZone.PINNED
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeListZone.TABS
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 列表框 (一行一项, 版本列表) 的按键走向 ([tvNativeChooseMove]) 与落点挑哪一项 ([tvNativeLandingPick]).
 */
class TvNativeListNavigationTest {
    /** 5 项、3 个签 (选着第 1 个)、标题行 1 颗控件 */
    private fun move(zone: TvNativeListZone, index: Int, direction: TvNativeDirection, held: Boolean = false, tabs: Int = 3, controls: Int = 1) =
        tvNativeChooseMove(zone, index, direction, held, items = 5, tabs = tabs, selectedTab = 1, controls = controls)

    @Test
    fun `up and down walk the list and stop at the ends`() {
        assertEquals(TvNativeListMove.Item(2), move(LIST, 1, DOWN))
        assertEquals(TvNativeListMove.Item(0), move(LIST, 1, UP))
        assertEquals(TvNativeListMove.Stay, move(LIST, 4, DOWN))
        assertEquals(TvNativeListMove.Stay, move(LIST, 4, DOWN, held = true))
        assertEquals(TvNativeListMove.Item(3), move(LIST, 2, DOWN, held = true), "按住在列表里照样走")
    }

    @Test
    fun `holding up stops on the first row and a fresh press goes to the selected tab`() {
        assertEquals(TvNativeListMove.Stay, move(LIST, 0, UP, held = true))
        assertEquals(TvNativeListMove.Tab(1), move(LIST, 0, UP))
    }

    @Test
    fun `without tabs up from the first row goes to the header control`() {
        assertEquals(TvNativeListMove.Control(0), move(LIST, 0, UP, tabs = 0))
        assertEquals(TvNativeListMove.Stay, move(LIST, 0, UP, tabs = 0, controls = 0))
        assertEquals(TvNativeListMove.Stay, move(LIST, 0, UP, held = true, tabs = 0))
    }

    @Test
    fun `left and right on a row jump to the tab next to the selected one`() {
        assertEquals(TvNativeListMove.Tab(0), move(LIST, 3, LEFT))
        assertEquals(TvNativeListMove.Tab(2), move(LIST, 3, RIGHT))
        assertEquals(TvNativeListMove.Stay, move(LIST, 3, LEFT, held = true), "按住的连发不跨出列表")
        assertEquals(TvNativeListMove.Stay, move(LIST, 3, LEFT, tabs = 0), "没有签时不动")
        val atStart = tvNativeChooseMove(LIST, 0, LEFT, held = false, items = 5, tabs = 3, selectedTab = 0, controls = 1)
        assertEquals(TvNativeListMove.Stay, atStart, "选着的是第一个签时按左不动")
        val atEnd = tvNativeChooseMove(LIST, 0, RIGHT, held = false, items = 5, tabs = 3, selectedTab = 2, controls = 1)
        assertEquals(TvNativeListMove.Stay, atEnd, "选着的是最后一个签时按右不动")
    }

    @Test
    fun `tabs walk sideways and stop at the ends while up goes to the header and down to the first row`() {
        assertEquals(TvNativeListMove.Tab(0), move(TABS, 1, LEFT))
        assertEquals(TvNativeListMove.Tab(0), move(TABS, 1, LEFT, held = true))
        assertEquals(TvNativeListMove.Stay, move(TABS, 0, LEFT))
        assertEquals(TvNativeListMove.Stay, move(TABS, 2, RIGHT))
        assertEquals(TvNativeListMove.Control(0), move(TABS, 1, UP))
        assertEquals(TvNativeListMove.Stay, move(TABS, 1, UP, held = true), "签上按住上停住")
        assertEquals(TvNativeListMove.Item(0), move(TABS, 2, DOWN))
        assertEquals(TvNativeListMove.Stay, move(TABS, 2, DOWN, held = true))
    }

    @Test
    fun `down from the header goes to the selected tab or the first row without tabs`() {
        assertEquals(TvNativeListMove.Tab(1), move(HEADER, 0, DOWN))
        assertEquals(TvNativeListMove.Item(0), move(HEADER, 0, DOWN, tabs = 0))
        assertEquals(TvNativeListMove.Stay, move(HEADER, 0, DOWN, held = true))
        assertEquals(TvNativeListMove.Stay, move(HEADER, 0, UP))
        assertEquals(TvNativeListMove.Stay, move(HEADER, 0, RIGHT))
        assertEquals(TvNativeListMove.Control(0), move(HEADER, 1, LEFT, controls = 2))
    }

    @Test
    fun `the rows above the tabs sit between the header and the tabs`() {
        fun pinned(zone: TvNativeListZone, index: Int, direction: TvNativeDirection, held: Boolean = false, tabs: Int = 3) =
            tvNativeChooseMove(zone, index, direction, held, items = 5, tabs = tabs, selectedTab = 1, controls = 1, pinned = 2)
        assertEquals(TvNativeListMove.Pinned(0), pinned(HEADER, 0, DOWN))
        assertEquals(TvNativeListMove.Pinned(1), pinned(PINNED, 0, DOWN))
        assertEquals(TvNativeListMove.Tab(1), pinned(PINNED, 1, DOWN), "最后一行按下到选着的签")
        assertEquals(TvNativeListMove.Item(0), pinned(PINNED, 1, DOWN, tabs = 0), "没有签到列表第一项")
        assertEquals(TvNativeListMove.Stay, pinned(PINNED, 1, DOWN, held = true), "跨块要新按下")
        assertEquals(TvNativeListMove.Control(0), pinned(PINNED, 0, UP))
        assertEquals(TvNativeListMove.Stay, pinned(PINNED, 0, LEFT))
        assertEquals(TvNativeListMove.Pinned(1), pinned(TABS, 1, UP), "签上按上到签上面的最后一行")
        assertEquals(TvNativeListMove.Pinned(1), pinned(LIST, 0, UP, tabs = 0), "没有签时列表第一项按上到签上面的最后一行")
    }

    @Test
    fun `left and right walk the chips of a row before going to the next tab`() {
        fun chips(cell: Int, direction: TvNativeDirection, held: Boolean = false) =
            tvNativeChooseMove(LIST, 2, direction, held, items = 5, tabs = 3, selectedTab = 1, controls = 1, cell = cell, cells = 3)
        assertEquals(TvNativeListMove.Cell(2, 1), chips(0, RIGHT))
        assertEquals(TvNativeListMove.Cell(2, 1), chips(2, LEFT, held = true), "一行里按住也走")
        assertEquals(TvNativeListMove.Tab(2), chips(2, RIGHT), "最后一颗按右到右边的签")
        assertEquals(TvNativeListMove.Tab(0), chips(0, LEFT), "第一颗按左到左边的签")
        assertEquals(TvNativeListMove.Stay, chips(2, RIGHT, held = true))
        assertEquals(TvNativeListMove.Item(3), chips(1, DOWN), "上下到上下一项 (视图落横着最近的那颗)")
    }

    @Test
    fun `landing takes the target when it is there and waits on a fallback otherwise`() {
        val fallback = listOf("tab", "prefs")
        assertEquals(TvNativeLandingPick("row", waiting = false), tvNativeLandingPick("row", fallback) { true })
        assertEquals(TvNativeLandingPick("tab", waiting = true), tvNativeLandingPick("row", fallback) { it != "row" })
        assertEquals(TvNativeLandingPick("prefs", waiting = true), tvNativeLandingPick("row", fallback) { it == "prefs" })
        assertEquals(TvNativeLandingPick(null, waiting = true), tvNativeLandingPick("row", fallback) { false })
    }

    @Test
    fun `an empty list lands on the fallback and keeps waiting for its first row`() {
        assertEquals(TvNativeLandingPick("tab", waiting = true), tvNativeLandingPick(null, listOf("tab", "prefs")) { true })
        assertEquals(TvNativeLandingPick(null, waiting = true), tvNativeLandingPick(null, emptyList()) { true })
    }
}
