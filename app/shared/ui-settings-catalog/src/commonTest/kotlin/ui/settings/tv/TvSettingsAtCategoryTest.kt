/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * @see TvSettingsContent.atCategory
 */
class TvSettingsAtCategoryTest {
    private fun category(id: String) = TvSettingsRow(TvSettingsRowIds.category(id), TvSettingsRowKind.Category, "Title $id")

    private val first = TvSettingsContent(
        rail = listOf(category("A"), category("B")),
        railKey = TvSettingsRowIds.category("A"),
        right = TvSettingsScreen(
            key = TvSettingsRowIds.category("A"),
            title = null,
            rows = listOf(TvSettingsRow("a1", TvSettingsRowKind.Item, "Row of A")),
            focusId = null,
        ),
        info = mapOf("a1" to TvSettingsInfo("Row of A", "")),
    )

    @Test
    fun `a category that is not built yet is an empty page with the same rail`() {
        val shown = first.atCategory("B")
        assertEquals(TvSettingsRowIds.category("B"), shown.railKey)
        assertEquals(TvSettingsRowIds.category("B"), shown.right.key)
        assertEquals(emptyList(), shown.right.rows)
        assertEquals(emptyMap(), shown.info)
        assertEquals(first.rail, shown.rail)
    }

    @Test
    fun `the built category and categories missing from the rail keep the page`() {
        assertSame(first, first.atCategory("A"))
        assertSame(first, first.atCategory(null))
        assertSame(first, first.atCategory("hidden"))
    }
}
