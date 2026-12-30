/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.episode.EpisodeCompletionContext.resolveEpisodeAirTime
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_list_unsubscribe_body
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_tv
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_tv_some
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_all_users
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_plain
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_stops
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.UTC9
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.schedule.CopyOwner
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import kotlin.test.Test
import kotlin.test.assertEquals

/** 订阅页卡上那一行的字 ([tvSubscribeCardLineText]). */
class TvSubscribeCardLineTextTest {
    private val texts = TvSubscribeCardTexts(
        pending = mapOf(TvSubscribePendingReason.FAILED to "下载失败", TvSubscribePendingReason.LATE to "版本断更"),
        airing = "更新到第 %1\$s 集",
        airingNext = "更新到第 %1\$s 集 · 下一集%2\$s",
        next = "下一集%1\$s",
        downloading = "第 %1\$s 集下载中 %2\$s",
        downloadingPlain = "第 %1\$s 集下载中",
        paused = "第 %1\$s 集 · 已暂停 %2\$s",
        episode = "第 %1\$s 集",
        awaitingInfo = "正在获取种子信息",
        waiting = "第 %1\$s 集等待更新",
        listSeparator = "、",
        noVersion = "暂无符合版本偏好的版本",
        unlisted = mapOf(MissReason.NO_EPISODES to "Bangumi 上还没有分集信息"),
        premiere = "%1\$s开播",
        premiereUnknown = "开播日期未定",
        finished = "共 %1\$d 集",
        finishedDownloaded = "共 %1\$d 集 · 已下载 %2\$d 集",
        finishedPlain = "已完结",
        finishedPlainDownloaded = "已完结 · 已下载 %1\$d 集",
        newWorksLine = "No new works yet",
        newWorksFound = TvCountText("%1\$d new work found", "%1\$d new works found"),
    )

    @Test
    fun `the new works card writes one work in the singular`() {
        assertEquals("1 new work found" to false, text(TvSubscribeCardLine.NewWorks(1)))
        assertEquals("2 new works found" to false, text(TvSubscribeCardLine.NewWorks(2)))
        assertEquals("No new works yet" to false, text(TvSubscribeCardLine.NewWorks(0)))
    }

    private val wednesday = resolveEpisodeAirTime(PackedDate(2026, 10, 21), null)

    private fun text(line: TvSubscribeCardLine) = tvSubscribeCardLineText(line, texts, UTC9) { date -> if (date.day == 21) "周三" else date.toString() }

    @Test
    fun `an airing show says the latest episode and the next day`() {
        assertEquals("更新到第 6 集 · 下一集周三" to false, text(TvSubscribeCardLine.Airing("6", wednesday)))
        assertEquals("更新到第 6 集" to false, text(TvSubscribeCardLine.Airing("6", null)))
        assertEquals("下一集周三" to false, text(TvSubscribeCardLine.Airing(null, wednesday)))
        assertEquals("" to false, text(TvSubscribeCardLine.Airing(null, null)))
    }

    @Test
    fun `a downloading episode says how far it is`() {
        assertEquals("第 6 集下载中 72%" to false, tvSubscribeCardLineText(TvSubscribeCardLine.Downloading("6", 106), texts, UTC9, percent = 72) { it.toString() })
        assertEquals("第 6 集 · 已暂停 72%" to false, tvSubscribeCardLineText(TvSubscribeCardLine.Downloading("6", 106), texts, UTC9, percent = 72, paused = true) { it.toString() })
        // BT 还在获取种子信息: 不写百分比, 不是提醒色
        assertEquals("第 6 集 · 正在获取种子信息" to false, tvSubscribeCardLineText(TvSubscribeCardLine.Downloading("6", 106), texts, UTC9, percent = 0, awaitingInfo = true) { it.toString() })
        assertEquals("第 6 集下载中" to false, text(TvSubscribeCardLine.Downloading("6", 106)))
        assertEquals("第 7 集等待更新" to false, text(TvSubscribeCardLine.Waiting(listOf("7"))))
        assertEquals("第 7、8 集等待更新" to false, text(TvSubscribeCardLine.Waiting(listOf("7", "8"))))
        assertEquals("第 1、2、3、4… 集等待更新" to false, text(TvSubscribeCardLine.Waiting(listOf("1", "2", "3", "4", "5"))))
    }

    @Test
    fun `an upcoming show says its premiere and a finished one its episodes`() {
        assertEquals("周三开播" to false, text(TvSubscribeCardLine.Premiere(wednesday)))
        assertEquals("开播日期未定" to false, text(TvSubscribeCardLine.Premiere(null)))
        assertEquals("共 28 集 · 已下载 6 集" to false, text(TvSubscribeCardLine.Finished(28, 6)))
        assertEquals("共 28 集" to false, text(TvSubscribeCardLine.Finished(28, 0)))
        assertEquals("已完结 · 已下载 2 集" to false, text(TvSubscribeCardLine.Finished(null, 2)))
        assertEquals("已完结" to false, text(TvSubscribeCardLine.Finished(null, 0)))
    }

    @Test
    fun `something that needs the user says why in the warning color`() {
        assertEquals("版本断更" to true, text(TvSubscribeCardLine.Attention(TvSubscribePendingReason.LATE)))
        assertEquals("下载失败" to true, text(TvSubscribeCardLine.Attention(TvSubscribePendingReason.FAILED)))
        assertEquals("" to false, text(TvSubscribeCardLine.Unknown))
    }

    @Test
    fun `what the app is handling is not in the warning color and problems are`() {
        assertEquals("暂无符合版本偏好的版本" to false, text(TvSubscribeCardLine.NoVersion()))
        assertEquals("Bangumi 上还没有分集信息" to false, text(TvSubscribeCardLine.NoVersion(MissReason.NO_EPISODES)))
        assertEquals("下载失败" to true, text(TvSubscribeCardLine.Attention(TvSubscribePendingReason.FAILED)))
    }
}

/** 取消订阅的确认上写的几句 ([tvUnsubscribeMessages]). */
class TvUnsubscribeMessagesTest {
    @Test
    fun `the confirmation says what stops and leaves downloads to the checkbox`() {
        assertEquals(
            listOf(TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_stops, listOf(3))),
            tvUnsubscribeMessages(stopping = 3, severalProfiles = false),
        )
        assertEquals(listOf(TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_plain)), tvUnsubscribeMessages(stopping = 0, severalProfiles = false))
    }

    @Test
    fun `a reminder only subscription says the reminders stop`() {
        assertEquals(
            listOf(TvUnsubscribeLine(Lang.touch_subscribe_list_unsubscribe_body)),
            tvUnsubscribeMessages(stopping = 0, severalProfiles = false, remindersOnly = true),
        )
        assertEquals(
            listOf(TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_stops, listOf(2))),
            tvUnsubscribeMessages(stopping = 2, severalProfiles = false, remindersOnly = true),
        )
    }

    @Test
    fun `several users on this device get one more line`() {
        assertEquals(
            listOf(TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_plain), TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_all_users)),
            tvUnsubscribeMessages(stopping = 0, severalProfiles = true),
        )
        assertEquals(
            listOf(TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_stops, listOf(2)), TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_all_users)),
            tvUnsubscribeMessages(stopping = 2, severalProfiles = true),
        )
    }

    @Test
    fun `titles the tv downloads automatically get a line about the tv`() {
        assertEquals(
            listOf(TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_plain), TvUnsubscribeLine(Lang.touch_subscribe_unsubscribe_tv)),
            tvUnsubscribeMessages(stopping = 0, severalProfiles = false, onTv = 1, works = 1),
        )
        assertEquals(
            listOf(TvUnsubscribeLine(Lang.tv_subscribe_unsubscribe_plain), TvUnsubscribeLine(Lang.touch_subscribe_unsubscribe_tv_some, listOf(1))),
            tvUnsubscribeMessages(stopping = 0, severalProfiles = false, onTv = 1, works = 3),
        )
    }
}

/** 一次取消几部时确认上列哪几部的名字 ([tvUnsubscribeNamed]). */
class TvUnsubscribeNamedTest {
    @Test
    fun `a few works are all named`() {
        val titles = List(TV_UNSUBSCRIBE_NAMES) { "work $it" }
        assertEquals(titles to 0, tvUnsubscribeNamed(titles))
    }

    @Test
    fun `hundreds of works name the first few and count the rest`() {
        val titles = List(292) { "work $it" }
        assertEquals(titles.take(TV_UNSUBSCRIBE_NAMES) to 292 - TV_UNSUBSCRIBE_NAMES, tvUnsubscribeNamed(titles))
    }
}

/** 取消订阅时停下的集数 ([tvUnsubscribeStoppingOf]). */
class TvUnsubscribeStoppingTest {
    private val state = testSubject(
        1,
        testEpisode(10, "1", download = testDownload("m10")),
        testEpisode(11, "2", download = testDownload("m11", finished = true)),
        testEpisode(12, "3"),
    )

    @Test
    fun `only unfinished downloads of the subscription stop`() {
        // 第 1 集订阅在下, 第 2 集下好了, 第 3 集还没有
        assertEquals(1, tvUnsubscribeStoppingOf(state))
        assertEquals(0, tvUnsubscribeStoppingOf(null))
    }
}

/** 订阅详情里一集能不能取消下载 ([tvSubscribeCanCancel]): 要下而还没交付的才给. */
class TvSubscribeCancelTest {
    @Test
    fun `episodes wanted and not delivered can be cancelled`() {
        val wanted = testEpisode(1, wanted = true)
        val unwanted = testEpisode(1, wanted = false)
        val pending = listOf(
            TvEpisodeRowKind.UPCOMING, TvEpisodeRowKind.NO_VERSION, TvEpisodeRowKind.WAITING, TvEpisodeRowKind.HELD,
            TvEpisodeRowKind.DOWNLOADING, TvEpisodeRowKind.LATE, TvEpisodeRowKind.FAILED,
        )
        for (kind in pending) {
            assertEquals(true, tvSubscribeCanCancel(kind, wanted), "$kind")
            assertEquals(false, tvSubscribeCanCancel(kind, unwanted), "$kind 不要下的没有可取消的")
            assertEquals(false, tvSubscribeCanCancel(kind, null), "$kind 调度没列的")
        }
        for (kind in TvEpisodeRowKind.entries - pending.toSet()) {
            assertEquals(false, tvSubscribeCanCancel(kind, wanted), "$kind")
        }
    }
}

/** 一集的详情里最右那一格 ([tvSubscribeDownloadEpisodeActions]): 订阅下好的删除下载, 要下而没交付的取消下载, 别的已播出的下载. */
class TvSubscribeEpisodeActionsTest {
    private fun episode(state: EpisodeStatus?, aired: Boolean = true) =
        TvSubscribeEpisode(1, "1", "", null, aired = aired, watched = false, state = state, copies = emptyList())

    private val replace = TvEpisodeDownloadAction.REPLACE

    @Test
    fun `a copy this subscription finished is deleted`() {
        val done = testEpisode(1, stage = EpisodeStage.DOWNLOADED, wanted = false, copies = listOf(testCopy("c1")))
        assertEquals(listOf(replace, TvEpisodeDownloadAction.DELETE), tvSubscribeDownloadEpisodeActions(episode(done), TvEpisodeRowKind.DONE))
        assertEquals(true, tvSubscribeDeletable(done))
    }

    @Test
    fun `A204 a downloaded episode from another version can be downloaded without losing its other actions`() {
        for (owner in CopyOwner.entries) {
            val other = testEpisode(1, stage = EpisodeStage.DOWNLOADED, wanted = false, copies = listOf(testCopy("c1", owner = owner)))
                .copy(otherVersionOnly = true)
            val expected = buildList {
                add(replace)
                add(TvEpisodeDownloadAction.DOWNLOAD)
                add(TvEpisodeDownloadAction.DELETE)
            }
            assertEquals(expected, tvSubscribeDownloadEpisodeActions(episode(other), TvEpisodeRowKind.DONE), "$owner")
        }
    }

    @Test
    fun `A205 a copy from another owner is deleted too and not downloaded again`() {
        for (owner in listOf(CopyOwner.EARLIER_SUBSCRIPTION, CopyOwner.OTHER)) {
            val elsewhere = testEpisode(1, stage = EpisodeStage.DOWNLOADED, wanted = false, copies = listOf(testCopy("c1", owner = owner)))
            assertEquals(true, tvSubscribeDeletable(elsewhere), "$owner")
            assertEquals(listOf(replace, TvEpisodeDownloadAction.DELETE), tvSubscribeDownloadEpisodeActions(episode(elsewhere), TvEpisodeRowKind.DONE), "$owner")
            // 没下完的也能删 (播放时缓存的), 照样能让订阅下
            val partial = testEpisode(1, stage = EpisodeStage.AVAILABLE, wanted = false, copies = listOf(testCopy("c1", owner = owner, finished = false)))
            assertEquals(
                listOf(replace, TvEpisodeDownloadAction.DOWNLOAD, TvEpisodeDownloadAction.DELETE),
                tvSubscribeDownloadEpisodeActions(episode(partial), TvEpisodeRowKind.UNWATCHED), "$owner",
            )
        }
        // 订阅在下、还没下完的那一份不算删除下载, 给取消下载
        val downloading = testEpisode(1, stage = EpisodeStage.DOWNLOADING, wanted = true, copies = listOf(testCopy("c1", finished = false)))
        assertEquals(listOf(replace, TvEpisodeDownloadAction.CANCEL), tvSubscribeDownloadEpisodeActions(episode(downloading), TvEpisodeRowKind.DOWNLOADING))
    }

    @Test
    fun `A204 cancel a pending replacement without deleting the finished copy`() {
        for (owner in CopyOwner.entries) {
            for (stage in listOf(EpisodeStage.DOWNLOADED, EpisodeStage.DOWNLOADING)) {
                val pending = episode(testEpisode(1, stage = stage, wanted = true, copies = listOf(testCopy("c1", owner = owner))))
                val expected = buildList {
                    add(replace)
                    add(TvEpisodeDownloadAction.CANCEL)
                    add(TvEpisodeDownloadAction.DELETE)
                }
                assertEquals(expected, tvSubscribeDownloadEpisodeActions(pending, tvSubscribeEpisodeKind(pending)), "$stage $owner")
            }
        }
    }

    @Test
    fun `an episode wanted and not delivered is cancelled and the others aired are downloaded`() {
        val waiting = testEpisode(1, stage = EpisodeStage.WAITING, wanted = true)
        assertEquals(listOf(replace, TvEpisodeDownloadAction.CANCEL), tvSubscribeDownloadEpisodeActions(episode(waiting), TvEpisodeRowKind.WAITING))
        val skipped = testEpisode(1, stage = EpisodeStage.SKIPPED, wanted = false)
        assertEquals(listOf(replace, TvEpisodeDownloadAction.DOWNLOAD), tvSubscribeDownloadEpisodeActions(episode(skipped), TvEpisodeRowKind.SKIPPED))
        assertEquals(listOf(replace, TvEpisodeDownloadAction.DOWNLOAD), tvSubscribeDownloadEpisodeActions(episode(null), TvEpisodeRowKind.UNWATCHED))
    }

    @Test
    fun `an episode not aired has no replace and no download`() {
        val upcoming = testEpisode(1, stage = EpisodeStage.NOT_AIRED, wanted = true)
        assertEquals(listOf(TvEpisodeDownloadAction.CANCEL), tvSubscribeDownloadEpisodeActions(episode(upcoming, aired = false), TvEpisodeRowKind.UPCOMING))
        assertEquals(emptyList(), tvSubscribeDownloadEpisodeActions(episode(testEpisode(1, stage = EpisodeStage.NOT_AIRED, wanted = false), aired = false), TvEpisodeRowKind.UPCOMING))
    }
}
