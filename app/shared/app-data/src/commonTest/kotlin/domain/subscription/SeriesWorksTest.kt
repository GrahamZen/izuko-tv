/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.data.network.SeriesEdges
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeriesWorksTest {
    private fun node(id: Int, airDate: PackedDate, tags: List<String> = listOf("TV"), episodes: Int? = 12, nsfw: Boolean = false) =
        SeriesNode(id, "s$id", "", "", tags, nsfw, airDate, episodes)

    @Test
    fun `the main line walks prequels and sequels both ways`() {
        val s1 = node(1, PackedDate(2020, 1, 1))
        val s2 = node(2, PackedDate(2022, 1, 1))
        val movie = node(3, PackedDate(2023, 1, 1), tags = listOf("剧场版"), episodes = 1)
        val s3 = node(4, PackedDate(2024, 1, 1))
        val edges = mapOf(
            1 to SeriesEdges(prequels = emptyList(), sequels = listOf(s2)),
            2 to SeriesEdges(prequels = listOf(s1), sequels = listOf(movie)),
            3 to SeriesEdges(prequels = listOf(s2), sequels = listOf(s3)),
            4 to SeriesEdges(prequels = listOf(movie), sequels = emptyList()),
        )
        assertEquals(setOf(1, 2, 3, 4), seriesMainLine(2) { edges[it] }.map { it.id }.toSet())
        // 表答不了的不往下走
        assertEquals(listOf(2), seriesMainLine(1) { if (it == 1) edges[1] else null }.map { it.id })
    }

    @Test
    fun `relations one layer out are sorted by air date with the subject itself left out`() {
        val main = listOf(node(1, PackedDate(2020, 1, 1)), node(2, PackedDate(2022, 1, 1)), node(3, PackedDate.Invalid))
        val related = mapOf(
            1 to listOf(
                6 to node(10, PackedDate(2021, 1, 1), tags = listOf("OVA"), episodes = 2),
                8 to node(11, PackedDate(2019, 1, 1)),
                1 to node(12, PackedDate(2018, 1, 1)),
                7 to node(13, PackedDate(2018, 1, 1)),
                // 也是主线的那部按主线算
                6 to node(2, PackedDate(2022, 1, 1)),
                3 to node(14, PackedDate(2026, 10, 1)),
            ),
            2 to listOf(
                11 to node(15, PackedDate(2023, 1, 1), nsfw = true), 6 to node(16, PackedDate(2023, 1, 1), tags = listOf("MV"), episodes = 1),
                11 to node(17, PackedDate(2023, 9, 29), tags = listOf("漫画改"), episodes = 1).copy(name = "YOASOBI「勇者」 Official Music Video"),
            ),
        )
        val works = seriesWorksOf(2, main, related, hideNsfw = false)
        assertEquals(listOf(11, 1, 10, 15, 14, 3), works.map { it.node.id })
        assertEquals(
            listOf(SeriesWorkKind.SAME_SETTING, SeriesWorkKind.MAIN, SeriesWorkKind.SIDE, SeriesWorkKind.SIDE, SeriesWorkKind.MAIN, SeriesWorkKind.MAIN),
            works.map { it.kind },
        )
        assertFalse(15 in seriesWorksOf(2, main, related, hideNsfw = true).map { it.node.id })
    }

    @Test
    fun `a main line work from the local graph takes its cover from the fetched relations`() {
        // 本地系列关系图里的主线各部没有封面
        val s1 = node(1, PackedDate(2021, 12, 1))
        val s2 = node(2, PackedDate(2022, 9, 1))
        val s3 = node(3, PackedDate(2023, 9, 1))
        val related = mapOf(
            // 关联里同一部也是续集
            1 to listOf(3 to s2.copy(imageLarge = "https://example.com/2.jpg")),
            // 关联里同一部是番外: 照主线算, 封面照样补上
            2 to listOf(6 to s3.copy(imageLarge = "https://example.com/3.jpg")),
        )
        val works = seriesWorksOf(1, listOf(s1, s2, s3), related, hideNsfw = false)
        assertEquals(listOf(2, 3), works.map { it.node.id })
        assertEquals(listOf(SeriesWorkKind.MAIN, SeriesWorkKind.MAIN), works.map { it.kind })
        assertEquals(listOf("https://example.com/2.jpg", "https://example.com/3.jpg"), works.map { it.node.imageLarge })
    }

    @Test
    fun `a work under a main story counts its series from that main story`() {
        val main = node(1, PackedDate(2012, 7, 7))
        val spinOff = node(2, PackedDate(2012, 10, 24), tags = listOf("OVA"), episodes = 6)
        val sameSetting = node(3, PackedDate.Invalid)
        // 番外篇、自己有续集的衍生作品都从「主线故事」那一部算
        assertEquals(listOf(1), seriesMainStoryAnchors(9, listOf(12 to main, 11 to spinOff, 8 to sameSetting)).map { it.id })
        assertEquals(listOf(1), seriesMainStoryAnchors(9, listOf(12 to main, 2 to node(10, PackedDate(2025, 4, 2)))).map { it.id })
        // 没有「主线故事」的 (正篇自己、续集) 从自己算
        assertEquals(emptyList(), seriesMainStoryAnchors(9, listOf(2 to node(5, PackedDate(2014, 1, 1)), 11 to spinOff)))
    }

    @Test
    fun `a spin off with its own sequel lists the same works as its main story without itself`() {
        // 正篇 1 → 续集 5; 衍生作品 9 有自己的续集 10; 正篇的关联里有 9 与 10 (衍生)
        val s1 = node(1, PackedDate(2023, 9, 29))
        val s2 = node(5, PackedDate(2026, 1, 16))
        val spin1 = node(9, PackedDate(2023, 10, 11))
        val spin2 = node(10, PackedDate(2025, 4, 2))
        val related = mapOf(1 to listOf(2 to s2, 11 to spin1, 11 to spin2), 5 to listOf(3 to s1))
        val fromMain = seriesWorksOf(1, listOf(s2), related, hideNsfw = false)
        val fromSpin = seriesWorksOf(9, listOf(s1, s2), related, hideNsfw = false)
        assertEquals(listOf(9, 10, 5), fromMain.map { it.node.id })
        assertEquals(listOf(1, 10, 5), fromSpin.map { it.node.id })
        assertEquals(SeriesWorkKind.MAIN, fromSpin.first { it.node.id == 1 }.kind)
        assertEquals(SeriesWorkKind.SIDE, fromSpin.first { it.node.id == 10 }.kind)
    }

    @Test
    fun `formats and seasons follow the official tags`() {
        assertEquals(SeriesWorkFormat.TV, SeriesWork(node(1, PackedDate.Invalid, tags = listOf("WEB")), SeriesWorkKind.MAIN).format)
        assertEquals(SeriesWorkFormat.MOVIE, SeriesWork(node(1, PackedDate.Invalid, tags = listOf("剧场版"), episodes = 1), SeriesWorkKind.MAIN).format)
        assertEquals(SeriesWorkFormat.OVA, SeriesWork(node(1, PackedDate.Invalid, tags = listOf("OVA")), SeriesWorkKind.SIDE).format)
        // 没写形态: 够集数算 TV, 一两集的算其他
        assertEquals(SeriesWorkFormat.TV, SeriesWork(node(1, PackedDate.Invalid, tags = emptyList()), SeriesWorkKind.MAIN).format)
        assertEquals(SeriesWorkFormat.OTHER, SeriesWork(node(1, PackedDate.Invalid, tags = emptyList(), episodes = 2), SeriesWorkKind.MAIN).format)
        assertTrue(SeriesWork(node(1, PackedDate.Invalid), SeriesWorkKind.MAIN).isSeason)
        assertFalse(SeriesWork(node(1, PackedDate.Invalid, episodes = 1), SeriesWorkKind.MAIN).isSeason)
    }
}
