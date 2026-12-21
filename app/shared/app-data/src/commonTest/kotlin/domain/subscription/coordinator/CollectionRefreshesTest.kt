/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import me.him188.ani.app.data.repository.subject.CollectionFetchedAt
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.found

/** 重读订阅着的条目: 在播的照「继续观看」的频率; 对进度只对可能发新剧集通知的那几部 */
class CollectionRefreshesTest {
    private val hour = 1.hours.inWholeMilliseconds

    @Test
    fun `shows on air are read again once in a process and then every hour`() {
        val live = setOf(3, 1, 2)
        val now = 10.days.inWholeMilliseconds
        assertEquals(listOf(1, 2, 3), episodeRefreshesDue(live, emptyMap(), now), "这个进程里还没读过的当场读")
        assertEquals(now, nextEpisodeRefreshAt(live, emptyMap(), now))
        val read = mapOf(1 to now - hour, 2 to now - hour / 2, 3 to now)
        assertEquals(listOf(1), episodeRefreshesDue(live, read, now))
        assertEquals(now + hour / 2, nextEpisodeRefreshAt(setOf(2, 3), read, now))
        assertEquals(null, nextEpisodeRefreshAt(emptySet(), read, now))
    }

    @Test
    fun `A216 a show with several episodes counts as just finished for two weeks after the last one`() {
        val episodes = (1..3).map { episode(it) }
        val last = episodes.maxOf { it.airMillis }
        assertTrue(finishedLately(episodes, last + hour))
        assertTrue(finishedLately(episodes, last + 14 * 24 * hour))
        assertFalse(finishedLately(episodes, last + 14 * 24 * hour + 1))
        assertFalse(finishedLately(episodes.take(1), episodes.first().airMillis + hour), "剧场版、单集")
        // 一天以内取过的不读
        val at = 10.days.inWholeMilliseconds
        assertEquals(EpisodeRefresh.NONE, episodeRefreshOf(CollectionFetchedAt(at - 20 * hour, at - 20 * hour), at, FINISHED_REFRESH_EVERY))
        assertEquals(EpisodeRefresh.ALL, episodeRefreshOf(CollectionFetchedAt(at - 24 * hour, at - 24 * hour), at, FINISHED_REFRESH_EVERY))
    }

    // 验收 B18
    @Test
    fun `a show not on air yet is read once each time the series table shows another premiere date`() {
        val local = mapOf(1 to PackedDate(2027, 1, 5), 2 to PackedDate(2027, 1, 6), 3 to PackedDate.Invalid)
        val listed = mapOf(1 to PackedDate(2027, 1, 12), 2 to PackedDate(2027, 1, 6), 3 to PackedDate(2027, 4, 1))
        // 1 延期了、3 定档了: 各读一次; 2 没变不读
        assertEquals(mapOf(1 to PackedDate(2027, 1, 12), 3 to PackedDate(2027, 4, 1)), premiereChangesOf(local, listed, checked = emptyMap()))
        // 读过了本地还是旧的: 不再读, 等表上再变
        val checked = mapOf(1 to PackedDate(2027, 1, 12), 3 to PackedDate(2027, 4, 1))
        assertEquals(emptyMap(), premiereChangesOf(local, listed, checked))
        assertEquals(mapOf(1 to PackedDate(2027, 1, 19)), premiereChangesOf(local, listed + (1 to PackedDate(2027, 1, 19)), checked))
        // 表里没有的不读
        assertEquals(emptyMap(), premiereChangesOf(mapOf(9 to PackedDate(2027, 1, 5)), listed, emptyMap()))
    }

    @Test
    fun `a read skips what was fetched within the hour and refreshes only the subject when the episodes are fresh`() {
        val at = 10.days.inWholeMilliseconds
        val minutesAgo = at - 20 * 60_000L
        val twoHoursAgo = at - 2 * hour
        // 继续观看、详情页刚取过的: 不刷
        assertEquals(EpisodeRefresh.NONE, episodeRefreshOf(CollectionFetchedAt(minutesAgo, minutesAgo), at))
        // 对进度只取了分集: 只刷条目, 分集不再取
        assertEquals(EpisodeRefresh.SUBJECT, episodeRefreshOf(CollectionFetchedAt(twoHoursAgo, minutesAgo), at))
        assertEquals(EpisodeRefresh.ALL, episodeRefreshOf(CollectionFetchedAt(minutesAgo, twoHoursAgo), at))
        assertEquals(EpisodeRefresh.ALL, episodeRefreshOf(CollectionFetchedAt(minutesAgo, null), at))
        assertEquals(EpisodeRefresh.ALL, episodeRefreshOf(null, at))
        // 正好一小时前取的 (上一次到点重读的就是这样) 照刷, 不然实际成了两小时一次
        assertEquals(EpisodeRefresh.ALL, episodeRefreshOf(CollectionFetchedAt(at - hour, at - hour), at))
    }

    @Test
    fun `the next read counts from when the episodes were fetched when this read skips them`() {
        val at = 10.days.inWholeMilliseconds
        val fortyMinutesAgo = at - 40 * 60_000L
        // 重启后这个进程里第一遍: 本地分集 40 分钟前取的, 这次不读; 下一次照那一刻加一小时 (20 分钟后), 不是从现在加一小时
        assertEquals(fortyMinutesAgo, episodesReadAtOf(EpisodeRefresh.NONE, CollectionFetchedAt(fortyMinutesAgo, fortyMinutesAgo), at))
        assertEquals(fortyMinutesAgo, episodesReadAtOf(EpisodeRefresh.SUBJECT, CollectionFetchedAt(at - 2 * hour, fortyMinutesAgo), at))
        // 对照: 分集真重读了的从现在算; 本地没有分集的也从现在算
        assertEquals(at, episodesReadAtOf(EpisodeRefresh.ALL, CollectionFetchedAt(at - 2 * hour, at - 2 * hour), at))
        assertEquals(at, episodesReadAtOf(EpisodeRefresh.NONE, null, at))
    }

    @Test
    fun `episodes fetched by anyone after the start count as synced progress`() {
        assertTrue(progressFetchedSince(CollectionFetchedAt(0, 100), startedAt = 100))
        assertFalse(progressFetchedSince(CollectionFetchedAt(200, 99), startedAt = 100))
        assertFalse(progressFetchedSince(CollectionFetchedAt(200, null), startedAt = 100))
        assertFalse(progressFetchedSince(null, startedAt = 100))
    }

    /** 第 1 集看过、第 2 集在盯; 第 2 集在用的那一路上 [found] 时找到了 */
    private fun watchingSecond(found: Boolean = true, watched: Boolean = false, tracked: Boolean = true, finishedCopy: Boolean = false) = input(
        subject = subject(download = DownloadSwitch(), episodes = if (found) mapOf(1002 to episodeRecord(found = FoundMedia("m2", meow.key, now))) else emptyMap()),
        episodes = listOf(episode(1, watched = true), episode(2, tracked = tracked, watched = watched), episode(3)),
        downloads = if (finishedCopy) listOf(copy("c2", finished = true)) else emptyList(),
    )

    @Test
    fun `only works with a watchable unwatched tracked episode may notify`() {
        assertTrue(mayNotifyNewEpisodes(watchingSecond(), now))
        // 订阅下的那一份下好了也算能看
        assertTrue(mayNotifyNewEpisodes(watchingSecond(found = false, finishedCopy = true), now))
        // 看过了、不在盯的那一批里、还没找到的都不会发, 不用对进度
        assertFalse(mayNotifyNewEpisodes(watchingSecond(watched = true), now))
        assertFalse(mayNotifyNewEpisodes(watchingSecond(tracked = false), now))
        assertFalse(mayNotifyNewEpisodes(watchingSecond(found = false), now))
    }

    @Test
    fun `a work that just finished with unwatched episodes asks for the watched progress even when not caught up`() {
        val afterLast = airOf(3) + hour
        val behind = input(episodes = (1..3).map { episode(it, at = afterLast) }, airing = AiringState.FINISHED)
        assertTrue(mayNotifyFinished(behind, afterLast))
        assertFalse(mayNotifyNewEpisodes(behind, afterLast), "没追平的不在盯新剧集")
        // 全看过了、还在播、播完两周以后、完结以后才订上的都不会发已完结通知
        assertFalse(mayNotifyFinished(input(episodes = (1..3).map { episode(it, at = afterLast, watched = true) }, airing = AiringState.FINISHED), afterLast))
        assertFalse(mayNotifyFinished(behind.copy(airing = AiringState.AIRING), afterLast))
        assertFalse(mayNotifyFinished(behind, airOf(3) + 15 * 24 * hour))
        assertFalse(mayNotifyFinished(behind.copy(subject = subject().copy(subscribedAtMillis = afterLast)), afterLast))
    }
}
