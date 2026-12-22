/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

// 选项框 (TvNativeOptionPanelView) 里按键往哪走: 纯函数 (视图拿结果去给焦点), 宿主测试直接测.

/** 选项框里的几块: 标题行右边那一排、标题行下面那一排签、各行、各行下面那一排、底部的按钮 */
internal enum class TvNativeOptionZone { HEADER, TABS, ROWS, BELOW, FOOTER }

/** 按一下方向键焦点去哪 (下标都是那一块里能聚焦的第几个) */
internal sealed interface TvNativeOptionMove {
    data class Header(val index: Int) : TvNativeOptionMove
    data class Tab(val index: Int) : TvNativeOptionMove

    /** 能聚焦的第 [row] 行的第 [control] 颗 */
    data class Row(val row: Int, val control: Int) : TvNativeOptionMove
    data class Below(val index: Int) : TvNativeOptionMove
    data class Footer(val index: Int) : TvNativeOptionMove
    data object Stay : TvNativeOptionMove
}

/** 上下走进 [row] 落哪一颗的 id: [TvNativeOptionItem.Row.anchor] 那颗, 没给或它不能聚焦时第一颗能聚焦的; 一颗都没有 (或这一行用不了) 为 null */
internal fun tvNativeOptionRowEntry(row: TvNativeOptionItem.Row): String? {
    if (row.disabled) return null
    val focusables = row.controls.filter { it is TvNativeChip || it is TvNativeCheck }
    return (focusables.firstOrNull { it.id == row.anchor } ?: focusables.firstOrNull())?.id
}

/** 选项框的各行里最先落哪一颗的 id: 第一个有能聚焦控件的行选中的那颗; 没有为 null */
internal fun tvNativeOptionFirstEntry(rows: List<TvNativeOptionItem>): String? =
    rows.firstNotNullOfOrNull { (it as? TvNativeOptionItem.Row)?.let(::tvNativeOptionRowEntry) }

/**
 * 选项框里能聚焦的几块各有几颗: 标题行右边 [header] 颗 (「说明」); 标题行下面那一排签 [tabs] 个 (选中第 [selectedTab] 个);
 * 各行 [rows] (只算有能聚焦控件的行, 从上到下, 每行几颗), 上下走进一行落第 [anchors] 颗 (那一行选中的那颗); 各行下面那一排 [below] 颗 ([belowInFooter]: 放在底部左边,
 * 同按钮一排); 底部 [footer] 颗按钮 (从左到右, 最右那颗是主按钮).
 */
internal data class TvNativeOptionShape(
    val header: Int,
    val rows: List<Int>,
    val anchors: List<Int>,
    val below: Int,
    val footer: Int,
    val tabs: Int = 0,
    val selectedTab: Int = -1,
    val belowInFooter: Boolean = false,
)

/**
 * 选项框里焦点在 [zone] (各行时是第 [row] 行) 的第 [index] 颗时按 [direction] 去哪. [held] = 按住的连发 (不是新按下).
 * - 一排里 (标题行、一行、下面那一排、底部): 左右只在这一排里走, 到头不动.
 * - 各行: 上下按行走, 落那一行选中的那颗 (不按位置找, 右边空着的行不会被跳过); 第一行按上到签 (落选中的那个), 没有签到标题行的「说明」;
 *   最后一行按下到下面那一排的第一颗, 没有那一排到主按钮 (下面那一排在底部左边时也是到主按钮).
 * - 「说明」按下落签, 没有签落第一行 (没有能聚焦的行时同各行的最后一行往下走); 签按上到「说明」、按下落第一行;
 *   下面那一排按上落最后一行、按下到主按钮; 底部按上落下面那一排的第一颗, 没有那一排落最后一行.
 * - 下面那一排在底部左边 ([TvNativeOptionShape.belowInFooter]): 它与按钮是同一排, 左右连着走 (它的最后一颗往右到第一颗按钮, 第一颗按钮往左到它的最后一颗);
 *   两样按上都落最后一行, 按下不动.
 * 跨块的 (标题行 ↔ 签 ↔ 各行 ↔ 下面那一排 ↔ 底部) 都要新按下: 按住时停在那一块的边上 (按住下一行行走到最后一行停住, 不冲到主按钮上).
 */
internal fun tvNativeOptionMove(
    shape: TvNativeOptionShape,
    zone: TvNativeOptionZone,
    row: Int,
    index: Int,
    direction: TvNativeDirection,
    held: Boolean,
): TvNativeOptionMove {
    fun rowEntry(r: Int): TvNativeOptionMove? {
        val count = shape.rows.getOrNull(r) ?: return null
        if (count <= 0) return null
        return TvNativeOptionMove.Row(r, (shape.anchors.getOrNull(r) ?: 0).coerceIn(0, count - 1))
    }

    val firstRow = rowEntry(0)
    val lastRow = rowEntry(shape.rows.lastIndex)
    val headerEntry = if (shape.header > 0) TvNativeOptionMove.Header(0) else null
    val tabEntry = if (shape.tabs > 0) TvNativeOptionMove.Tab(shape.selectedTab.coerceIn(0, shape.tabs - 1)) else null
    // 下面那一排在底部左边时, 从上面进底部那一排也落主按钮
    val belowEntry = if (shape.below > 0 && !shape.belowInFooter) TvNativeOptionMove.Below(0) else null
    val footerRow = shape.below > 0 && shape.belowInFooter
    // 进底部那一排落主按钮 (最右那颗)
    val footerEntry = if (shape.footer > 0) TvNativeOptionMove.Footer(shape.footer - 1) else null

    /** 跨块: 新按下时落第一个有的, 按住时不动 */
    fun cross(vararg targets: TvNativeOptionMove?): TvNativeOptionMove =
        if (held) TvNativeOptionMove.Stay else targets.firstOrNull { it != null } ?: TvNativeOptionMove.Stay

    /** 一排里左右走, 到头不动 */
    fun side(count: Int, make: (Int) -> TvNativeOptionMove): TvNativeOptionMove {
        val next = index + if (direction == TvNativeDirection.LEFT) -1 else 1
        return if (index in 0 until count && next in 0 until count) make(next) else TvNativeOptionMove.Stay
    }

    val horizontal = direction == TvNativeDirection.LEFT || direction == TvNativeDirection.RIGHT
    return when (zone) {
        TvNativeOptionZone.HEADER -> when {
            horizontal -> side(shape.header) { TvNativeOptionMove.Header(it) }
            direction == TvNativeDirection.UP -> TvNativeOptionMove.Stay
            else -> cross(tabEntry, firstRow, belowEntry, footerEntry, if (footerRow) TvNativeOptionMove.Below(0) else null)
        }

        TvNativeOptionZone.TABS -> when {
            horizontal -> side(shape.tabs) { TvNativeOptionMove.Tab(it) }
            direction == TvNativeDirection.UP -> cross(headerEntry)
            else -> cross(firstRow, belowEntry, footerEntry, if (footerRow) TvNativeOptionMove.Below(0) else null)
        }

        TvNativeOptionZone.ROWS -> when {
            horizontal -> side(shape.rows.getOrElse(row) { 0 }) { TvNativeOptionMove.Row(row, it) }
            direction == TvNativeDirection.UP -> if (row > 0) rowEntry(row - 1) ?: TvNativeOptionMove.Stay else cross(tabEntry, headerEntry)
            else -> if (row < shape.rows.lastIndex) {
                rowEntry(row + 1) ?: TvNativeOptionMove.Stay
            } else {
                cross(belowEntry, footerEntry, if (footerRow) TvNativeOptionMove.Below(0) else null)
            }
        }

        TvNativeOptionZone.BELOW -> when {
            // 在底部左边: 最后一颗往右到第一颗按钮
            footerRow && direction == TvNativeDirection.RIGHT && index == shape.below - 1 ->
                if (shape.footer > 0) TvNativeOptionMove.Footer(0) else TvNativeOptionMove.Stay

            horizontal -> side(shape.below) { TvNativeOptionMove.Below(it) }
            direction == TvNativeDirection.UP -> cross(lastRow, tabEntry, headerEntry)
            footerRow -> TvNativeOptionMove.Stay
            else -> cross(footerEntry)
        }

        TvNativeOptionZone.FOOTER -> when {
            // 下面那一排在底部左边: 第一颗按钮往左到它的最后一颗
            footerRow && direction == TvNativeDirection.LEFT && index == 0 -> TvNativeOptionMove.Below(shape.below - 1)
            horizontal -> side(shape.footer) { TvNativeOptionMove.Footer(it) }
            direction == TvNativeDirection.UP -> cross(belowEntry, lastRow, tabEntry, headerEntry)
            else -> TvNativeOptionMove.Stay
        }
    }
}
