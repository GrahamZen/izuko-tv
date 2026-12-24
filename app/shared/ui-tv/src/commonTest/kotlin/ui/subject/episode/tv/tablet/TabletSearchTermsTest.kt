/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TabletSearchTermsTest {
    private val terms = TabletSearchTerms(listOf("A", "B"), sort = "35", ep = "10")

    @Test
    fun `nothing changed`() {
        assertNull(terms.edited("A\n\n B \nA", "35"))
        assertNull(terms.edited("", ""))
        assertNull(TabletSearchTerms(listOf("A"), sort = "08", ep = "08").edited("A", "8"))
    }

    @Test
    fun `changing names keeps both episode numbers`() {
        assertEquals(TabletSearchTerms(listOf("C"), sort = "35", ep = "10"), terms.edited("C", "35"))
    }

    @Test
    fun `changing the episode number looks for that number only`() {
        assertEquals(TabletSearchTerms(listOf("A", "B"), sort = "11", ep = "11"), terms.edited("A\nB", "11"))
        assertEquals("12.5", terms.edited("A\nB", "12,5")?.sort)
        assertEquals("12", terms.edited("A\nB", "12.")?.sort)
    }

    @Test
    fun `request keeps everything else`() {
        val request = MediaFetchRequest(
            subjectId = "1", episodeId = "2", subjectNameCN = "A", subjectNames = listOf("A", "B"),
            episodeSort = EpisodeSort(35), episodeName = "name", episodeEp = EpisodeSort(10),
            fallbackSearchKeywords = listOf("series"),
        )
        assertEquals(terms, TabletSearchTerms.of(request))
        assertEquals(request, request.withTerms(terms))
        assertEquals(
            request.copy(episodeSort = EpisodeSort(11), episodeEp = EpisodeSort(11)),
            request.withTerms(terms.copy(sort = "11", ep = "11")),
        )
    }
}
