/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.schedule.EpisodeProblem
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** 订阅的状态与提醒的统一判定 (TvSubscribeStatus.kt): 一部出了问题的是哪几集 (断更、下不成), 自动下载为什么整个暂停着. */
class TvSubscribeStatusTest {
    private val now = 1_800_000_000_000L
    private val version = testPicked("Group", subject = "v")
    private val auto = testSubscription(auto = version)
    private val pinned = testSubscription(mode = VersionMode.PINNED, pinned = version)

    /** 不下载的那一份 */
    private fun SubscribedSubject.followOnly(): SubscribedSubject = copy(subscription = subscription.copy(download = DownloadSwitch(on = false)))

    /** 一部的全貌; [autoDownload] = 开着下载 */
    private fun attention(subscription: SubscribedSubject, state: SubjectStatus?, autoDownload: Boolean = true) =
        tvSubscribeAttention(testSubscribed(if (autoDownload) subscription else subscription.followOnly(), state))

    /** 整机的暂停; [autoDownloadOff] 里的几部不下载 */
    private fun pause(
        subscriptions: Map<Int, SubscribedSubject>,
        status: SubscriptionStatus?,
        autoDownloadOff: Set<Int>,
        location: SelectedCacheLocationState,
        now: Long,
    ) = tvSubscribePause(
        TvSubscribeSnapshot(subscriptions.mapValues { (id, subscription) -> if (id in autoDownloadOff) subscription.followOnly() else subscription }, status),
        location, now,
    )

    private fun heldBy(pause: DevicePause?, subscription: SubscribedSubject, state: SubjectStatus?, autoDownload: Boolean = true) =
        tvSubscribeHeldBy(pause, testSubscribed(if (autoDownload) subscription else subscription.followOnly(), state))

    /** 一部的各集 (分集 id 从 10 起) 照 [stages]; 出了问题的照 [problems] (第几个 → 问题) */
    private fun state(vararg stages: EpisodeStage, problems: Map<Int, EpisodeProblem> = emptyMap()) =
        testSubject(1, *stages.mapIndexed { index, stage -> testEpisode(10 + index, "${index + 1}", stage, problem = problems[index]) }.toTypedArray())

    private val late = testProblem(TroubleKind.LATE)
    private val failed = testProblem(TroubleKind.FAILED)

    /** 出了问题的一集 (怎么下不成 [why]; 不是用户挑的, 不另找) */
    private fun stuck(id: Int, sort: String, reason: TvSubscribePendingReason, why: FailWhy? = null, downloadsAfter: Boolean = false) =
        TvSubscribeStuckEpisode(id, sort, reason, why = why, downloadsAfter = downloadsAfter)

    @Test
    fun `stuck episodes of a show are told in one with each of them`() {
        // 等更新、被挡着、在下: 不算出了问题
        assertNull(attention(auto, state(EpisodeStage.WAITING, EpisodeStage.HELD, EpisodeStage.DOWNLOADING)))
        // 下不成、断更合成一条, 早的在前; 自动、指定一样
        val both = state(EpisodeStage.PROBLEM, EpisodeStage.PROBLEM, problems = mapOf(0 to failed, 1 to late))
        val expected = TvSubscribeAttention(listOf(stuck(10, "1", TvSubscribePendingReason.FAILED, FailWhy.FAILED), stuck(11, "2", TvSubscribePendingReason.LATE, downloadsAfter = true)))
        assertEquals(expected, attention(pinned, both))
        assertEquals(expected, attention(auto, both))
        assertEquals(TvSubscribePendingReason.FAILED, expected.reason, "照最早那一集")
        // 下载失败写怎么下不成的
        val broken = testSubject(1, testProblemEpisode(10, testProblem(failWhy = FailWhy.NO_INFO), sort = "1"))
        assertEquals(listOf(stuck(10, "1", TvSubscribePendingReason.FAILED, FailWhy.NO_INFO)), attention(pinned, broken)?.episodes)
        // 阶段不是出了问题的, 带着问题也不算 (问题解决了, 领域层还没清)
        assertNull(attention(auto, testSubject(1, testEpisode(10, "1", EpisodeStage.DOWNLOADED, problem = failed))))
    }

    @Test
    fun `a show that only follows updates is told its stuck episodes too`() {
        // 亲手要下的那一集下不成: 照样告诉
        val told = attention(pinned, state(EpisodeStage.PROBLEM, problems = mapOf(0 to failed)), autoDownload = false)
        assertEquals(listOf(stuck(10, "1", TvSubscribePendingReason.FAILED, FailWhy.FAILED)), told?.episodes)
    }

    @Test
    fun `a failed release says whether the user picked it`() {
        fun failing(picked: Boolean) = testSubject(1, testProblemEpisode(10, testProblem(userPicked = picked), sort = "1"))
        assertEquals(true, attention(auto, failing(picked = true))?.first?.picked)
        assertEquals(false, attention(pinned, failing(picked = false))?.first?.picked)
    }
    @Test
    fun `a chosen cache drive that cannot be used pauses auto download as long as something waits for it`() {
        val waiting = testStatus(state(EpisodeStage.HELD))
        val subscriptions = mapOf(1 to auto)
        assertEquals(DevicePause.STORAGE_MISSING, pause(subscriptions, waiting, emptySet(), SelectedCacheLocationState.NOT_CONNECTED, now))
        assertEquals(DevicePause.STORAGE_UNUSABLE, pause(subscriptions, waiting, emptySet(), SelectedCacheLocationState.UNUSABLE, now))
        // 盘能用: 只是等名额
        assertNull(pause(subscriptions, waiting, emptySet(), SelectedCacheLocationState.READY, now))
        // 没有等着下的 (还在等这一路出、下好了), 或这部只关注: 盘用不了也挡不着谁
        val idle = testStatus(state(EpisodeStage.WAITING, EpisodeStage.DOWNLOADED))
        assertNull(pause(subscriptions, idle, emptySet(), SelectedCacheLocationState.NOT_CONNECTED, now))
        assertNull(pause(subscriptions, waiting, setOf(1), SelectedCacheLocationState.NOT_CONNECTED, now))
        assertNull(pause(subscriptions, null, emptySet(), SelectedCacheLocationState.NOT_CONNECTED, now))
    }

    @Test
    fun `low space pauses at once and the bt service only after it stays unreachable`() {
        val subscriptions = mapOf(1 to auto)
        fun held(reason: DeviceHold, since: Long) = testStatus(state(EpisodeStage.HELD)).copy(deviceHold = reason, deviceHoldSinceMillis = since)
        val ready = SelectedCacheLocationState.READY
        assertEquals(DevicePause.LOW_SPACE, pause(subscriptions, held(DeviceHold.LOW_SPACE, now), emptySet(), ready, now))
        // BT 服务偶尔一次没连上不算
        assertNull(pause(subscriptions, held(DeviceHold.BT_SERVICE, now - 10.minutes.inWholeMilliseconds), emptySet(), ready, now))
        assertEquals(
            DevicePause.BT_SERVICE,
            pause(subscriptions, held(DeviceHold.BT_SERVICE, now - 31.minutes.inWholeMilliseconds), emptySet(), ready, now),
        )
    }

    @Test
    fun `a drive that looks fine but cannot be written to pauses as unusable`() {
        val subscriptions = mapOf(1 to auto)
        fun held(subject: SubjectStatus) = testStatus(subject).copy(deviceHold = DeviceHold.STORAGE, deviceHoldSinceMillis = now)
        val waiting = held(state(EpisodeStage.HELD))
        // 盘看着能用, 调度派下载时写不进: 放不了新缓存
        assertEquals(DevicePause.STORAGE_UNUSABLE, pause(subscriptions, waiting, emptySet(), SelectedCacheLocationState.READY, now))
        // 盘没接上的照盘说
        assertEquals(DevicePause.STORAGE_MISSING, pause(subscriptions, waiting, emptySet(), SelectedCacheLocationState.NOT_CONNECTED, now))
        // 没有等着下的挡不着谁
        assertNull(pause(subscriptions, held(state(EpisodeStage.DOWNLOADED)), emptySet(), SelectedCacheLocationState.READY, now))
    }

    @Test
    fun `the bt service holds episodes waiting to download but not deletions`() {
        // 删掉的不在要下的里, 删由下载那边办 (办不成自己再办), 不算挡着
        val removed = testEpisode(10, "1", EpisodeStage.DELETED, wanted = false)
        fun held(pause: DevicePause, autoDownload: Boolean, vararg more: EpisodeStatus) =
            tvSubscribeHeldEpisodes(pause, testSubscribed(if (autoDownload) auto else auto.followOnly(), testSubject(1, removed, *more)))
        assertEquals(0, held(DevicePause.BT_SERVICE, autoDownload = true))
        assertEquals(0, held(DevicePause.BT_SERVICE, autoDownload = false))
        // 要下、被挡着的照样算
        assertEquals(1, held(DevicePause.BT_SERVICE, autoDownload = true, testEpisode(11, "2", EpisodeStage.HELD)))
    }

    @Test
    fun `sources that stay unreachable pause episodes still being looked for`() {
        val subscriptions = mapOf(1 to auto)
        val ready = SelectedCacheLocationState.READY
        fun status(since: Long, vararg stages: EpisodeStage) = testStatus(state(*stages)).copy(unreachableSinceMillis = since)
        val long = now - 2.hours.inWholeMilliseconds
        assertEquals(DevicePause.UNREACHABLE, pause(subscriptions, status(long, EpisodeStage.WAITING), emptySet(), ready, now))
        assertEquals(DevicePause.UNREACHABLE, pause(subscriptions, status(long, EpisodeStage.NO_VERSION), emptySet(), ready, now))
        // 一轮里碰巧都没答上来不算; 没有还在看、在找的集也不算
        assertNull(pause(subscriptions, status(now - 20.minutes.inWholeMilliseconds, EpisodeStage.WAITING), emptySet(), ready, now))
        assertNull(pause(subscriptions, status(long, EpisodeStage.DOWNLOADED), emptySet(), ready, now))
        assertNull(pause(subscriptions, status(0, EpisodeStage.WAITING), emptySet(), ready, now))
    }

    @Test
    fun `a show is held by a pause only when it has episodes that pause stops`() {
        val waits = state(EpisodeStage.HELD)
        val looks = state(EpisodeStage.WAITING)
        assertTrue(heldBy(DevicePause.STORAGE_MISSING, auto, waits))
        assertTrue(heldBy(DevicePause.LOW_SPACE, auto, waits))
        assertFalse(heldBy(DevicePause.STORAGE_MISSING, auto, looks))
        // 数据源查不成挡的是还在看、在找的
        assertTrue(heldBy(DevicePause.UNREACHABLE, auto, looks))
        assertFalse(heldBy(DevicePause.UNREACHABLE, auto, waits))
        assertFalse(heldBy(null, auto, waits))
        // 不下载的订阅, 盘、空间这些挡不着它
        assertFalse(heldBy(DevicePause.STORAGE_MISSING, auto, waits, autoDownload = false))
        assertFalse(heldBy(DevicePause.STORAGE_MISSING, auto, null))
    }

    @Test
    fun `sources that stay unreachable hold a subscription that only follows new episodes`() {
        // 不下载的订阅: 调度盯着的新剧集还在找 (不下的集)
        val looking = testSubject(1, testEpisode(10, "1", EpisodeStage.WAITING, wanted = false))
        val subscribed = testSubscribed(auto.followOnly(), looking)
        assertEquals(1, tvSubscribeHeldEpisodes(DevicePause.UNREACHABLE, subscribed), "查不成就等不到新剧集通知")
        assertEquals(0, tvSubscribeHeldEpisodes(DevicePause.STORAGE_MISSING, subscribed))
        val long = now - 2.hours.inWholeMilliseconds
        val unreachable = testStatus(looking).copy(unreachableSinceMillis = long)
        val ready = SelectedCacheLocationState.READY
        assertEquals(DevicePause.UNREACHABLE, pause(mapOf(1 to auto), unreachable, setOf(1), ready, now))
        // 单独一页补上的、没订阅的不算
        assertEquals(0, tvSubscribeHeldEpisodes(DevicePause.UNREACHABLE, subscribed.copy(follow = false)))
    }

    @Test
    fun `the device pause is judged on every subscription of the device`() {
        val looking = testSubject(1, testEpisode(10, "1", EpisodeStage.WAITING, wanted = false))
        val unreachable = testStatus(looking).copy(unreachableSinceMillis = now - 2.hours.inWholeMilliseconds)
        val ready = SelectedCacheLocationState.READY
        // 没有订阅时挡不着谁; 不下载的订阅也算 (查不成就等不到新剧集)
        assertNull(tvSubscribeDevicePause(emptyMap(), unreachable, ready, now))
        assertEquals(DevicePause.UNREACHABLE, tvSubscribeDevicePause(mapOf(1 to auto.followOnly()), unreachable, ready, now))
        // 盘用不了挡的是在下的: 不下载的不算
        val queued = testStatus(state(EpisodeStage.HELD))
        assertNull(tvSubscribeDevicePause(mapOf(1 to auto.followOnly()), queued, SelectedCacheLocationState.NOT_CONNECTED, now))
        assertEquals(DevicePause.STORAGE_MISSING, tvSubscribeDevicePause(mapOf(1 to auto), queued, SelectedCacheLocationState.NOT_CONNECTED, now))
    }

    @Test
    fun `a late version is told to everyone following the show`() {
        val lateState = state(EpisodeStage.DOWNLOADED, EpisodeStage.PROBLEM, problems = mapOf(1 to late))
        // 不下载的: 版本整机一份, 断更照样告诉
        assertEquals(TvSubscribeAttention(listOf(stuck(11, "2", TvSubscribePendingReason.LATE, downloadsAfter = true))), attention(pinned, lateState, autoDownload = false))
        // 单独一页补上的、没订阅的不算
        assertNull(tvSubscribeAttention(testSubscribed(pinned.followOnly(), lateState).copy(follow = false)))
    }

    @Test
    fun `episodes the schedule only tracks are kept apart from the ones it downloads`() {
        // 第 1 集要下 (在等这一路出), 第 2 集不下、用的那一路上有了, 第 3 集不下、断更
        val mixed = testSubject(
            1,
            testEpisode(10, "1", EpisodeStage.WAITING),
            testEpisode(11, "2", EpisodeStage.AVAILABLE, wanted = false),
            testProblemEpisode(12, late, sort = "3", wanted = false),
        )
        val subscribed = testSubscribed(auto, mixed)
        assertEquals(setOf(10), subscribed.download.episodes.keys)
        assertEquals(setOf(11, 12), subscribed.tracked.keys)
        // 不下的集断更也算: 不下载的也要知道等不到新的一集
        assertEquals(TvSubscribeAttention(listOf(stuck(12, "3", TvSubscribePendingReason.LATE))), tvSubscribeAttention(subscribed))
    }
}
