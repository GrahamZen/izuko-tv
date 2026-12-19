/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.CollectedSubject
import me.him188.ani.app.domain.subscription.CollectionImportResult
import me.him188.ani.app.domain.subscription.SequelCandidate
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals

class TvImportPicksTest {
    private val doing = CollectedSubject(1, "a", UnifiedCollectionType.DOING)
    private val wish = CollectedSubject(2, "b", UnifiedCollectionType.WISH)
    private val done = CollectedSubject(3, "c", UnifiedCollectionType.DONE)

    @Test
    fun `statuses bound to subscribing start checked including shows that arrive later`() {
        val picks = TvImportPicks(setOf(UnifiedCollectionType.DOING, UnifiedCollectionType.WISH))
        assertEquals(setOf(1), picks.pickedIn(listOf(doing, done)))

        val later = CollectedSubject(4, "d", UnifiedCollectionType.WISH)
        assertEquals(setOf(1, 2, 4), picks.pickedIn(listOf(doing, wish, done, later)))
    }

    @Test
    fun `a show toggled by hand stays as the user left it`() {
        val picks = TvImportPicks(setOf(UnifiedCollectionType.DOING))
            .toggled(doing)
            .toggled(done)
        assertEquals(setOf(3), picks.pickedIn(listOf(doing, wish, done)))
        assertEquals(setOf(1, 3), picks.toggled(doing).pickedIn(listOf(doing, wish, done)))
    }

    @Test
    fun `checking a whole status or everything and back`() {
        val all = listOf(doing, wish, done)
        val picks = TvImportPicks(setOf(UnifiedCollectionType.DOING))
        assertEquals(setOf(1, 2, 3), picks.withAll(all, pick = true).pickedIn(all))
        assertEquals(emptySet(), picks.withAll(all, pick = false).pickedIn(all))
        assertEquals(setOf(1, 2), picks.withAll(listOf(wish), pick = true).pickedIn(all))
    }

    @Test
    fun `reopening with earlier picks checks exactly those`() {
        val picks = TvImportPicks(emptySet(), picked = setOf(3))
        assertEquals(setOf(3), picks.pickedIn(listOf(doing, wish, done)))
    }


    @Test
    fun `a sequel row names its series with the format and premiere year`() {
        val formats = mapOf(SeriesWorkFormat.TV to "TV", SeriesWorkFormat.MOVIE to "剧场版")
        val template = "「%1${'$'}s」系列 · %2${'$'}s"
        assertEquals(
            "「第一季」系列 · TV · 2027",
            tvImportSequelDetail(SequelCandidate(3, "第二季", "第一季", SeriesWorkFormat.TV, PackedDate(2027, 1, 8)), formats, template),
        )
        // 没写日期的不写年份
        assertEquals("「第一季」系列 · 剧场版", tvImportSequelDetail(SequelCandidate(4, "剧场版", "第一季", SeriesWorkFormat.MOVIE, PackedDate.Invalid), formats, template))
    }
}
