/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class TouchPhoneNoticeRowsTest {
    private val run = TvNoticeDestination.Run {}

    private fun row(
        key: String,
        section: String? = null,
        atMillis: Long? = 1L,
        actions: List<TvNoticeAction> = emptyList(),
        rowAction: TvNoticeAction? = null,
        fresh: Boolean = false,
    ) = TvNoticeColumnItem(
        key = key,
        icon = Icons.Rounded.Star,
        iconLabel = "",
        title = key,
        atMillis = atMillis,
        section = section,
        actions = actions,
        rowAction = rowAction,
        fresh = fresh,
    )

    @Test
    fun `mark all reads only fresh notice keys once`() {
        val rows = listOf(row("one", fresh = true), row("one", fresh = true), row("two"))
        assertEquals(setOf("one"), freshNoticeKeys(rows))
    }

    @Test
    fun `rows split into groups where the section changes`() {
        val groups = touchPhoneNoticeGroups(listOf(row("a", "New"), row("b", "New"), row("c", "Earlier")))
        assertEquals(listOf("New", "Earlier"), groups.map { it.title })
        assertEquals(listOf(listOf("a", "b"), listOf("c")), groups.map { group -> group.rows.map { it.key } })
    }

    @Test
    fun `rows without sections form one untitled group`() {
        val groups = touchPhoneNoticeGroups(listOf(row("a"), row("b")))
        assertEquals(1, groups.size)
        assertNull(groups.single().title)
    }

    @Test
    fun `no rows give no groups`() {
        assertEquals(emptyList(), touchPhoneNoticeGroups(emptyList()))
    }

    @Test
    fun `a row without time and with one action becomes a top bar button`() {
        val write = TvNoticeAction("Write", run)
        assertSame(write, row("new", atMillis = null, actions = listOf(write)).phoneCommand())
        val direct = TvNoticeAction("Open", run)
        assertSame(direct, row("new", atMillis = null, rowAction = direct).phoneCommand())
    }

    @Test
    fun `rows with a time or several actions stay in the list`() {
        val one = TvNoticeAction("One", run)
        val two = TvNoticeAction("Two", run)
        assertNull(row("timed", actions = listOf(one)).phoneCommand())
        assertNull(row("several", atMillis = null, actions = listOf(one, two)).phoneCommand())
        assertNull(row("info", atMillis = null).phoneCommand())
    }
}
