/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.coordinator.RecordedSubject
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.schedule.LateSource
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.shortWait
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sources
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.record
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.request
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sakura
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.unanswered
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SearchState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.trouble
import me.him188.ani.app.domain.subscription.search
import me.him188.ani.app.domain.subscription.copyWith

/** 产品设计 §10 J7 一集的阶段 (从上往下第一条成立的) 与界面要的问题、挡着的原因 */
class EpisodeStatusTest {
    private val generation = now - day

    private fun RuleInput.of(episode: Int): EpisodeStatus = statusOf(this, now, null).episodes.single { it.episodeId == id(episode) }

    @Test
    fun `T10a an episode waiting on the version tells when it is judged late`() {
        val at = airOf(2) + 6 * RuleFixtures.hour
        fun lateAt(input: RuleInput, at: Long) = statusOf(input, at, hold = null).episodes.single { it.episodeId == id(2) }.lateAtMillis
        fun aired(at: Long, subject: RecordedSubject = subject()) = input(subject = subject, episodes = (1..3).map { episode(it, at) })
        assertEquals(airOf(2) + day, lateAt(aired(at), at))
        // 到了那一刻以后、没播出的没有
        assertNull(lateAt(aired(airOf(2) + 2 * day), airOf(2) + 2 * day))
        assertNull(lateAt(aired(airOf(2) - 2 * RuleFixtures.hour), airOf(2) - 2 * RuleFixtures.hour))
        // 这一路成了用的那一路以前播出的不判断更
        val later = subject(version = SubscribedVersion(auto = meow.copy(pickedAtMillis = airOf(2) + RuleFixtures.hour)))
        assertNull(lateAt(aired(at, later), at))
    }

    @Test
    fun `A39 J7_1 not aired`() {
        assertEquals(EpisodeStage.NOT_AIRED, input().of(3).stage)
    }

    @Test
    fun `A39 J7_2 a problem wins over a download and an old copy`() {
        val trouble = episodeRecord(state = EpisodeState.REPLACE, trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "n2", failWhy = FailWhy.FAILED), media = TestPick("n2", "dmhy", now, byUser = true))
        val input = input(subject = subject(episodes = mapOf(id(2) to trouble)), downloads = listOf(copy("old", finished = true)))
        val status = input.of(2)
        assertEquals(EpisodeStage.PROBLEM, status.stage)
        // A35 原来交付过的那份还在
        assertEquals(true, status.problem?.keptCopy)
        assertEquals(true, status.problem?.userPicked)
    }

    @Test
    fun `J6_2 J6_4 the problem tells whether the stalled copy is still downloading`() {
        val stalled = DownloadProblem.Stalled(now - day)
        // J6.2 照版本取的 m2 没进度, 记了失效, 另找着: 那一份还在接着下
        val replacing = episodeRecord(
            dead = setOf("m2"), search = EpisodeSearch(now),
            trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "m2", failWhy = FailWhy.STUCK),
        )
        fun problemWith(record: EpisodeRecord, vararg copies: SupervisedDownload) =
            input(subject = subject(episodes = mapOf(id(2) to record)), downloads = copies.toList()).of(2).problem!!
        assertEquals(true, problemWith(replacing, copy("c2", problem = stalled)).leftDownloading)
        // 那一份删掉了、下到一半出错的: 不是
        assertEquals(false, problemWith(replacing).leftDownloading)
        val failed = replacing.copyWith(trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "m2", failWhy = FailWhy.FAILED))
        assertEquals(false, problemWith(failed, copy("c2", problem = DownloadProblem.Failed(now))).leftDownloading)
        // J6.4 你挑的 p2 没进度: 那一份留着接着等
        val picked = episodeRecord(
            state = EpisodeState.WANT, media = TestPick("p2", "dmhy", now, byUser = true),
            trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "p2", failWhy = FailWhy.STUCK),
        )
        assertEquals(true, problemWith(picked, copy("c2", mediaId = "p2", problem = stalled, picked = true)).leftDownloading)
        assertEquals(false, problemWith(picked).leftDownloading)
    }

    @Test
    fun `R6_5 the status gives the dead media and their torrents for the resource list`() {
        val torrent = "1".padStart(40, '0')
        val dead = episodeRecord(dead = setOf("m2"), deadHashes = setOf(torrent))
        val status = input(subject = subject(episodes = mapOf(id(2) to dead))).of(2)
        assertEquals(setOf("m2"), status.deadMediaIds)
        assertEquals(setOf(torrent), status.deadHashes)
    }

    @Test
    fun `A39 J7_3 downloading or queued`() {
        val input = input(downloads = listOf(copy("c2", generation = generation)), requests = listOf(request(media("m2"), generation = generation, cacheId = "c2")))
        assertEquals(EpisodeStage.DOWNLOADING, input.of(2).stage)
        val queued = input(subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("m2", meow.key, now)))), media = listOf(media("m2")))
        assertEquals(EpisodeStage.DOWNLOADING, queued.of(2).stage)
        // #5 只查到一个资源编号、手里没有那条资源 (重启后还在取回): 不算下载中 (J7.3)
        val notInHand = input(subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("m2", meow.key, now)))))
        assertTrue(notInHand.of(2).stage != EpisodeStage.DOWNLOADING)
    }

    @Test
    fun `A7 a copy still downloading after the version changed shows the version it came from`() {
        // 换成桜都以后查到的清掉了; 在下的那一份记着建它的请求是喵萌那一路
        val switched = subject(version = SubscribedVersion(auto = sakura, createdAtMillis = airOf(1)), episodes = mapOf(id(2) to record(EpisodeState.WANT)))
        val input = input(subject = switched, downloads = listOf(copy("c2", generation = generation, lineageKey = meow.key)))
        assertEquals(meow.key, input.of(2).download?.lineageKey)
    }

    @Test
    fun `J7_3 a copy the user paused tells it so the screen can write paused`() {
        val paused = input(downloads = listOf(copy("c2", generation = generation, pausedByUser = true)), requests = listOf(request(media("m2"), generation = generation, cacheId = "c2")))
        assertEquals(true, paused.of(2).download?.pausedByUser)
        val running = input(downloads = listOf(copy("c2", generation = generation)), requests = listOf(request(media("m2"), generation = generation, cacheId = "c2")))
        assertEquals(false, running.of(2).download?.pausedByUser)
    }

    @Test
    fun `A44 J7_4 wanted but held by the device`() {
        val held = input(subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("m2", meow.key, now)))), deviceHold = DeviceHold.LOW_SPACE, media = listOf(media("m2")))
        assertEquals(EpisodeStage.HELD, held.of(2).stage)
        assertEquals(DeviceHold.LOW_SPACE, held.of(2).hold)
        // 用的那一路的网盘没登录
        val login = input(looks = mapOf(unanswered(2, blocked = true, hold = DeviceHold.DRIVE_LOGIN)))
        assertEquals(EpisodeStage.HELD, login.of(2).stage)
        assertEquals(DeviceHold.DRIVE_LOGIN, login.of(2).hold)
    }

    @Test
    fun `J3a a lookup not ready on this device is not shown as held by a drive login`() {
        // 选源器没准备好、这一集的查询资料读不出: 没问到站, 也不是整机的事挡着
        val notReady = input(looks = mapOf(unanswered(2, blocked = true)))
        assertNull(notReady.of(2).hold)
        assertNotEquals(EpisodeStage.HELD, notReady.of(2).stage)
    }

    @Test
    fun `A39 A11 J7_5 downloaded and an unplugged drive still counts`() {
        assertEquals(EpisodeStage.DOWNLOADED, input(downloads = listOf(copy("c1", episode = 1, owner = DownloadOwner.Other, finished = true))).of(1).stage)
        val unplugged = input(
            subject = subject(episodes = mapOf(id(1) to record(EpisodeState.DELIVERED))),
            downloads = listOf(copy("c1", episode = 1, presence = Presence.UNREADABLE)),
        ).of(1)
        assertEquals(EpisodeStage.DOWNLOADED, unplugged.stage)
        assertEquals(true, unplugged.unplugged)
    }

    @Test
    fun `A39 J7_5 J7_6 delivered shows downloaded before the downloads are read and deleted after`() {
        val delivered = subject(episodes = mapOf(id(1) to record(EpisodeState.DELIVERED)))
        assertEquals(EpisodeStage.DOWNLOADED, input(subject = delivered, downloadsRead = false).of(1).stage)
        assertEquals(EpisodeStage.DELETED, input(subject = delivered).of(1).stage)
    }

    @Test
    fun `A39 J7_7 skipped`() {
        assertEquals(EpisodeStage.SKIPPED, input(subject = subject(episodes = mapOf(id(1) to record(EpisodeState.SKIP)))).of(1).stage)
    }

    @Test
    fun `A39 A8 J7_8 not downloaded and on the version`() {
        val available = input(subject = subject(episodes = mapOf(id(1) to episodeRecord(found = FoundMedia("m1", meow.key, now)))))
        assertEquals(EpisodeStage.AVAILABLE, available.of(1).stage)
    }

    @Test
    fun `A56 E16 R10 J7_8 an episode not downloaded is on the version once the results show it and waits before`() {
        // 还没查过这一路: 照旧是等更新
        assertEquals(EpisodeStage.WAITING, input().of(1).stage)
        // 手上的结果看得出这一路已经有了
        assertEquals(EpisodeStage.AVAILABLE, input().copy(routeSeen = setOf(id(1))).of(1).stage)
        // 记下的 (R10) 只认此刻用的那一路
        val remembered = input().let { it.copy(memory = it.memory.copy(onRoute = RouteEpisodes(meow.key, setOf(id(1))))) }
        assertEquals(EpisodeStage.AVAILABLE, remembered.of(1).stage)
        val otherRoute = input().let { it.copy(memory = it.memory.copy(onRoute = RouteEpisodes("another route", setOf(id(1))))) }
        assertEquals(EpisodeStage.WAITING, otherRoute.of(1).stage)
        // 要下的照查到的写 (看得出这一路有也不算能播, 还没交请求)
        val wanted = input(subject = subject(episodes = mapOf(id(1) to record(EpisodeState.WANT)))).copy(routeSeen = setOf(id(1)))
        assertEquals(false, wanted.of(1).stage == EpisodeStage.AVAILABLE)
    }

    @Test
    fun `J7_9 an episode the version went past is missing on it instead of awaited`() {
        fun missing(input: RuleInput, episode: Int) = input.of(episode).let { it.stage == EpisodeStage.WAITING && it.missingOnRoute }
        // 这一路已经有第 2 集: 第 1 集是中间缺的
        val later = input(subject = subject(download = DownloadSwitch(on = false))).copy(routeSeen = setOf(id(2)))
        assertEquals(EpisodeStage.AVAILABLE, later.of(2).stage)
        assertTrue(missing(later, 1))
        // 有的是前面的集, 或一集都看不出: 照旧等更新
        assertEquals(false, missing(later.copy(routeSeen = setOf(id(1))), 2))
        assertEquals(false, missing(later.copy(routeSeen = emptySet()), 1))
        // 要下的在找, 不算
        val wanted = input(subject = subject(episodes = mapOf(id(1) to record(EpisodeState.WANT)))).copy(routeSeen = setOf(id(2)))
        assertEquals(false, wanted.of(1).missingOnRoute)
    }

    @Test
    fun `A39 J7_9 J7_10 waiting for the episode or for a version`() {
        assertEquals(EpisodeStage.WAITING, input().of(1).stage)
        assertEquals(EpisodeStage.NO_VERSION, input(subject = subject(version = SubscribedVersion())).of(1).stage)
    }

    @Test
    fun `A24 J4_4 a late episode tells whether the source of the version is disabled or removed now`() {
        val late = episodeRecord(trouble = EpisodeTrouble(TroubleKind.LATE, now, lineageKey = meow.key))
        val withoutDmhy = sources.filter { it.id != "dmhy" }
        fun lateSource(record: EpisodeRecord, sources: List<QuerySource>, disabled: Set<String> = emptySet()) =
            input(settings = shortWait, subject = subject(episodes = mapOf(id(2) to record)), sources = sources, disabledSources = disabled).of(2).problem?.lateSource
        // 用的那一路的源还在列表里、停用了; 从列表里删掉了
        assertEquals(LateSource.DISABLED, lateSource(late, withoutDmhy, setOf("dmhy")))
        assertEquals(LateSource.REMOVED, lateSource(late, withoutDmhy))
        // 启用回来: 那句当场没了
        assertNull(lateSource(late, sources))
        // 判的时候来源打不开 (J4.2), 此刻源停用了: 照此刻的
        assertEquals(LateSource.DISABLED, lateSource(late.copyWith(trouble = late.trouble?.copy(unreachable = true)), withoutDmhy, setOf("dmhy")))
        // 一个源都没读出来: 不说停用、删掉
        assertNull(lateSource(late, emptyList()))
    }

    @Test
    fun `A21 A22 the problem says what the app did and whether the source did not answer`() {
        val late = episodeRecord(trouble = EpisodeTrouble(TroubleKind.LATE, now, lineageKey = meow.key, unreachable = true), search = EpisodeSearch(now))
        val problem = input(settings = shortWait, subject = subject(episodes = mapOf(id(2) to late))).of(2).problem!!
        assertEquals(SearchState.LOOKING, problem.search)
        assertEquals(LateSource.UNREACHABLE, problem.lateSource)
        val found = late.copyWith(search = null, media = TestPick("x2", "mikan", now, byUser = false))
        assertEquals(SearchState.FOUND, input(settings = shortWait, subject = subject(episodes = mapOf(id(2) to found))).of(2).problem?.search)
        val none = late.copyWith(search = EpisodeSearch(now - day, lookedAtMillis = now))
        assertEquals(SearchState.NONE, input(settings = shortWait, subject = subject(episodes = mapOf(id(2) to none))).of(2).problem?.search)
        val outside = late.copyWith(search = EpisodeSearch(now - day, lookedAtMillis = now, outsidePreference = true))
        assertEquals(SearchState.OUTSIDE_PREFERENCE, input(settings = shortWait, subject = subject(episodes = mapOf(id(2) to outside))).of(2).problem?.search)
    }

    @Test
    fun `A220 an episode you asked for with only releases outside the preference shows a problem`() {
        val asked = episodeRecord(
            state = EpisodeState.WANT, trouble = EpisodeTrouble(TroubleKind.FAILED, now, failWhy = FailWhy.NOT_ON_VERSION),
            search = EpisodeSearch(now - day, lookedAtMillis = now, outsidePreference = true),
        )
        val status = input(subject = subject(episodes = mapOf(id(2) to asked))).of(2)
        assertEquals(EpisodeStage.PROBLEM, status.stage)
        assertEquals(FailWhy.NOT_ON_VERSION, status.problem?.failWhy)
        assertEquals(SearchState.OUTSIDE_PREFERENCE, status.problem?.search)
    }

    @Test
    fun `A27 J5_2 another version having the episode is shown for a show not downloading`() {
        val late = episodeRecord(trouble = EpisodeTrouble(TroubleKind.LATE, now, lineageKey = meow.key))
        val other = OtherVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都")
        val notDownloading = input(settings = shortWait, subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to late))).copy(otherVersions = mapOf(id(2) to other))
        assertEquals(other, notDownloading.of(2).problem?.elsewhere)
        assertEquals(SearchState.NOT_SEARCHED, notDownloading.of(2).problem?.search)
        val downloading = input(settings = shortWait, subject = subject(episodes = mapOf(id(2) to late))).copy(otherVersions = mapOf(id(2) to other))
        assertNull(downloading.of(2).problem?.elsewhere)
        // 自动下载的作品「当前版本断更时」选了「只通知」: 同不下载的
        val notifyOnly = downloading.copy(settings = shortWait.copy(lateAction = LateAction.NOTIFY))
        assertEquals(other, notifyOnly.of(2).problem?.elsewhere)
        assertEquals(SearchState.NOT_SEARCHED, notifyOnly.of(2).problem?.search)
    }

    @Test
    fun `J5_1 an episode tells whether it is searched on other versions when late`() {
        assertEquals(true, input().of(2).searchedWhenLate)
        assertEquals(false, input(settings = SubscriptionSettings(lateAction = LateAction.NOTIFY)).of(2).searchedWhenLate)
        assertEquals(false, input(subject = subject(download = DownloadSwitch())).of(2).searchedWhenLate)
    }

    @Test
    fun `N1 counts the wanted aired episodes not delivered`() {
        val subject = subject(episodes = mapOf(id(1) to record(EpisodeState.WANT), id(2) to record(EpisodeState.DELIVERED), id(3) to record(EpisodeState.WANT)))
        assertEquals(1, statusOf(input(subject = subject), now, null).toDownload)
    }

    @Test
    fun `T13 an automatic download is watchable once delivered and a show not downloading once on the version`() {
        val found = episodeRecord(found = FoundMedia("m2", meow.key, now - day))
        assertNull(input(subject = subject(episodes = mapOf(id(2) to found))).of(2).watchableAtMillis)
        assertEquals(now - day, input(subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to found))).of(2).watchableAtMillis)
        val finished = copy("c2", finished = true).copy(finishedAtMillis = now)
        assertEquals(now, input(subject = subject(episodes = mapOf(id(2) to found)), downloads = listOf(finished)).of(2).watchableAtMillis)
    }
}
