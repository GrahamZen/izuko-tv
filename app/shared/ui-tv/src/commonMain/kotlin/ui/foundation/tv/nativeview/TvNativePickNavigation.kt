/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import kotlin.math.abs
import kotlin.math.min

// 勾选网格的列表框 (TvNativeListPanelView, TvNativeListNav.PICK) 里按键往哪走: 纯函数 (视图拿结果去给焦点), 宿主测试直接测.

/** 勾选网格的列表框里的几块: 标题行右边那一排、签、网格上方的几排控件、网格、底部的按钮 */
internal enum class TvNativePickZone { HEADER, TABS, ABOVE, GRID, FOOTER }

/** 按一下方向键焦点去哪 (网格里的下标是第几格, 别的块里是那一块里能聚焦的第几个) */
internal sealed interface TvNativePickMove {
    data class Header(val index: Int) : TvNativePickMove
    data class Tab(val index: Int) : TvNativePickMove

    /** 上方第 [row] 排的第 [index] 颗 */
    data class Above(val row: Int, val index: Int) : TvNativePickMove

    /** 上方第 [row] 排里横着离此刻聚焦的那个最近的一颗 (照位置走) */
    data class AboveNear(val row: Int) : TvNativePickMove

    /** 网格第 [index] 格 */
    data class Item(val index: Int) : TvNativePickMove

    /** 网格里刚才那一项 (最后聚焦过的); 它不在了 (换了签、没进过网格、改不了了) 落第 [fallback] 格 */
    data class Back(val fallback: Int) : TvNativePickMove
    data class Footer(val index: Int) : TvNativePickMove
    data object Stay : TvNativePickMove
}

/**
 * 勾选网格的列表框里能聚焦的几块各有几个: 标题行右边 [header] 颗; 签 [tabs] 个 (选着第 [selectedTab] 个); 网格上方各排 [above] (每排几颗, 照从上到下;
 * 一颗都没有的排走的时候跳过); 「全选」在上方第 [headRow] 排的第 [headIndex] 颗 (没有为 -1); 网格 [items] 格、[columns] 列, 其中 [blocked] 那几格
 * 焦点不落 (改不了的项: 占着格子, 走的时候跳过); 底部 [footer] 颗按钮 (最后一颗是主操作, 第一颗是底下那一行的头).
 */
internal data class TvNativePickShape(
    val header: Int,
    val tabs: Int,
    val selectedTab: Int,
    val above: List<Int>,
    val headRow: Int,
    val headIndex: Int,
    val items: Int,
    val columns: Int,
    val footer: Int,
    val blocked: Set<Int> = emptySet(),
)

/** 网格 [shape] 第 [row] 行里焦点能落、横着离第 [column] 列最近的那一格 (一样近取靠左的); 这一行没有能落的为 null */
private fun tvNativeGridNearestInRow(shape: TvNativePickShape, row: Int, column: Int): Int? {
    val columns = shape.columns.coerceAtLeast(1)
    val start = row * columns
    val end = min(start + columns, shape.items)
    return (start until end).filter { it !in shape.blocked }.minByOrNull { abs(it - start - column) }
}

/**
 * 网格 [shape] 里焦点在第 [index] 格时按 [direction] 落哪一格 (只落焦点能落的, [TvNativePickShape.blocked] 那几格跳过); 出了网格为 null
 * (左边、上边去「全选」, 右边、下边去主操作):
 * - 左右在同一行里找下一格能落的, 这一行那头没有了就出去;
 * - 上下到上一行 / 下一行里横着最近的那一格 (同一列能落就是它; 不满的最后一行下面落那一行的最后一格); 那一行一格都落不了的跳过,
 *   再往外没有能落的行就出去. 照行走, 有能落的格的行一行都不漏.
 */
internal fun tvNativeGridStep(shape: TvNativePickShape, index: Int, direction: TvNativeDirection): Int? {
    val columns = shape.columns.coerceAtLeast(1)
    val row = index / columns
    val column = index % columns
    val rowStart = row * columns
    val rowEnd = min(rowStart + columns, shape.items)
    val lastRow = (shape.items - 1) / columns
    return when (direction) {
        TvNativeDirection.LEFT -> (index - 1 downTo rowStart).firstOrNull { it !in shape.blocked }
        TvNativeDirection.RIGHT -> (index + 1 until rowEnd).firstOrNull { it !in shape.blocked }
        TvNativeDirection.UP -> (row - 1 downTo 0).firstNotNullOfOrNull { tvNativeGridNearestInRow(shape, it, column) }
        TvNativeDirection.DOWN -> (row + 1..lastRow).firstNotNullOfOrNull { tvNativeGridNearestInRow(shape, it, column) }
    }
}

/** 网格 [shape] 里焦点能落的第一格 / 最后一格 (没有为 null) */
private fun tvNativeGridFirst(shape: TvNativePickShape): Int? = (0 until shape.items).firstOrNull { it !in shape.blocked }
private fun tvNativeGridLast(shape: TvNativePickShape): Int? = (shape.items - 1 downTo 0).firstOrNull { it !in shape.blocked }

/** 网格 [shape] 里有能落的格的最后一行里, 能落的第一格 (底下那一行的头按上落它; 没有为 null) */
private fun tvNativeGridLastRowStart(shape: TvNativePickShape): Int? {
    val last = tvNativeGridLast(shape) ?: return null
    return tvNativeGridNearestInRow(shape, last / shape.columns.coerceAtLeast(1), 0)
}

/** 网格里第 [index] 格 ([columns] 列) 下面再没有能落的行时按下就近: 在左半边的落底下那一行的头 (true), 别的落主操作 */
internal fun tvNativeGridDownToStart(index: Int, columns: Int): Boolean = (index % columns) * 2 + 1 < columns

/**
 * 勾选网格的列表框里, 焦点在 [zone] (上方那几排时是第 [row] 排) 的第 [index] 个 (网格里是第几格) 时按 [direction] 去哪. [held] = 按住的连发 (不是新按下).
 * 一条规矩: **网格里往右是往前, 走到头去底部主操作; 往左是往回, 走到头去网格正上方的「全选」**; 上下就近; 别的情况不斜着跨行.
 * 网格里改不了的项 ([TvNativePickShape.blocked]) 占着格子, 焦点不落: 走的时候跳过 (见 [tvNativeGridStep]), 进网格落能落的.
 * - 网格: 块里照行列走 ([tvNativeGridStep]). 往左、往上出去到「全选」(没有「全选」时按左不动, 按上照位置到上方最后一排、再没有到签);
 *   往右出去到主操作; 往下出去就近 ([tvNativeGridDownToStart]: 靠左的落底下那一行的头, 靠右的落主操作).
 * - 网格上方 (签、几排控件): 一排里左右走, 头上按左不动, 一排的最后一颗按右到主操作 (没有主操作不动). 「全选」按上落选着的签 (没有签时照位置走);
 *   别的按上照位置到上一排、再到签; 签按上到标题行. 签按下照位置到第一排; 最下面那一排按下回网格里刚才那一项 (不在了落能落的第一格;
 *   网格空着、一格都落不了时到主操作).
 * - 底部: 左右在几颗里走, 到头不动; 按上回网格里刚才那一项 (不在了照位置: 主操作落能落的最后一格, 别的落有能落的格的最后一行的头);
 *   网格空着、一格都落不了时照位置到上方.
 * - **按住只在本块里走**: 标题行、网格上方 (签与几排)、网格、底部各一块; 按住的连发走到块的边上就停, 跨块要新按下.
 */
internal fun tvNativePickMove(
    shape: TvNativePickShape,
    zone: TvNativePickZone,
    row: Int,
    index: Int,
    direction: TvNativeDirection,
    held: Boolean,
): TvNativePickMove {
    val count = shape.items
    val columns = shape.columns.coerceAtLeast(1)
    val rows = shape.above
    val firstRow = rows.indices.firstOrNull { rows[it] > 0 }
    val lastRow = rows.indices.lastOrNull { rows[it] > 0 }
    val hasHead = shape.headRow in rows.indices && shape.headIndex in 0 until rows[shape.headRow]
    val head = if (hasHead) TvNativePickMove.Above(shape.headRow, shape.headIndex) else null
    val tab = if (shape.tabs > 0) TvNativePickMove.Tab(shape.selectedTab.coerceIn(0, shape.tabs - 1)) else null
    val header = if (shape.header > 0) TvNativePickMove.Header(0) else null
    val exit = if (shape.footer > 0) TvNativePickMove.Footer(shape.footer - 1) else null
    val footerStart = if (shape.footer > 0) TvNativePickMove.Footer(0) else null
    val grid = tvNativeGridFirst(shape)?.let { TvNativePickMove.Back(it) }

    /** 跨块: 新按下时落第一个有的, 按住时不动 */
    fun cross(vararg targets: TvNativePickMove?): TvNativePickMove =
        if (held) TvNativePickMove.Stay else targets.firstOrNull { it != null } ?: TvNativePickMove.Stay

    /** 同一块里: 按住也走 */
    fun within(vararg targets: TvNativePickMove?): TvNativePickMove = targets.firstOrNull { it != null } ?: TvNativePickMove.Stay

    val horizontal = direction == TvNativeDirection.LEFT || direction == TvNativeDirection.RIGHT
    val step = if (direction == TvNativeDirection.LEFT) -1 else 1
    return when (zone) {
        TvNativePickZone.GRID -> {
            if (index !in 0 until count) return TvNativePickMove.Stay
            tvNativeGridStep(shape, index, direction)?.let { return TvNativePickMove.Item(it) }
            when (direction) {
                TvNativeDirection.LEFT -> cross(head)
                TvNativeDirection.UP -> if (head != null) cross(head) else cross(lastRow?.let { TvNativePickMove.AboveNear(it) }, tab, header)
                TvNativeDirection.RIGHT -> cross(exit)
                TvNativeDirection.DOWN -> cross(if (tvNativeGridDownToStart(index, columns)) footerStart else exit)
            }
        }

        TvNativePickZone.ABOVE -> {
            val size = rows.getOrElse(row) { 0 }
            when {
                horizontal -> {
                    val next = index + step
                    when {
                        index !in 0 until size -> TvNativePickMove.Stay
                        next in 0 until size -> TvNativePickMove.Above(row, next)
                        direction == TvNativeDirection.RIGHT -> cross(exit)
                        else -> TvNativePickMove.Stay
                    }
                }

                direction == TvNativeDirection.UP -> {
                    val previous = (row - 1 downTo 0).firstOrNull { rows.getOrElse(it) { 0 } > 0 }
                    when {
                        // 「全选」上面还有一排 (导入收藏的第二层分类) 先去那一排, 没有时落选着的标签
                        previous != null -> TvNativePickMove.AboveNear(previous)
                        hasHead && row == shape.headRow && index == shape.headIndex && tab != null -> tab
                        tab != null -> tab
                        else -> cross(header)
                    }
                }

                else -> {
                    val next = (row + 1 until rows.size).firstOrNull { rows[it] > 0 }
                    if (next != null) TvNativePickMove.AboveNear(next) else cross(grid, exit)
                }
            }
        }

        TvNativePickZone.TABS -> when (direction) {
            TvNativeDirection.LEFT -> if (index > 0) TvNativePickMove.Tab(index - 1) else TvNativePickMove.Stay
            TvNativeDirection.RIGHT -> if (index in 0 until shape.tabs - 1) TvNativePickMove.Tab(index + 1) else cross(exit)
            TvNativeDirection.UP -> cross(header)
            TvNativeDirection.DOWN -> if (firstRow != null) within(TvNativePickMove.AboveNear(firstRow)) else cross(grid, exit)
        }

        TvNativePickZone.HEADER -> when {
            horizontal -> if (index + step in 0 until shape.header) TvNativePickMove.Header(index + step) else TvNativePickMove.Stay
            direction == TvNativeDirection.UP -> TvNativePickMove.Stay
            else -> cross(tab, firstRow?.let { TvNativePickMove.AboveNear(it) }, grid, exit)
        }

        TvNativePickZone.FOOTER -> when {
            horizontal -> if (index + step in 0 until shape.footer) TvNativePickMove.Footer(index + step) else TvNativePickMove.Stay
            direction == TvNativeDirection.DOWN -> TvNativePickMove.Stay
            else -> {
                val back = (if (index == shape.footer - 1) tvNativeGridLast(shape) else tvNativeGridLastRowStart(shape))?.let { TvNativePickMove.Back(it) }
                cross(back, lastRow?.let { TvNativePickMove.AboveNear(it) }, tab, header)
            }
        }
    }
}
