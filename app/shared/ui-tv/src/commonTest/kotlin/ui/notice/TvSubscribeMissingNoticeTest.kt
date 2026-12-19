/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import me.him188.ani.app.ui.downloads.TvSubscribeMissingItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 「暂时没有版本」那一条 ([TvSubscribeMissingNotice]): 正在跟踪的只列着, 满两天还没有的弹一次, 时间不跟着补查跳 */
class TvSubscribeMissingNoticeTest {
    private fun item(id: Int, at: Long, tracking: Boolean) = TvSubscribeMissingItem(id, "s$id", at, tracking = tracking)

    @Test
    fun `shows still being tracked are listed without a banner`() {
        val notice = TvSubscribeMissingNotice.noticesOf(listOf(item(1, 100, tracking = true), item(2, 200, tracking = true))).single()
        assertEquals(200, notice.atMillis)
        assertFalse(TvSubscribeMissingNotice.bubbles(notice))
    }

    @Test
    fun `a show told after two days pops once and new tracked shows do not move the time`() {
        val told = TvSubscribeMissingNotice.noticesOf(listOf(item(1, 500, tracking = false), item(2, 200, tracking = true))).single()
        assertEquals(500, told.atMillis)
        assertTrue(TvSubscribeMissingNotice.bubbles(told))
        // 又有一部开始跟踪: 时间照告诉过的, 不算新的
        val more = TvSubscribeMissingNotice.noticesOf(listOf(item(1, 500, tracking = false), item(2, 200, tracking = true), item(3, 900, tracking = true))).single()
        assertEquals(500, more.atMillis)
        assertEquals(emptyList(), TvSubscribeMissingNotice.noticesOf(emptyList()))
    }
}
