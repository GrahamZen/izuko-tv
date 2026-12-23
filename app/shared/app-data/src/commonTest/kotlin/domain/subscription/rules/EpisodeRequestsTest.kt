/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeRequest
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionNews
import me.him188.ani.app.domain.subscription.copyWith
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.record
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.request
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sakura
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.shortWait
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.trouble
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 产品设计 §7.4 D1 / D2: 订阅交给下载那边的 */
class EpisodeRequestsTest {
    private val m2 = media("m2")
    private val found = episodeRecord(found = FoundMedia("m2", meow.key, now))
    private val generation = now - day

    @Test
    fun `A2 D1 an episode J2 wants is requested with the media found on the version`() {
        val requests = requestsOf(input(subject = subject(episodes = mapOf(id(2) to found)), media = listOf(m2)), now)
        assertEquals("m2", requests.submit.single().request.media.mediaId)
        assertNull(requests.submit.single().request.fileInTorrent)
    }

    @Test
    fun `A7 D1 a request found on the version records that version and one picked records its own route only when known`() {
        val onVersion = requestsOf(input(subject = subject(episodes = mapOf(id(2) to found)), media = listOf(m2)), now)
        assertEquals(meow.key, onVersion.submit.single().request.lineageKey)
        // 替你挑的 (这一路上没查到时才用它, 7.1a)、你挑的: 认不出那一条是哪一路的不记 (不猜)
        val pickedForYou = found.copyWith(state = EpisodeState.WANT, media = TestPick("x2", "mikan", now, byUser = false), found = null)
        val elsewhere = requestsOf(input(subject = subject(episodes = mapOf(id(2) to pickedForYou)), media = listOf(m2, media("x2"))), now)
        assertNull(elsewhere.submit.single().request.lineageKey)
        // 认得出的照那一路记 (界面照它标「其他版本」)
        val known = input(subject = subject(episodes = mapOf(id(2) to pickedForYou)), media = listOf(m2, media("x2"))).copy(pickedLineages = mapOf("x2" to "route-x"))
        assertEquals("route-x", requestsOf(known, now).submit.single().request.lineageKey)
        val byUser = found.copyWith(state = EpisodeState.WANT, media = TestPick("x2", "mikan", now, byUser = true))
        val userKnown = input(subject = subject(episodes = mapOf(id(2) to byUser)), media = listOf(m2, media("x2"))).copy(pickedLineages = mapOf("x2" to "route-x"))
        assertEquals("route-x", requestsOf(userKnown, now).submit.single().request.lineageKey)
    }

    @Test
    fun `A14 D1 a wanted episode of a show not downloading is requested`() {
        val wanted = found.copy(state = EpisodeState.WANT)
        val input = input(subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to wanted)), media = listOf(m2))
        assertEquals(listOf(id(2)), requestsOf(input, now).submit.map { it.episodeId })
    }

    @Test
    fun `A19 J2_4 the media picked for you is used`() {
        val picked = episodeRecord(state = EpisodeState.WANT, media = TestPick("x2", "mikan", now, byUser = false))
        val input = input(subject = subject(episodes = mapOf(id(1) to picked)), media = listOf(media("x2", episode = 1, sourceId = "mikan")))
        assertEquals("x2", requestsOf(input, now).submit.single().request.media.mediaId)
    }

    @Test
    fun `O10a O5 automatic selection and asking again after cancelling both open a new request on the version`() {
        // 订的版本上有 m2 (查到过); 第 2 集你挑过 b2 (O10), 之后取消了 (O6)
        val cancelled = Subscription(subscribedAtMillis = airOf(1), episodes = mapOf(id(2) to found.copyWith(state = EpisodeState.WANT)))
            .replaced(id(2), EpisodeMedia("b2", "dmhy", now), hasFinishedCopy = false, chosenAt = meow.pickedAtMillis)
            .cancelled(setOf(id(2)))
        // 再勾上 (O5): 取消以后再要, 开新请求照订的版本取 (7.1b): 你挑过的不再用, 照这一路重新看
        val again = cancelled.requested(setOf(id(2)))
        assertEquals(EpisodeState.WANT, again.episode(id(2)).state)
        assertNull(again.episode(id(2)).request)
        val asked = input(subject = subject(episodes = again.episodes), media = listOf(m2))
        assertTrue(needsOf(asked, now).any { it.key == NeedKey.Look(asked.subjectId, id(2)) })
        assertTrue(requestsOf(asked, now).submit.isEmpty(), "没交 b2")
        // 「自动选择」: 之前你挑的不再用, 开新请求照订的版本取
        val auto = cancelled.autoPicked(id(2), now + 1, meow.pickedAtMillis).episode(id(2))
        assertEquals(EpisodeRequest(id = now + 1, chosenAt = meow.pickedAtMillis), auto.request)
    }

    @Test
    fun `O10a automatic selection opens a new request and the media picked before no longer counts`() {
        val failed = episodeRecord(
            state = EpisodeState.WANT,
            media = TestPick("b2", "dmhy", now, byUser = true),
            trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "b2"),
        )
        val after = Subscription(subscribedAtMillis = airOf(1), episodes = mapOf(id(2) to failed)).autoPicked(id(2), now + 1, meow.pickedAtMillis).episode(id(2))
        // 开新请求 (编号是改回自动的那一刻), 照订的版本取; 旧请求的你挑的、下不成都不再算
        assertEquals(EpisodeState.WANT, after.state)
        assertEquals(EpisodeRequest(id = now + 1, chosenAt = meow.pickedAtMillis), after.request)
        val view = input(subject = subject(episodes = mapOf(id(2) to after))).episodeViews(now + 1).single { it.episodeId == id(2) }
        assertNull(view.userPicked)
        assertNull(view.shownTrouble)
    }

    @Test
    fun `O10 picking again the media whose download could not be created is a new request and tries it once more`() {
        val x2 = media("x2")
        val first = Subscription(subscribedAtMillis = airOf(1)).replaced(id(2), EpisodeMedia("x2", "dmhy", now - day), hasFinishedCopy = false, chosenAt = meow.pickedAtMillis)
        val sameRequest = requestsOf(input(subject = subject(episodes = first.episodes), media = listOf(x2)), now).submit.single().request
        assertEquals(now - day, sameRequest.requestId)
        // 那一回建了 3 次建不成, 判过下不成 (先把失败真的写回去)
        val failed = request(x2, picked = true, attempts = 3, generation = now - day + 1).copy(request = sameRequest)
        val before = input(subject = subject(episodes = first.episodes), media = listOf(x2), requests = listOf(failed))
        val verdict = judge(before, now).filterIsInstance<Verdict.Failed>().single()
        val written = first.withEpisodes(listOf(id(2))) {
            EpisodeEdit.Failed(RequestRef(now - day, meow.pickedAtMillis), verdict.mediaId, verdict.why, now, dead = verdict.dead, remind = verdict.remind).applyTo(it)
        }
        val held = input(subject = subject(episodes = written.episodes), media = listOf(x2), requests = listOf(failed))
        assertTrue(requestsOf(held, now).submit.isEmpty(), "提醒过的那一回不再交")
        // 之后又亲手挑了同一条: 新请求 (编号是挑的那一刻), 照新的一回交, 下载那边建不成的次数从头数; 那一回的失败不再算
        val again = written.replaced(id(2), EpisodeMedia("x2", "dmhy", now), hasFinishedCopy = false, chosenAt = meow.pickedAtMillis)
        val retry = input(subject = subject(episodes = again.episodes), media = listOf(x2), requests = listOf(failed))
        assertEquals(now, requestsOf(retry, now).submit.single().request.requestId)
        assertTrue(judge(retry, now).none { it is Verdict.Failed })
        assertNull(retry.episodeViews(now).single { it.episodeId == id(2) }.shownTrouble)
    }

    @Test
    fun `A18 D1 changing the media of a finished episode downloads another copy and keeps the finished one`() {
        val replacing = episodeRecord(state = EpisodeState.REPLACE, media = TestPick("n2", "dmhy", now, byUser = true))
        val input = input(
            subject = subject(episodes = mapOf(id(2) to replacing)),
            downloads = listOf(copy("old", finished = true)),
            media = listOf(media("n2")),
        )
        val requests = requestsOf(input, now)
        val submitted = requests.submit.single()
        assertEquals("n2", submitted.request.media.mediaId)
        assertEquals(true, submitted.request.picked)
        assertEquals(emptySet(), submitted.request.handsOver, "下好的那一份不交接、不删")
        assertEquals(emptySet(), requests.withdraw)
    }

    @Test
    fun `A172 D1 the file picked in the torrent goes with the request for that media only`() {
        val picked = episodeRecord(state = EpisodeState.WANT, media = TestPick("n2", "dmhy", now, byUser = true))
            .withRequest(EpisodeRequest(id = now, pick = EpisodeMedia("n2", "dmhy", now, fileInTorrent = "Show/Show - 02.mkv")))
        val input = input(subject = subject(episodes = mapOf(id(2) to picked)), media = listOf(media("n2")))
        assertEquals("Show/Show - 02.mkv", requestsOf(input, now).submit.single().request.fileInTorrent)
        // 对照: 照版本取的不带指定的文件
        val onVersion = input(subject = subject(episodes = mapOf(id(2) to found)), media = listOf(m2))
        assertNull(requestsOf(onVersion, now).submit.single().request.fileInTorrent)
    }

    @Test
    fun `A13 D2 a skipped episode is withdrawn`() {
        val input = input(
            subject = subject(episodes = mapOf(id(2) to found.copy(state = EpisodeState.SKIP))),
            requests = listOf(request(m2, generation = generation, cacheId = "c2")),
        )
        assertEquals(setOf(id(2)), requestsOf(input, now).withdraw)
    }

    @Test
    fun `A4 D2 turning the download off withdraws the episodes it wanted`() {
        val input = input(subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to found)), requests = listOf(request(m2, generation = generation)))
        assertEquals(setOf(id(2)), requestsOf(input, now).withdraw)
    }

    @Test
    fun `A7 O7 a download in progress keeps going after the version changed`() {
        val changed = input(
            subject = subject(version = SubscribedVersion(auto = sakura)),
            downloads = listOf(copy("c2", generation = generation)),
            requests = listOf(request(m2, generation = generation, cacheId = "c2")),
        )
        val requests = requestsOf(changed, now)
        assertTrue(requests.submit.isEmpty())
        assertTrue(requests.withdraw.isEmpty())
    }

    @Test
    fun `a dead media is not requested and an unfinished copy of it that failed is withdrawn`() {
        val dead = found.copy(dead = setOf("m2"))
        // 下到一半出错的那一份
        val failed = copy("c2", generation = generation, problem = DownloadProblem.Failed(now))
        val input = input(subject = subject(episodes = mapOf(id(2) to dead)), downloads = listOf(failed), requests = listOf(request(m2, generation = generation, cacheId = "c2")))
        assertEquals(setOf(id(2)), requestsOf(input, now).withdraw)
    }

    /** 照版本取的 m2 停滞了 (没进度), 记了失效; 那一份 c2 还在 */
    private val stalledCopy = copy("c2", generation = generation, problem = DownloadProblem.Stalled(now - hour))
    private val stalledRequest = request(m2, generation = generation, cacheId = "c2")

    @Test
    fun `J6_1 a stalled copy whose media went dead keeps downloading until a replacement is found`() {
        val dead = episodeRecord(dead = setOf("m2"))
        fun requests(copy: SupervisedDownload) =
            requestsOf(input(subject = subject(episodes = mapOf(id(2) to dead)), downloads = listOf(copy), requests = listOf(stalledRequest)), now)
        // 这一路上还没别的: 不撤, 接着下
        val stalled = requests(stalledCopy)
        assertTrue(stalled.submit.isEmpty() && stalled.withdraw.isEmpty())
        // 拿不到种子信息的同样
        val noInfo = requests(stalledCopy.copy(problem = DownloadProblem.NoTorrentInfo(now - hour)))
        assertTrue(noInfo.submit.isEmpty() && noInfo.withdraw.isEmpty())
        // 停滞以后又有了进度的照旧接着下, 下好了照常交付
        val moving = requests(stalledCopy.copy(problem = null))
        assertTrue(moving.submit.isEmpty() && moving.withdraw.isEmpty())
        // 你挑的那一份不再用了 (判过下不成之后换了版本、自动选择) 卡着的同样接着下, 等新的一条接替 (7.1a); 下到一半出错的撤回
        val picked = requests(stalledCopy.copy(picked = true))
        assertTrue(picked.submit.isEmpty() && picked.withdraw.isEmpty())
        assertEquals(setOf(id(2)), requests(stalledCopy.copy(problem = DownloadProblem.Failed(now))).withdraw)
    }

    @Test
    fun `J6_1 J6_5 the replacement found takes over the stalled copy`() {
        // J6.1 在这一路上换到 m3
        val onRoute = episodeRecord(found = FoundMedia("m3", meow.key, now), dead = setOf("m2"))
        val replaced = requestsOf(
            input(subject = subject(episodes = mapOf(id(2) to onRoute)), downloads = listOf(stalledCopy), requests = listOf(stalledRequest), media = listOf(media("m3"))),
            now,
        ).submit.single().request
        assertEquals("m3", replaced.media.mediaId)
        assertEquals(setOf("c2"), replaced.handsOver)
        // J6.2 / J6.5 在所有来源里替你挑到 x2
        val pickedForYou = episodeRecord(media = TestPick("x2", "mikan", now, byUser = false), dead = setOf("m2"))
        val picked = requestsOf(
            input(subject = subject(episodes = mapOf(id(2) to pickedForYou)), downloads = listOf(stalledCopy), requests = listOf(stalledRequest), media = listOf(media("x2"))),
            now,
        ).submit.single().request
        assertEquals("x2", picked.media.mediaId)
        assertEquals(setOf("c2"), picked.handsOver)
        // 下到一半出错的不接替: 顶替时当场停下删掉
        val failed = requestsOf(
            input(
                subject = subject(episodes = mapOf(id(2) to onRoute)), downloads = listOf(stalledCopy.copy(problem = DownloadProblem.Failed(now))),
                requests = listOf(stalledRequest), media = listOf(media("m3")),
            ),
            now,
        ).submit.single().request
        assertEquals(emptySet(), failed.handsOver)
    }

    @Test
    fun `A34 J6_4 the failing picked media is kept waiting - neither resubmitted nor withdrawn`() {
        val picked = episodeRecord(
            state = EpisodeState.WANT,
            media = TestPick("p2", "dmhy", now, byUser = true),
            trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "p2", failWhy = FailWhy.STUCK),
        )
        val input = input(subject = subject(episodes = mapOf(id(2) to picked)), media = listOf(media("p2")), requests = listOf(request(media("p2"), generation = generation)))
        val requests = requestsOf(input, now)
        assertTrue(requests.submit.isEmpty() && requests.withdraw.isEmpty())
    }

    @Test
    fun `A34 J6_4 a failing picked media asked again after it was withdrawn is submitted again`() {
        val picked = episodeRecord(
            state = EpisodeState.WANT,
            media = TestPick("p2", "dmhy", now, byUser = true),
            trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "p2", failWhy = FailWhy.STUCK),
        )
        // 取消过 (请求撤回了、那一份删了) 又要: 没有在等的那一份, 照常交
        val input = input(subject = subject(episodes = mapOf(id(2) to picked)), media = listOf(media("p2")))
        assertEquals(listOf("p2"), requestsOf(input, now).submit.map { it.request.media.mediaId })
    }

    @Test
    fun `A45 E13 nothing is submitted or withdrawn before the downloads are read`() {
        val input = input(subject = subject(episodes = mapOf(id(2) to found.copy(state = EpisodeState.SKIP))), downloadsRead = false, requests = listOf(request(m2)))
        val requests = requestsOf(input, now)
        assertTrue(requests.submit.isEmpty() && requests.withdraw.isEmpty())
    }

    @Test
    fun `A9 J2_3 a finished copy of anyone means no request`() {
        val input = input(subject = subject(episodes = mapOf(id(2) to found)), media = listOf(m2), downloads = listOf(copy("player", owner = DownloadOwner.Other, finished = true)))
        assertTrue(requestsOf(input, now).submit.isEmpty())
    }

    @Test
    fun `A5 J1_3 a preference change keeps the automatic version and its downloads whether seen or not`() {
        val unseen = subject(news = VersionNews(meow.pickedAtMillis), episodes = mapOf(id(2) to found.copy(state = EpisodeState.WANT)))
        val memory = SubjectMemory(subscribedAtMillis = airOf(1), preferenceChangedAt = meow.pickedAtMillis + 1)
        // 已经有版本的不重挑, 照交 (看没看过一样)
        assertEquals(1, requestsOf(input(subject = unseen, media = listOf(m2), memory = memory), now).submit.size)
        assertEquals(1, requestsOf(input(subject = unseen.copy(news = null), media = listOf(m2), memory = memory), now).submit.size)
    }

    @Test
    fun `A3 J1_2 switched before seen - new automatic downloads wait for the version picked again`() {
        val regrouping = subject(
            episodes = mapOf(id(2) to found.copy(state = EpisodeState.WANT)),
            request = SelectionRequest(SubscriptionOrigin.User, meow.pickedAtMillis + 1),
        )
        assertTrue(requestsOf(input(subject = regrouping, media = listOf(m2)), now).submit.isEmpty())
        // 你挑的照交
        val picked = regrouping.copy(episodes = mapOf(id(2) to record(EpisodeState.WANT).copyWith(media = TestPick("p2", "dmhy", now, byUser = true))))
        assertEquals(1, requestsOf(input(subject = picked, media = listOf(media("p2"))), now).submit.size)
    }

    @Test
    fun `A85 a replaced episode whose picked media failed follows the version chosen after it`() {
        // 交付过的这一集 (s2 还在, 能播) 换资源成 c2 (你挑的), c2 卡着、判过下不成; 之后整部换成有这一集 (m2) 的喵萌: 换的那一刻开新请求照新的一路
        // (O7、7.1b); 新的一路查到了 m2
        val failedAt = now - day
        val chosen = meow.copy(pickedAtMillis = failedAt + hour)
        val reopened = EpisodeRecord(state = EpisodeState.REPLACE).withRequest(
            EpisodeRequest(id = chosen.pickedAtMillis, chosenAt = chosen.pickedAtMillis, found = FoundMedia("m2", chosen.key, now - hour)),
        )
        val generation = failedAt - hour
        val c2 = media("c2")
        val s2 = copy("s2-copy", mediaId = "s2", generation = generation - day, finished = true)
        val stuck = copy("c2-copy", mediaId = "c2", generation = generation, problem = DownloadProblem.Stalled(failedAt))
        val input = input(
            subject = subject(version = SubscribedVersion(auto = chosen), episodes = mapOf(id(2) to reopened)),
            downloads = listOf(s2, stuck),
            requests = listOf(request(c2, generation = generation, cacheId = "c2-copy", picked = true)),
            media = listOf(m2, c2),
        )
        // 本机原来那份不算满足这次替换: 照旧顺着新的一路看 (#4)
        val view = input.episodeViews(now).single { it.episodeId == id(2) }
        assertTrue(view.watching)
        // 这次要的是新的一路的 m2: 照它要 (换), s2 那份不动; 卡着的 c2 那份 (没下完) 等 m2 那份建起来才停下删掉
        val request = requestsOf(input, now).submit.single().request
        assertEquals("m2", request.media.mediaId)
        assertEquals(setOf("c2-copy"), request.handsOver)
        // c2 那份照「卡着留着的」, 不再判 J6.4、不另提醒 (它的下不成跟着旧请求结束了)
        assertTrue(judge(input, now).none { it is Verdict.Failed })
        // 交付只认当前请求的 m2 那一份下好
        val doneC2 = input.copy(downloads = listOf(s2, stuck.copy(finished = true, problem = null)))
        assertTrue(judge(doneC2, now).none { it is Verdict.Delivered })
        // 还没查到 m2 时: 照新的一路去查 (不因本机有原来那份就不查)
        val looking = input.copy(subject = subject(version = SubscribedVersion(auto = chosen), episodes = mapOf(id(2) to reopened.withRequest(reopened.request?.copy(found = null)))))
        assertTrue(needsOf(looking, now).any { it.key == NeedKey.Look(looking.subjectId, id(2)) })
    }

    @Test
    fun `A87 the reminder of a download the app picked goes once it moves again`() {
        // 替你挑的那条卡着、这一路与所有来源里都没别的了, 提醒过; 那一份接着下
        val reminded = episodeRecord(dead = setOf("m2"), trouble = EpisodeTrouble(TroubleKind.FAILED, now - hour, mediaId = "m2", failWhy = FailWhy.STUCK))
        fun shown(problem: DownloadProblem?, progress: Float = 0.5f) = input(
            subject = subject(episodes = mapOf(id(2) to reminded)),
            downloads = listOf(copy("c2", mediaId = "m2", problem = problem).copy(progress = progress)),
        ).episodeViews(now).single { it.episodeId == id(2) }.shownTrouble
        assertEquals(TroubleKind.FAILED, shown(DownloadProblem.Stalled(now - hour))?.kind)
        // 又动起来 (有进度、下载那边确定没问题): 不再显示
        assertNull(shown(null, progress = 0.9f))
    }

    @Test
    fun `A89 switching back to the version used before judges again from then`() {
        // 喵萌那一路上替你挑过 x2、判过断更; 后来换到桜都, 又换回喵萌 (这一次选定在 now - hour)
        val record = episodeRecord(
            state = EpisodeState.WANT,
            media = TestPick("x2", "mikan", now - day, byUser = false),
            trouble = EpisodeTrouble(TroubleKind.LATE, now - day, lineageKey = meow.key),
            chosenAt = now - 2 * day,
        )
        fun view(chosenAt: Long) = input(settings = shortWait, subject = subject(version = SubscribedVersion(auto = meow.copy(pickedAtMillis = chosenAt)), episodes = mapOf(id(2) to record)))
            .episodeViews(now).single { it.episodeId == id(2) }
        // 换回来以后以前记的不复活
        assertNull(view(now - hour).appPicked)
        assertNull(view(now - hour).shownTrouble)
        // 一直用着这一路的照旧算 (引擎挑回同一路时刻不变, 同这样)
        assertEquals("x2", view(now - 2 * day).appPicked?.mediaId)
        assertEquals(TroubleKind.LATE, view(now - 2 * day).shownTrouble?.kind)
    }
}
