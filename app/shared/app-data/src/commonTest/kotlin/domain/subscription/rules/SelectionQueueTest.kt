/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.query.FeedTitle
import me.him188.ani.app.domain.mediasource.search.TitleForms
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.datasources.api.EpisodeSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 选版本排队 ([SelectionQueue]) 与全站列表的标题 ([FeedMatch]) */
class SelectionQueueTest {
    @Test
    fun `selections run one at a time with what someone asked for first and no hourly amount`() {
        fun want(id: Int, since: Long, userAsked: Boolean = false, retryAt: Long = 0, requestedAt: Long = since) =
            SelectionWant(id, "$id", SelectionKind.NEW, "", userAsked, requestedAt, since, retryAt, 1000 + id, 0)
        // 后台补查的先要, 但这台电视上按的排在前面 (照要的先后)
        val wants = listOf(want(1, now - 30), want(2, now - 10, userAsked = true), want(3, now - 20, userAsked = true))
        assertEquals(listOf(3, 2, 1), SelectionQueue.ordered(wants, now).map { it.subjectId })
        // 不另算一小时几部: 刚查完一部也当场开始下一部; 正在查的时候不开始
        assertEquals(3, SelectionQueue.next(wants, running = false, now = now)?.subjectId)
        assertEquals(null, SelectionQueue.next(wants, running = true, now = now))
        assertEquals(now, SelectionQueue.nextStartAt(wants, now))
        // 查不成、等着再来的排在最后, 到了时刻才开始
        val retrying = listOf(want(4, now - 50, userAsked = true, retryAt = now + 1000))
        assertEquals(null, SelectionQueue.next(retrying, running = false, now = now))
        assertEquals(now + 1000, SelectionQueue.nextStartAt(retrying, now))
    }

    @Test
    fun `a feed title mentions an episode only with a name and its number and a pack mentions every episode`() {
        val wait = FeedWait(1, 1019, "dmhy", listOf(TitleForms.compact("冰之城墙")), listOf(EpisodeSort(19)))
        assertEquals(setOf(1 to 1019), FeedMatch.hits(listOf(FeedTitle("[喵萌奶茶屋] 冰之城墙 / Koori no Jouheki [19][1080p][简日双语]", null)), listOf(wait)).keys)
        assertTrue(FeedMatch.hits(listOf(FeedTitle("[喵萌奶茶屋] 冰之城墙 [20][1080p]", null)), listOf(wait)).keys.isEmpty())
        assertTrue(FeedMatch.hits(listOf(FeedTitle("[喵萌奶茶屋] 来自远方 [19][1080p]", null)), listOf(wait)).keys.isEmpty())
        assertEquals(setOf(1 to 1019), FeedMatch.hits(listOf(FeedTitle("[喵萌奶茶屋] 冰之城墙 [01-24 合集][1080p]", null)), listOf(wait)).keys)
    }

    @Test
    fun `an episode mentioned by several feed items takes the earliest publish time`() {
        val wait = FeedWait(1, 1019, "dmhy", listOf(TitleForms.compact("某番")), listOf(EpisodeSort(19)))
        fun item(title: String, published: Long?) = FeedTitle(title, published)
        val items = listOf(item("[甲] 某番 [19][1080p]", 300), item("[乙] 某番 [19][720p]", 200), item("[丙] 某番 [18]", 100), item("[丁] 某番 [19]", null))
        assertEquals(mapOf((1 to 1019) to 200L), FeedMatch.hits(items, listOf(wait)))
        assertEquals(mapOf((1 to 1019) to null), FeedMatch.hits(items.takeLast(1), listOf(wait)), "认不出发布时刻的也算提到")
    }

    @Test
    fun `an episode only counts on a list that reaches back to its release`() {
        val items = listOf(FeedTitle("[甲] 某番 [19][1080p]", 300), FeedTitle("[丙] 别的番 [18]", 100))
        fun wait(since: Long) = FeedWait(1, 1019, "dmhy", listOf(TitleForms.compact("某番")), listOf(EpisodeSort(19)), sinceMillis = since)
        assertEquals(mapOf((1 to 1019) to 300L), FeedMatch.hits(items, listOf(wait(100))))
        assertTrue(FeedMatch.hits(items, listOf(wait(99))).isEmpty(), "最早那条可能已经滚出去了")
    }
}
