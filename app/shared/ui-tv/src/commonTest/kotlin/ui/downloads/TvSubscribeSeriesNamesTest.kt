/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.subscription.SeriesWork
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvSubscribeSeriesNamesTest {
    @Test
    fun `the series name is the earliest aired mainline work and undated ones come last`() {
        val name = tvSeriesNameOf(
            listOf(
                TvSeriesNameCandidate("Season Two", PackedDate(2026, 1, 9)),
                TvSeriesNameCandidate("Undated", PackedDate.Invalid),
                TvSeriesNameCandidate("Season One", PackedDate(2023, 9, 29)),
            ),
        )
        assertEquals("Season One", name)
        assertEquals("Undated", tvSeriesNameOf(listOf(TvSeriesNameCandidate("Undated", PackedDate.Invalid))))
    }

    @Test
    fun `the series name comes from mainline works and the dialog subject but not side works`() {
        fun work(id: Int, cn: String, date: PackedDate, kind: SeriesWorkKind) =
            SeriesWork(SeriesNode(id, "name $id", cn, "", listOf("TV"), nsfw = false, airDate = date, episodes = 12), kind)
        val works = listOf(
            work(2, "第二季", PackedDate(2024, 1, 1), SeriesWorkKind.MAIN),
            work(3, "前日谈", PackedDate(2019, 1, 1), SeriesWorkKind.SIDE),
            work(4, "", PackedDate(2026, 1, 1), SeriesWorkKind.MAIN),
        )
        assertEquals("第一季", tvSeriesNameOf(works, "第一季", PackedDate(2022, 1, 1)), "番外播得再早也不算")
        assertEquals("第二季", tvSeriesNameOf(works, "第三季", PackedDate(2027, 1, 1)))
        assertEquals("name 4", tvSeriesNameOf(listOf(works[2]), "", PackedDate.Invalid), "没有中文名的用原名")
    }

    @Test
    fun `works without a name are skipped and no candidates give no series name`() {
        assertEquals("Named", tvSeriesNameOf(listOf(TvSeriesNameCandidate("", PackedDate(2001, 1, 1)), TvSeriesNameCandidate("Named", PackedDate(2002, 1, 1)))))
        assertNull(tvSeriesNameOf(emptyList()))
    }

    @Test
    fun `the series name and the separators after it are removed`() {
        assertEquals("第2季", tvSeriesShortName("葬送的芙莉莲 第2季", "葬送的芙莉莲"))
        assertEquals("第二季", tvSeriesShortName("葬送的芙莉莲第二季", "葬送的芙莉莲"))
        assertEquals("负荷领域的既视感", tvSeriesShortName("命运石之门：负荷领域的既视感", "命运石之门"))
        assertEquals("Final Season", tvSeriesShortName("Attack - Final Season", "Attack"))
        assertEquals("Movie", tvSeriesShortName("Name · / Movie", "Name"))
    }

    @Test
    fun `a wave dash stays because it is half of a subtitle`() {
        assertEquals("～冰结之绊～", tvSeriesShortName("从零开始～冰结之绊～", "从零开始"))
    }

    @Test
    fun `a partly matching series name is removed only up to its last separator`() {
        assertEquals("第二季", tvSeriesShortName("某作品 第二季", "某作品 第一季"))
        assertEquals("stay night", tvSeriesShortName("Fate/stay night", "Fate/Zero"))
        assertEquals("某魔法的禁书目录", tvSeriesShortName("某魔法的禁书目录", "某科学的超电磁炮"), "相同的一段里没有分隔符时不去, 免得去掉半个词")
    }

    @Test
    fun `the full name is kept when nothing is left or there is no series name`() {
        assertEquals("葬送的芙莉莲", tvSeriesShortName("葬送的芙莉莲", "葬送的芙莉莲"))
        assertEquals("Name -", tvSeriesShortName("Name -", "Name"))
        assertEquals("剧场版 作品", tvSeriesShortName("剧场版 作品", "作品"))
        assertEquals("作品 第2季", tvSeriesShortName("作品 第2季", null))
        assertEquals("作品 第2季", tvSeriesShortName("作品 第2季", " "))
    }
}
