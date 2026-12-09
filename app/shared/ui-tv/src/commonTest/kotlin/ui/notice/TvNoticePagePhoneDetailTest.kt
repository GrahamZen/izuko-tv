/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.runtime.mutableStateOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvNoticePagePhoneDetailTest {
    @Test
    fun `switching to another opening shows the list without closing anything first`() {
        val page = mutableStateOf<Any?>(null)
        val first = TvNoticePagePhoneDetail(page, opening = Any())
        first.value = true
        assertTrue(first.value)

        // 换签: 新的一次打开第一眼就是列表, 页面上记的还是上一次的
        val second = TvNoticePagePhoneDetail(page, opening = Any())
        assertFalse(second.value)
        assertTrue(first.value)

        second.value = true
        assertTrue(second.value)
        assertFalse(first.value)

        second.value = false
        assertFalse(second.value)
        assertNull(page.value)
    }

    @Test
    fun `the page remembers which opening has its detail shown`() {
        val page = mutableStateOf<Any?>(null)
        val opening = Any()
        TvNoticePagePhoneDetail(page, opening).value = true
        assertEquals(opening, page.value)
    }
}
