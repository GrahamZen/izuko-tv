/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import me.him188.ani.app.domain.subscription.schedule.CopyOwner
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.ui.downloads.TvSubscribeAttention
import me.him188.ani.app.ui.downloads.TvSubscribeAttentionAction
import me.him188.ani.app.ui.downloads.TvSubscribePendingReason
import me.him188.ani.app.ui.downloads.TvSubscribePendingWork
import me.him188.ani.app.ui.downloads.TvSubscribeStuckEpisode
import me.him188.ani.app.ui.downloads.testCopy
import me.him188.ani.app.ui.downloads.testDownload
import me.him188.ani.app.ui.downloads.testPicked
import me.him188.ani.app.ui.downloads.testProblem
import me.him188.ani.app.ui.downloads.testProblemEpisode
import me.him188.ani.app.ui.downloads.testStatus
import me.him188.ani.app.ui.downloads.testSubject
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionActionLabel
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionActions
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionNow
import me.him188.ani.app.ui.downloads.tvSubscribeAttentionQuickLabel
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_remind_choose
import me.him188.ani.app.ui.lang.tv_subscribe_remind_choose_episode
import me.him188.ani.app.ui.lang.tv_subscribe_remind_replace
import me.him188.ani.app.ui.lang.tv_subscribe_remind_replace_episode
import me.him188.ani.app.ui.lang.video_player_play
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/** 通知横幅上短按直接做哪一个 ([tvNoticeQuickAction]; docs/contributing/code/notices.md 5.1). */
class TvNoticeQuickActionTest {
    private val run = TvNoticeDestination.Run { }

    @Test
    fun `a short press does the first action when it allows that`() {
        val play = TvNoticeAction("播放第 8 集", run, quick = "播放")
        val details = TvNoticeAction("作品详情", run)
        assertSame(play, tvNoticeQuickAction(listOf(play, details)))
    }

    @Test
    fun `a first action that needs reading first leaves the short press to open the notices`() {
        // 如新版本的「自动更新」: 后面的「查看详情」能一按就做也不往后找
        val update = TvNoticeAction("自动更新", run)
        val details = TvNoticeAction("查看详情", run, quick = "查看")
        assertNull(tvNoticeQuickAction(listOf(update, details)))
        assertNull(tvNoticeQuickAction(emptyList()))
    }

    @Test
    fun `stuck episodes open the release picker or play on a short press`() {
        fun quickOf(attention: TvSubscribeAttention) = tvSubscribeAttentionQuickLabel(tvSubscribeAttentionActions(attention).first(), attention).resource
        // 断更的这一集本机还没有: 写选择资源 (资源列表是「下载第 N 集」); 下不成的手上有那一份: 写更换资源
        val episodes = listOf(TvSubscribeStuckEpisode(108, "8", TvSubscribePendingReason.LATE))
        assertEquals(Lang.tv_subscribe_remind_choose, quickOf(TvSubscribeAttention(episodes)))
        assertEquals(Lang.tv_subscribe_remind_choose, quickOf(TvSubscribeAttention(episodes, downloads = false)), "别的版本也没有: 不播放")
        val failed = listOf(TvSubscribeStuckEpisode(108, "8", TvSubscribePendingReason.FAILED))
        assertEquals(Lang.tv_subscribe_remind_replace, quickOf(TvSubscribeAttention(failed)))
        assertEquals(
            Lang.tv_subscribe_remind_choose_episode,
            tvSubscribeAttentionActionLabel(TvSubscribeAttentionAction.EPISODE, TvSubscribeAttention(episodes)).resource,
        )
        assertEquals(
            Lang.tv_subscribe_remind_replace_episode,
            tvSubscribeAttentionActionLabel(TvSubscribeAttentionAction.EPISODE, TvSubscribeAttention(failed)).resource,
        )
        // 不下载的、别的版本有这一集: 先是播放
        val elsewhere = episodes.map { it.copy(otherVersion = OtherVersion(testPicked("Other").lineage, "Other")) }
        assertEquals(Lang.video_player_play, quickOf(TvSubscribeAttention(elsewhere, downloads = false)))
    }

    @Test
    fun `A220 the banner and detail offer to choose a resource until there is one to replace`() {
        val problem = testProblem(failWhy = FailWhy.NOT_ON_VERSION, search = SearchState.OUTSIDE_PREFERENCE)
        val missing = testProblemEpisode(108, problem, sort = "8")
        val failed = TvSubscribeAttention(listOf(TvSubscribeStuckEpisode(108, "8", TvSubscribePendingReason.FAILED)))
        fun live(episode: EpisodeStatus, recorded: TvSubscribeAttention = failed) =
            tvSubscribeAttentionNow(1, recorded, testStatus(testSubject(1, episode)))
        fun checkLabels(attention: TvSubscribeAttention, replace: Boolean) {
            val action = TvSubscribeAttentionAction.EPISODE
            val label = tvSubscribeAttentionActionLabel(action, attention)
            assertEquals(if (replace) Lang.tv_subscribe_remind_replace_episode else Lang.tv_subscribe_remind_choose_episode, label.resource)
            assertEquals(listOf("8"), label.args)
            assertEquals(if (replace) Lang.tv_subscribe_remind_replace else Lang.tv_subscribe_remind_choose, tvSubscribeAttentionQuickLabel(action, attention).resource)
        }

        val choose = live(missing)
        checkLabels(choose, replace = false)
        val notice = TvSubscribeAttentionNotice.noticesOf(listOf(TvSubscribePendingWork(1, "One", choose))).single()
        val recorded = assertNotNull(TvSubscribeAttentionNotice.attentionOf(notice))
        checkLabels(tvSubscribeAttentionNow(1, recorded, null), replace = false)
        checkLabels(live(missing.copy(copies = listOf(testCopy("old", CopyOwner.OTHER))), recorded), replace = true)
        checkLabels(live(missing.copy(download = testDownload()), recorded), replace = true)
        checkLabels(live(testProblemEpisode(108, sort = "8"), recorded), replace = true)
    }
}
