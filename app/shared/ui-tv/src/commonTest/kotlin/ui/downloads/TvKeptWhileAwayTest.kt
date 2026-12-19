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

/** 单独一页的订阅详情退场时照离开前的样子画 ([TvKeptWhileAway]): 取消订阅后当场离开, 淡出的那一下不跟着收起按钮 */
class TvKeptWhileAwayTest {
    @Test
    fun `the page draws the latest data while in front`() {
        val kept = TvKeptWhileAway<String>()
        assertEquals("a", kept.of("a", foreground = true))
        assertEquals("b", kept.of("b", foreground = true))
    }

    @Test
    fun `the page keeps the data from before it left while it fades out`() {
        val kept = TvKeptWhileAway<String>()
        kept.of("subscribed", foreground = true)
        assertEquals("subscribed", kept.of("unsubscribed", foreground = false))
    }

    @Test
    fun `the page draws the latest data again when it is back in front`() {
        val kept = TvKeptWhileAway<String>()
        kept.of("a", foreground = true)
        kept.of("b", foreground = false)
        assertEquals("c", kept.of("c", foreground = true))
    }

    /** 这一页自己开的弹窗 (选择版本、下载管理、订阅设置、确认框) 不算离开: 页面照返回栈认, 弹窗开着时它还在前台 */
    @Test
    fun `a version changed in a dialog of the page shows as soon as the dialog closes`() {
        val kept = TvKeptWhileAway<String>()
        kept.of("version A", foreground = true)
        // 弹窗里换成了 B: 弹窗开着、关掉以后这一页都还在前台
        assertEquals("version B", kept.of("version B", foreground = true))
        assertEquals("version B", kept.of("version B", foreground = true))
    }

    @Test
    fun `a page never in front yet draws the latest data`() {
        val kept = TvKeptWhileAway<String>()
        assertEquals("a", kept.of("a", foreground = false))
    }
}
