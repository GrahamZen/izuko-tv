/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SeriesWork
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.SubjectAiring
import me.him188.ani.app.domain.subscription.schedule.LocalRouteEpisodes
import me.him188.ani.datasources.api.PackedDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 确认弹窗「下载」一行要的 (会下哪几集已播出的、勾选弹窗勾着哪几集、交给订阅的跳过哪几集)、标题下那一行与同系列 (产品设计「下载」「订阅弹窗」). */
class TvSubscribeChoicesTest {
    private fun episode(id: Int, watched: Boolean = false, state: TvDownloadEpisodeState = TvDownloadEpisodeState.NONE) =
        TvDownloadEpisode(1, id, "$id", "", watched, state)

    @Test
    fun `episodes already on this device stay listed as aired but are not downloaded again`() {
        val options = TvSubscribeOptions(
            finished = true, hasAired = true,
            aired = listOf(
                episode(1, state = TvDownloadEpisodeState.DONE),
                episode(2, state = TvDownloadEpisodeState.DOWNLOADING),
                episode(3, state = TvDownloadEpisodeState.WANTED),
                episode(4, watched = true),
            ),
        )
        assertEquals(listOf(1, 2, 3, 4), options.aired?.map { it.episodeId })
        assertEquals(listOf(3, 4), options.missing?.map { it.episodeId })
        // 本机没有的都能勾, 看过的第 4 集也能 (一打开不勾)
        assertEquals(listOf(3, 4), options.candidates?.map { it.episodeId })
        assertFalse(options.allLocal)
        // 已播出的都在本机: 照样列着, 只写剧集都已在本机
        val local = options.copy(aired = options.aired.orEmpty().take(2))
        assertTrue(local.allLocal)
        assertFalse(local.offersPick)
        assertEquals(listOf(1, 2), tvSubscribeOptionsOf(true, true, local.aired.orEmpty(), downloadWatched = false).aired?.map { it.episodeId })
    }

    /** 连载中, 本机没有的已播出剧集是 11 12 13, 第 11 集看过了 */
    private val airing = TvSubscribeOptions(finished = false, hasAired = true, aired = listOf(episode(11, watched = true), episode(12), episode(13)))

    @Test
    fun `watched aired episodes can be checked but open unchecked unless watched ones are wanted too`() {
        // 看过的第 11 集也能勾; 读不出选集表时一打开只勾没看过的, 「下载已看剧集」勾着时看过的也勾
        assertEquals(listOf(11, 12, 13), airing.candidates?.map { it.episodeId })
        assertEquals(listOf(11, 12, 13), airing.copy(downloadWatched = true).candidates?.map { it.episodeId })
        assertEquals(setOf(12, 13), airing.pickedOf(TvDownloadPick(on = true)))
        assertEquals(setOf(11, 12, 13), airing.copy(downloadWatched = true).pickedOf(TvDownloadPick(on = true)))
        assertTrue(airing.offersPick)
        // 认不出是哪几集: 不出「已播出的 N 集」
        val unknown = TvSubscribeOptions(finished = false, hasAired = true)
        assertNull(unknown.candidates)
        assertFalse(unknown.offersPick)
        // 已完结、已播出的都在本机: 只写剧集都已在本机; 连载中的照样能下以后播出的
        assertTrue(TvSubscribeOptions(finished = true, hasAired = true, aired = emptyList()).allLocal)
        assertFalse(TvSubscribeOptions(finished = false, hasAired = true, aired = emptyList()).allLocal)
        // 已播出的都看过了: 照样能挑 (一打开都不勾)
        val allWatched = TvSubscribeOptions(finished = true, hasAired = true, aired = listOf(episode(1, watched = true)))
        assertTrue(allWatched.offersPick)
        assertEquals(emptySet(), allWatched.pickedOf(TvDownloadPick(on = true)))
    }

    @Test
    fun `the pick dialog checks what is downloaded and the checked ones are the aired episodes to download`() {
        // 没动过勾、读不出选集表: 没看过的勾着, 看过的第 11 集不勾 (算在跳过的里)
        val download = TvDownloadPick(on = true)
        assertEquals(setOf(12, 13), airing.pickedOf(download))
        assertEquals(1, airing.skippedCount(download))
        // 去掉第 12 集: 交回来的勾着的就是要下的
        val picked = airing.withPicked(setOf(13))
        assertEquals(TvDownloadPick(on = true, chosen = setOf(13)), picked)
        assertEquals(setOf(13), airing.pickedOf(picked))
        assertEquals(2, airing.skippedCount(picked))
        // 勾着的里不在能勾的里的 (本机已经有了的) 不算勾着
        assertEquals(setOf(12), airing.pickedOf(TvDownloadPick(on = true, chosen = setOf(5, 12))))
    }

    @Test
    fun `an untouched pick opens on the choices of the domain`() {
        // 领域层的选集表只勾了第 13 集 (第 12 集跳过的): 一打开照它
        val planned = airing.copy(planned = setOf(13))
        assertEquals(setOf(13), planned.pickedOf(TvDownloadPick(on = true)))
        assertEquals(2, planned.skippedCount(TvDownloadPick(on = true)))
        // 勾上它: 交回来照勾着的
        assertEquals(TvDownloadPick(on = true, chosen = setOf(12, 13)), planned.withPicked(setOf(12, 13)))
    }

    @Test
    fun `saving hands over only the checks changed since the last save`() {
        // 第 1 集在下 (锁着、勾着), 第 2、3 集能勾, 下载计划勾着这两集; 自动下载开着
        val options = TvSubscribeOptions(
            finished = false, hasAired = true,
            aired = listOf(episode(1, state = TvDownloadEpisodeState.DOWNLOADING), episode(2), episode(3)),
            planned = setOf(2, 3),
        )
        val on = TvDownloadPick(on = true)
        // 开选集弹窗不改勾就确定: 什么都不交, 在下的第 1 集不会被撤
        assertNull(options.choiceOf(options.withPicked(options.pickedOf(on)), since = on))
        // 去掉第 3 集: 只交它; 锁着的第 1 集、没碰的第 2 集不交
        val dropped = options.withPicked(setOf(2))
        assertEquals(DownloadChoice.Auto(chosen = emptySet(), unchosen = setOf(3)), options.choiceOf(dropped, since = on))
        // 存过以后再勾回第 3 集: 跟存下的比, 只交第 3 集
        assertEquals(DownloadChoice.Auto(chosen = setOf(3), unchosen = emptySet()), options.choiceOf(options.withPicked(setOf(2, 3)), since = dropped))
        // 关掉下载
        assertEquals(DownloadChoice.Off, options.choiceOf(TvDownloadPick.Off, since = on))
    }

    @Test
    fun `an unchanged download that was off is not handed over`() {
        val options = airing.copy(planned = setOf(12, 13))
        // 原样保存、只改版本: 下载不交, 关着时手动要的集不会被清掉
        assertNull(options.choiceOf(TvDownloadPick.Off, since = TvDownloadPick.Off))
        // 勾过又换回不下载: 同样不交
        assertNull(options.choiceOf(TvDownloadPick(on = false, chosen = setOf(12)), since = TvDownloadPick.Off))
        // 打开下载: 交能勾的各集的完整选择 (勾着的、没勾的都交; 看过的第 11 集也在里面)
        assertEquals(DownloadChoice.Auto(chosen = setOf(12), unchosen = setOf(11, 13)), options.choiceOf(options.withPicked(setOf(12)), since = TvDownloadPick.Off))
        assertEquals(DownloadChoice.Auto(chosen = setOf(12, 13), unchosen = setOf(11)), options.choiceOf(TvDownloadPick(on = true), since = TvDownloadPick.Off))
    }

    @Test
    fun `turning download back on hands over the full selection of the shown episodes`() {
        // 两个用户档: 看完了的那个打开下载时没勾旧集 (开着下载、此刻会下的为空); 没看过的这个先关掉存下, 再打开只勾第 11 集
        val options = TvSubscribeOptions(finished = false, hasAired = true, aired = listOf(episode(11), episode(12)), planned = emptySet())
        assertEquals(DownloadChoice.Off, options.choiceOf(TvDownloadPick.Off, since = TvDownloadPick(on = true)))
        val reopened = options.withPicked(setOf(11))
        assertEquals(
            DownloadChoice.Auto(chosen = setOf(11), unchosen = setOf(12)), options.choiceOf(reopened, since = TvDownloadPick.Off),
            "没勾的第 12 集也交上去, 订阅不再照这个用户档没看过的补",
        )
    }

    @Test
    fun `an episode aired after download was turned on can be unchecked even when watched`() {
        // 第 11 集看过, 但在打开下载以后播出: 照下, 能勾也能去掉勾 (去掉勾交上去记跳过)
        val options = airing.copy(afterOn = setOf(11), planned = setOf(11, 12, 13))
        assertEquals(listOf(11, 12, 13), options.candidates?.map { it.episodeId })
        val on = TvDownloadPick(on = true)
        assertEquals(setOf(11, 12, 13), options.pickedOf(on))
        assertEquals(DownloadChoice.Auto(chosen = emptySet(), unchosen = setOf(11)), options.choiceOf(options.withPicked(setOf(12, 13)), since = on))
    }

    @Test
    fun `a deleted episode opens unchecked whether watched ones are downloaded or not`() {
        // 已播出本机没有的 25 到 28, 第 25 集看过; 第 28 集删过 (跳过), 领域给的选集表里没勾它
        val aired = listOf(episode(25, watched = true), episode(26), episode(27), episode(28))
        for (downloadWatched in listOf(true, false)) {
            val planned = if (downloadWatched) setOf(25, 26, 27) else setOf(26, 27)
            val options = TvSubscribeOptions(finished = true, hasAired = true, aired = aired, downloadWatched = downloadWatched, planned = planned)
            val opened = options.pickedOf(TvDownloadPick(on = true))
            assertEquals(planned, opened, "downloadWatched=$downloadWatched")
            assertEquals(aired.size - planned.size, options.skippedCount(TvDownloadPick(on = true)), "downloadWatched=$downloadWatched")
            // 重新勾上: 交回来带上它 (领域层撤掉它的跳过)
            assertEquals(TvDownloadPick(on = true, chosen = opened + 28), options.withPicked(opened + 28), "downloadWatched=$downloadWatched")
        }
    }

    @Test
    fun `a watched episode that was deleted can still be checked to download it again`() {
        // 第 25 集看过、删过, 第 26 集看过; 没勾「下载已看剧集」: 都能勾, 一打开不勾
        val aired = listOf(episode(25, watched = true), episode(26, watched = true), episode(27))
        val options = TvSubscribeOptions(finished = true, hasAired = true, aired = aired, planned = setOf(27), deleted = setOf(25))
        assertEquals(listOf(25, 26, 27), options.candidates?.map { it.episodeId })
        assertEquals(setOf(27), options.pickedOf(TvDownloadPick(on = true)))
        assertEquals(TvDownloadPick(on = true, chosen = setOf(25, 27)), options.withPicked(setOf(25, 27)), "勾上就重下")
    }

    @Test
    fun `checking a watched episode downloads it and unwatched only drops the watched ones`() {
        // 下载开着, 领域给的选集表勾着 12 13; 看过的第 11 集勾上: 只交它
        val options = airing.copy(planned = setOf(12, 13))
        val on = TvDownloadPick(on = true)
        val withWatched = options.withPicked(setOf(11, 12, 13))
        assertEquals(DownloadChoice.Auto(chosen = setOf(11), unchosen = emptySet()), options.choiceOf(withWatched, since = on))
        // 「只选未看剧集」: 勾上没看过的、去掉看过的
        assertTrue(options.hasWatchedCandidates)
        assertEquals(setOf(12, 13), options.unwatchedPicks)
        assertNull(options.choiceOf(options.withPicked(options.unwatchedPicks), since = on), "回到一打开的样子, 什么都不交")
        // 打开下载以后播出而看过的也去掉 (去掉勾交上去记跳过)
        val afterOn = airing.copy(afterOn = setOf(11), planned = setOf(11, 12, 13))
        assertEquals(setOf(12, 13), afterOn.unwatchedPicks)
        assertEquals(DownloadChoice.Auto(chosen = emptySet(), unchosen = setOf(11)), afterOn.choiceOf(afterOn.withPicked(afterOn.unwatchedPicks), since = on))
        // 能勾的里没有看过的 (看过的都在本机): 不出这一颗
        val watchedLocal = TvSubscribeOptions(
            finished = false, hasAired = true,
            aired = listOf(episode(1, watched = true, state = TvDownloadEpisodeState.DONE), episode(2)),
        )
        assertFalse(watchedLocal.hasWatchedCandidates)
        assertEquals(listOf(2), watchedLocal.candidates?.map { it.episodeId })
    }

    /** 第 1、2 集本机下好 (第 1 集是 a 组的, 第 2 集是 b 组的), 第 3 集在下 (不是订阅要的), 第 4 集订阅在下, 第 5 集没有 */
    private val mixed = TvSubscribeOptions(
        finished = true, hasAired = true,
        aired = listOf(
            episode(1, state = TvDownloadEpisodeState.DONE), episode(2, state = TvDownloadEpisodeState.DONE),
            episode(3, state = TvDownloadEpisodeState.DOWNLOADING).copy(elsewhere = true), episode(4, state = TvDownloadEpisodeState.DOWNLOADING), episode(5),
        ),
        planned = setOf(1, 2, 3, 4, 5),
        localRoutes = listOf(localRoute("a", 1), localRoute("b", 2)),
    )

    private fun lineage(group: String, site: String = "dmhy") = TorrentLineage(site, null, group, "1080P", listOf("CHS"))
    private fun localRoute(group: String, vararg episodes: Int) = LocalRouteEpisodes(lineage(group), "key-$group", episodes.toSet())

    @Test
    fun `A206 an episode downloaded only in another version can be checked to download the current version`() {
        val on = TvDownloadPick(on = true)
        // 还没有版本、还在算: 认不出是不是别的版本的, 下好的都锁着; 不是订阅在下的第 3 集照样能勾 (订阅会下自己那份)
        assertEquals(listOf(3, 5), mixed.forRoute(null).candidates?.map { it.episodeId })
        // 弹窗上是 a 组 (别的站上的同组同规格也算): 第 1 集锁着, 第 2 集能勾、一打开不勾
        val options = mixed.forRoute(PickedVersion(lineage("a", site = "mikan"), "a"))
        assertEquals(setOf(2), options.otherVersion)
        assertEquals(listOf(2, 3, 5), options.candidates?.map { it.episodeId })
        assertEquals(setOf(3, 5), options.pickedOf(on))
        assertEquals(setOf(3, 5), options.unwatchedPicks, "「只选未看剧集」不勾已经有一份的")
        // 换成本机 b 组那一路: 第 2 集锁着, 第 1 集成了别的版本的
        assertEquals(setOf(1), options.forRoute(PickedVersion(lineage("b"), "b")).otherVersion)
        // 勾上第 2 集: 交上去标明要另下一份; 从关着打开的也一样
        val picked = options.withPicked(setOf(2, 3, 5))
        assertEquals(DownloadChoice.Auto(chosen = setOf(2), unchosen = emptySet(), newCopies = setOf(2)), options.choiceOf(picked, since = on))
        assertEquals(
            DownloadChoice.Auto(chosen = setOf(2, 3, 5), unchosen = emptySet(), newCopies = setOf(2)), options.choiceOf(picked, since = TvDownloadPick.Off),
        )
        // 已经要了、还在等的: 一打开勾着, 去掉勾交上去
        val waiting = options.copy(replacing = setOf(2))
        assertEquals(setOf(2, 3, 5), waiting.pickedOf(on))
        assertEquals(DownloadChoice.Auto(chosen = emptySet(), unchosen = setOf(2)), waiting.choiceOf(waiting.withPicked(setOf(3, 5)), since = on))
    }

    @Test
    fun `A206 a finished work fully downloaded in another version still offers its episodes`() {
        val all = mixed.copy(aired = mixed.aired.orEmpty().take(2))
        assertFalse(all.forRoute(PickedVersion(lineage("a"), "a")).allLocal)
        assertTrue(all.forRoute(PickedVersion(lineage("a"), "a")).offersPick)
        val same = all.copy(localRoutes = listOf(localRoute("a", 1, 2)))
        assertTrue(same.forRoute(PickedVersion(lineage("a"), "a")).allLocal)
        assertTrue(all.forRoute(null).allLocal)
    }

    @Test
    fun `the headline follows how far the show has aired`() {
        // 数的是已播几集, 不是序号: 第二季序号接着第一季 (14~26) 播到第 21 集时是已播出 8 集
        assertEquals(
            TvSubscribeHeadline.Airing(8, 13),
            tvSubscribeHeadlineOf(SubjectAiring(AiringState.AIRING, total = 13, aired = 8, nextSort = "22"), PackedDate.Invalid),
        )
        assertEquals(
            TvSubscribeHeadline.NotAired(LocalDate(2027, 1, 9)),
            tvSubscribeHeadlineOf(SubjectAiring(AiringState.NOT_AIRED), PackedDate(2027, 1, 9)),
        )
        assertEquals(TvSubscribeHeadline.NotAired(null), tvSubscribeHeadlineOf(SubjectAiring(AiringState.NOT_AIRED), PackedDate.Invalid))
        assertEquals(TvSubscribeHeadline.Finished(28), tvSubscribeHeadlineOf(SubjectAiring(AiringState.FINISHED, total = 28, aired = 28), PackedDate.Invalid))
        assertEquals(TvSubscribeHeadline.Unknown, tvSubscribeHeadlineOf(null, PackedDate.Invalid))
    }

    private fun work(id: Int, airDate: PackedDate, kind: SeriesWorkKind = SeriesWorkKind.MAIN, tags: List<String> = listOf("TV"), episodes: Int? = 12) =
        SeriesWork(SeriesNode(id, "name $id", "名字 $id", "", tags, nsfw = false, airDate = airDate, episodes = episodes), kind)

    @Test
    fun `the series list is ordered by premiere and leaves out the same setting`() {
        val today = LocalDate(2026, 11, 15)
        val works = listOf(
            work(4, PackedDate.Invalid, kind = SeriesWorkKind.SIDE, tags = listOf("OVA")),
            work(3, PackedDate(2026, 10, 3)),
            work(1, PackedDate(2022, 1, 5)),
            work(5, PackedDate(2027, 1, 8), tags = listOf("剧场版"), episodes = 1),
            work(6, PackedDate(2020, 1, 1), kind = SeriesWorkKind.SAME_SETTING),
        )
        val entries = tvSubscribeSeriesEntries(works, today)
        assertEquals(listOf(1, 3, 5, 4), entries.map { it.subjectId })
        assertEquals(listOf(AiringState.FINISHED, AiringState.AIRING, AiringState.NOT_AIRED, AiringState.NOT_AIRED), entries.map { it.airing })
        assertEquals(SeriesWorkFormat.MOVIE, entries[2].format)
    }
}
