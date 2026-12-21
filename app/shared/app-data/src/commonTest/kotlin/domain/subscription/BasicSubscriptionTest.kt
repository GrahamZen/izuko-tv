/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.subscription.rules.ScheduledEpisode
import me.him188.ani.app.domain.subscription.schedule.basicRemindersOf
import me.him188.ani.app.domain.subscription.schedule.basicRemindersWatched
import me.him188.ani.app.domain.subscription.schedule.latestAndNextBatches
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** 产品设计 4a 基础订阅: 哪一档、照这一档实际办的设置; 11.1a 每集播出就提醒盯的那几集 */
class BasicSubscriptionTest {
    // 验收 A252
    @Test
    fun `a new install is the basic subscription and one that has seen the guide is the advanced one`() {
        assertFalse(SubscriptionSettings().advancedOn)
        assertTrue(SubscriptionSettings(introduced = true).advancedOn)
        assertTrue(SubscriptionSettings(onboarded = true).advancedOn)
        assertFalse(SubscriptionSettings(onboarded = true, advanced = false).advancedOn, "切过的照你选的")
        assertTrue(SubscriptionSettings(advanced = true).advancedOn)
    }

    // 验收 A253 (B0.9)
    @Test
    fun `the basic subscription applies no download and notices after airing without changing what is stored`() {
        val stored = SubscriptionSettings(
            advanced = false,
            defaults = SubscribeDefaults(airing = DownloadMode.AUTO, finished = DownloadMode.AUTO),
            noDownloadNotice = NoDownloadNotice.FOUND,
        )
        val applied = stored.applied()
        assertEquals(SubscribeDefaults(), applied.defaults)
        assertEquals(NoDownloadNotice.AIRED, applied.noDownloadNotice)
        assertEquals(stored.copy(advanced = true), stored.copy(advanced = true).applied(), "高级订阅照存着的")
    }

    /** [count] 集, 每集照 [gaps] 隔开 (缺的照 7 天) 播出 */
    private fun progress(count: Int, gaps: Map<Int, Duration> = emptyMap()): AiringProgress {
        val start = Instant.fromEpochMilliseconds(100.days.inWholeMilliseconds)
        val times = (0 until count).runningFold(start) { at, index -> at + (gaps[index + 1] ?: 7.days) }.take(count)
        val mains = times.indices.map { index ->
            val episode = EpisodeInfo(1001 + index, EpisodeType.MainStory, sort = EpisodeSort(index + 1), ep = EpisodeSort(index + 1))
            EpisodeCollectionInfo(episode, UnifiedCollectionType.WISH)
        }
        return AiringProgress(mains, times.map { EpisodeAirTime(it, exact = true) }, airedIndex = 0, watchedIndex = -1, now = times.last() + 1.hours)
    }

    // 验收 A245、A247
    @Test
    fun `every episode mode follows the latest aired batch and the next one`() {
        val weekly = progress(12)
        assertEquals(7..8, weekly.latestAndNextBatches(airedIndex = 7), "第 8 集播出了: 盯第 8 集与第 9 集")
        assertEquals(0..0, weekly.latestAndNextBatches(airedIndex = -1), "一集都没播出: 第 1 集")
        assertEquals(11..11, weekly.latestAndNextBatches(airedIndex = 11), "最后一集")
        // 首周连播两集 (第 1、2 集同一天): 第 2 集播出后盯第 1、2 集那一批与第 3 集
        val double = progress(12, gaps = mapOf(1 to Duration.ZERO))
        assertEquals(0..2, double.latestAndNextBatches(airedIndex = 1))
    }

    /** 第 [n] 集, 在 [release] 首发 */
    private fun scheduled(n: Int, release: Long, watched: Boolean = false) = ScheduledEpisode(
        episodeId = 1000 + n, sort = "$n", airMillis = release, lookFromMillis = release, aired = false, inRange = false,
        watched = watched, tracked = false, releaseMillis = release, released = false,
    )

    // 验收 A254: 接下来 3 周以内、订阅那天起、没看过的集; 同一时刻首发的并成一条; 至多 3 条; 最后一集标出来
    @Test
    fun `basic reminders schedule the next few episodes within three weeks`() {
        val week = 7.days.inWholeMilliseconds
        val now = 1_000 * week
        val since = now - 2 * week
        val episodes = listOf(
            scheduled(1, now - week), // 已经首发
            scheduled(2, now + week), scheduled(3, now + week), // 同一时刻两集
            scheduled(4, now + 2 * week, watched = true), // 提前看过
            scheduled(5, now + 3 * week),
            scheduled(6, now + 4 * week), // 3 周以外
        )
        val reminders = basicRemindersOf(1, episodes, since, now, lastEpisodeId = 1005)
        assertEquals(listOf(listOf(1002, 1003), listOf(1005)), reminders.map { it.episodeIds })
        assertEquals(listOf(false, true), reminders.map { it.final })
        assertEquals("subscription-1-1002", reminders.first().key)
        // 订阅那天以前首发的不排
        assertEquals(emptyList(), basicRemindersOf(1, listOf(scheduled(2, now + week)), sinceMillis = now + 2 * week, now = now, lastEpisodeId = null))
    }

    @Test
    fun `basic reminders already sent are cleared once their episodes are watched`() {
        val week = 7.days.inWholeMilliseconds
        val now = 1_000 * week
        val episodes = listOf(scheduled(1, now - 2 * week, watched = true), scheduled(2, now - week), scheduled(3, now + week))
        assertEquals(setOf("subscription-1-1001"), basicRemindersWatched(1, episodes, sinceMillis = now - 3 * week, now = now))
    }
}

