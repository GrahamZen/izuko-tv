/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.schedule.EpisodeProblem
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LateSource
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.Res
import me.him188.ani.app.ui.lang.download_rejection_not_found
import me.him188.ani.app.ui.lang.download_rejection_region_denied
import me.him188.ani.app.ui.lang.tv_notice_subscribe_fail_no_info_hint
import me.him188.ani.app.ui.lang.tv_notice_subscribe_fail_stuck_hint
import me.him188.ani.app.ui.lang.tv_notice_detail_user_picked_waiting
import me.him188.ani.app.ui.lang.tv_notice_detail_why_user_picked
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_bt_setting
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_bt_setting_picked
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_found
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_kept
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_looking
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_missing_outside
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_none
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_outside
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_downloads_after
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_playable_after
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_still_downloading
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_source_disabled
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_source_removed
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_switched
import me.him188.ani.app.ui.lang.tv_notice_subscribe_stuck_unreachable
import me.him188.ani.app.ui.lang.tv_subscribe_fail_failed
import me.him188.ani.app.ui.lang.tv_subscribe_fail_release_gone
import me.him188.ani.app.ui.lang.tv_subscribe_fail_no_file
import me.him188.ani.app.ui.lang.tv_subscribe_fail_no_info
import me.him188.ani.app.ui.lang.tv_subscribe_fail_not_on_version
import me.him188.ani.app.ui.lang.tv_subscribe_fail_stuck_bt
import me.him188.ani.app.ui.lang.tv_subscribe_fail_stuck_other
import me.him188.ani.app.ui.lang.tv_subscribe_remind_download_failed
import me.him188.ani.app.ui.lang.tv_subscribe_remind_download_failed_count
import me.him188.ani.app.ui.lang.tv_subscribe_remind_download_stalled
import me.him188.ani.app.ui.lang.tv_subscribe_remind_late
import me.him188.ani.app.ui.lang.tv_subscribe_remind_late_count
import me.him188.ani.app.ui.lang.tv_subscribe_stage_late
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.utils.httpdownloader.DownloadRejection

/**
 * 「出了问题」通知 (产品设计 §11 N3, TvSubscribeNoticeDetails.kt / TvSubscribeStatus.kt): 一集出了问题时右栏按集写的几行、标题、操作,
 * 照领域层给的问题 ([EpisodeProblem]) 写.
 */
class TvSubscribeAttentionCopyTest {
    private val other = OtherVersion(testLineage("web", "other"), "Other")

    private fun stuckOf(problem: EpisodeProblem, sort: String = "10", wanted: Boolean = true) =
        tvSubscribeStuckOf(testProblemEpisode(10, problem, sort = sort, wanted = wanted))!!

    private fun lines(problem: EpisodeProblem, bt: Boolean = false, wanted: Boolean = true) = tvSubscribeStuckLines(stuckOf(problem, wanted = wanted), bt)

    private val late = TvAttentionText(Lang.tv_subscribe_stage_late)
    private val looking = TvAttentionText(Lang.tv_notice_subscribe_stuck_looking, listOf("10"))
    private val playable = TvAttentionText(Lang.tv_notice_subscribe_stuck_playable_after)

    @Test
    fun `an episode is stuck only while its stage is a problem`() {
        assertNull(tvSubscribeStuckOf(testEpisode(10, stage = EpisodeStage.DOWNLOADED, problem = testProblem())))
        assertNull(tvSubscribeStuckOf(testEpisode(10, stage = EpisodeStage.WAITING)))
        val stuck = stuckOf(testProblem(TroubleKind.LATE, sinceMillis = 5))
        assertEquals(TvSubscribePendingReason.LATE, stuck.reason)
        assertNull(stuck.why, "断更不写怎么下不成")
    }

    @Test
    fun `a late episode says what the app did for it`() {
        // 自动下载的另找到了 (J5.1): 照它下
        assertEquals(listOf(late, TvAttentionText(Lang.tv_notice_subscribe_stuck_switched, listOf("10"))), lines(testProblem(TroubleKind.LATE, search = SearchState.FOUND)))
        // 另找没找到: 之后接着找
        assertEquals(listOf(late, TvAttentionText(Lang.tv_notice_subscribe_stuck_none, listOf("10"))), lines(testProblem(TroubleKind.LATE, search = SearchState.NONE)))
        // 别的版本有而不符合偏好: 不替你挑, 写明白
        assertEquals(listOf(late, TvAttentionText(Lang.tv_notice_subscribe_stuck_outside, listOf("10"))), lines(testProblem(TroubleKind.LATE, search = SearchState.OUTSIDE_PREFERENCE)))
        // 还在找: 正在其他版本中查找
        assertEquals(listOf(late, looking), lines(testProblem(TroubleKind.LATE, search = SearchState.LOOKING)))
        // 不下载的作品不另找 (J5.2): 当前版本更新后即可播放; 别的版本已有时再写一句, 没有的不写
        assertEquals(listOf(late, playable, TvAttentionText(Lang.tv_notice_subscribe_stuck_found, listOf("10"))), lines(testProblem(TroubleKind.LATE, elsewhere = other), wanted = false))
        assertEquals(listOf(late, playable), lines(testProblem(TroubleKind.LATE), wanted = false))
        // 自动下载的作品选了「只通知」: 当前版本更新后会自动下载
        val downloads = TvAttentionText(Lang.tv_notice_subscribe_stuck_downloads_after)
        assertEquals(listOf(late, downloads, TvAttentionText(Lang.tv_notice_subscribe_stuck_found, listOf("10"))), lines(testProblem(TroubleKind.LATE, elsewhere = other)))
        assertEquals(listOf(late, downloads), lines(testProblem(TroubleKind.LATE)))
    }

    @Test
    fun `the setting for a late episode is mentioned only for one that is to be downloaded`() {
        assertTrue(tvSubscribeLateActionApplies(stuckOf(testProblem(TroubleKind.LATE, search = SearchState.FOUND))))
        assertTrue(tvSubscribeLateActionApplies(stuckOf(testProblem(TroubleKind.LATE))))
        assertEquals(false, tvSubscribeLateActionApplies(stuckOf(testProblem(TroubleKind.LATE), wanted = false)))
        assertEquals(false, tvSubscribeLateActionApplies(stuckOf(testProblem(search = SearchState.NONE))))
    }

    @Test
    fun `A220 a missing episode with only nonmatching alternatives has a single explanation`() {
        val missing = testProblem(failWhy = FailWhy.NOT_ON_VERSION, search = SearchState.OUTSIDE_PREFERENCE)
        val summary = TvAttentionText(Lang.tv_notice_subscribe_stuck_missing_outside)
        assertEquals(listOf(summary), lines(missing))
        assertEquals(listOf(summary, TvAttentionText(Lang.tv_notice_subscribe_stuck_kept)), lines(missing.copy(keptCopy = true)))
        assertEquals(
            listOf(TvAttentionText(Lang.tv_subscribe_fail_no_file), TvAttentionText(Lang.tv_notice_subscribe_stuck_outside, listOf("10"))),
            lines(missing.copy(failWhy = FailWhy.NO_FILE)),
        )
    }

    @Test
    fun `a late episode whose source cannot be reached says so`() {
        assertEquals(
            listOf(late, TvAttentionText(Lang.tv_notice_subscribe_stuck_unreachable), TvAttentionText(Lang.tv_notice_subscribe_stuck_none, listOf("10"))),
            lines(testProblem(TroubleKind.LATE, lateSource = LateSource.UNREACHABLE, search = SearchState.NONE)),
        )
        // 下不成的不写来源怎么了
        assertNull(stuckOf(testProblem(TroubleKind.FAILED, lateSource = LateSource.UNREACHABLE)).lateSource)
    }

    @Test
    fun `a late episode whose source was disabled or removed says which and where to turn it back on`() {
        // J4.4 停用了: 写可以在数据源管理里重新启用; 删掉了: 只写已删除. 都接在「更新延迟」后面, 应用做了什么照旧
        assertEquals(
            listOf(late, TvAttentionText(Lang.tv_notice_subscribe_stuck_source_disabled), TvAttentionText(Lang.tv_notice_subscribe_stuck_none, listOf("10"))),
            lines(testProblem(TroubleKind.LATE, lateSource = LateSource.DISABLED, search = SearchState.NONE)),
        )
        assertEquals(
            listOf(late, TvAttentionText(Lang.tv_notice_subscribe_stuck_source_removed), looking),
            lines(testProblem(TroubleKind.LATE, lateSource = LateSource.REMOVED, search = SearchState.LOOKING)),
        )
        // 不另找的: 停用了的只写重新启用的指引, 删掉了的等不到, 都不写当前版本更新后即可播放
        assertEquals(
            listOf(late, TvAttentionText(Lang.tv_notice_subscribe_stuck_source_disabled)),
            lines(testProblem(TroubleKind.LATE, lateSource = LateSource.DISABLED)),
        )
        assertEquals(listOf(late, TvAttentionText(Lang.tv_notice_subscribe_stuck_source_removed)), lines(testProblem(TroubleKind.LATE, lateSource = LateSource.REMOVED)))
        assertEquals(LateSource.DISABLED, stuckOf(testProblem(TroubleKind.LATE, lateSource = LateSource.DISABLED)).lateSource)
    }

    @Test
    fun `a failed episode says how it failed and why it was not replaced`() {
        // 应用挑的: 写怎么下不成的, 另找到哪一步照下面那几种 (J6.2)
        assertEquals(
            listOf(TvAttentionWrapped(Lang.tv_notice_subscribe_fail_no_info_hint, TvAttentionText(Lang.tv_subscribe_fail_no_info)), looking),
            lines(testProblem(failWhy = FailWhy.NO_INFO, search = SearchState.LOOKING)),
        )
        // 你挑的资源 (J6.4): 不换; 原来交付过的那份还在的多一句
        val picked = testProblem(failWhy = FailWhy.FAILED, userPicked = true)
        assertEquals(listOf(TvAttentionText(Lang.tv_subscribe_fail_failed), TvAttentionText(Lang.tv_notice_detail_why_user_picked)), lines(picked))
        assertEquals(
            listOf(TvAttentionText(Lang.tv_subscribe_fail_failed), TvAttentionText(Lang.tv_notice_detail_why_user_picked), TvAttentionText(Lang.tv_notice_subscribe_stuck_kept)),
            lines(picked.copy(keptCopy = true)),
        )
        // 自动下载的这一路上没别的了, 另找到了照它下 (J6.2)
        assertEquals(listOf(TvAttentionText(Lang.tv_subscribe_fail_failed), TvAttentionText(Lang.tv_notice_subscribe_stuck_switched, listOf("10"))), lines(testProblem(search = SearchState.FOUND)))
    }

    @Test
    fun `a bt stall says the time limit it was judged by and adds the sentence about the setting`() {
        val stall = testProblem(failWhy = FailWhy.STUCK, stalledAfterHours = 6)
        assertEquals(
            TvAttentionWrapped(Lang.tv_notice_subscribe_fail_stuck_hint, TvAttentionPlural(Res.plurals.tv_subscribe_fail_stuck_bt, 6, listOf(6))),
            lines(stall, bt = true).first(),
        )
        assertTrue(tvSubscribeStuckBtStall(stuckOf(stall)))
        assertFalse(tvSubscribeStuckBtStall(stuckOf(stall.copy(stalledAfterHours = null))), "没带时限的不照这项设置")
        assertFalse(tvSubscribeStuckBtStall(stuckOf(testProblem(TroubleKind.LATE))))
    }

    @Test
    fun `the notice and the episode row give the same reason and the notice adds a likely cause`() {
        // 同一句原因: 订阅详情那一行照 failReasonText, 通知照 tvFailReasonLine, 文案同一份
        assertEquals(TvFailReason.NoInfo, tvSubscribeFailReason(FailWhy.NO_INFO, null, bt = true))
        assertEquals(TvAttentionText(Lang.tv_subscribe_fail_no_info), tvFailReasonLine(TvFailReason.NoInfo))
        assertEquals("no info", testHeroTexts.failReasonText(TvFailReason.NoInfo))
        // 订阅的 BT 照判的那一档时限; 没带时限的 BT 照 2 小时; 网盘、在线照它们自己的 30 分钟
        assertEquals(TvFailReason.Stalled(6), tvSubscribeFailReason(FailWhy.STUCK, 6, bt = true))
        assertEquals(TvFailReason.Stalled(2), tvSubscribeFailReason(FailWhy.STUCK, null, bt = true))
        assertEquals(TvFailReason.Stalled(null), tvSubscribeFailReason(FailWhy.STUCK, null, bt = false))
        assertEquals(TvAttentionPlural(Res.plurals.tv_subscribe_fail_stuck_bt, 6, listOf(6)), tvFailReasonLine(TvFailReason.Stalled(6)))
        assertEquals(TvAttentionText(Lang.tv_subscribe_fail_stuck_other), tvFailReasonLine(TvFailReason.Stalled(null)))
        assertEquals("stalled 6 hours", testHeroTexts.failReasonText(TvFailReason.Stalled(6)))
        assertEquals("stalled 1 hour", testHeroTexts.failReasonText(TvFailReason.Stalled(1)))
        assertEquals("stalled", testHeroTexts.failReasonText(TvFailReason.Stalled(null)))
        // 别的 (没记原因的也是): 下载出错
        assertEquals(TvFailReason.Failed, tvSubscribeFailReason(FailWhy.FAILED, null, bt = false))
        assertEquals(TvFailReason.Failed, tvSubscribeFailReason(null, null, bt = false))
        assertEquals(TvAttentionText(Lang.tv_subscribe_fail_failed), tvFailReasonLine(TvFailReason.Failed))
        assertEquals("failed", testHeroTexts.failReasonText(TvFailReason.Failed))
        // 你挑的资源取不回来: 同一句, 不接后半句, 不落成下载出错
        assertEquals(TvFailReason.ReleaseGone, tvSubscribeFailReason(FailWhy.RELEASE_GONE, null, bt = true))
        assertEquals(TvAttentionText(Lang.tv_subscribe_fail_release_gone), tvFailReasonLine(TvFailReason.ReleaseGone))
        assertEquals(tvFailReasonLine(TvFailReason.ReleaseGone), tvFailReasonNoticeLine(TvFailReason.ReleaseGone))
        assertEquals("release gone", testHeroTexts.failReasonText(TvFailReason.ReleaseGone))
        // 种子里没有这一集: 通知与详情写同一句
        assertEquals(TvFailReason.NoFile, tvSubscribeFailReason(FailWhy.NO_FILE, null, bt = true))
        assertEquals(TvAttentionText(Lang.tv_subscribe_fail_no_file), tvFailReasonNoticeLine(TvFailReason.NoFile))
        assertEquals("no file", testHeroTexts.failReasonText(TvFailReason.NoFile))
        // 你要的旧集当前版本没有
        assertEquals(TvFailReason.NotOnVersion, tvSubscribeFailReason(FailWhy.NOT_ON_VERSION, null, bt = true))
        assertEquals(TvAttentionText(Lang.tv_subscribe_fail_not_on_version), tvFailReasonNoticeLine(TvFailReason.NotOnVersion))
        assertEquals("not on version", testHeroTexts.failReasonText(TvFailReason.NotOnVersion))
        // 通知: 拿不到种子信息、BT 没进度的在这句原因后面多半句可能的缘故; 网盘与在线没进度的、别的只写原因
        assertEquals(TvAttentionWrapped(Lang.tv_notice_subscribe_fail_no_info_hint, tvFailReasonLine(TvFailReason.NoInfo)), tvFailReasonNoticeLine(TvFailReason.NoInfo))
        assertEquals(TvAttentionWrapped(Lang.tv_notice_subscribe_fail_stuck_hint, tvFailReasonLine(TvFailReason.Stalled(6))), tvFailReasonNoticeLine(TvFailReason.Stalled(6)))
        assertEquals(tvFailReasonLine(TvFailReason.Stalled(null)), tvFailReasonNoticeLine(TvFailReason.Stalled(null)))
        assertEquals(tvFailReasonLine(TvFailReason.Failed), tvFailReasonNoticeLine(TvFailReason.Failed))
    }

    @Test
    fun `a rejected link gives the same reason on the notice and the episode row without a likely cause`() {
        // 调度记的四种被拒各对应一句
        assertEquals(TvFailReason.Rejected(DownloadRejection.REGION_DENIED), tvSubscribeFailReason(FailWhy.REGION_DENIED, null, bt = false))
        assertEquals(TvFailReason.Rejected(DownloadRejection.FORBIDDEN), tvSubscribeFailReason(FailWhy.FORBIDDEN, null, bt = false))
        assertEquals(TvFailReason.Rejected(DownloadRejection.NOT_FOUND), tvSubscribeFailReason(FailWhy.LINK_GONE, null, bt = false))
        assertEquals(TvFailReason.Rejected(DownloadRejection.CERTIFICATE_UNTRUSTED), tvSubscribeFailReason(FailWhy.CERT_UNTRUSTED, null, bt = false))
        val region = TvFailReason.Rejected(DownloadRejection.REGION_DENIED)
        assertEquals(TvAttentionText(Lang.download_rejection_region_denied), tvFailReasonLine(region))
        assertEquals(TvAttentionText(Lang.download_rejection_not_found), tvFailReasonLine(TvFailReason.Rejected(DownloadRejection.NOT_FOUND)))
        assertEquals("region denied", testHeroTexts.failReasonText(region))
        assertEquals("link gone", testHeroTexts.failReasonText(TvFailReason.Rejected(DownloadRejection.NOT_FOUND)))
        // 原因已经说清, 通知不接半句
        assertEquals(tvFailReasonLine(region), tvFailReasonNoticeLine(region))
    }

    @Test
    fun `a picked release still downloading after a stall says the download goes on`() {
        // J6.4 你挑的、没进度 (BT 没进度、拿不到种子信息), 那一份还在下 (领域层的 leftDownloading): 同一句里说下载仍在进行
        val stall = testProblem(failWhy = FailWhy.STUCK, stalledAfterHours = 2, userPicked = true, leftDownloading = true)
        assertTrue(tvSubscribeStuckWaits(stuckOf(stall)))
        assertEquals(TvAttentionText(Lang.tv_notice_detail_user_picked_waiting), lines(stall, bt = true)[1])
        assertEquals(2, lines(stall, bt = true).size, "你挑的不另接原来的资源那句")
        val noInfo = testProblem(failWhy = FailWhy.NO_INFO, userPicked = true, leftDownloading = true)
        assertTrue(tvSubscribeStuckWaits(stuckOf(noInfo)))
        assertEquals(TvAttentionText(Lang.tv_notice_detail_user_picked_waiting), lines(noInfo)[1])
        // 那一份已经不在了、下到一半出错、建不成的: 照下载失败
        assertFalse(tvSubscribeStuckWaits(stuckOf(stall.copy(leftDownloading = false))))
        assertEquals(TvAttentionText(Lang.tv_notice_detail_why_user_picked), lines(stall.copy(leftDownloading = false), bt = true)[1])
        assertFalse(tvSubscribeStuckWaits(stuckOf(testProblem(failWhy = FailWhy.FAILED, userPicked = true))))
        // 断更的不算
        assertFalse(tvSubscribeStuckWaits(stuckOf(testProblem(TroubleKind.LATE, leftDownloading = true))))
    }

    @Test
    fun `a release the app picked keeps downloading until a replacement is found`() {
        val reason = TvAttentionWrapped(Lang.tv_notice_subscribe_fail_stuck_hint, TvAttentionPlural(Res.plurals.tv_subscribe_fail_stuck_bt, 2, listOf(2)))
        val downloading = TvAttentionText(Lang.tv_notice_subscribe_stuck_still_downloading)
        val stall = testProblem(failWhy = FailWhy.STUCK, stalledAfterHours = 2, leftDownloading = true)
        // J6.2 另找着、其他版本也还没有: 原来的资源仍在下载
        assertEquals(listOf(reason, looking, downloading), lines(stall.copy(search = SearchState.LOOKING), bt = true))
        assertEquals(listOf(reason, TvAttentionText(Lang.tv_notice_subscribe_stuck_none, listOf("10")), downloading), lines(stall.copy(search = SearchState.NONE), bt = true))
        // 另找到了: 写换了, 标题照下载失败
        val found = stall.copy(search = SearchState.FOUND)
        assertFalse(tvSubscribeStuckWaits(stuckOf(found)))
        assertEquals(listOf(reason, TvAttentionText(Lang.tv_notice_subscribe_stuck_switched, listOf("10"))), lines(found, bt = true))
    }

    @Test
    fun `the stall time limit sentence says what never changes for the releases it judged`() {
        val picked = stuckOf(testProblem(failWhy = FailWhy.STUCK, stalledAfterHours = 2, userPicked = true, leftDownloading = true), "3")
        val byApp = stuckOf(testProblem(failWhy = FailWhy.STUCK, stalledAfterHours = 2, leftDownloading = true), "4")
        // 都是你挑的: 不限只是不再提醒; 有应用挑的: 不再提醒, 也不自动更换
        assertEquals(Lang.tv_notice_subscribe_stuck_bt_setting_picked, tvSubscribeBtStallSentence(listOf(picked)))
        assertEquals(Lang.tv_notice_subscribe_stuck_bt_setting_picked, tvSubscribeBtStallSentence(listOf(stuckOf(testProblem(failWhy = FailWhy.STUCK, stalledAfterHours = 2, userPicked = true)))))
        assertEquals(Lang.tv_notice_subscribe_stuck_bt_setting, tvSubscribeBtStallSentence(listOf(picked, byApp)))
        assertEquals(Lang.tv_notice_subscribe_stuck_bt_setting, tvSubscribeBtStallSentence(listOf(byApp)))
        // 没照这项设置判的不接
        assertNull(tvSubscribeBtStallSentence(listOf(stuckOf(testProblem(failWhy = FailWhy.NO_INFO, userPicked = true, leftDownloading = true)))))
    }

    @Test
    fun `the heading follows the earliest episode`() {
        val attention = TvSubscribeAttention(listOf(stuckOf(testProblem(TroubleKind.LATE), "3"), stuckOf(testProblem(), "4"), stuckOf(testProblem(TroubleKind.LATE), "5")))
        assertEquals(TvAttentionText(Lang.tv_subscribe_remind_late, listOf("3、5")), tvSubscribeAttentionHeading(attention, "、"))
        assertEquals(TvAttentionText(Lang.tv_subscribe_remind_download_failed, listOf("4")), tvSubscribeAttentionHeading(TvSubscribeAttention(listOf(stuckOf(testProblem(), "4"))), "、"))
        // 那一份还在下的写下载停滞 (你挑的、应用挑的一样), 集号只算同一种写法的
        val waiting = stuckOf(testProblem(failWhy = FailWhy.STUCK, stalledAfterHours = 2, userPicked = true, leftDownloading = true), "6")
        val byApp = stuckOf(testProblem(failWhy = FailWhy.NO_INFO, leftDownloading = true), "8")
        val failed = stuckOf(testProblem(), "7")
        assertEquals(TvAttentionText(Lang.tv_subscribe_remind_download_stalled, listOf("6、8")), tvSubscribeAttentionHeading(TvSubscribeAttention(listOf(waiting, failed, byApp)), "、"))
        assertEquals(TvAttentionText(Lang.tv_subscribe_remind_download_failed, listOf("7")), tvSubscribeAttentionHeading(TvSubscribeAttention(listOf(failed, waiting, byApp)), "、"))
    }

    @Test
    fun `consecutive episodes in the heading are written as one run and more than three runs as a count`() {
        fun failed(vararg sorts: String) = TvSubscribeAttention(sorts.map { stuckOf(testProblem(), it) })
        val all = (1..24).map { it.toString().padStart(2, '0') }
        assertEquals(TvAttentionText(Lang.tv_subscribe_remind_download_failed, listOf("01–24")), tvSubscribeAttentionHeading(failed(*all.toTypedArray()), "、"))
        assertEquals("01–02", tvSubscribeReminderSorts(listOf("01", "02"), "、"))
        assertEquals("01–05、07、09–12", tvSubscribeReminderSorts(listOf("01", "02", "03", "04", "05", "07", "09", "10", "11", "12"), "、"))
        // 半集与特别篇不和整数集连成一段
        assertEquals("12、12.5、13", tvSubscribeReminderSorts(listOf("12", "12.5", "13"), "、"))
        assertEquals("01–02、SP1", tvSubscribeReminderSorts(listOf("01", "02", "SP1"), "、"))
        // 多于三段不写集号, 写一共几集
        assertNull(tvSubscribeReminderSorts(listOf("01", "03", "05", "07"), "、"))
        assertEquals(TvAttentionText(Lang.tv_subscribe_remind_download_failed_count, listOf(4)), tvSubscribeAttentionHeading(failed("01", "03", "05", "07"), "、"))
        val late = TvSubscribeAttention(listOf("02", "04", "06", "08", "09").map { stuckOf(testProblem(TroubleKind.LATE), it) })
        assertEquals(TvAttentionText(Lang.tv_subscribe_remind_late_count, listOf(5)), tvSubscribeAttentionHeading(late, "、"))
    }

    @Test
    fun `playing from another version is offered only when another version has it`() {
        val withOther = stuckOf(testProblem(TroubleKind.LATE, elsewhere = other))
        val without = stuckOf(testProblem(TroubleKind.LATE))
        val all = listOf(TvSubscribeAttentionAction.PLAY, TvSubscribeAttentionAction.EPISODE, TvSubscribeAttentionAction.VERSIONS)
        val rest = listOf(TvSubscribeAttentionAction.EPISODE, TvSubscribeAttentionAction.VERSIONS)
        assertEquals(all, tvSubscribeAttentionActions(TvSubscribeAttention(listOf(withOther))))
        assertEquals(rest, tvSubscribeAttentionActions(TvSubscribeAttention(listOf(without))))
    }

    @Test
    fun `the text inputs change with the problem but not with download progress`() {
        fun inputs(vararg episodes: EpisodeStatus) = tvSubscribeAttentionTextInputs(testStatus(testSubject(1, *episodes)))
        val base = testProblemEpisode(10, testProblem(TroubleKind.LATE)).copy(download = testDownload(progress = 0.1f))
        assertEquals(inputs(base), inputs(base.copy(download = testDownload(progress = 0.5f))))
        assertTrue(inputs(base) != inputs(base.copy(problem = base.problem!!.copy(search = SearchState.FOUND))))
        assertTrue(inputs(base) != inputs(base.copy(problem = base.problem!!.copy(elsewhere = other))))
        val missing = testProblemEpisode(10, testProblem(failWhy = FailWhy.NOT_ON_VERSION, search = SearchState.OUTSIDE_PREFERENCE))
        assertTrue(inputs(missing) != inputs(missing.copy(download = testDownload())))
        assertNull(tvSubscribeAttentionTextInputs(null))
    }
}
