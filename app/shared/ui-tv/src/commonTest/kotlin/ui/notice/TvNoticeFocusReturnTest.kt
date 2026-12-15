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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 横幅收起时什么时候把焦点还给页面上原来那一颗 ([tvNoticeReturnsFocus]; 还的办法见设备测试 TvNoticeBannerTest) */
class TvNoticeFocusReturnTest {
    @Test
    fun `a banner closed while it holds focus gives it back`() {
        assertTrue(tvNoticeReturnsFocus(bannerFocused = true, pageForeground = true))
    }

    @Test
    fun `a banner whose focus was already taken elsewhere leaves it alone`() {
        assertFalse(tvNoticeReturnsFocus(bannerFocused = false, pageForeground = true))
    }

    @Test
    fun `a banner whose action went to another page leaves focus to that page`() {
        assertFalse(tvNoticeReturnsFocus(bannerFocused = true, pageForeground = false))
    }
}
