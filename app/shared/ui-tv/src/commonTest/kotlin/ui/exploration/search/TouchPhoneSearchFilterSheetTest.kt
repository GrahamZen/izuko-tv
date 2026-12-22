/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import me.him188.ani.app.data.models.schedule.AnimeSeason
import me.him188.ani.app.data.models.subject.CanonicalTagKind
import me.him188.ani.app.domain.search.SearchSort
import me.him188.ani.app.domain.search.SubjectSearchQuery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 手机筛选面板的内容 ([touchPhoneFilterSheet]) 与点了一项之后草稿怎么变 ([select])。 */
class TouchPhoneSearchFilterSheetTest {
    private val labels = TouchPhoneFilterLabels(
        title = "Filter", cancel = "Cancel", done = "Done", reset = "Reset", tags = "Tags",
        sort = "Sort", rating = "Rating", year = "Year", season = "Season",
        any = "Any", allYears = "All years", allSeasons = "All seasons",
        sortNames = SearchSort.entries.associateWith { it.name },
        kinds = listOf("Genre"),
        separator = "、",
    )
    private val chips = listOf(SearchFilterChipState(CanonicalTagKind.Genre, listOf("SciFi", "Comedy", "Mecha"), emptyList()))
    private val years = listOf(2026, 2025, 2024)

    private fun sheetOf(draft: TvSearchFilterDraft) = touchPhoneFilterSheet(draft, years, chips, labels)

    @Test
    fun `default query shows any values and reset is disabled`() {
        val sheet = sheetOf(TvSearchFilterDraft(SubjectSearchQuery(keywords = "")))
        assertEquals(listOf("sort", "rating", "year"), sheet.rows.map { it.key })
        assertEquals("Any", sheet.rows.first { it.key == "rating" }.value)
        assertEquals("All years", sheet.rows.first { it.key == "year" }.value)
        assertEquals("Any", sheet.tagRows.single().value)
        assertFalse(sheet.resetEnabled)
    }

    @Test
    fun `season row appears only after a year is chosen and changing the year clears the season`() {
        val draft = TvSearchFilterDraft(SubjectSearchQuery(keywords = ""))
        draft.select("year", "2025")
        draft.select("season", AnimeSeason.SPRING.name)
        val sheet = sheetOf(draft)
        assertEquals(listOf("sort", "rating", "year", "season"), sheet.rows.map { it.key })
        assertEquals("2025", sheet.rows.first { it.key == "year" }.value)
        assertEquals("Q2", sheet.rows.first { it.key == "season" }.value)
        assertTrue(sheet.resetEnabled)

        draft.select("year", "2024")
        assertNull(draft.season)
        draft.select("year", "any")
        assertNull(draft.year)
        assertEquals(listOf("sort", "rating", "year"), sheetOf(draft).rows.map { it.key })
    }

    @Test
    fun `tags toggle and the row lists the chosen ones`() {
        val draft = TvSearchFilterDraft(SubjectSearchQuery(keywords = ""))
        draft.select("tag:0", "SciFi")
        draft.select("tag:0", "Mecha")
        val row = sheetOf(draft).tagRows.single()
        assertTrue(row.multiple)
        assertEquals("SciFi、Mecha", row.value)
        assertEquals(listOf(true, false, true), row.options.map { it.selected })

        draft.select("tag:0", "SciFi")
        assertEquals("Mecha", sheetOf(draft).tagRows.single().value)
        assertEquals(listOf("Mecha"), draft.applyTo(SubjectSearchQuery(keywords = "")).tags)
    }

    @Test
    fun `rating and sort apply to the query and reset clears everything`() {
        val draft = TvSearchFilterDraft(SubjectSearchQuery(keywords = "k"))
        draft.select("rating", "8")
        draft.select("sort", SearchSort.RANK.name)
        val applied = draft.applyTo(SubjectSearchQuery(keywords = "k"))
        assertEquals(8, applied.rating?.min)
        assertEquals(SearchSort.RANK, applied.sort)
        assertEquals("8+", sheetOf(draft).rows.first { it.key == "rating" }.value)

        draft.reset()
        assertFalse(sheetOf(draft).resetEnabled)
        assertNull(draft.applyTo(SubjectSearchQuery(keywords = "k")).rating)
    }
}
