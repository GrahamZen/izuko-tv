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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 面板里的翻页圆点: 触屏点哪个 ([tvPagerDotAt])、「第几 / 共几」([tvPagerDotsCounter]); 选项框里放进底部左边那一排的按键走向 */
class TvPanelPagerDotsTest {
    private val g = TvPagerDotsGeometry(dot = 6f, selected = 20f, gap = 8f)

    @Test
    fun `a tap goes to the nearest dot`() {
        val dots = tvPagerDotsLayout(count = 5, current = 0, g)
        assertEquals(0, tvPagerDotAt(dots, 3f))
        assertEquals(1, tvPagerDotAt(dots, dots[1].centerX + 2f))
        assertEquals(4, tvPagerDotAt(dots, 1000f), "点到最右边外面算最后一个")
    }

    @Test
    fun `the counter joins the dots only above ten works`() {
        assertEquals(null, tvPagerDotsCounter(count = 10, current = 3), "十部以内只有圆点")
        assertEquals("1 / 11", tvPagerDotsCounter(count = 11, current = 0))
        assertEquals("34 / 34", tvPagerDotsCounter(count = 34, current = 40), "越界的落到最后一部")
    }

    // ---- 选项框: 放进底部左边那一排 (底部左边的勾选与右边「保存」同一排)

    /** 没有「说明」; 两行 (各 2 颗, 选中第 0 颗); 下面那一排 1 颗放在底部左边; 底部 1 颗 (「保存」) */
    private val review = TvNativeOptionShape(header = 0, rows = listOf(2, 2), anchors = listOf(0, 0), below = 1, footer = 1, belowInFooter = true)

    private fun option(zone: TvNativeOptionZone, index: Int, direction: TvNativeDirection, row: Int = -1, held: Boolean = false) =
        tvNativeOptionMove(review, zone, row, index, direction, held)

    @Test
    fun `the row below in the footer shares the footer row with the buttons`() {
        assertEquals(TvNativeOptionMove.Footer(0), option(TvNativeOptionZone.ROWS, 1, DOWN, row = 1), "最后一行往下落主按钮")
        assertEquals(TvNativeOptionMove.Below(0), option(TvNativeOptionZone.FOOTER, 0, LEFT), "主按钮往左到勾选")
        assertEquals(TvNativeOptionMove.Footer(0), option(TvNativeOptionZone.BELOW, 0, RIGHT), "勾选往右到主按钮")
        assertEquals(TvNativeOptionMove.Stay, option(TvNativeOptionZone.BELOW, 0, LEFT), "勾选在最左, 再往左不动 (宿主换部)")
        assertEquals(TvNativeOptionMove.Stay, option(TvNativeOptionZone.FOOTER, 0, RIGHT), "主按钮在最右, 再往右不动 (宿主换部)")
        assertEquals(TvNativeOptionMove.Row(1, 0), option(TvNativeOptionZone.BELOW, 0, UP), "勾选往上落最后一行")
        assertEquals(TvNativeOptionMove.Row(1, 0), option(TvNativeOptionZone.FOOTER, 0, UP), "主按钮往上落最后一行, 不经勾选")
        assertEquals(TvNativeOptionMove.Stay, option(TvNativeOptionZone.BELOW, 0, DOWN))
    }

    @Test
    fun `the first row goes up to the header chip that opens the list of works`() {
        val shape = review.copy(header = 1)
        assertEquals(TvNativeOptionMove.Header(0), tvNativeOptionMove(shape, TvNativeOptionZone.ROWS, 0, 0, UP, held = false))
        assertEquals(TvNativeOptionMove.Row(0, 0), tvNativeOptionMove(shape, TvNativeOptionZone.HEADER, -1, 0, DOWN, held = false))
    }
}
