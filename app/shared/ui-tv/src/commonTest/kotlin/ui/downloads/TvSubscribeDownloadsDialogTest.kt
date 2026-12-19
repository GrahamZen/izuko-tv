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
import kotlinx.datetime.TimeZone
import me.him188.ani.app.domain.subscription.schedule.CopyOwner
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_all_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_from
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_from_all_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_from_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_dl_download_new_copy
import me.him188.ani.app.ui.lang.tv_subscribe_dl_toast_auto_off
import me.him188.ani.app.ui.lang.tv_subscribe_dl_toast_auto_off_stopped
import me.him188.ani.app.ui.lang.tv_subscribe_dl_toast_auto_on
import me.him188.ani.app.ui.lang.tv_subscribe_review_toast_failed

/** 订阅详情的下载管理: 一集归哪一类、筛选、勾着的按「下载」「删除」各办什么 (产品设计 §12 下载管理, §7.3 操作表). */
class TvSubscribeDownloadsDialogTest {
    /** 一集: 归哪一类 [group], 本机有没有能删的 [deletable] (一共 [bytes], 不知道多大为 null) */
    private fun item(id: Int, group: TvDownloadGroup, deletable: Boolean = false, bytes: Long? = 0, watched: Boolean = false) =
        TvDownloadItem(id, "0$id", "", watched, group, deletable = deletable, deleteBytes = bytes)

    /**
     * 第 1 集没下; 第 2 集在下; 第 3 集在等更新 (要下而还没有一份); 第 4、5 集下好了 (400、500 字节), 第 4 集看过;
     * 第 6 集记着下好了, 本机的各份还没读出来
     */
    private val items = listOf(
        item(1, TvDownloadGroup.NONE),
        item(2, TvDownloadGroup.ACTIVE),
        item(3, TvDownloadGroup.ACTIVE),
        item(4, TvDownloadGroup.DONE, deletable = true, bytes = 400, watched = true),
        item(5, TvDownloadGroup.DONE, deletable = true, bytes = 500),
        item(6, TvDownloadGroup.DONE),
    )

    @Test
    fun `download takes the episodes not downloaded and delete takes the ones on this device`() {
        val actions = tvDownloadActionsOf(items, (1..6).toSet())
        // 下载只办没下、也不在要下的里的; 下好的不再下
        assertEquals(setOf(1), actions.download)
        // 删除: 要下而还没下好的取消, 本机有的删掉
        assertEquals(setOf(2, 3), actions.cancel)
        assertEquals(setOf(4, 5), actions.delete)
        assertEquals(setOf(2, 3, 4, 5), actions.removing)
        assertEquals(2, actions.finished)
        assertEquals(900L, actions.deleteBytes)
    }

    @Test
    fun `a downloaded episode without a readable copy does nothing`() {
        // 记着下好了、本机的各份还没读出来
        assertEquals(TvDownloadActions(), tvDownloadActionsOf(items, setOf(6)))
    }

    @Test
    fun `an episode with only another version downloaded is downloaded again in the current version`() {
        // 第 9 集下好的只是别的版本的; 第 6 集下好的是此刻那一路的
        val otherOnly = item(9, TvDownloadGroup.DONE, deletable = true, bytes = 900).copy(otherVersionOnly = true)
        val actions = tvDownloadActionsOf(items + otherOnly, setOf(6, 9))
        // 「下载」算上第 9 集 (按钮不灰、集数含它), 第 6 集照旧不下
        assertEquals(setOf(9), actions.download)
        assertEquals(setOf(9), actions.newCopies)
        // 「删除」照旧删本机那份
        assertEquals(setOf(9), actions.delete)
        // 跟没下的一起勾: 一起下, 只有第 9 集是另下一份
        val both = tvDownloadActionsOf(items + otherOnly, setOf(1, 9))
        assertEquals(setOf(1, 9), both.download)
        assertEquals(setOf(9), both.newCopies)
    }

    @Test
    fun `the download sentence names new copies once and says these when all are new copies`() {
        // 全是另下一份: 不写「下载 4 集，其中 4 集」
        assertEquals(Lang.tv_subscribe_dl_download_all_new_copy to listOf<Any>(4), tvDownloadsDownloadSentence(4, 4, null))
        assertEquals(Lang.tv_subscribe_dl_download_from_all_new_copy to listOf<Any>("Group", 4), tvDownloadsDownloadSentence(4, 4, "Group"))
        // 只有一部分是另下一份
        assertEquals(Lang.tv_subscribe_dl_download_new_copy to listOf<Any>(5, 2), tvDownloadsDownloadSentence(5, 2, null))
        assertEquals(Lang.tv_subscribe_dl_download_from_new_copy to listOf<Any>("Group", 5, 2), tvDownloadsDownloadSentence(5, 2, "Group"))
        // 没有另下一份
        assertEquals(Lang.tv_subscribe_dl_download to listOf<Any>(3), tvDownloadsDownloadSentence(3, 0, null))
        assertEquals(Lang.tv_subscribe_dl_download_from to listOf<Any>("Group", 3), tvDownloadsDownloadSentence(3, 0, "Group"))
    }

    @Test
    fun `a row knows its episode has only another version downloaded`() {
        val state = testSubjectOf(
            mapOf(
                104 to testEpisode(0, sort = "04", stage = EpisodeStage.DOWNLOADED, copies = listOf(testCopy("c4", totalBytes = 400))).copy(otherVersionOnly = true),
                105 to testEpisode(0, sort = "05", stage = EpisodeStage.DOWNLOADED, copies = listOf(testCopy("c5", totalBytes = 500))),
            ),
        )
        val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), state), emptyList(), 0, TimeZone.UTC)
        val byId = tvDownloadItems(input, testHeroTexts).associateBy { it.episodeId }
        assertEquals(true, byId.getValue(104).otherVersionOnly)
        assertEquals(false, byId.getValue(105).otherVersionOnly)
        assertEquals(setOf(104), tvDownloadActionsOf(byId.values.toList(), setOf(104, 105)).download)
    }

    @Test
    fun `A204 A205 a pending new copy says it is waiting and deleting takes the old download with it`() {
        fun done(owner: CopyOwner, wanted: Boolean) = testEpisode(
            0, stage = EpisodeStage.DOWNLOADED, wanted = wanted, copies = listOf(testCopy("file", owner = owner, totalBytes = 400)),
        )
        val state = testSubjectOf(
            mapOf(
                101 to done(CopyOwner.OTHER, wanted = true),
                102 to done(CopyOwner.EARLIER_SUBSCRIPTION, wanted = true),
                103 to done(CopyOwner.THIS_SUBSCRIPTION, wanted = true),
                104 to done(CopyOwner.OTHER, wanted = false),
            ),
        )
        val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), state), emptyList(), 0, TimeZone.UTC)
        val rows = tvDownloadItems(input, testHeroTexts)
        assertEquals(setOf(TvDownloadGroup.DONE), rows.map { it.group }.toSet())
        // 在等另下的那一份的写明在等, 没在等的照旧写已下载
        val status = rows.associate { it.episodeId to it.status }
        for (id in listOf(101, 102, 103)) assertEquals(testHeroTexts.awaitingNewCopy, status[id], "$id")
        assertEquals(testHeroTexts.stages[EpisodeStage.DOWNLOADED], status[104])
        // 谁下的都删; 只想取消另下的那一份在单集详情里按「取消下载」
        val actions = tvDownloadActionsOf(rows, setOf(101, 102, 103, 104))
        assertEquals(emptySet(), actions.cancel)
        assertEquals(setOf(101, 102, 103, 104), actions.delete)
        assertEquals(emptySet(), actions.download)
        assertEquals(1600L, actions.deleteBytes)
    }

    @Test
    fun `an episode being replaced with its old copy kept is deleted not cancelled`() {
        // 换资源: 订阅下好的旧份还在, 新的一份在下
        val replacing = item(7, TvDownloadGroup.ACTIVE, deletable = true, bytes = 700)
        val actions = tvDownloadActionsOf(items + replacing, setOf(7))
        assertEquals(emptySet(), actions.cancel)
        assertEquals(setOf(7), actions.delete)
        assertEquals(700L, actions.deleteBytes)
    }

    @Test
    fun `a downloaded episode of unknown size leaves the sizes out`() {
        // 第 8 集下好的那份在没接上的盘上, 也不知道多大
        val unknown = item(8, TvDownloadGroup.DONE, deletable = true, bytes = null)
        assertNull(tvDownloadActionsOf(items + unknown, setOf(5, 8)).deleteBytes)
        // 没勾它的照常加
        assertEquals(500L, tvDownloadActionsOf(items + unknown, setOf(5)).deleteBytes)
    }

    @Test
    fun `a subscription download the user paused says paused everywhere and shows no speed`() {
        // 订阅在下第 8 集, 用户在缓存页里停在 40%: 下载管理、行上、卡上都写已暂停, 不写速度
        val copy = TvSubscribeDownload(108, "c8", "m8", completed = false, totalBytes = 100, progress = 0.4f, speedBytes = 0)
        fun state(pausedByUser: Boolean) = testSubjectOf(
            mapOf(108 to testEpisode(0, sort = "08", stage = EpisodeStage.DOWNLOADING, download = testDownload("m8", progress = 0.4f, pausedByUser = pausedByUser))),
        )
        fun item(pausedByUser: Boolean) =
            tvDownloadItems(TvSubscribeHeroInput(testSubscribed(testSubscription(), state(pausedByUser)), listOf(copy), 0, TimeZone.UTC), testHeroTexts).single()
        assertEquals("paused 40%", item(pausedByUser = true).status)
        assertNull(item(pausedByUser = true).speedBytes)
        assertEquals(TvSubscribeShownProgress(0.4f, paused = true), tvSubscribeProgressOf(listOf(copy), state(true).episodes.associateBy { it.episodeId })[108])
        // 没停的照写下载中与速度
        assertEquals("downloading 40%", item(pausedByUser = false).status)
        assertEquals(0L, item(pausedByUser = false).speedBytes)
    }

    @Test
    fun `A205 an item can be deleted for every copy except the one this subscription is downloading`() {
        val state = testSubjectOf(
            mapOf(
                104 to testEpisode(0, sort = "04", stage = EpisodeStage.DOWNLOADED, copies = listOf(testCopy("c4", totalBytes = 400))),
                105 to testEpisode(0, sort = "05", stage = EpisodeStage.DOWNLOADED, copies = listOf(testCopy("c5", owner = CopyOwner.OTHER, totalBytes = 500))),
                106 to testEpisode(0, sort = "06", stage = EpisodeStage.DOWNLOADED, copies = listOf(testCopy("c6", owner = CopyOwner.EARLIER_SUBSCRIPTION, totalBytes = 600))),
                107 to testEpisode(0, sort = "07", stage = EpisodeStage.DOWNLOADING, copies = listOf(testCopy("c7", finished = false, totalBytes = 700))),
                108 to testEpisode(
                    0, sort = "08", stage = EpisodeStage.AVAILABLE, wanted = false,
                    copies = listOf(testCopy("c8", owner = CopyOwner.OTHER, finished = false, totalBytes = 800).copy(progress = 0.5f)),
                ),
            ),
        )
        val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), state), emptyList(), 0, TimeZone.UTC)
        val listed = tvDownloadItems(input, testHeroTexts)
        val byId = listed.associateBy { it.episodeId }
        assertEquals(true, byId.getValue(104).deletable)
        assertEquals(400L, byId.getValue(104).deleteBytes)
        // 别处缓存的、以前的订阅下的: 归已下载, 一样删
        for ((id, bytes) in listOf(105 to 500L, 106 to 600L)) {
            assertEquals(TvDownloadGroup.DONE, byId.getValue(id).group, "$id")
            assertEquals(true, byId.getValue(id).deletable, "$id")
            assertEquals(bytes, byId.getValue(id).deleteBytes, "$id")
        }
        // 你自己缓存的、没下完的也能删, 大小照下到的算
        assertEquals(true, byId.getValue(108).deletable)
        assertEquals(400L, byId.getValue(108).deleteBytes)
        // 订阅在下、还没下完的: 下载中, 删除那一颗取消它
        assertEquals(TvDownloadGroup.ACTIVE, byId.getValue(107).group)
        assertEquals(false, byId.getValue(107).deletable)
        // 已播出的一集都列, 按集号先后
        assertEquals(listOf(104, 105, 106, 107), listed.map { it.episodeId } - 108)
    }

    @Test
    fun `A204 a new copy that is not created yet does not show the size and name of the old copy`() {
        // 另下一份: 新的那条交给下载那边了、还没建起来, 本机只有下好的旧份
        val old = TvSubscribeDownload(
            107, "c7", "old-7", completed = true, totalBytes = 400, progress = 1f, speedBytes = 0, media = testMedia("old-7", alliance = "OldGroup"),
        )
        val state = testEpisode(0, sort = "07", stage = EpisodeStage.DOWNLOADING, wanted = true, copies = listOf(testCopy("c7", owner = CopyOwner.OTHER, mediaId = "old-7")))
        val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), testSubjectOf(mapOf(107 to state))), listOf(old), 0, TimeZone.UTC)
        val item = tvDownloadItems(input, testHeroTexts, requested = mapOf(107 to testMedia("new-7", alliance = "NewGroup"))).single()
        assertEquals("", item.fact)
        assertEquals("NewGroup 1080P", item.resource)
        assertEquals("", tvDownloadItems(input, testHeroTexts).single().resource)
    }

    @Test
    fun `a failed episode names the resource the subscription asked for and not another copy`() {
        // 订阅挑的那条 (在线源的一条线路) 下不成; 本机另有一份别处缓存的在下 (1%, 另一个字幕组)
        val asked = testMedia("web-7", alliance = "Line3")
        val other = TvSubscribeDownload(
            107, "c7", "bt-7", completed = false, totalBytes = 100, progress = 0.01f, speedBytes = 0,
            media = testMedia("bt-7", alliance = "OtherGroup"),
        )
        val failed = testProblemEpisode(107, sort = "07").copy(copies = listOf(testCopy("c7", owner = CopyOwner.OTHER, finished = false, mediaId = "bt-7")))
        val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), testSubjectOf(mapOf(107 to failed))), listOf(other), 0, TimeZone.UTC)
        val item = tvDownloadItems(input, testHeroTexts, requested = mapOf(107 to asked)).single()
        // 行上是原因 + 订阅那条的名字, 不写速度; 本机另一份的名字与速度不混进来
        assertEquals(testHeroTexts.failReasonText(tvSubscribeFailReason(FailWhy.FAILED, null, bt = false)), item.status)
        assertEquals("Line3 1080P", item.resource)
        assertNull(item.speedBytes)
        // 不知道订阅那条是哪一条时不写名字, 也不写本机另一份的
        assertEquals("", tvDownloadItems(input, testHeroTexts).single().resource)
    }

    @Test
    fun `an episode waiting for torrent info says so with no percent speed or warning anywhere`() {
        // 订阅在下第 8 集, BT 还在获取种子信息 (下载那边推来的 awaitingInfo): 不知道多大, 一个字节都没下
        val waiting = TvSubscribeDownload(108, "c8", "m8", completed = false, totalBytes = null, progress = 0f, speedBytes = 0)
        fun state(awaitingInfo: Boolean) = testSubjectOf(
            mapOf(108 to testEpisode(108, sort = "08", stage = EpisodeStage.DOWNLOADING, download = testDownload("m8", bt = true, awaitingInfo = awaitingInfo))),
        )
        fun input(awaitingInfo: Boolean, copy: TvSubscribeDownload) =
            TvSubscribeHeroInput(testSubscribed(testSubscription(), state(awaitingInfo)), listOf(copy), 0, TimeZone.UTC)

        // 下载管理: 写这一句, 不写速度 (0 B/s 会标提醒色), 不是要处理的
        val item = tvDownloadItems(input(awaitingInfo = true, waiting), testHeroTexts).single()
        assertEquals("fetching torrent info", item.status)
        assertNull(item.speedBytes)
        assertEquals(false, item.warn)
        // 订阅详情这一集那一行: 同一句, 不画进度条、不写还要多久
        val row = tvSubscribeEpisodeStatus(input(awaitingInfo = true, waiting), tvSubscribeEpisodes(input(awaitingInfo = true, waiting)).single(), testHeroTexts)
        assertEquals("fetching torrent info", row.text)
        assertNull(row.progress)
        assertEquals("", row.fact)
        // 卡上、播放键底下读同一个判断
        assertEquals(TvSubscribeShownProgress(0f, awaitingInfo = true), tvSubscribeProgressOf(listOf(waiting), state(true).episodes.associateBy { it.episodeId })[108])

        // 拿到信息开始下了: 回到「下载中 N%」, 照常写速度
        val started = waiting.copy(totalBytes = 1000, progress = 0.3f, speedBytes = 512)
        val after = tvDownloadItems(input(awaitingInfo = false, started), testHeroTexts).single()
        assertEquals("downloading 30%", after.status)
        assertEquals(512L, after.speedBytes)
    }

    @Test
    fun `a row without trouble names the copy on this device and its speed`() {
        // 订阅对这一集没有任务, 本机有一份在下: 照本机那一份写 (12-11 定的)
        val copy = TvSubscribeDownload(
            109, "c9", "bt-9", completed = false, totalBytes = 100, progress = 0.5f, speedBytes = 2048,
            media = testMedia("bt-9", alliance = "OtherGroup"),
        )
        val state = testSubjectOf(mapOf(109 to testEpisode(109, sort = "09", stage = EpisodeStage.DOWNLOADING)))
        val input = TvSubscribeHeroInput(testSubscribed(testSubscription(), state), listOf(copy), 0, TimeZone.UTC)
        val item = tvDownloadItems(input, testHeroTexts, requested = mapOf(109 to testMedia("web-9", alliance = "Line3"))).single()
        assertEquals("OtherGroup 1080P", item.resource)
        assertEquals(2048L, item.speedBytes)
    }

    @Test
    fun `turning auto download off stops the unfinished downloads of the subscription`() {
        // 第 31 集下好了, 第 32~34 集在下
        val state = testSubject(
            1,
            testEpisode(131, "31", download = testDownload("m31", finished = true)),
            testEpisode(132, "32", download = testDownload("m32")),
            testEpisode(133, "33", download = testDownload("m33")),
            testEpisode(134, "34", download = testDownload("m34")),
        )
        assertEquals(3, tvAutoDownloadStoppingOf(state))
        assertEquals(0, tvAutoDownloadStoppingOf(null))
    }

    @Test
    fun `switching auto download says it was not saved when the write fails`() {
        assertEquals(Lang.tv_subscribe_dl_toast_auto_on to emptyList<Any>(), tvAutoDownloadToast(on = true, stopping = 0, saved = true))
        assertEquals(Lang.tv_subscribe_dl_toast_auto_off_stopped to listOf<Any>(2), tvAutoDownloadToast(on = false, stopping = 2, saved = true))
        assertEquals(Lang.tv_subscribe_dl_toast_auto_off to emptyList<Any>(), tvAutoDownloadToast(on = false, stopping = 0, saved = true))
        // 没存上: 不说已开启、已停止 (后台照旧下)
        assertEquals(Lang.tv_subscribe_review_toast_failed to emptyList<Any>(), tvAutoDownloadToast(on = false, stopping = 2, saved = false))
        assertEquals(Lang.tv_subscribe_review_toast_failed to emptyList<Any>(), tvAutoDownloadToast(on = true, stopping = 0, saved = false))
    }

    @Test
    fun `every row kind falls into one group`() {
        for (wanted in listOf(true, false)) {
            assertEquals(TvDownloadGroup.DONE, tvDownloadGroupOf(TvEpisodeRowKind.DONE, wanted))
        }
        // 要下而还没下好的: 在下、被挡着、等更新、等版本、出了问题
        val active = listOf(
            TvEpisodeRowKind.DOWNLOADING, TvEpisodeRowKind.HELD, TvEpisodeRowKind.WAITING, TvEpisodeRowKind.NO_VERSION,
            TvEpisodeRowKind.LATE, TvEpisodeRowKind.FAILED,
        )
        for (kind in active) {
            assertEquals(TvDownloadGroup.ACTIVE, tvDownloadGroupOf(kind, wanted = true), "$kind")
            assertEquals(TvDownloadGroup.NONE, tvDownloadGroupOf(kind, wanted = false), "$kind 不要下的")
        }
        // 删掉的、跳过的 (记过要下也算没下)、不下的
        for (kind in listOf(TvEpisodeRowKind.DELETED, TvEpisodeRowKind.SKIPPED)) {
            assertEquals(TvDownloadGroup.NONE, tvDownloadGroupOf(kind, wanted = true), "$kind")
        }
        for (kind in listOf(TvEpisodeRowKind.WATCHED, TvEpisodeRowKind.UNWATCHED)) {
            assertEquals(TvDownloadGroup.NONE, tvDownloadGroupOf(kind, wanted = false), "$kind")
        }
    }

    @Test
    fun `filters are multi select and all three equal all`() {
        assertEquals(items, tvDownloadShown(items, emptySet()))
        val active = tvDownloadToggleFilter(emptySet(), TvDownloadGroup.ACTIVE)
        val both = tvDownloadToggleFilter(active, TvDownloadGroup.DONE)
        assertEquals(setOf(TvDownloadGroup.ACTIVE, TvDownloadGroup.DONE), both)
        assertEquals(listOf(2, 3, 4, 5, 6), tvDownloadShown(items, both).map { it.episodeId })
        // 再按一下去掉; 三类都选上就是全部; 按「全部」清掉
        assertEquals(setOf(TvDownloadGroup.DONE), tvDownloadToggleFilter(both, TvDownloadGroup.ACTIVE))
        assertEquals(emptySet(), tvDownloadToggleFilter(both, TvDownloadGroup.NONE))
        assertEquals(emptySet(), tvDownloadToggleFilter(both, null))
    }

    @Test
    fun `the toast after removing tells deleted from not deleted on the spot`() {
        val actions = tvDownloadActionsOf(items, setOf(2, 3, 5))
        // 只有要取消的、一集都没记下: 暂时无法保存; 记下了: 已取消下载
        val cancelOnly = tvDownloadActionsOf(items, setOf(2, 3))
        assertEquals(TvDownloadsRemoved.NotSaved, tvDownloadsRemovedOf(cancelOnly, cancelled = emptySet(), deleted = emptySet()))
        assertEquals(TvDownloadsRemoved.Cancelled, tvDownloadsRemovedOf(cancelOnly, cancelled = setOf(2, 3), deleted = emptySet()))
        // 有下好的要删: 当场删, 删成了几集、没删成几集 (同缓存页当场说)
        assertEquals(TvDownloadsRemoved.Deleted(1, 0), tvDownloadsRemovedOf(actions, cancelled = setOf(2, 3), deleted = setOf(5)))
        assertEquals(TvDownloadsRemoved.Deleted(0, 1), tvDownloadsRemovedOf(actions, cancelled = setOf(2, 3), deleted = emptySet()))
    }

    @Test
    fun `checked episodes that are not listed do nothing`() {
        // 筛掉的、已经不在列表里的 (勾着的 id 里有 9) 不算
        val actions = tvDownloadActionsOf(tvDownloadShown(items, setOf(TvDownloadGroup.DONE)), setOf(1, 4, 9))
        assertEquals(emptySet(), actions.download)
        assertEquals(setOf(4), actions.removing)
    }

    @Test
    fun `nothing checked does nothing`() {
        assertEquals(TvDownloadActions(), tvDownloadActionsOf(items, emptySet()))
    }
}
