/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.search

/** 产品设计 R6.8 与 J3.2: 在所有来源里只为一集找, 节奏照那一集的播出时刻 */
class EpisodeSearchTest {
    private val air = airOf(2)

    private fun searchingInput(search: EpisodeSearch, at: Long, record: EpisodeRecord = episodeRecord(state = EpisodeState.WANT, search = search)) =
        input(subject = subject(episodes = mapOf(id(2) to record)), episodes = (1..3).map { episode(it, at) })

    @Test
    fun `A28 J3_2 after air 1 3 6 hours 1 and 2 days then daily`() {
        val points = generateSequence(air) { searchPointAfter(air, it) }.drop(1).take(7).toList()
        assertEquals(listOf(1, 3, 6, 24, 48, 72, 96).map { air + it * hour }, points)
    }

    @Test
    fun `the first search is at once and the next follows the air time after it looked`() {
        val since = air + 30 * hour
        val first = searchingInput(EpisodeSearch(since), since)
        // 当场找, 认这一段 (播出后 1 天起) 里取过的
        assertEquals(air + day, first.searchDueAt(first.episodeViews(since).single { it.episodeId == id(2) }, since))
        val looked = searchingInput(EpisodeSearch(since, lookedAtMillis = since), since + hour)
        val view = looked.episodeViews(since + hour).single { it.episodeId == id(2) }
        assertNull(looked.searchDueAt(view, since + hour))
        assertEquals(air + 2 * day, looked.searchNextAt(view, since + hour))
    }

    @Test
    fun `J3_2 J6_5 a first search and a pick again take what the work fetched since the start of the slot`() {
        // 播出后 30 小时开始找: 这一段从播出后 1 天起, 那以后取过的 (别的集取的) 照用
        val first = searchingInput(EpisodeSearch(air + 30 * hour), air + 30 * hour)
        assertEquals(air + day, first.searchDueAt(first.episodeViews(air + 30 * hour).single { it.episodeId == id(2) }, air + 30 * hour))
        // 替你挑的下不成、40 小时时再挑 (重新开始找): 还在同一段, 照同一份结果接着挑
        val again = searchingInput(EpisodeSearch(air + 40 * hour), air + 40 * hour)
        assertEquals(air + day, again.searchDueAt(again.episodeViews(air + 40 * hour).single { it.episodeId == id(2) }, air + 40 * hour))
        // 过了播出后 2 天: 下一段, 要这一段里取的
        val later = searchingInput(EpisodeSearch(air + 50 * hour), air + 50 * hour)
        assertEquals(air + 2 * day, later.searchDueAt(later.episodeViews(air + 50 * hour).single { it.episodeId == id(2) }, air + 50 * hour))
    }

    // 验收 A152
    @Test
    fun `J3_2 an episode that aired less than an hour ago only takes what was fetched after it aired`() {
        val at = air + 20 * 60_000L
        val fresh = searchingInput(EpisodeSearch(at), at)
        assertEquals(air, fresh.searchDueAt(fresh.episodeViews(at).single { it.episodeId == id(2) }, at))
        assertEquals(air, searchPointAtOrBefore(air, at))
        assertEquals(air + 6 * hour, searchPointAtOrBefore(air, air + 7 * hour))
        assertEquals(air + 4 * day, searchPointAtOrBefore(air, air + 4 * day + hour))
    }

    @Test
    fun `J3_2 a first search of an episode without an air date takes what was fetched within a day`() {
        val record = episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(now))
        val input = input(
            subject = subject(episodes = mapOf(id(2) to record)),
            episodes = listOf(episode(2, now).copy(airMillis = 0, lookFromMillis = 0, aired = true, releaseMillis = 0, released = true)),
        )
        assertEquals(now - day, input.searchDueAt(input.episodeViews(now).single(), now))
    }

    @Test
    fun `an episode without an air date is searched again counting from when the search began`() {
        // 已完结作品里没写播出日期的一集, 你要了, 找过一次没找到: 照开始找的那一刻排 1 小时、3 小时…
        val since = now - 2 * hour
        val record = episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(since, lookedAtMillis = since))
        val input = input(
            subject = subject(episodes = mapOf(id(2) to record)),
            episodes = listOf(episode(2, now).copy(airMillis = 0, lookFromMillis = 0, aired = true, releaseMillis = 0, released = true)),
        )
        val view = input.episodeViews(now).single()
        assertEquals(since + hour, input.searchDueAt(view, now))
        assertEquals(since + 3 * hour, input.searchNextAt(view, now))
    }

    @Test
    fun `A28 J3_3 no source answered - again after the retry time`() {
        val retry = air + 2 * hour
        val input = searchingInput(EpisodeSearch(air, lookedAtMillis = 0, retryAtMillis = retry), air + hour)
        val view = input.episodeViews(air + hour).single { it.episodeId == id(2) }
        assertNull(input.searchDueAt(view, air + hour))
        assertEquals(retry, input.searchNextAt(view, air + hour))
        val later = searchingInput(EpisodeSearch(air, retryAtMillis = retry), retry)
        assertEquals(retry, later.searchDueAt(later.episodeViews(retry).single { it.episodeId == id(2) }, retry))
    }

    @Test
    fun `background sources are asked for the episode with the bulk urgency`() {
        val input = searchingInput(EpisodeSearch(now - hour), now)
        val needs = needsOf(input, now).filter { it.key is NeedKey.Search }
        assertEquals(setOf("dmhy", "mikan", "web"), needs.mapTo(HashSet()) { it.sourceId })
        // 要晚于: 这一集此刻所在的那一段的起点 (J3.2)
        val release = input.episodeViews(now).single { it.episodeId == id(2) }.episode.releaseMillis
        assertTrue(needs.all { it.urgency == Urgency.Bulk && it.fetchedAfter == searchPointAtOrBefore(release, now) })
    }

    @Test
    fun `no search once something is picked or the episode is not wanted`() {
        val picked = searchingInput(EpisodeSearch(now - hour), now, episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(now - hour), media = TestPick("x2", "mikan", now, byUser = false)))
        assertTrue(needsOf(picked, now).none { it.key is NeedKey.Search })
        val skipped = searchingInput(EpisodeSearch(now - hour), now, episodeRecord(state = EpisodeState.SKIP, search = EpisodeSearch(now - hour)))
        assertTrue(needsOf(skipped, now).none { it.key is NeedKey.Search })
    }
}
