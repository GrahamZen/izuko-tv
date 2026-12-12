/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlin.test.Test
import kotlin.test.assertEquals

class TouchPhoneNoticeRouteTest {
    private fun step(
        open: Boolean,
        reopened: Boolean = false,
        inStack: Boolean,
        onTop: Boolean = inStack,
        pushed: Boolean,
        inOtherTab: Boolean = false,
    ) = touchPhoneNoticeRouteStep(open, reopened, inStack, onTop, pushed, inOtherTab)

    @Test
    fun `opening pushes the page once`() {
        assertEquals(TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.Push, pushed = true), step(open = true, reopened = true, inStack = false, pushed = false))
        // 推进来以后栈里有了: 不再推
        assertEquals(TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.None, pushed = true), step(open = true, inStack = true, pushed = true))
    }

    @Test
    fun `page backed out by the user closes the notices`() {
        assertEquals(TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.Close, pushed = false), step(open = true, inStack = false, pushed = true))
    }

    @Test
    fun `reopening while another page is on top goes back to the page`() {
        assertEquals(
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.BackToPage, pushed = true),
            step(open = true, reopened = true, inStack = true, onTop = false, pushed = true),
        )
        // 页面在栈顶时换签 (也是一次新的状态): 不动返回栈
        assertEquals(
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.None, pushed = true),
            step(open = true, reopened = true, inStack = true, onTop = true, pushed = true),
        )
        // 从通知跳去的页面压在上面, 状态没换: 不退回
        assertEquals(
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.None, pushed = true),
            step(open = true, reopened = false, inStack = true, onTop = false, pushed = true),
        )
    }

    @Test
    fun `closing elsewhere removes the page`() {
        assertEquals(TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.PopTop, pushed = false), step(open = false, inStack = true, onTop = true, pushed = true))
        assertEquals(
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.PopWithAbove, pushed = false),
            step(open = false, inStack = true, onTop = false, pushed = true),
        )
    }

    @Test
    fun `restored page without open notices is removed`() {
        assertEquals(TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.PopTop, pushed = false), step(open = false, inStack = true, onTop = true, pushed = false))
    }

    @Test
    fun `closed and not in stack does nothing`() {
        assertEquals(TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.None, pushed = false), step(open = false, inStack = false, pushed = false))
    }

    @Test
    fun `page kept in another tab is neither closed nor pushed again`() {
        assertEquals(
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.None, pushed = true),
            step(open = true, inStack = false, pushed = true, inOtherTab = true),
        )
    }

    @Test
    fun `opening again on another tab pushes it onto that tab`() {
        assertEquals(
            TouchPhoneNoticeRouteStep(TouchPhoneNoticeRouteAction.Push, pushed = true),
            step(open = true, reopened = true, inStack = false, pushed = true, inOtherTab = true),
        )
    }
}
