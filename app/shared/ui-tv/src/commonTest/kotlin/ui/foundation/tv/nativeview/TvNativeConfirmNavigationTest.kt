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
import kotlin.test.assertNull

/**
 * 确认框的按键走向 ([tvNativeConfirmMove]): 按钮排一行左右走、到头不动; 勾选在按钮上面上下走, 最后一个勾选按下到最右那颗;
 * 勾选跟按钮之间要新按下.
 */
class TvNativeConfirmNavigationTest {
    /** 取消订阅的确认: 两个勾选在「取消」「取消订阅」那一排上面 */
    private val unsubscribe = TvNativeConfirmShape(checks = 2, buttons = 2)

    /** 删除下载的确认: 「取消」「删除下载」排一行, 没有勾选 */
    private val row = TvNativeConfirmShape(checks = 0, buttons = 2)

    private fun button(index: Int) = TvNativeConfirmSpot.Button(index)

    private fun check(index: Int) = TvNativeConfirmSpot.Check(index)

    private fun move(shape: TvNativeConfirmShape, from: TvNativeConfirmSpot, direction: TvNativeDirection, held: Boolean = false) =
        tvNativeConfirmMove(shape, from, direction, held)

    @Test
    fun `buttons in a row walk left and right and stop at the ends`() {
        assertEquals(button(0), move(row, button(1), LEFT))
        assertEquals(button(1), move(row, button(0), RIGHT))
        assertNull(move(row, button(0), LEFT), "行首按左不动")
        assertNull(move(row, button(1), RIGHT), "行尾按右不动")
        assertNull(move(row, button(0), UP), "没有勾选时按上不动")
        assertNull(move(row, button(1), DOWN), "按钮上按下不动")
        assertEquals(button(0), move(row, button(1), LEFT, held = true), "按住在按钮之间照样走")
    }

    @Test
    fun `the checks sit above the buttons one a line`() {
        assertEquals(check(0), move(unsubscribe, check(1), UP))
        assertNull(move(unsubscribe, check(0), UP), "第一个勾选按上不动")
        assertEquals(check(1), move(unsubscribe, check(0), DOWN))
        assertNull(move(unsubscribe, check(0), LEFT))
        assertNull(move(unsubscribe, check(1), RIGHT))
        assertEquals(check(0), move(unsubscribe, check(1), UP, held = true), "按住在勾选之间照样走")
    }

    @Test
    fun `the last check goes down to the rightmost button`() {
        assertEquals(button(1), move(unsubscribe, check(1), DOWN), "落要做的那件事, 不落「取消」")
        assertEquals(button(2), move(unsubscribe.copy(buttons = 3), check(1), DOWN))
    }

    @Test
    fun `every button goes up to the last check`() {
        assertEquals(check(1), move(unsubscribe, button(0), UP))
        assertEquals(check(1), move(unsubscribe, button(1), UP))
    }

    @Test
    fun `holding a key does not cross between the checks and the buttons`() {
        assertNull(move(unsubscribe, button(1), UP, held = true), "按住上停在按钮上")
        assertNull(move(unsubscribe, check(1), DOWN, held = true), "按住下停在最后一个勾选")
    }

    @Test
    fun `checks without buttons stay at the last one`() {
        assertNull(move(TvNativeConfirmShape(checks = 1, buttons = 0), check(0), DOWN))
    }
}
