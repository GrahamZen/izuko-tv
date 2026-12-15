/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import me.him188.ani.app.domain.search.RatingRange
import me.him188.ani.app.domain.search.SearchSort
import me.him188.ani.app.domain.search.SubjectSearchQuery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvSearchActiveFiltersTest {
    @Test
    fun `a tag from details can share its label with a year rating or sort`() {
        val query = SubjectSearchQuery(
            keywords = "", year = 2024, rating = RatingRange(8, null), sort = SearchSort.RANK,
            tags = listOf("2024", "Rank", "≥8", "2024"),
        )
        val filters = tvSearchActiveFilters(query, "Rank")
        assertEquals(listOf("2024", "2024", "Rank", "≥8", "≥8", "Rank"), filters.map { it.label })
        assertEquals(filters.size, filters.distinctBy { it.key }.size)
        assertNull(filters[0].removedQuery.year)
        assertEquals(query.tags, filters[0].removedQuery.tags)
        assertEquals(2024, filters[1].removedQuery.year)
        assertEquals(listOf("Rank", "≥8"), filters[1].removedQuery.tags)
        assertEquals(SearchSort.RANK, filters[2].removedQuery.sort)
        assertEquals(query.rating, filters[3].removedQuery.rating)
        assertNull(filters[4].removedQuery.rating)
        assertEquals(SearchSort.MATCH, filters[5].removedQuery.sort)
    }
}
