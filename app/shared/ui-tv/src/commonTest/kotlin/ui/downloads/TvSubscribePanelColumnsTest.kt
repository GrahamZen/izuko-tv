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

/** 订阅详情剧集列表各列多宽 ([tvPanelColumnsOf]、[tvPanelTrailWidth]、[tvPanelTagWidth]); 这里一个字宽 10 */
class TvSubscribePanelColumnsTest {
    private fun episode(number: String, status: String, tag: String? = null, hint: String? = null) = TvSubscribePanelRow.Line(
        key = "episode-$number",
        cells = listOf(
            TvPanelCell(number, TvPanelCellWidth.LEAD),
            TvPanelCell("a title of any length does not count", TvPanelCellWidth.FILL),
            TvPanelCell(status, TvPanelCellWidth.TRAIL),
        ),
        action = TvSubscribePanelAction.None,
        tag = tag?.let { TvPanelCell(it) },
        focusHint = hint,
    )

    private fun columns(vararg rows: TvSubscribePanelRow, hints: Boolean = true) =
        tvPanelColumnsOf(rows.toList(), gap = 20, hints = hints, cellWidth = { it.text.length * 10 }, tagWidth = { it.length * 10 })

    @Test
    fun `the number column and the trailing part take the widest row`() {
        assertEquals(
            TvPanelColumns(lead = 30, trail = 70 + 20 + 90),
            columns(episode("9", "waiting", "aired 2 d"), episode("10", "done", "1 GB"), episode("100", "downloading 5%")),
        )
    }

    @Test
    fun `reminder rows and messages do not take part`() {
        val reminder = TvSubscribePanelRow.Line("late", listOf(TvPanelCell("a very long reminder", TvPanelCellWidth.FILL)), TvSubscribePanelAction.None, tag = TvPanelCell("open"))
        assertEquals(TvPanelColumns(lead = 10, trail = 40 + 20), columns(reminder, TvSubscribePanelRow.Message("m", "loading everything", loading = true), episode("1", "done")))
        assertEquals(TvPanelColumns(), columns(reminder))
    }

    @Test
    fun `the focus hint has room before the row is focused`() {
        val row = episode("1", "done", tag = "1 GB", hint = "OK: Details")
        assertEquals(40 + 20 + 110, columns(row).trail)
        // 触屏不显示按键提示
        assertEquals(40 + 20 + 40, columns(row, hints = false).trail)
    }

    @Test
    fun `an update of the same show never narrows the columns`() {
        val wide = columns(episode("10", "downloading 100%", "1 min"))
        val done = columns(episode("10", "done", "1 GB"))
        assertEquals(wide, wide.widen(done))
        assertEquals(wide, done.widen(wide))
    }

    @Test
    fun `the title keeps its minimum and a narrow list is split in half`() {
        assertEquals(300, tvPanelTrailWidth(wanted = 300, shared = 700, minName = 240))
        // 英文的长状态: 集标题留够 240, 其余给行尾
        assertEquals(460, tvPanelTrailWidth(wanted = 600, shared = 700, minName = 240))
        assertEquals(150, tvPanelTrailWidth(wanted = 600, shared = 300, minName = 240))
        assertEquals(0, tvPanelTrailWidth(wanted = 600, shared = -10, minName = 240))
    }

    @Test
    fun `when the trailing part is short of room the shorter text stays whole`() {
        // 都放得下: 各按字宽
        assertEquals(100, tvPanelTagWidth(status = 60, tag = 100, gap = 20, trail = 300))
        // 状态长、靠右那句短: 状态省略
        assertEquals(100, tvPanelTagWidth(status = 500, tag = 100, gap = 20, trail = 320))
        // 状态短、靠右那句长: 靠右那句省略
        assertEquals(240, tvPanelTagWidth(status = 60, tag = 500, gap = 20, trail = 320))
        // 两句都长: 对半
        assertEquals(150, tvPanelTagWidth(status = 500, tag = 500, gap = 20, trail = 320))
        assertEquals(0, tvPanelTagWidth(status = 60, tag = 0, gap = 20, trail = 320))
    }
}
