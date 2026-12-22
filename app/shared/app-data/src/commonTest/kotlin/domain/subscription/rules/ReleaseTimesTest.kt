/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.episode.EpisodeTimes
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * J3.2 首次选版本、查完没有的补查、唤醒都照实际首发 (有平台先上线的是平台上线的那一刻), 只有已经有版本时顺着这一路看多提前 1 小时 (审查第八轮 #5 #17).
 */
class ReleaseTimesTest {
    private val noVersion = subject(version = SubscribedVersion())

    /** 第 [episode] 集 (只知道日期, 配信平台比电视早 [lead]) 在 [at] 这一刻的样子, 同 [scheduledEpisodesOf] 算 */
    private fun episode(episode: Int, at: Long, lead: Duration = Duration.ZERO): ScheduledEpisode {
        val air = EpisodeAirTime(Instant.fromEpochMilliseconds(airOf(episode) - day), exact = false)
        val times = EpisodeTimes(air, lead)
        val airMillis = times.airedAtMillis
        val lookFrom = lookFromOf(times)
        val release = times.releaseMillis
        return ScheduledEpisode(
            episodeId = 1000 + episode, sort = "$episode", airMillis = airMillis, lookFromMillis = lookFrom,
            aired = at >= airMillis, inRange = at >= airMillis || at >= lookFrom, watched = false, tracked = false,
            releaseMillis = release, released = at >= release,
        )
    }

    private val week = 7.days

    /** 平台比电视早一周时第 [episode] 集在平台上线的时刻 (电视那天 0 点往前一周) */
    private fun platformOf(episode: Int): Long = airOf(episode) - day - week.inWholeMilliseconds

    private fun notAired(at: Long, lead: Duration = week) =
        input(subject = noVersion, episodes = (1..3).map { episode(it, at, lead) }, airing = AiringState.NOT_AIRED)

    @Test
    fun `A5 a show a week ahead on a platform picks its first version when the platform releases it`() {
        assertNull(selectionWantOf(notAired(platformOf(1) - hour), platformOf(1) - hour), "平台上线前不查 (不再提前 1 小时)")
        val want = assertNotNull(selectionWantOf(notAired(platformOf(1)), platformOf(1)))
        assertEquals(1001, want.episodeId)
    }

    @Test
    fun `A5 nothing found at the platform release is checked again hours after it rather than after the TV air`() {
        val missed = subject(version = SubscribedVersion(miss = VersionMiss(atMillis = platformOf(1) + 60_000)))
        for (after in listOf(1, 3, 6, 24, 48)) {
            val at = platformOf(1) + after * hour
            val input = input(subject = missed, episodes = (1..3).map { episode(it, at, week) }, airing = AiringState.NOT_AIRED)
            assertEquals(at, selectionWantOf(input, at)?.fetchedAfter, "平台上线后 $after 小时补查")
        }
        val wakeFrom = platformOf(1) + 2 * hour
        val input = input(subject = missed, episodes = (1..3).map { episode(it, wakeFrom, week) }, airing = AiringState.NOT_AIRED)
        assertEquals(platformOf(1) + 3 * hour, nextWakeAt(input, wakeFrom))
    }

    @Test
    fun `A219 J1 a platform a week ahead decides when to look but not which episode a version must have`() {
        // 电视刚播第 2 集, 平台上同时上线了第 3 集
        val at = airOf(2)
        val input = input(subject = noVersion, episodes = (1..4).map { episode(it, at, week) })
        assertEquals(1003, newestReleasedEpisodeOf(input.episodes)?.episodeId)
        val want = assertNotNull(selectionWantOf(input, at))
        assertEquals(1002, want.episodeId, "照电视播出的最近一集认: 还停在第 1 集的组当它的上一集, 不算落后")
        assertEquals(1001, input.latestAndPrevious(want.episodeId)?.second?.episodeId)
        // 电视还没首播: 照平台上线了的
        assertEquals(1001, selectionEpisodeOf((1..4).map { episode(it, platformOf(1), week) })?.episodeId)
    }

    @Test
    fun `A5 without a platform ahead the first version is picked when the TV episode airs`() {
        val at = airOf(1)
        assertNull(selectionWantOf(notAired(at - 1, Duration.ZERO), at - 1))
        assertNotNull(selectionWantOf(notAired(at, Duration.ZERO), at))
    }

    @Test
    fun `A271 J7 1 an episode out on a platform is not shown as not aired before the TV broadcast`() {
        fun stageOf(at: Long) = statusOf(input(episodes = (1..3).map { episode(it, at, week) }), at, hold = null).episodes.single { it.episodeId == 1003 }.stage
        assertEquals(EpisodeStage.NOT_AIRED, stageOf(platformOf(3) - 1))
        assertEquals(EpisodeStage.WAITING, stageOf(platformOf(3)), "平台上线了、用的那一路上还没有: 等待更新")
    }

    @Test
    fun `A46 P1 a subscription waiting for its premiere wakes when the first episode is released`() {
        val before = platformOf(1) - 3 * day
        assertEquals(platformOf(1), nextWakeAt(notAired(before), before))
        val tvOnly = airOf(1) - 3 * day
        assertEquals(airOf(1), nextWakeAt(notAired(tvOnly, Duration.ZERO), tvOnly))
    }
}
