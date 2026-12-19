/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.network.SeriesEdges
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 系列的新作通知 (产品设计「新作通知」「概念」): 类型怎么分、开播状态怎么推算、开着的新作通知对出哪些新作.
 */
class SeriesNewWorksTest {
    private val today = LocalDate(2026, 6, 1)

    private val future = PackedDate(2026, 10, 1)

    /** 开播一个月、12 集: 连载中 */
    private val airing = PackedDate(2026, 5, 1)

    /** 一年多以前开播、12 集: 播完了 */
    private val finished = PackedDate(2025, 1, 1)

    private fun node(id: Int, airDate: PackedDate = future, tags: List<String> = listOf("TV"), episodes: Int? = 12, nsfw: Boolean = false) =
        SeriesNode(id, "s$id", "", "", tags, nsfw, airDate, episodes)

    private fun movie(id: Int, airDate: PackedDate = future) = node(id, airDate, tags = listOf("剧场版"), episodes = 1)

    private fun ova(id: Int, airDate: PackedDate = future) = node(id, airDate, tags = listOf("OVA"), episodes = 2)

    /** 关系图: 每一对 (前一部, 后一部) 是一条「续集」边, 反过来是「前传」 */
    private class Graph(vararg val links: Pair<SeriesNode, SeriesNode>) {
        private val nodes = links.flatMap { listOf(it.first, it.second) }.associateBy { it.id }

        fun edgesOf(id: Int): SeriesEdges? =
            if (id !in nodes) null
            else SeriesEdges(prequels = links.filter { it.second.id == id }.map { it.first }, sequels = links.filter { it.first.id == id }.map { it.second })

        fun nodeOf(id: Int): SeriesNode? = nodes[id]
    }

    /** 一条链: [nodes] 依次是前一部的续集 */
    private fun chain(vararg nodes: SeriesNode) = Graph(*nodes.toList().zipWithNext().toTypedArray())

    private fun watch(seriesId: Int, known: Set<Int>?, found: List<NewWork> = emptyList()) =
        NewWorksWatch(seriesId, "series", sinceMillis = 0, known = known, found = found)

    // ---- 类型

    @Test
    fun `the type comes from the first type tag and untyped shows count by episodes`() {
        assertEquals(SeriesWorkFormat.TV, workFormatOf("TV", 1))
        assertEquals(SeriesWorkFormat.TV, workFormatOf("WEB", 3))
        assertEquals(SeriesWorkFormat.MOVIE, workFormatOf("剧场版", 1))
        assertEquals(SeriesWorkFormat.OVA, workFormatOf("OVA", 13))
        assertEquals(SeriesWorkFormat.OTHER, workFormatOf("CM", null))
        assertEquals(SeriesWorkFormat.OTHER, workFormatOf("短片", null))
        // 没写类型的: 集数不知道或够一季 (6 集) 算 TV, 不到算其他
        assertEquals(SeriesWorkFormat.TV, workFormatOf(null, null))
        assertEquals(SeriesWorkFormat.TV, workFormatOf(null, 6))
        assertEquals(SeriesWorkFormat.OTHER, workFormatOf(null, 2))
        assertEquals(SeriesWorkFormat.OVA, node(1, tags = listOf("漫画改", "OVA", "TV")).workFormat)
    }

    @Test
    fun `a work is airing or upcoming by its first air date episode count and type`() {
        assertEquals(AiringState.NOT_AIRED, node(1, future).estimateAiring(today))
        assertEquals(AiringState.NOT_AIRED, node(1, PackedDate.Invalid).estimateAiring(today))
        assertEquals(AiringState.AIRING, node(1, airing).estimateAiring(today))
        assertEquals(AiringState.FINISHED, node(1, finished).estimateAiring(today))
        // 剧场版、其他不连载: 上映前是未开播, 上映了就算完结
        assertEquals(AiringState.NOT_AIRED, movie(1, future).estimateAiring(today))
        assertEquals(AiringState.FINISHED, movie(1, airing).estimateAiring(today))
        assertEquals(AiringState.FINISHED, ova(1, airing).estimateAiring(today))
        // 没写类型、不到一季的算其他: 播了就算完结
        assertEquals(AiringState.FINISHED, node(1, airing, tags = emptyList(), episodes = 2).estimateAiring(today))
    }

    // ---- 新作通知

    @Test
    fun `turning on knows the whole main line and is named after its earliest work`() {
        // TV 2 (2026-05) 的前传是 TV 1 (2025-01), 续集是剧场版 10 (未定档)
        val graph = chain(node(1, finished), node(2, airing), movie(10, PackedDate.Invalid))
        val start = newWorksStart(2, graph::nodeOf, graph::edgesOf)
        assertEquals(setOf(1, 2, 10), start.known)
        assertEquals("s1", start.name)
        // 表答不了这部: 开的时候不知道主线, 名字由调用方给
        val unknown = newWorksStart(99, graph::nodeOf, graph::edgesOf)
        assertNull(unknown.known)
        assertNull(unknown.name)
    }

    @Test
    fun `every new work on the main line is due whatever its type`() {
        // 开的时候主线是 1 → 2; 之后接上了剧场版 10、OVA 20 与 TV 3: 都通知, 按首播先后
        val graph = chain(node(1, finished), node(2, airing), movie(10, PackedDate(2026, 8, 1)), ova(20), node(3, PackedDate(2027, 1, 1)))
        val check = checkNewWorks(watch(2, known = setOf(1, 2)), hideNsfw = false, graph::edgesOf)!!
        assertEquals(listOf(10, 20, 3), check.due.map { it.id })
        assertEquals(setOf(1, 2, 10, 20, 3), check.known)
        // 记下以后再对一次: 没有新的
        assertTrue(checkNewWorks(watch(2, known = check.known), hideNsfw = false, graph::edgesOf)!!.due.isEmpty())
    }

    @Test
    fun `an unknown main line is only noted and hidden nsfw works are known but not due`() {
        val graph = chain(node(1), node(2, nsfw = true))
        // 开的时候表答不了: 这一次只记下主线
        val first = checkNewWorks(watch(1, known = null), hideNsfw = true, graph::edgesOf)!!
        assertTrue(first.due.isEmpty())
        assertEquals(setOf(1, 2), first.known)
        // 隐藏 NSFW 时 NSFW 的新作不通知, 也记成见过
        val hidden = checkNewWorks(watch(1, known = setOf(1)), hideNsfw = true, graph::edgesOf)!!
        assertTrue(hidden.due.isEmpty())
        assertEquals(setOf(1, 2), hidden.known)
        // 不隐藏时照常通知
        assertEquals(listOf(2), checkNewWorks(watch(1, known = setOf(1)), hideNsfw = false, graph::edgesOf)!!.due.map { it.id })
        // 表答不了认系列的那一部: 这一次不对
        assertNull(checkNewWorks(watch(99, known = setOf(99)), hideNsfw = false, graph::edgesOf))
    }

    @Test
    fun `a series is one watch whichever of its works asks`() {
        val watches = listOf(watch(2, known = setOf(1, 2, 3)))
        assertEquals(2, watches.seriesOf(listOf(3))?.seriesId)
        assertEquals(2, watches.seriesOf(listOf(7, 1))?.seriesId)
        assertNull(watches.seriesOf(listOf(7)))
    }

    @Test
    fun `the notice lists works found within thirty days that are not subscribed`() {
        val day = 24 * 60 * 60 * 1000L
        val now = 100 * day
        val watch = watch(1, known = setOf(1), found = listOf(NewWork(2, "s2", now - 40 * day), NewWork(3, "s3", now - 2 * day), NewWork(4, "s4", now - day)))
        assertEquals(listOf(4), watch.toTell(now) { it == 3 }.map { it.subjectId })
        assertEquals(listOf(3, 4), watch.toTell(now) { false }.map { it.subjectId })
    }
}
