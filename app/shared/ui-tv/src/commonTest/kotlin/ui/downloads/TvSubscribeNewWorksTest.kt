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
import me.him188.ani.app.data.repository.subject.staticSubjectImageLargeUrl
import me.him188.ani.app.domain.subscription.NewWork
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.domain.subscription.SeriesWork
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.app.domain.subscription.SeriesWorks
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.UTC9
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Instant

/** 新作通知在订阅页 (卡: [tvNewWorksCardInputOf] [tvNewWorksCardOf] [tvSubscribeCards]) 与订阅弹窗 ([tvNewWorksSeriesSubject] [tvNewWorksOfSeries]) 上怎么认 */
class TvSubscribeNewWorksTest {
    private fun node(id: Int, date: PackedDate = PackedDate.Invalid, image: String = "img$id") =
        SeriesNode(id, "n$id", "", image, listOf("TV"), nsfw = false, airDate = date, episodes = 12)

    private fun watch(seriesId: Int, known: Set<Int>? = null, found: List<Int> = emptyList(), at: Long = 0) =
        NewWorksWatch(seriesId, "s$seriesId", at, known, found.map { NewWork(it, "n$it", at) })

    @Test
    fun `the card cover is the newest work it knows and an undated one counts as newest`() {
        val nodes = mapOf(
            1 to node(1, PackedDate(2020, 4, 1)),
            2 to node(2, PackedDate(2023, 1, 1)),
            3 to node(3, PackedDate(2025, 10, 1)),
        )
        // 开的时候认得 1, 2; 之后发现了 3
        val dated = tvNewWorksCardInputOf(watch(1, known = setOf(1, 2, 3), found = listOf(3)), nodes::get)
        assertEquals(3, dated.coverSubjectId)
        assertEquals("img3", dated.imageUrl)

        // 刚公布、首播日期还没定的那一部最新
        val announced = nodes + (4 to node(4))
        assertEquals(4, tvNewWorksCardInputOf(watch(1, known = setOf(1, 2, 3, 4), found = listOf(3, 4)), announced::get).coverSubjectId)
        // 刚公布的还没有封面图: 往前取有图的那一部
        val noImage = nodes + (4 to node(4, image = ""))
        val fallback = tvNewWorksCardInputOf(watch(1, known = setOf(1, 2, 3, 4), found = listOf(3, 4)), noImage::get)
        assertEquals(3, fallback.coverSubjectId)
        assertEquals("img3", fallback.imageUrl)
    }

    @Test
    fun `a card the graph knows nothing of shows the series work and a work without an image uses the bangumi cover address`() {
        // 只有一季的系列常常不在系列关系表里: 封面与背景是认系列的那一部
        val input = tvNewWorksCardInputOf(watch(7, known = setOf(7, 8)), nodeOf = { null })
        assertNull(input.coverSubjectId)
        assertEquals(staticSubjectImageLargeUrl(7), input.imageUrl)
        assertEquals(7, tvNewWorksCardOf(input).heroSubjectId)

        // 有那一部但没有封面图 (系列关系表不存封面): 走 bangumi 按编号给封面的地址
        assertEquals(staticSubjectImageLargeUrl(7), tvNewWorksCardInputOf(watch(7), mapOf(7 to node(7, image = ""))::get).imageUrl)
    }

    @Test
    fun `a hidden nsfw work is not the cover`() {
        val nodes = mapOf(1 to node(1, image = "a"), 2 to node(2, image = "b").copy(nsfw = true))
        assertEquals(2, tvNewWorksCardInputOf(watch(1, known = setOf(1, 2)), nodes::get).coverSubjectId)
        assertEquals(1, tvNewWorksCardInputOf(watch(1, known = setOf(1, 2)), nodes::get, hideNsfw = true).coverSubjectId)
    }

    @Test
    fun `new works cards get their own last tab with ids that never match a work`() {
        val first = watch(10, found = listOf(11, 12), at = 1)
        val second = watch(20, at = 2)
        val cards = tvSubscribeCards(
            TvSubscribeSnapshot(emptyMap(), null),
            emptyMap(),
            Instant.parse("2026-10-19T11:15:00Z"),
            UTC9,
            newWorks = listOf(TvNewWorksCardInput(first, 11, "c11"), TvNewWorksCardInput(second, null, null)),
        )
        assertEquals(listOf(-10, -20), cards.map { it.subjectId })
        assertEquals(listOf(TvSubscribeTab.NewWorks, TvSubscribeTab.NewWorks), cards.map { it.tab })
        assertEquals(TvSubscribeTab.NewWorks, TvSubscribeTab.entries.last())
        assertEquals(listOf(11, 20), cards.map { it.heroSubjectId })
        assertSame(first, cards[0].newWorks)
        assertEquals("s10", cards[0].title)
        assertEquals(listOf(TvSubscribeCardLine.NewWorks(2), TvSubscribeCardLine.NewWorks(0)), cards.map { it.line })
    }

    private fun works(vararg works: Pair<Int, SeriesWorkKind>) =
        SeriesWorks(works.map { (id, kind) -> SeriesWork(node(id), kind) }, complete = true)

    @Test
    fun `a series is named by its earliest main work or the only work when it has one season`() {
        // 列表按首播先后排: 主线第一部是 1 (番外 5 播得更早也不算)
        assertEquals(1, tvNewWorksSeriesSubject(3, works(5 to SeriesWorkKind.SIDE, 1 to SeriesWorkKind.MAIN, 2 to SeriesWorkKind.MAIN)))
        assertEquals(3, tvNewWorksSeriesSubject(3, works(5 to SeriesWorkKind.SIDE)))
        assertEquals(3, tvNewWorksSeriesSubject(3, null))
        // 弹窗与卡上写的系列名同认系列的那一部
        assertEquals("n1", tvNewWorksSeriesName("third", works(5 to SeriesWorkKind.SIDE, 1 to SeriesWorkKind.MAIN, 2 to SeriesWorkKind.MAIN)))
        assertEquals("third", tvNewWorksSeriesName("third", works(5 to SeriesWorkKind.SIDE)))
        assertEquals("third", tvNewWorksSeriesName("third", null))
    }

    @Test
    fun `the new works of a series are found from any work on its main line`() {
        val series = works(1 to SeriesWorkKind.MAIN, 2 to SeriesWorkKind.MAIN, 9 to SeriesWorkKind.SIDE)
        val byFirst = watch(1)
        assertSame(byFirst, tvNewWorksOfSeries(2, series, listOf(watch(40), byFirst)))
        // 认系列的是打开弹窗的这一部 (只有一季时开的)
        val byOpened = watch(2)
        assertSame(byOpened, tvNewWorksOfSeries(2, null, listOf(byOpened)))
        // 番外不认系列
        assertNull(tvNewWorksOfSeries(2, series, listOf(watch(9))))
        assertNull(tvNewWorksOfSeries(2, series, null))
    }

    @Test
    fun `the presence of series works tells loading none and some apart`() {
        assertEquals(TvSeriesPresence.LOADING, tvSeriesPresenceOf(null))
        // 只有本地主线那一份, 还在补关联
        assertEquals(TvSeriesPresence.LOADING, tvSeriesPresenceOf(SeriesWorks(emptyList(), complete = false)))
        // 读完了一部都没有 (相同世界观的不算): 只有一季
        assertEquals(TvSeriesPresence.NONE, tvSeriesPresenceOf(SeriesWorks(emptyList(), complete = true)))
        assertEquals(TvSeriesPresence.NONE, tvSeriesPresenceOf(works(9 to SeriesWorkKind.SAME_SETTING)))
        assertEquals(TvSeriesPresence.SOME, tvSeriesPresenceOf(works(5 to SeriesWorkKind.SIDE)))
        assertEquals(TvSeriesPresence.SOME, tvSeriesPresenceOf(SeriesWorks(listOf(SeriesWork(node(1), SeriesWorkKind.MAIN)), complete = false)))
    }
}
