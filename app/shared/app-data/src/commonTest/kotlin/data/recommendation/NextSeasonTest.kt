/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.recommendation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.datasources.api.PackedDate

/** 往后的下一季 ([nextSeasonOf]): 系列关系图里续集一层层往后找. */
class NextSeasonTest {
    private fun node(id: Int, airDate: PackedDate, tags: List<String> = listOf("TV"), episodes: Int? = 12, nsfw: Boolean = false) =
        SeriesNode(id, "s$id", "", "", tags, nsfw, airDate, episodes)

    private fun next(graph: Map<Int, List<SeriesNode>>, from: Int = 1): Int? = nextSeasonOf(from) { graph[it].orEmpty() }?.id

    @Test
    fun `the earliest season among direct sequels is next`() {
        val graph = mapOf(1 to listOf(node(12, PackedDate(2027, 1, 1)), node(11, PackedDate(2026, 10, 1)), node(13, PackedDate.Invalid)))
        assertEquals(11, next(graph))
    }

    @Test
    fun `a movie or OVA in between is passed through`() {
        val graph = mapOf(
            1 to listOf(node(10, PackedDate(2025, 1, 1), tags = listOf("剧场版"), episodes = 1)),
            10 to listOf(node(20, PackedDate(2025, 6, 1), tags = listOf("OVA"), episodes = 2)),
            20 to listOf(node(30, PackedDate(2026, 1, 1))),
        )
        assertEquals(30, next(graph))
    }

    @Test
    fun `short seasons and nsfw entries are not seasons`() {
        val graph = mapOf(1 to listOf(node(10, PackedDate(2026, 1, 1), episodes = 3), node(11, PackedDate(2026, 1, 1), nsfw = true)))
        assertNull(next(graph))
    }

    @Test
    fun `nothing after it and loops end the search`() {
        assertNull(next(emptyMap()))
        val loop = mapOf(1 to listOf(node(10, PackedDate(2025, 1, 1), tags = listOf("剧场版"))), 10 to listOf(node(1, PackedDate(2024, 1, 1))))
        assertNull(next(loop))
    }
}
