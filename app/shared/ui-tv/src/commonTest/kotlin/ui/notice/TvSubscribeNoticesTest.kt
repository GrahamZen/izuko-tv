/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.subscription.SubscriptionNotices
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.notice.Notices
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.ui.downloads.TvSubscribeAttention
import me.him188.ani.app.ui.downloads.TvSubscribeAttentionAction
import me.him188.ani.app.ui.downloads.TvSubscribePendingReason
import me.him188.ani.app.ui.downloads.TvSubscribePendingWork
import me.him188.ani.app.ui.downloads.TvSubscribeSnapshot
import me.him188.ani.app.ui.downloads.TvSubscribeStuckEpisode
import me.him188.ani.app.ui.downloads.TvSubscribeSubject
import me.him188.ani.app.ui.downloads.testEpisode
import me.him188.ani.app.ui.downloads.testPicked
import me.him188.ani.app.ui.downloads.testProblem
import me.him188.ani.app.ui.downloads.testProblemEpisode
import me.him188.ani.app.ui.downloads.testStatus
import me.him188.ani.app.ui.downloads.testSubject
import me.him188.ani.app.ui.downloads.testSubscription
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionActions
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionNow
import me.him188.ani.app.ui.downloads.tvSubscribeDevicePause
import me.him188.ani.app.ui.downloads.tvSubscribePendingWorks

/** 订阅交给通知的几种: 要处理的事挑哪种原因、哪几部列、键与参数, 自动下载暂停按整机算, 那句话用哪一条、去哪. */
class TvSubscribeNoticesTest {
    private val now = Instant.fromEpochMilliseconds(1_800_000_000_000L)
    private val version = testPicked("Group")
    private val auto = testSubscription(auto = version)

    private val pinned = testSubscription(mode = VersionMode.PINNED, pinned = version)

    /** 领域层给的 [subjectId] 一部, 各集 (分集 id 从 10 起, 第几集从 1 起) 照 [episodes] 摆 */
    private fun state(subjectId: Int, vararg episodes: (Int, String) -> EpisodeStatus): SubjectStatus =
        testSubject(subjectId, *episodes.mapIndexed { index, make -> make(10 + index, "${index + 1}") }.toTypedArray())

    /** 照阶段 [stage] 的一集 (没出问题) */
    private fun at(stage: EpisodeStage): (Int, String) -> EpisodeStatus = { id, sort -> testEpisode(id, sort, stage) }

    /** 断更的一集 */
    private val late: (Int, String) -> EpisodeStatus = { id, sort -> testEpisode(id, sort, EpisodeStage.PROBLEM, problem = testProblem(TroubleKind.LATE)) }

    /** 下不成的一集 (下载那边说失败了) */
    private val failed: (Int, String) -> EpisodeStatus = { id, sort -> testProblemEpisode(id, sort = sort) }

    @Test
    fun `a new works notice lists the works by their current nsfw visibility`() {
        // 系列 1 发现了 2、3 号两部新作
        val notice = Notice(
            SubscriptionNotices.KIND_NEW_WORKS, SubscriptionNotices.newWorksKey(1), 0,
            mapOf(
                SubscriptionNotices.ARG_SERIES to "1", SubscriptionNotices.ARG_SERIES_TITLE to "One",
                SubscriptionNotices.ARG_SUBJECTS to "2,3", SubscriptionNotices.ARG_TITLES to "Two\nThree",
            ),
        )
        fun modes(vararg hidden: Int): (Int) -> NsfwMode = { if (it in hidden) NsfwMode.HIDE else NsfwMode.DISPLAY }
        assertEquals(listOf(2 to "Two", 3 to "Three"), tvSubscribeNewWorksShown(notice, modes()))
        // 隐藏 NSFW 时那一部不列, 都不剩就没有
        assertEquals(listOf(3 to "Three"), tvSubscribeNewWorksShown(notice, modes(2)))
        assertEquals(emptyList(), tvSubscribeNewWorksShown(notice, modes(2, 3)))
        // 模糊、显示时照常列
        assertEquals(2, tvSubscribeNewWorksShown(notice) { NsfwMode.BLUR }.size)
    }

    /** 出了问题的一集 (领域层给的那样: 没另找、不是用户挑的; 下不成的是下载那边说失败了) */
    private fun stuck(id: Int, sort: String, reason: TvSubscribePendingReason) =
        TvSubscribeStuckEpisode(id, sort, reason, why = FailWhy.FAILED.takeIf { reason == TvSubscribePendingReason.FAILED })

    @Test
    fun `each show with stuck episodes is listed once`() {
        val names = mapOf(1 to "Local One", 2 to "Two", 3 to "Three", 5 to "Five", 6 to "Six", 8 to "Eight")
        val snapshot = TvSubscribeSnapshot(
            subscriptions = mapOf(1 to pinned, 2 to auto, 3 to pinned, 4 to pinned, 5 to auto, 6 to pinned, 8 to auto),
            status = testStatus(
                // 断更又有一集下不成: 合成一条, 按集
                state(1, late, failed),
                // 几集下不成: 一条里写这几集; 在下 (换资源) 的不算
                state(2, at(EpisodeStage.DOWNLOADED), failed, failed, at(EpisodeStage.DOWNLOADING)),
                // 订阅整机一份: 谁开的下载都告诉
                state(3, failed),
                // 本地条目还没有名字: 读出来之前不列
                state(4, failed),
                state(5, at(EpisodeStage.DOWNLOADED), at(EpisodeStage.DOWNLOADING), at(EpisodeStage.WAITING)),
                // 被整机的事挡着的不算出了问题 (那是自动下载暂停的通知)
                state(6, at(EpisodeStage.HELD)),
                // 自动选的版本断更: 同指定的, 在这一条里
                state(8, late),
            ),
            subjects = names.mapValues { (_, name) -> TvSubscribeSubject(name, null) },
        )
        assertEquals(
            listOf(
                TvSubscribePendingWork(1, "Local One", TvSubscribeAttention(listOf(stuck(10, "1", TvSubscribePendingReason.LATE), stuck(11, "2", TvSubscribePendingReason.FAILED)))),
                TvSubscribePendingWork(2, "Two", TvSubscribeAttention(listOf(stuck(11, "2", TvSubscribePendingReason.FAILED), stuck(12, "3", TvSubscribePendingReason.FAILED)))),
                TvSubscribePendingWork(3, "Three", TvSubscribeAttention(listOf(stuck(10, "1", TvSubscribePendingReason.FAILED)))),
                TvSubscribePendingWork(8, "Eight", TvSubscribeAttention(listOf(stuck(10, "1", TvSubscribePendingReason.LATE)))),
            ),
            tvSubscribePendingWorks(snapshot),
        )
    }

    @Test
    fun `an attention notice is keyed by the show and carries its stuck episodes`() {
        // 通知里记下的只有哪一集、第几集、原因 (别的照领域层此刻的写)
        fun recorded(id: Int, sort: String, reason: TvSubscribePendingReason) = TvSubscribeStuckEpisode(id, sort, reason)
        val mixed = TvSubscribeAttention(listOf(recorded(70, "5", TvSubscribePendingReason.LATE), recorded(71, "6.5", TvSubscribePendingReason.FAILED)))
        val notice = TvSubscribeAttentionNotice.noticesOf(listOf(TvSubscribePendingWork(7, "Seven", mixed))).single()
        assertEquals("subscription.attention", notice.kind)
        assertEquals("subscription.attention:7", notice.key)
        assertEquals(TvSubscribeAttentionNotice.keyOf(7), notice.key)
        assertEquals(Notices.UNKNOWN_TIME, notice.atMillis)
        assertEquals("Seven", notice.args["title"])
        assertEquals(mixed, TvSubscribeAttentionNotice.attentionOf(notice))
        // 知道最晚那一集什么时候卡住的: 用它当时间 (多了一集时间变晚, 算新的); 不下载的也记下 (多「播放第 N 集」)
        val following = TvSubscribeAttention(listOf(recorded(90, "4", TvSubscribePendingReason.LATE)), downloads = false, sinceMillis = 1234)
        val followingNotice = TvSubscribeAttentionNotice.noticesOf(listOf(TvSubscribePendingWork(10, "Ten", following))).single()
        assertEquals(1234, followingNotice.atMillis)
        assertEquals(following, TvSubscribeAttentionNotice.attentionOf(followingNotice))
    }

    @Test
    fun `stuck episodes have the actions of the design`() {
        val episodes = listOf(stuck(1, "1", TvSubscribePendingReason.LATE))
        assertEquals(
            listOf(TvSubscribeAttentionAction.EPISODE, TvSubscribeAttentionAction.VERSIONS),
            tvSubscribeAttentionActions(TvSubscribeAttention(episodes)),
        )
        // 不下载的: 其他版本已有这一集时多「播放第 N 集」, 没有的不多
        assertEquals(
            listOf(TvSubscribeAttentionAction.EPISODE, TvSubscribeAttentionAction.VERSIONS),
            tvSubscribeAttentionActions(TvSubscribeAttention(episodes, downloads = false)),
        )
        val elsewhere = listOf(stuck(1, "1", TvSubscribePendingReason.LATE).copy(otherVersion = OtherVersion(version.lineage, "Other")))
        assertEquals(
            listOf(TvSubscribeAttentionAction.PLAY, TvSubscribeAttentionAction.EPISODE, TvSubscribeAttentionAction.VERSIONS),
            tvSubscribeAttentionActions(TvSubscribeAttention(elsewhere, downloads = false)),
        )
        // 自动下载的不给 (应用会为这一集另找)
        assertEquals(
            listOf(TvSubscribeAttentionAction.EPISODE, TvSubscribeAttentionAction.VERSIONS),
            tvSubscribeAttentionActions(TvSubscribeAttention(elsewhere)),
        )
    }

    @Test
    fun `a notice read back from its arguments still offers playing from the other version`() {
        // 不下载的一部断更, 别的版本已经有第 1 集
        val other = OtherVersion(version.lineage, "Other")
        val elsewhere: (Int, String) -> EpisodeStatus =
            { id, sort -> testEpisode(id, sort, EpisodeStage.PROBLEM, problem = testProblem(TroubleKind.LATE, elsewhere = other)) }
        val status = testStatus(state(9, elsewhere))
        val noticed = TvSubscribeAttention(listOf(stuck(10, "1", TvSubscribePendingReason.LATE).copy(otherVersion = other)), downloads = false)
        val notice = TvSubscribeAttentionNotice.noticesOf(listOf(TvSubscribePendingWork(9, "Nine", noticed))).single()
        // 参数里只记分集、集号、原因: 读回来的不知道别的版本
        val recorded = assertNotNull(TvSubscribeAttentionNotice.attentionOf(notice))
        assertNull(recorded.first.otherVersion)
        // 照调度此刻那一集补齐: 有「播放第 1 集」, 按下去从那一路播
        val now = tvSubscribeAttentionNow(9, recorded, status)
        assertEquals(other, now.first.otherVersion)
        assertEquals(
            listOf(TvSubscribeAttentionAction.PLAY, TvSubscribeAttentionAction.EPISODE, TvSubscribeAttentionAction.VERSIONS),
            tvSubscribeAttentionActions(now),
        )
        // 此刻读不出那一部的: 照通知记下的
        assertEquals(recorded, tvSubscribeAttentionNow(9, recorded, testStatus()))
    }

    @Test
    fun `auto download pause is judged on every download plan of the device`() {
        val waiting = testStatus(state(1, at(EpisodeStage.HELD)))
        // 整机的事, 每个用户档都列
        assertEquals(
            DevicePause.STORAGE_MISSING,
            tvSubscribeDevicePause(mapOf(1 to auto), waiting, SelectedCacheLocationState.NOT_CONNECTED, now.toEpochMilliseconds()),
        )
        // 没有等着下的: 盘没接上也挡不着谁
        val idle = testStatus(state(1, at(EpisodeStage.DOWNLOADED)))
        assertNull(tvSubscribeDevicePause(mapOf(1 to auto), idle, SelectedCacheLocationState.NOT_CONNECTED, now.toEpochMilliseconds()))
        assertNull(tvSubscribeDevicePause(emptyMap(), waiting, SelectedCacheLocationState.NOT_CONNECTED, now.toEpochMilliseconds()))
        // 控制台摆的假原因盖过实况
        assertEquals(
            DevicePause.LOW_SPACE,
            tvSubscribeDevicePause(emptyMap(), idle, SelectedCacheLocationState.READY, now.toEpochMilliseconds(), debug = DevicePause.LOW_SPACE),
        )
    }

    @Test
    fun `a pause notice is keyed by the reason and goes where the subscription page row goes`() {
        assertEquals(emptyList(), TvSubscribePausedNotice.noticesOf(null))
        val notice = TvSubscribePausedNotice.noticesOf(DevicePause.UNREACHABLE).single()
        assertEquals("subscription.paused:unreachable", notice.key)
        assertEquals(Notices.UNKNOWN_TIME, notice.atMillis)
        // BT 服务连不上没有能去的地方, 只是告知
        assertNull(TvSubscribePausedNotice.destination(TvSubscribePausedNotice.noticesOf(DevicePause.BT_SERVICE).single()))
        // 控制台上能处理的: 删下载、看数据源; 盘的事在电视上打开
        assertEquals("#cache", tvSubscribePausedConsoleHref(DevicePause.LOW_SPACE))
        assertEquals("#sources", tvSubscribePausedConsoleHref(DevicePause.UNREACHABLE))
        assertNull(tvSubscribePausedConsoleHref(DevicePause.STORAGE_MISSING))
        assertNull(tvSubscribePausedConsoleHref(DevicePause.BT_SERVICE))
    }
}
