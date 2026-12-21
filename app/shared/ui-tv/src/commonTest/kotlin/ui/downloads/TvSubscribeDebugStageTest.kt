/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.schedule.EpisodeProblem
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.TroubleKind

/** 调试用的假状态怎么叠到界面读到的调度状态与订阅上 ([TvSubscribeDebugStage.overlay]、[TvSubscribeDebugStage.overlaySubscriptions]). */
class TvSubscribeDebugStageTest {
    private val state = testStatus(
        testSubject(1, testEpisode(11, "1", EpisodeStage.DOWNLOADED, dueMillis = 1_000), testEpisode(12, "2", EpisodeStage.WAITING, dueMillis = 2_000)),
        testSubject(2, testEpisode(21, "1", dueMillis = 1_000)),
    )

    private fun SubscriptionStatus.episode(subjectId: Int, episodeId: Int) = subjects.getValue(subjectId).episodes.first { it.episodeId == episodeId }

    @Test
    fun `nothing laid over leaves the schedule state as it is`() {
        assertSame(state, TvSubscribeDebugStage.overlay(state, emptyMap()))
    }

    @Test
    fun `an episode takes the fake stage and the rest stay`() {
        val fake = mapOf(1 to mapOf(12 to TvSubscribeDebugStage.Episode(stage = EpisodeStage.HELD)))
        val shown = TvSubscribeDebugStage.overlay(state, fake)
        assertEquals(EpisodeStage.HELD, shown.episode(1, 12).stage)
        assertEquals(EpisodeStage.DOWNLOADED, shown.episode(1, 11).stage)
        assertEquals(2_000, shown.episode(1, 12).dueMillis, "别的字段照调度的")
        assertEquals(state.subjects[2], shown.subjects[2])
    }

    @Test
    fun `a look hold is laid over without changing the stage`() {
        val hold = LookHold.Cooling(untilMillis = 99_000)
        val shown = TvSubscribeDebugStage.overlay(state, mapOf(1 to mapOf(12 to TvSubscribeDebugStage.Episode(lookHold = hold))))
        assertEquals(hold, shown.episode(1, 12).lookHold)
        assertEquals(EpisodeStage.WAITING, shown.episode(1, 12).stage)
    }

    @Test
    fun `subjects and episodes the schedule does not know are not made up`() {
        val fake = mapOf(
            1 to mapOf(99 to TvSubscribeDebugStage.Episode(stage = EpisodeStage.PROBLEM)),
            7 to mapOf(71 to TvSubscribeDebugStage.Episode(stage = EpisodeStage.PROBLEM)),
        )
        val shown = TvSubscribeDebugStage.overlay(state, fake)
        assertEquals(setOf(1, 2), shown.subjects.keys)
        assertEquals(listOf(11, 12), shown.subjects.getValue(1).episodes.map { it.episodeId })
    }

    @Test
    fun `an episode laid over as a problem is no longer watchable`() {
        // 跳过了的一集, 用的那一路上有了 (调度算它能看)
        val skipped = testStatus(testSubject(1, testEpisode(11, "1", dueMillis = 1_000, wanted = false, availableAtMillis = 5_000, watchableAtMillis = 5_000)))
        assertEquals(5_000, skipped.episode(1, 11).watchableAtMillis)
        fun shown(fake: TvSubscribeDebugStage.Episode) = TvSubscribeDebugStage.overlay(skipped, mapOf(1 to mapOf(11 to fake))).episode(1, 11)
        // 摆成下不成、断更: 不能看, 算出了问题
        for (why in listOf(FailWhy.STUCK, null)) {
            val stuck = shown(TvSubscribeDebugStage.Episode(stage = EpisodeStage.PROBLEM, why = why, wanted = true))
            assertNull(stuck.watchableAtMillis, "$why")
            assertEquals(EpisodeStage.PROBLEM, stuck.stage)
            assertTrue(tvSubscribeStuckOf(stuck) != null, "$why 算出了问题")
        }
        // 摆成下好了、只摆查不查: 照调度的
        assertEquals(5_000, shown(TvSubscribeDebugStage.Episode(stage = EpisodeStage.DOWNLOADED)).watchableAtMillis)
        assertEquals(5_000, shown(TvSubscribeDebugStage.Episode(lookHold = LookHold.Cooling(untilMillis = 99_000))).watchableAtMillis)
    }

    @Test
    fun `an aired episode outside the download plan can be shown as in it`() {
        val outside = testStatus(testSubject(1, testEpisode(11, "1", dueMillis = 1_000, wanted = false)))
        val fake = mapOf(1 to mapOf(11 to TvSubscribeDebugStage.Episode(stage = EpisodeStage.PROBLEM, wanted = true)))
        val shown = TvSubscribeDebugStage.overlay(outside, fake).episode(1, 11)
        assertTrue(shown.wanted)
        assertEquals(EpisodeStage.PROBLEM, shown.stage)
        assertEquals(1_000, shown.dueMillis, "别的字段照调度的")
        val untouched = TvSubscribeDebugStage.overlay(outside, mapOf(1 to mapOf(11 to TvSubscribeDebugStage.Episode(stage = EpisodeStage.PROBLEM))))
        assertEquals(false, untouched.episode(1, 11).wanted, "不给的照调度的")
    }

    @Test
    fun `a fake problem with a reason fails to download and without one is late`() {
        fun problem(why: FailWhy?) = TvSubscribeDebugStage.overlay(state, mapOf(1 to mapOf(12 to TvSubscribeDebugStage.Episode(EpisodeStage.PROBLEM, why = why)))).episode(1, 12).problem
        assertEquals(EpisodeProblem(TroubleKind.FAILED, sinceMillis = 0, failWhy = FailWhy.STUCK), problem(FailWhy.STUCK))
        assertEquals(EpisodeProblem(TroubleKind.LATE, sinceMillis = 0, failWhy = null), problem(null))
    }

    @Test
    fun `another fake stage drops the problem the schedule has and no stage keeps it`() {
        val real = EpisodeProblem(TroubleKind.FAILED, sinceMillis = 7, failWhy = FailWhy.STUCK)
        val failing = testStatus(testSubject(1, testEpisode(11, "1", EpisodeStage.PROBLEM, dueMillis = 1_000, problem = real)))
        fun shown(fake: TvSubscribeDebugStage.Episode) = TvSubscribeDebugStage.overlay(failing, mapOf(1 to mapOf(11 to fake))).episode(1, 11)
        assertNull(shown(TvSubscribeDebugStage.Episode(stage = EpisodeStage.DOWNLOADING)).problem)
        assertEquals(real, shown(TvSubscribeDebugStage.Episode(lookHold = LookHold.Cooling(untilMillis = 99_000))).problem)
    }

    @Test
    fun `a subscription can be shown as having no version that matches`() {
        val version = testPicked("V")
        val subscriptions = mapOf(1 to testSubscription(mode = VersionMode.PINNED, auto = version, pinned = version), 2 to testSubscription())
        val miss = VersionMiss(atMillis = 5, found = listOf("720P"))
        val shown = TvSubscribeDebugStage.overlaySubscriptions(subscriptions, mapOf(1 to miss, 7 to miss))
        // 自动, 没有用的那一路, 记着找到过的; 别的订阅不动, 没订阅的不凭空造
        val first = shown.getValue(1).version
        assertEquals(VersionMode.AUTO, first.mode)
        assertNull(first.inUse)
        assertEquals(miss, first.miss)
        assertEquals(subscriptions[2], shown[2])
        assertEquals(setOf(1, 2), shown.keys)
        assertSame(subscriptions, TvSubscribeDebugStage.overlaySubscriptions(subscriptions, emptyMap()))
    }
}
