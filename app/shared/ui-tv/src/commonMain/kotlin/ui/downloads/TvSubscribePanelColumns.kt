/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

/*
 * 订阅详情剧集列表各列多宽 (纯函数, 字宽由调用方量). 一行从左到右: 图标 · 集号 · 集标题 · 到了哪一步 · 靠右那句.
 * 集号那一列取最宽的集号; 「到了哪一步」和靠右那句合成行尾一截, 取最宽的那一行, 各行从同一处开始; 剩下的全给集标题.
 */

/** 一格的宽怎么定 */
internal enum class TvPanelCellWidth {
    /** 按字宽 */
    WRAP,

    /** 占掉剩下的宽, 长了省略 */
    FILL,

    /** 各行的这一列一样宽, 取最宽的那一行 ([TvPanelColumns.lead]) */
    LEAD,

    /** 和靠右那句合成行尾一截, 各行从同一处开始 ([TvPanelColumns.trail]) */
    TRAIL,
}

/** 各行共用的列宽 (px): 集号那一列 [lead], 行尾那一截 [trail] (「到了哪一步」、间隔、靠右那句加起来) */
internal data class TvPanelColumns(val lead: Int = 0, val trail: Int = 0) {
    /** 同一部内容更新时只往宽里长: 下载进度、剩余时间的字宽一直在变, 收窄会让整张列表来回挪 */
    fun widen(other: TvPanelColumns) = TvPanelColumns(maxOf(lead, other.lead), maxOf(trail, other.trail))
}

/**
 * [rows] 要的列宽. [gap] 「到了哪一步」与靠右那句之间至少隔多少; [hints] 聚焦时靠右那句换成按键提示 (照两句里宽的那一句留, 焦点走动时列不挪);
 * [cellWidth]、[tagWidth] 量一格、靠右那句的字宽.
 */
internal fun tvPanelColumnsOf(
    rows: List<TvSubscribePanelRow>,
    gap: Int,
    hints: Boolean,
    cellWidth: (TvPanelCell) -> Int,
    tagWidth: (String) -> Int,
): TvPanelColumns {
    var lead = 0
    var trail = 0
    for (row in rows) {
        if (row !is TvSubscribePanelRow.Line) continue
        for (cell in row.cells) {
            when (cell.width) {
                TvPanelCellWidth.LEAD -> lead = maxOf(lead, cellWidth(cell))
                TvPanelCellWidth.TRAIL -> {
                    val tag = row.tag?.let { tagWidth(it.text) } ?: 0
                    val hint = row.focusHint?.takeIf { hints }?.let(tagWidth) ?: 0
                    trail = maxOf(trail, cellWidth(cell) + gap + maxOf(tag, hint))
                }

                TvPanelCellWidth.WRAP, TvPanelCellWidth.FILL -> Unit
            }
        }
    }
    return TvPanelColumns(lead, trail)
}

/** 行尾那一截实际多宽: 要 [wanted], 而它和集标题一共只有 [shared]; 集标题至少留 [minName], 窄得一半都不到 [minName] 时对半分 */
internal fun tvPanelTrailWidth(wanted: Int, shared: Int, minName: Int): Int =
    minOf(wanted, shared - minOf(minName, shared / 2)).coerceAtLeast(0)

/**
 * 行尾那一截 ([trail], 中间隔 [gap]) 里靠右那句多宽, 剩下的归「到了哪一步」. 两句都放得下时各按字宽 ([status]、[tag]);
 * 放不下时短的那句写全, 长的那句省略.
 */
internal fun tvPanelTagWidth(status: Int, tag: Int, gap: Int, trail: Int): Int {
    val room = (trail - gap).coerceAtLeast(0)
    return minOf(tag, maxOf(room / 2, room - status))
}
