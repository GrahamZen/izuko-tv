/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals

/** 导入收藏的「续作」(产品设计 §15「导入收藏」, A237、A238、A240) */
class SequelImportTest {
    private val today = PackedDate(2026, 12, 19)

    private fun node(id: Int, airDate: PackedDate, nameCn: String = "", tags: List<String> = listOf("TV"), nsfw: Boolean = false) =
        SeriesNode(id, "s$id", nameCn, "", tags, nsfw, airDate, 12)

    /** 系列 A: 1 (2023) → 2 (2025) → 3 (2027 年开播); 系列 B: 10 (2020) → 11 (2024) → 12 (没定日期) */
    private val nodes = listOf(
        node(1, PackedDate(2023, 10, 1), nameCn = "第一季"), node(2, PackedDate(2025, 1, 5)), node(3, PackedDate(2027, 1, 8)),
        node(10, PackedDate(2020, 4, 1), nameCn = "B 第一季"), node(11, PackedDate(2024, 7, 1)), node(12, PackedDate.Invalid),
    )
    private val lines = mapOf(listOf(1, 2, 3) to nodes.take(3), listOf(10, 11, 12) to nodes.drop(3))

    private fun mainLineOf(subjectId: Int): List<SeriesNode> = lines.entries.firstOrNull { subjectId in it.key }?.value.orEmpty()

    private fun sequels(
        vararg collections: CollectedSubject,
        subscribed: Set<Int> = emptySet(),
        hideNsfw: Boolean = false,
        mainLineOf: (Int) -> List<SeriesNode> = ::mainLineOf,
    ) = importableSequels(collections.toList(), subscribed, hideNsfw, today, mainLineOf)

    @Test
    fun `A237 uncollected main line works of a followed series are listed with the series name`() {
        val listed = sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.DONE))
        assertEquals(listOf(3, 2), listed.map { it.subjectId })
        assertEquals("第一季", listed.first().seriesName)
        assertEquals(SeriesWorkFormat.TV, listed.first().format)
        // 订上了、收藏了的不再列
        assertEquals(listOf(3), sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.DONE), subscribed = setOf(2)).map { it.subjectId })
        assertEquals(
            listOf(3),
            sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.DONE), CollectedSubject(2, "第二季", UnifiedCollectionType.DROPPED)).map { it.subjectId },
        )
        // 没收藏的那一行 (NOT_COLLECTED) 不算收藏了
        assertEquals(
            listOf(3, 2),
            sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.DONE), CollectedSubject(2, "第二季", UnifiedCollectionType.NOT_COLLECTED)).map { it.subjectId },
        )
    }

    @Test
    fun `A241 works that premiered before the earliest followed one are not listed`() {
        // 只收藏了第二季: 第一季不算续作, 第三季照列
        assertEquals(listOf(3), sequels(CollectedSubject(2, "第二季", UnifiedCollectionType.DONE)).map { it.subjectId })
        // 收藏了的哪种状态都算: 第一季抛弃、第三季在看, 夹在中间的第二季照列, 归到它接着的第一季 (抛弃)
        val between = sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.DROPPED), CollectedSubject(3, "第三季", UnifiedCollectionType.DOING))
        assertEquals(listOf(2), between.map { it.subjectId })
        assertEquals(UnifiedCollectionType.DROPPED, between.single().source)
        // 首播没定日期的算还没开播, 照列
        assertEquals(listOf(12), sequels(CollectedSubject(11, "B 第二季", UnifiedCollectionType.DOING)).map { it.subjectId })
        // 在跟的那一部在主线上没写日期: 整条主线都列
        val undated = mapOf(listOf(1, 2, 3) to listOf(nodes[0], nodes[1].copy(airDate = PackedDate.Invalid), nodes[2]))
        val lineOf = { id: Int -> undated.entries.firstOrNull { id in it.key }?.value.orEmpty() }
        assertEquals(listOf(3, 1), sequels(CollectedSubject(2, "第二季", UnifiedCollectionType.DONE), mainLineOf = lineOf).map { it.subjectId })
    }

    @Test
    fun `A243 a sequel is listed under the status of the season it follows`() {
        // 20 看过 (2020), 21 没收藏的 OVA (2021), 22 在看 (2025), 23 没收藏 (2027), 24 没收藏、没定日期
        val line = listOf(
            node(20, PackedDate(2020, 4, 1)), node(21, PackedDate(2021, 6, 1), tags = listOf("OVA")), node(22, PackedDate(2025, 1, 5)),
            node(23, PackedDate(2027, 1, 8)), node(24, PackedDate.Invalid),
        )
        val listed = sequels(
            CollectedSubject(20, "第一季", UnifiedCollectionType.DONE), CollectedSubject(22, "第二季", UnifiedCollectionType.DOING),
            mainLineOf = { id -> if (id in 20..24) line else emptyList() },
        ).associateBy { it.subjectId }
        assertEquals(UnifiedCollectionType.DONE, listed.getValue(21).source, "接着看过的第一季")
        assertEquals(UnifiedCollectionType.DOING, listed.getValue(23).source, "接着在看的第二季")
        assertEquals(UnifiedCollectionType.DOING, listed.getValue(24).source, "没定日期的照在跟的最晚那一部")
    }

    @Test
    fun `A238 a series collected only as on hold or dropped lists its sequels under that status`() {
        for (type in listOf(UnifiedCollectionType.DROPPED, UnifiedCollectionType.ON_HOLD)) {
            val listed = sequels(CollectedSubject(1, "第一季", type))
            assertEquals(listOf(3, 2), listed.map { it.subjectId })
            assertEquals(setOf(type), listed.mapTo(HashSet()) { it.source })
        }
        // 没收藏的那一行 (NOT_COLLECTED) 不找续作
        assertEquals(emptyList(), sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.NOT_COLLECTED)).map { it.subjectId })
    }

    @Test
    fun `upcoming sequels come first by premiere and then aired ones latest first across series`() {
        val listed = sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.WISH), CollectedSubject(10, "B 第一季", UnifiedCollectionType.DONE))
        // 没开播: 3 (2027), 12 (没定); 开播了: 2 (2025), 11 (2024)
        assertEquals(listOf(3, 12, 2, 11), listed.map { it.subjectId })
        assertEquals("B 第一季", listed.single { it.subjectId == 12 }.seriesName)
    }

    @Test
    fun `a series is walked once and a show is listed once`() {
        val walked = mutableListOf<Int>()
        val listed = sequels(
            CollectedSubject(1, "第一季", UnifiedCollectionType.DONE), CollectedSubject(2, "第二季", UnifiedCollectionType.DOING),
            mainLineOf = { id -> walked += id; mainLineOf(id) },
        )
        assertEquals(listOf(3), listed.map { it.subjectId })
        assertEquals(listOf(1), walked)
    }

    @Test
    fun `A240 nsfw sequels are left out when nsfw is hidden`() {
        val withNsfw = mapOf(listOf(1, 2, 3) to listOf(nodes[0], nodes[1].copy(nsfw = true), nodes[2]))
        val lineOf = { id: Int -> withNsfw.entries.firstOrNull { id in it.key }?.value.orEmpty() }
        assertEquals(listOf(3), sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.DONE), hideNsfw = true, mainLineOf = lineOf).map { it.subjectId })
        // 对照: 不隐藏时照列
        assertEquals(listOf(3, 2), sequels(CollectedSubject(1, "第一季", UnifiedCollectionType.DONE), mainLineOf = lineOf).map { it.subjectId })
    }

    @Test
    fun `a show the series graph cannot answer has no sequels`() {
        assertEquals(emptyList(), sequels(CollectedSubject(99, "不在表里", UnifiedCollectionType.DONE)).map { it.subjectId })
    }
}
