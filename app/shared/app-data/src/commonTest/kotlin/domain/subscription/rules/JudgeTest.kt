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
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.selection.mergeSameReleases
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.Refetch
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.copyWith
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.bareRef
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.look
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.otherSitesDown
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.record
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.request
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sakura
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.shortWait
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sources
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.unanswered
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.version
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.search
import me.him188.ani.app.domain.subscription.trouble
import me.him188.ani.app.domain.subscription.withPick
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.httpdownloader.DownloadRejection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** 产品设计 E2 查到了、E7 交付、J6 下不成、J2.4 / J3.2 替你挑与另找 */
class JudgeTest {
    private val m2 = media("m2")
    private val generation = now - day
    private val other = DownloadOwner.Other

    private inline fun <reified T : Verdict> RuleInput.judged(at: Long = now): List<T> = judge(this, at).filterIsInstance<T>()

    // ---------------------------------------------------------------- E2

    @Test
    fun `E2 found on the version and R8 learns how late it was from the published time`() {
        val published = media("m2", published = airOf(2) + 3 * hour)
        val found = input(looks = mapOf(look(2, published))).judged<Verdict.Found>().single()
        assertEquals(FoundMedia("m2", meow.key, now), found.found)
        assertEquals(3 * hour, found.lagSampleMillis)
        assertEquals(true, found.settled)
    }

    @Test
    fun `R8 an old episode found on the version is not a sample of how late it usually is`() {
        val published = media("m2", published = airOf(2) + 14 * day)
        /** 第 2 集之后又播出了 [later] 集 */
        fun lagAfter(later: Int): Long? {
            val episodes = (1..2 + later).map { episode(it).copy(airMillis = airOf(2) + (it - 2) * hour, aired = true, inRange = true) }
            val asked = episodeRecord(state = EpisodeState.REPLACE, id = now)
            return input(subject = subject(episodes = mapOf(id(2) to asked)), episodes = episodes, looks = mapOf(look(2, published)))
                .judged<Verdict.Found>().single().lagSampleMillis
        }
        assertNull(lagAfter(4), "之后又播出了 4 集: 补下旧集, 它当初晚多久不算最近几集的")
        // 对照: 还在最近 4 集里的照记
        assertEquals(14 * day, lagAfter(3))
        assertEquals(14 * day, lagAfter(0))
    }

    @Test
    fun `A25 J4_5 the version has it before the media found elsewhere is downloading - follow the version`() {
        val elsewhere = episodeRecord(media = TestPick("x2", "mikan", now, byUser = false), trouble = EpisodeTrouble(TroubleKind.LATE, now, lineageKey = meow.key))
        val found = input(subject = subject(episodes = mapOf(id(2) to elsewhere)), looks = mapOf(look(2, m2))).judged<Verdict.Found>().single()
        assertEquals(true, found.settled)
    }

    @Test
    fun `A26 J4_6 already downloading the media found elsewhere - not back to the version`() {
        val elsewhere = episodeRecord(media = TestPick("x2", "mikan", now, byUser = false), trouble = EpisodeTrouble(TroubleKind.LATE, now, lineageKey = meow.key))
        val input = input(
            subject = subject(episodes = mapOf(id(2) to elsewhere)),
            looks = mapOf(look(2, m2)),
            downloads = listOf(copy("c2", mediaId = "x2", generation = generation)),
            requests = listOf(request(media("x2"), generation = generation, cacheId = "c2")),
        )
        assertEquals(false, input.judged<Verdict.Found>().single().settled)
    }

    // ---------------------------------------------------------------- E7

    @Test
    fun `A26 E13 the version found before the downloads are read keeps the media found elsewhere until they are`() {
        val a = media("A")
        val b = media("B")
        val reqB = request(b, cacheId = "cacheB")
        val alt = record(EpisodeState.WANT).copyWith(media = TestPick("B", "dmhy", now, byUser = false))
        val cold = input(subject = subject(episodes = mapOf(id(2) to alt)), downloadsRead = false, requests = listOf(reqB), looks = mapOf(look(2, a)))
        val found = cold.judged<Verdict.Found>().single()
        assertEquals(false, found.settled, "读出来以前不定 J4.5 / J4.6")
        val kept = EpisodeEdit.Found(bareRef, found.found, found.settled).applyTo(alt)
        assertEquals("B", kept.media?.mediaId)
        // 读出来了, 另找的那条在下 (J4.6): 不回这一路
        val warm = input(
            subject = subject(episodes = mapOf(id(2) to kept)),
            downloads = listOf(copy("cacheB", mediaId = "B", generation = now - day)),
            requests = listOf(reqB),
            looks = mapOf(look(2, a)),
            media = listOf(a, b),
        )
        assertTrue(warm.judged<Verdict.Found>().isEmpty())
        assertTrue(requestsOf(warm, now).submit.none { it.request.media.mediaId == "A" })
        // 读出来了, 另找的那条还没建 (J4.5): 照这一路办
        val notBuilt = input(subject = subject(episodes = mapOf(id(2) to kept)), looks = mapOf(look(2, a)), media = listOf(a, b))
        assertEquals(true, notBuilt.judged<Verdict.Found>().single().settled)
    }

    @Test
    fun `A26 E13 J4_5 found before the downloads are read and the media found elsewhere never built - the version is followed without asking again`() {
        val a = media("A")
        val b = media("B")
        val alt = record(EpisodeState.WANT).copyWith(media = TestPick("B", "dmhy", now, byUser = false))
        val cold = input(subject = subject(episodes = mapOf(id(2) to alt)), downloadsRead = false, looks = mapOf(look(2, a)))
        val found = cold.judged<Verdict.Found>().single()
        val kept = EpisodeEdit.Found(bareRef, found.found, found.settled).applyTo(alt)
        // 读出来了, 这一轮这一路没再答 (查到了的不再问), 另找的那条没建: 照存着的那一条补判, 照这一路办
        val warm = input(subject = subject(episodes = mapOf(id(2) to kept)), downloads = emptyList(), media = listOf(a, b))
        val settled = warm.judged<Verdict.FoundSettled>().single()
        assertEquals(found.found, settled.found)
        val followed = EpisodeEdit.Found(bareRef, settled.found, settled = true).applyTo(kept)
        val next = input(subject = subject(episodes = mapOf(id(2) to followed)), downloads = emptyList(), media = listOf(a, b))
        assertEquals(listOf("A"), requestsOf(next, now).submit.map { it.request.media.mediaId })
        // 另找的那条已经建了 (J4.6): 不补判
        val built = input(
            subject = subject(episodes = mapOf(id(2) to kept)),
            downloads = listOf(copy("cacheB", mediaId = "B", generation = generation)),
            requests = listOf(request(b, generation = generation, cacheId = "cacheB")),
            media = listOf(a, b),
        )
        assertTrue(built.judged<Verdict.FoundSettled>().isEmpty())
    }

    @Test
    fun `R6_5 a media the user picks again after it failed is downloaded and taken again`() {
        val a = media("A")
        val b = media("B")
        val picked = record(EpisodeState.WANT).copyWith(media = TestPick("B", "dmhy", now, byUser = true), dead = setOf("B"), found = FoundMedia("A", meow.key, now))
        val input = input(subject = subject(episodes = mapOf(id(2) to picked)), media = listOf(a, b))
        assertEquals(listOf("B"), requestsOf(input, now).submit.map { it.request.media.mediaId })
        // 手里还没有那一条: 去取 (不当失效的跳过)
        val noMedia = input(subject = subject(episodes = mapOf(id(2) to picked)), media = listOf(a))
        assertTrue(needsOf(noMedia, now).any { it.key == NeedKey.Picked(noMedia.subjectId, id(2)) })
        assertTrue(requestsOf(noMedia, now).submit.isEmpty(), "等取回来, 不回落到别的")
    }

    @Test
    fun `A18 E7 a replaced episode is delivered only by the copy of the media chosen last`() {
        val b = media("B")
        val chosenC = record(EpisodeState.REPLACE).copyWith(media = TestPick("C", "dmhy", now, byUser = true))
        val input = input(
            subject = subject(episodes = mapOf(id(2) to chosenC)),
            downloads = listOf(copy("cacheB", mediaId = "B", generation = now - day, finished = true)),
            requests = listOf(request(b, cacheId = "cacheB")),
        )
        assertTrue(input.judged<Verdict.Delivered>().isEmpty(), "旧的那一回下好了不算")
        // 照 B 定下以后你又挑了 C: 写回不改
        assertEquals(EpisodeState.REPLACE, EpisodeEdit.Delivered(bareRef, EpisodeState.REPLACE).applyTo(chosenC).state)
    }

    @Test
    fun `A9 E7 a finished copy of anyone delivers the episode`() {
        val input = input(downloads = listOf(copy("other", episode = 3, owner = other, finished = true)))
        assertEquals(listOf(Verdict.Delivered(id(3), null, "")).map { it.episodeId to it.from }, input.judged<Verdict.Delivered>().map { it.episodeId to it.from })
    }

    @Test
    fun `A56 E16 R10 what the results show on the version is remembered once`() {
        val seen = input().copy(routeSeen = setOf(id(1)))
        assertEquals(listOf(Verdict.RouteSeen(meow.key, setOf(id(1)))), seen.judged<Verdict.RouteSeen>())
        // 记过的不再记; 记的是别的一路的照新的一路记
        val known = seen.copy(memory = seen.memory.copy(onRoute = RouteEpisodes(meow.key, setOf(id(1)))))
        assertTrue(known.judged<Verdict.RouteSeen>().isEmpty())
        val other = seen.copy(memory = seen.memory.copy(onRoute = RouteEpisodes("another route", setOf(id(1)))))
        assertEquals(listOf(Verdict.RouteSeen(meow.key, setOf(id(1)))), other.judged<Verdict.RouteSeen>())
    }

    @Test
    fun `R8 an episode the version released after it was replaced still tells how late the version is`() {
        // 第 2 集判过断更、换了别的资源已交付; 这一路过了 5 天才发
        val delivered = subject(episodes = mapOf(id(2) to record(EpisodeState.DELIVERED)))
        fun samples(input: RuleInput) = input.judged<Verdict.RouteSeen>().single().lagSamples
        val seen = input(subject = delivered).copy(routeSeen = setOf(id(1), id(2)), routePublished = mapOf(id(2) to airOf(2) + 5 * day))
        assertEquals(listOf(5 * day), samples(seen))
        // 没写发布时刻的不知道晚多久
        assertEquals(emptyList(), samples(seen.copy(routePublished = emptyMap())))
        // 这一路成了用的那一路以前播出的: 定版本时记过
        val later = subject(version = SubscribedVersion(auto = meow.copy(pickedAtMillis = airOf(3))), episodes = mapOf(id(2) to record(EpisodeState.DELIVERED)))
        assertEquals(emptyList(), samples(seen.copy(subject = later)))
    }

    @Test
    fun `A50 a skipped episode cached by the player is delivered`() {
        val input = input(
            subject = subject(episodes = mapOf(id(3) to record(EpisodeState.SKIP))),
            downloads = listOf(copy("player", episode = 3, owner = other, finished = true)),
        )
        assertEquals(EpisodeState.SKIP, input.judged<Verdict.Delivered>().single().from)
    }

    @Test
    fun `A18 replacing a finished episode is delivered only by the new copy`() {
        val replacing = episodeRecord(state = EpisodeState.REPLACE, media = TestPick("n2", "dmhy", now, byUser = true))
        val old = copy("old", mediaId = "m2", finished = true)
        val downloading = input(
            subject = subject(episodes = mapOf(id(2) to replacing)),
            downloads = listOf(old, copy("new", mediaId = "n2", generation = generation)),
            requests = listOf(request(media("n2"), generation = generation, cacheId = "new")),
        )
        assertTrue(downloading.judged<Verdict.Delivered>().isEmpty())
        val done = downloading.copy(downloads = listOf(old, copy("new", mediaId = "n2", generation = generation, finished = true)))
        assertEquals(EpisodeState.REPLACE, done.judged<Verdict.Delivered>().single().from)
    }

    // 验收 A177 (第十五轮: 删除只是用户当场的捷径): 当前请求自己的那一份在别处被删了 (缓存页、控制台、看过后删), 这一集记跳过, 不再重交
    @Test
    fun `A177 E9 an episode whose own copy was removed elsewhere is skipped`() {
        val wanted = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m2", meow.key, now - hour))
        val gone = input(
            subject = subject(episodes = mapOf(id(2) to wanted)),
            requests = listOf(request(m2, generation = generation, cacheId = "c2", copyGone = true)),
            media = listOf(m2),
        )
        assertEquals(listOf(id(2)), gone.judged<Verdict.CopyGone>().map { it.episodeId })
        assertTrue(gone.judged<Verdict.Failed>().isEmpty())
        // 对照: 那一份还在、盘拔了读不到的 (没记成没了) 不判
        fun held(presence: Presence) = input(
            subject = subject(episodes = mapOf(id(2) to wanted)),
            requests = listOf(request(m2, generation = generation, cacheId = "c2")),
            downloads = listOf(copy("c2", generation = generation, presence = presence)),
            media = listOf(m2),
        )
        assertTrue(held(Presence.PRESENT).judged<Verdict.CopyGone>().isEmpty())
        assertTrue(held(Presence.UNREADABLE).judged<Verdict.CopyGone>().isEmpty())
        // 交付过的不改 (R6.3)
        val delivered = gone.copy(subject = subject(episodes = mapOf(id(2) to record(EpisodeState.DELIVERED))))
        assertTrue(delivered.judged<Verdict.CopyGone>().isEmpty())
        // 你在这之后又挑了一条 (新请求): 旧请求那一份没了不算这一次的
        val repicked = gone.copy(subject = subject(episodes = mapOf(id(2) to wanted.withPick("p2", now))))
        assertTrue(repicked.judged<Verdict.CopyGone>().isEmpty())
    }

    // 验收 A177: 记跳过只改规则定下时的那个请求; 交付过的、这期间你又挑了的不改
    @Test
    fun `A177 E9 the skip from a removed copy keeps a delivered episode and a new pick`() {
        val ref = RequestRef(0, meow.pickedAtMillis)
        val wanted = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m2", meow.key, now - hour))
        val skipped = EpisodeEdit.CopyGone(ref).applyTo(wanted)
        assertEquals(EpisodeState.SKIP, skipped.state)
        assertNull(skipped.request)
        val delivered = record(EpisodeState.DELIVERED)
        assertEquals(delivered, EpisodeEdit.CopyGone(ref).applyTo(delivered))
        val repicked = wanted.withPick("p2", now)
        assertEquals(repicked, EpisodeEdit.CopyGone(ref).applyTo(repicked))
    }

    @Test
    fun `A45 E13 nothing about downloads is judged before the downloads are read`() {
        val input = input(downloads = emptyList(), downloadsRead = false, subject = subject(episodes = mapOf(id(1) to record(EpisodeState.DELIVERED))))
        assertTrue(judge(input, now).none { it is Verdict.Delivered || it is Verdict.Failed })
    }

    // ---------------------------------------------------------------- J6

    private fun failing(
        record: EpisodeRecord = episodeRecord(),
        mediaId: String = "m2",
        problem: DownloadProblem? = DownloadProblem.NoTorrentInfo(now - hour),
        uncertain: Boolean = false,
        hash: String = mediaId,
    ) = input(
        subject = subject(episodes = mapOf(id(2) to record)),
        downloads = listOf(copy("c2", mediaId = mediaId, generation = generation, problem = problem, uncertain = uncertain)),
        requests = listOf(request(media(mediaId, hash = hash), generation = generation, cacheId = "c2")),
        media = listOf(media(mediaId, hash = hash)),
    )

    private val torrent = "1".padStart(40, '0')

    @Test
    fun `A31 J6_1 the app took it from the version - marked dead and replaced on the version without a reminder`() {
        val verdict = failing(episodeRecord(found = FoundMedia("m2", meow.key, now)), hash = torrent).judged<Verdict.Failed>().single()
        assertEquals("J6.1", verdict.row)
        assertEquals(FailWhy.NO_INFO, verdict.why)
        assertEquals(true, verdict.dead)
        assertEquals(true, verdict.replacing)
        assertEquals(false, verdict.remind)
        // R6.5 连种子一起记失效 (别的站上同一个种子也不要)
        assertEquals(torrent, verdict.hash)
    }

    // 验收 B26
    @Test
    fun `A34 J6_4 the user picked it - kept waiting and reminded once`() {
        val picked = episodeRecord(state = EpisodeState.WANT, media = TestPick("p2", "dmhy", now, byUser = true))
        val stalled = DownloadProblem.Stalled(now - 2 * hour, settingHours = 2)
        val verdict = failing(picked, mediaId = "p2", problem = stalled).judged<Verdict.Failed>().single()
        assertEquals("J6.4", verdict.row)
        assertEquals(true, verdict.remind)
        assertEquals(false, verdict.dead)
        assertEquals(2, verdict.stalledAfterHours)
        // 同一个原因提醒过了: 不再报
        val reminded = picked.copyWith(trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "p2", failWhy = FailWhy.STUCK))
        assertTrue(failing(reminded, mediaId = "p2", problem = stalled).judged<Verdict.Failed>().isEmpty())
    }

    @Test
    fun `A37 J6_5 the one picked from all sources fails - dead and picked again`() {
        val app = episodeRecord(media = TestPick("x2", "mikan", now, byUser = false))
        val verdict = failing(app, mediaId = "x2", hash = torrent).judged<Verdict.Failed>().single()
        assertEquals("J6.5", verdict.row)
        assertEquals(true, verdict.searchAgain)
        assertEquals(true, verdict.dead)
        assertEquals(torrent, verdict.hash)
    }

    @Test
    fun `A36 A38 nothing is judged while the download side is uncertain`() {
        assertTrue(failing(uncertain = true).judged<Verdict.Failed>().isEmpty())
        val picked = episodeRecord(media = TestPick("p2", "dmhy", now, byUser = true), trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "p2", failWhy = FailWhy.STUCK))
        assertTrue(failing(picked, mediaId = "p2", problem = null, uncertain = true).judged<Verdict.Resumed>().isEmpty())
    }

    @Test
    fun `J6_6 the picked download has no problem for sure - the reminder goes`() {
        val picked = episodeRecord(media = TestPick("p2", "dmhy", now, byUser = true), trouble = EpisodeTrouble(TroubleKind.FAILED, now, mediaId = "p2", failWhy = FailWhy.STUCK))
        assertEquals(listOf(id(2)), failing(picked, mediaId = "p2", problem = null).judged<Verdict.Resumed>().map { it.episodeId })
    }

    @Test
    fun `J6_1 J6_2 the version found another media and its download is created - the reminder of the failed one goes`() {
        // m2 下不成提醒过 (这一路上没别的了), 之后这一路查到 n2, 它那份建起来了
        val reminded = episodeRecord(
            found = FoundMedia("n2", meow.key, now),
            dead = setOf("m2"),
            trouble = EpisodeTrouble(TroubleKind.FAILED, now - hour, mediaId = "m2", failWhy = FailWhy.STUCK),
        )
        // 7.1a: m2 的提醒记着, 不再显示 (这次要的是 n2)
        fun shown(input: RuleInput) = input.episodeViews(now).single { it.episodeId == id(2) }.shownTrouble
        assertNull(shown(failing(reminded, mediaId = "n2", problem = null)))
        // n2 也下不成: m2 的提醒照旧不显示, n2 照 J6.1 重新判
        val again = failing(reminded, mediaId = "n2")
        assertNull(shown(again))
        assertEquals("J6.1", again.judged<Verdict.Failed>().single { it.mediaId == "n2" }.row)
    }

    @Test
    fun `J6_5 a media picked again after a failure keeps the reminder until it is delivered`() {
        val repicked = episodeRecord(
            media = TestPick("y2", "dmhy", now, byUser = false),
            dead = setOf("x2"),
            trouble = EpisodeTrouble(TroubleKind.FAILED, now - hour, mediaId = "x2", failWhy = FailWhy.STUCK),
        )
        assertTrue(failing(repicked, mediaId = "y2", problem = null).judged<Verdict.Resumed>().isEmpty())
    }

    @Test
    fun `a request that could not be created three times counts as failed`() {
        val input = input(
            subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("m2", meow.key, now)))),
            requests = listOf(request(m2, generation = generation, attempts = 3)),
        )
        assertEquals(FailWhy.FAILED, input.judged<Verdict.Failed>().single().why)
    }

    @Test
    fun `A60 D6 a request the video address rejected counts as failed with that reason`() {
        val input = input(
            subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("m2", meow.key, now)))),
            requests = listOf(request(m2, generation = generation, attempts = 3, rejection = DownloadRejection.NOT_FOUND)),
        )
        assertEquals(FailWhy.LINK_GONE, input.judged<Verdict.Failed>().single().why)
    }

    @Test
    fun `A33 J6_2 an episode you asked for whose media on the version cannot download is searched like one not on the version`() {
        // 不下载的作品, 第 2 集在版本定下以前播出, 你要了; 这一路上那一条拿不到种子信息, 在这一路上换 (J6.1) 换光了
        val later = meow.copy(pickedAtMillis = airOf(2) + hour)
        val replacing = SubjectMemory(subscribedAtMillis = airOf(1), replacing = mapOf(id(2) to Replacing(now - hour, "m2", FailWhy.NO_INFO, key = meow.key, chosenAt = later.pickedAtMillis)))
        val wanted = subject(version = SubscribedVersion(auto = later), download = DownloadSwitch(), episodes = mapOf(id(2) to record(EpisodeState.WANT).copy(dead = setOf("m2"))))
        val exhausted = input(subject = wanted, memory = replacing, looks = mapOf(look(2, null, version = later)))
        val broken = exhausted.judged<Verdict.Exhausted>().single()
        // 提醒「下载失败」(J6.2), 只为这一集在所有来源里另找
        assertEquals("J6.2", broken.row)
        assertEquals(true, broken.search)
        // 成对: 这一路上本来就没有这一集 (没发) 的, 找的范围一样 (在所有来源里替你挑)
        val absent = input(subject = subject(version = SubscribedVersion(auto = later), download = DownloadSwitch(), episodes = mapOf(id(2) to record(EpisodeState.WANT))), looks = mapOf(look(2, null, version = later)))
        assertEquals(listOf(id(2)), absent.judged<Verdict.SearchNeeded>().map { it.episodeId })
        // 你点名的那条 (你挑的) 下不成只提醒, 不另找 (J6.4)
        val pickedFailed = record(EpisodeState.WANT).copyWith(media = TestPick("p2", "dmhy", now - day, byUser = true))
        val pick = input(subject = subject(version = SubscribedVersion(auto = later), download = DownloadSwitch(), episodes = mapOf(id(2) to pickedFailed)))
        assertTrue(pick.judged<Verdict.Exhausted>().isEmpty() && pick.judged<Verdict.SearchNeeded>().isEmpty())
    }

    @Test
    fun `A19 J2_4 an episode you asked for that aired after the version and is not on it is picked on all sources at once`() {
        // 下载关着; 版本定下以后播出的第 2 集, 用的那一路还没有, 你单独要了 (下载管理里勾上)
        val t = airOf(2) + 3 * day
        val input = input(
            subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to record(EpisodeState.WANT))),
            episodes = listOf(episode(2, at = t)),
            looks = mapOf(look(2, null, t)),
        )
        val verdicts = judge(input, t)
        assertEquals(listOf(id(2)), verdicts.filterIsInstance<Verdict.SearchNeeded>().map { it.episodeId })
        assertTrue(verdicts.none { it is Verdict.Late }, "not waiting for the version")
    }

    @Test
    fun `A19 J2_4 an episode you asked for whose version does not answer while other sources do is picked on all sources`() {
        // 下载关着, 你要了第 2 集; 用的那一路的站打不开 (超时)
        val t = airOf(2) + 3 * day
        fun asked(othersAnswered: Boolean, coolingUntil: Long? = null) = input(
            subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to record(EpisodeState.WANT))),
            episodes = listOf(episode(2, at = t)),
            looks = mapOf(unanswered(2, t, coolingUntil = coolingUntil)),
            othersAnswered = othersAnswered,
        ).otherSitesDown(2, t)
        // 最近 1 小时别的源答上来过: 同这一路上没有 (J4.2 的口径), 在所有来源里替你挑
        assertEquals(listOf(id(2)), judge(asked(othersAnswered = true), t).filterIsInstance<Verdict.SearchNeeded>().map { it.episodeId })
        // 都没答上来 (多半断网): 等下一次
        assertTrue(judge(asked(othersAnswered = false), t).none { it is Verdict.SearchNeeded })
        // 站点冷却着 (J3a 没去问, 同没答上来): 别的源答上来过也替你挑
        assertEquals(listOf(id(2)), judge(asked(othersAnswered = true, coolingUntil = t + hour), t).filterIsInstance<Verdict.SearchNeeded>().map { it.episodeId })
    }

    @Test
    fun `J2_5 a new episode the download wants by itself waits for the version and is late`() {
        // 下载开着, 打开以后播出的第 2 集照 J2.5 自己要 (没记「要」), 用的那一路过了预计更新时刻还没有: 断更 (J4), 不当场替你挑
        val t = airOf(2) + 3 * day
        val verdicts = judge(input(episodes = listOf(episode(2, at = t)), looks = mapOf(look(2, null, t))), t)
        assertEquals(listOf("J4.1"), verdicts.filterIsInstance<Verdict.Late>().map { it.row })
        assertTrue(verdicts.none { it is Verdict.SearchNeeded })
    }

    @Test
    fun `A49 O7 an episode still being replaced on the previous version is picked on all sources after the version changes`() {
        // 第 2 集在版本定下以前播出, 你要了; 在原来那一路 (桜都) 上时替你挑的那一条下不成、正在再挑, 这时换成了喵萌, 喵萌上也没有第 2 集
        val latest = meow.copy(pickedAtMillis = now - 2 * day)
        val before = Replacing(now - day, "s2", FailWhy.STUCK, pickedForYou = true, key = sakura.key)
        val switched = input(
            subject = subject(version = SubscribedVersion(auto = latest, createdAtMillis = airOf(1)), episodes = mapOf(id(2) to record(EpisodeState.WANT))),
            episodes = listOf(episode(2, tracked = true)),
            memory = SubjectMemory(subscribedAtMillis = airOf(1), replacing = mapOf(id(2) to before)),
            looks = mapOf(look(2, null, version = latest)),
        )
        assertEquals(listOf(id(2)), switched.judged<Verdict.SearchNeeded>().map { it.episodeId })
        // 在用的就是记它的那一路 (那一次再挑还在找): 照旧算正在换
        val searching = switched.subject.copy(episodes = mapOf(id(2) to episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(now - day), chosenAt = latest.pickedAtMillis)))
        val same = switched.copy(subject = searching, memory = switched.memory.copy(replacing = mapOf(id(2) to before.copy(key = latest.key, chosenAt = latest.pickedAtMillis))))
        assertEquals(setOf(id(2)), same.replacing.keys)
    }

    @Test
    fun `A49 O6 an episode cancelled while picked again and asked again is picked on all sources from the start`() {
        // 第 2 集在版本定下以前播出, 这一路上没有; 替你挑的那一条下不成、正在再挑 (J6.5, 另找与它同一刻起), 这时取消、又要了
        val latest = meow.copy(pickedAtMillis = now - 2 * day)
        val picking = Replacing(now - day, "b2", FailWhy.STUCK, pickedForYou = true, key = latest.key, chosenAt = latest.pickedAtMillis)
        fun withRecord(record: EpisodeRecord) = input(
            subject = subject(version = SubscribedVersion(auto = latest, createdAtMillis = airOf(1)), episodes = mapOf(id(2) to record)),
            episodes = listOf(episode(2, tracked = true)),
            memory = SubjectMemory(subscribedAtMillis = airOf(1), replacing = mapOf(id(2) to picking)),
            looks = mapOf(look(2, null, version = latest)),
        )
        // 还在再挑: 照旧算正在换
        val searching = withRecord(episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(now - day), chosenAt = latest.pickedAtMillis))
        assertEquals(setOf(id(2)), searching.replacing.keys)
        // 取消 (另找清掉) 再要: 那一次再挑不算了, 照 J2.4 在所有来源里替你挑
        val again = Subscription(subscribedAtMillis = airOf(1), episodes = mapOf(id(2) to episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(now - day), chosenAt = latest.pickedAtMillis)))
            .cancelled(setOf(id(2))).requested(setOf(id(2)))
        val asked = withRecord(again.episode(id(2)))
        assertTrue(asked.replacing.isEmpty())
        assertEquals(listOf(id(2)), asked.judged<Verdict.SearchNeeded>().map { it.episodeId })
    }

    @Test
    fun `O6 the replacing of a cancelled episode is dropped from what the coordinator keeps`() {
        // 在同一路上换的 (J6.1) 没有跟着它的另找: 取消 (记跳过) 时从协调器记的里去掉
        val memory = SubjectMemory(
            subscribedAtMillis = airOf(1),
            replacing = mapOf(id(2) to Replacing(now - hour, "m2", FailWhy.NO_INFO, key = meow.key), id(3) to Replacing(now - hour, "m3", FailWhy.NO_INFO, key = meow.key)),
        )
        val kept = memory.withoutCancelledReplacing(subject(episodes = mapOf(id(2) to record(EpisodeState.SKIP), id(3) to record(EpisodeState.WANT))))
        assertEquals(setOf(id(3)), kept.replacing.keys)
        assertSame(memory, memory.withoutCancelledReplacing(subject(episodes = mapOf(id(2) to record(EpisodeState.WANT)))))
    }

    @Test
    fun `A86 J6_1 a disabled source or a version not answering while others do counts as nothing else on the version`() {
        val replacing = SubjectMemory(subscribedAtMillis = airOf(1), replacing = mapOf(id(2) to Replacing(now - hour, "m2", FailWhy.NO_INFO, key = meow.key, chosenAt = meow.pickedAtMillis)))
        // 这一路的源停用了: 不用等查询, 照 J6.2 / J6.3
        val disabled = input(memory = replacing, sources = sources.filter { it.id != "dmhy" }, disabledSources = setOf("dmhy"))
        assertEquals("J6.2", disabled.judged<Verdict.Exhausted>().single().row)
        // 换的那一刻以后这一路没答上来、最近 1 小时别的源答上来过: 同 J4.2 当成没有
        val down = input(memory = replacing, looks = mapOf(unanswered(2)))
        assertEquals("J6.2", down.judged<Verdict.Exhausted>().single().row)
        // 都没答上来 (多半断网)、站点冷却着: 等
        assertTrue(input(memory = replacing, looks = mapOf(unanswered(2)), othersAnswered = false).judged<Verdict.Exhausted>().isEmpty())
        assertTrue(input(memory = replacing, looks = mapOf(unanswered(2, coolingUntil = now + hour))).judged<Verdict.Exhausted>().isEmpty())
    }

    @Test
    fun `A32 A33 J6_2 nothing else on the version after replacing - reminded and searched whether downloading or asked`() {
        val replacing = SubjectMemory(subscribedAtMillis = airOf(1), replacing = mapOf(id(2) to Replacing(now - hour, "m2", FailWhy.NO_INFO, key = meow.key, chosenAt = meow.pickedAtMillis)))
        val auto = input(memory = replacing, looks = mapOf(look(2, null)))
        assertEquals(true, auto.judged<Verdict.Exhausted>().single().search)
        assertEquals("J6.2", auto.judged<Verdict.Exhausted>().single().row)
        val notDownloading = input(
            subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to record(EpisodeState.WANT))),
            memory = replacing,
            looks = mapOf(look(2, null)),
        )
        // 不下载的作品里你要的集同样另找 (J6.3 并进 J6.2)
        assertEquals("J6.2", notDownloading.judged<Verdict.Exhausted>().single().row)
        assertEquals(true, notDownloading.judged<Verdict.Exhausted>().single().search)
        // 换的那一刻以前查的不算
        val stale = input(memory = replacing, looks = mapOf(id(2) to LookAnswer(meow.key, now - 2 * hour, LookOutcome.NotFound(now - 2 * hour))))
        assertTrue(stale.judged<Verdict.Exhausted>().isEmpty())
    }

    @Test
    fun `A5 J1_3 picking again with nothing stored keeps the version instead of retrying`() {
        val run = SelectionRun(now - hour, SelectionKind.RELIST, userAsked = true, episodeId = id(2), fetchedAfter = 0, sources = setOf("dmhy"), regroup = true)
        val input = input(memory = SubjectMemory(subscribedAtMillis = airOf(1), selection = run))
            .copy(selection = VersionsAnswer(0, emptyList(), null, asked = 1, answered = 0, fetchedAt = 0))
        assertEquals(run.startedAtMillis, input.judged<Verdict.RegroupUnstored>().single().startedAtMillis)
        assertTrue(input.judged<Verdict.SelectionUnanswered>().isEmpty())
    }

    @Test
    fun `A59 J4_1 a picked BT version remembers the other sites it is on`() {
        val onMikan = PickedVersion(TorrentLineage("mikan", null, "喵萌", "1080P", listOf("CHS")), "喵萌 1080P 简中", pickedAtMillis = airOf(1))
        val chosen = version(meow, media("m2"))
        val run = SelectionRun(now - hour, SelectionKind.NEW, userAsked = false, episodeId = id(2), fetchedAfter = 0, sources = setOf("dmhy", "mikan"))
        val versions = listOf(chosen, version(onMikan, media("x2", sourceId = "mikan")), version(sakura, media("s2", alliance = "桜都")))
        val input = input(subject = subject(version = SubscribedVersion()), memory = SubjectMemory(subscribedAtMillis = airOf(1), selection = run))
            .copy(selection = VersionsAnswer(0, versions, chosen, asked = 2, answered = 2, fetchedAt = now))
        assertEquals(setOf("mikan"), input.judged<Verdict.Picked>().single().otherSites)
    }

    @Test
    fun `A59 an automatic pick keeps the other sites of a merged BT release`() {
        val hash = "a".repeat(40)
        val other = PickedVersion(TorrentLineage("mikan", null, "喵萌", "1080P", listOf("CHS")), "喵萌", pickedAtMillis = airOf(1))
        val versions = mergeSameReleases(
            listOf(
                version(meow, media("d2", hash = hash)),
                version(other, media("m2", sourceId = "mikan", hash = hash)),
            ),
        )
        val picked = versions.single()
        val run = SelectionRun(now - hour, SelectionKind.NEW, userAsked = false, episodeId = id(2), fetchedAfter = 0, sources = setOf("dmhy", "mikan"))
        val input = input(subject = subject(version = SubscribedVersion()), memory = SubjectMemory(subscribedAtMillis = airOf(1), selection = run))
            .copy(selection = VersionsAnswer(0, versions, picked, asked = 2, answered = 2, fetchedAt = now))
        assertEquals(setOf("mikan"), input.judged<Verdict.Picked>().single().otherSites)
    }

    @Test
    fun `A58 E17 a found media gone from the version is forgotten unless its copy is built`() {
        val found = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m2", meow.key, now - hour))
        val gone = input(subject = subject(episodes = mapOf(id(2) to found)), looks = mapOf(look(2, null)))
        assertEquals("m2", gone.judged<Verdict.Unfound>().single().mediaId)
        // 查到它以前查的那一次不算
        val older = input(subject = subject(episodes = mapOf(id(2) to found)), looks = mapOf(look(2, null, at = now - 2 * hour)))
        assertTrue(older.judged<Verdict.Unfound>().isEmpty())
        // 照它下的那一份建了: 留着
        val built = input(subject = subject(episodes = mapOf(id(2) to found)), looks = mapOf(look(2, null)), downloads = listOf(copy("c2")))
        assertTrue(built.judged<Verdict.Unfound>().isEmpty())
    }

    @Test
    fun `A58 E17 a newer whole listing of the version without a found media counts as not there for that episode`() {
        // 第 1 集查到过 m1 (还没建下载); 之后为第 2 集照位置取回来的整部列表里没有 m1 了
        val found1 = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m1", meow.key, now - hour))
        val input = input(subject = subject(episodes = mapOf(id(1) to found1)), episodes = (1..3).map { episode(it, now) })
        val views = input.episodeViews(now)
        val notThere = LookOutcome.NotFound(now)
        fun hits(at: Long = now, answered: Set<Int> = setOf(id(2)), outcome: LookOutcome? = notThere, views: Collection<EpisodeView> = input.episodeViews(now)) =
            withdrawnHits(views, meow.key, at, answered) { outcome }
        assertEquals(mapOf(id(1) to notThere), hits())
        // 比查到它的那次旧的、列表里还有的、这一轮有自己回答的、照它下的那一份已经建了的、别的站查到的: 都不算
        assertTrue(hits(at = now - 2 * hour).isEmpty())
        assertTrue(hits(outcome = LookOutcome.Found(media("m1", episode = 1), now)).isEmpty())
        assertTrue(hits(answered = setOf(id(1), id(2))).isEmpty())
        val built = input.copy(downloads = listOf(copy("c1", episode = 1, mediaId = "m1")))
        assertTrue(hits(views = built.episodeViews(now)).isEmpty())
        val elsewhere = input.copy(subject = subject(episodes = mapOf(id(1) to found1.copyWith(found = found1.found?.copy(sourceId = "mikan")))))
        assertTrue(hits(views = elsewhere.episodeViews(now)).isEmpty())
        // 当成这一路查了说没有: 照 E17 清掉
        val judged = input.copy(looks = mapOf(id(1) to LookAnswer(meow.key, now, notThere)))
        assertEquals("m1", judged.judged<Verdict.Unfound>().single().mediaId)
        assertTrue(views.isNotEmpty())
    }

    @Test
    fun `A21 J5_1 an episode late before the download was on is searched on all sources once it is wanted`() {
        val late = episodeRecord(state = EpisodeState.WANT, trouble = EpisodeTrouble(TroubleKind.LATE, now - day, lineageKey = meow.key))
        val input = input(settings = shortWait, subject = subject(episodes = mapOf(id(2) to late)))
        assertEquals(listOf("J5.1"), input.judged<Verdict.SearchNeeded>().map { it.row })
        // 不下载的作品不另找 (J5.2)
        val off = input(settings = shortWait, subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to late)))
        assertTrue(off.judged<Verdict.SearchNeeded>().isEmpty())
        // 「当前版本断更时」选了「只通知」的不另找, 改回换其他版本当场找
        val own = subject(episodes = mapOf(id(2) to late.copyWith(state = null)))
        assertTrue(input(settings = shortWait.copy(lateAction = LateAction.NOTIFY), subject = own).judged<Verdict.SearchNeeded>().isEmpty())
        assertEquals(listOf("J5.1"), input(settings = shortWait, subject = own).judged<Verdict.SearchNeeded>().map { it.row })
        // 已经在另找的不再起一次
        val searching = input(settings = shortWait, subject = subject(episodes = mapOf(id(2) to late.copyWith(search = EpisodeSearch(now - hour)))))
        assertTrue(searching.judged<Verdict.SearchNeeded>().isEmpty())
    }

    // ---------------------------------------------------------------- J3.2 替你挑、另找

    private val searching = episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(now - hour))

    @Test
    fun `A19 E6 found on all sources - recorded as picked for you`() {
        val found = media("x2", sourceId = "mikan")
        val input = input(subject = subject(episodes = mapOf(id(2) to searching)), searches = mapOf(id(2) to SearchAnswer(now - hour, found, answered = 3)))
        assertEquals("x2", input.judged<Verdict.Searched>().single().media?.mediaId)
    }

    @Test
    fun `A28 J3_3 no source answered - again later and not found - looked`() {
        val none = input(subject = subject(episodes = mapOf(id(2) to searching)), searches = mapOf(id(2) to SearchAnswer(now - hour, null, answered = 0)))
        assertEquals("J3.3", none.judged<Verdict.Searched>().single().row)
        val notYet = input(subject = subject(episodes = mapOf(id(2) to searching)), searches = mapOf(id(2) to SearchAnswer(now - hour, null, answered = 3)))
        assertEquals("J3.2", notYet.judged<Verdict.Searched>().single().row)
        assertTrue(notYet.judged<Verdict.Exhausted>().isEmpty())
    }

    @Test
    fun `A220 only releases outside the preference are passed on and not taken`() {
        val input = input(
            subject = subject(episodes = mapOf(id(2) to searching)),
            searches = mapOf(id(2) to SearchAnswer(now - hour, null, answered = 3, outsidePreference = true)),
        )
        val searched = input.judged<Verdict.Searched>().single()
        assertEquals(null, searched.media)
        assertTrue(searched.outsidePreference)
        assertEquals("J3.2", searched.row, "照 J3.2 的节奏接着找")
    }

    @Test
    fun `A37 J6_5 picking again found nothing - reminded`() {
        val replacing = SubjectMemory(subscribedAtMillis = airOf(1), replacing = mapOf(id(2) to Replacing(now - hour, "x2", FailWhy.STUCK, pickedForYou = true, key = meow.key, chosenAt = meow.pickedAtMillis)))
        val input = input(
            subject = subject(episodes = mapOf(id(2) to searching)),
            memory = replacing,
            searches = mapOf(id(2) to SearchAnswer(now - hour, null, answered = 3)),
        )
        assertEquals(1, input.judged<Verdict.Exhausted>().size)
    }

    @Test
    fun `A37 J6_5 a pick for you that failed on an episode the version lacks is picked again without a reminder`() {
        val replacing = SubjectMemory(subscribedAtMillis = airOf(1), replacing = mapOf(id(2) to Replacing(now - hour, "x2", FailWhy.FAILED, pickedForYou = true, key = meow.key, chosenAt = meow.pickedAtMillis)))
        // 用的那一路查过也没有这一集 (J6.2 / J6.3 那一支只管在同一路上换的)
        val input = input(
            subject = subject(download = DownloadSwitch(), episodes = mapOf(id(2) to searching)),
            memory = replacing,
            looks = mapOf(look(2, null)),
        )
        assertTrue(input.judged<Verdict.Exhausted>().isEmpty())
    }

    @Test
    fun `the search result is not taken when the version has the episode this round`() {
        val input = input(
            subject = subject(episodes = mapOf(id(2) to searching)),
            looks = mapOf(look(2, m2)),
            searches = mapOf(id(2) to SearchAnswer(now - hour, media("x2"), answered = 3)),
        )
        assertTrue(input.judged<Verdict.Searched>().isEmpty())
    }

    @Test
    fun `a search before it is due is not taken`() {
        val looked = episodeRecord(state = EpisodeState.WANT, search = EpisodeSearch(now - 3 * day, lookedAtMillis = now - hour))
        val input = input(subject = subject(episodes = mapOf(id(2) to looked)), searches = mapOf(id(2) to SearchAnswer(now - 3 * day, null, answered = 3)))
        assertTrue(input.judged<Verdict.Searched>().isEmpty())
        assertTrue(episode(2).aired)
    }

    // ---------------------------------------------------------------- 7.1b 取回手里没有的那条 (审查第九轮 #5)

    // 验收 A115
    @Test
    fun `A115 a found media not in hand is taken again later after a failed try and the next try moves on`() {
        // 重启后只剩查到的 m2 (手里没有那条资源), 要下; 这一次到这一路取, 没答上来
        val wanted = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m2", meow.key, now - day))
        val failedTry = input(subject = subject(episodes = mapOf(id(2) to wanted)), looks = mapOf(unanswered(2, at = now)))
        val verdict = failedTry.judged<Verdict.RefetchFailed>().single()
        assertEquals(now + 30.minutes.inWholeMilliseconds, verdict.retryAtMillis)
        // 写回以后: 到点以前不取, 到点照再取的那一刻要晚于 (往后排, 不停在同一刻)
        val written = EpisodeEdit.RefetchFailed(bareRef, verdict.retryAtMillis).applyTo(wanted)
        val waiting = input(subject = subject(episodes = mapOf(id(2) to written)))
        assertTrue(needsOf(waiting, now).none { it.key == NeedKey.Look(waiting.subjectId, id(2)) })
        // 一路叫醒到再取的那一刻: 中间别的叫醒 (照常的查) 不取这一条, 再取的那一刻一定叫醒
        var wokeAt = now
        while (wokeAt < verdict.retryAtMillis) {
            wokeAt = checkNotNull(nextWakeAt(waiting, wokeAt))
            assertTrue(wokeAt <= verdict.retryAtMillis)
            if (wokeAt < verdict.retryAtMillis) assertTrue(needsOf(waiting, wokeAt).none { it.key == NeedKey.Look(waiting.subjectId, id(2)) })
        }
        val due = needsOf(waiting, verdict.retryAtMillis).single { it.key == NeedKey.Look(waiting.subjectId, id(2)) }
        assertEquals(verdict.retryAtMillis, due.fetchedAfter)
        // 不显示下载中 (J7.3)
        assertTrue(statusOf(waiting, now, null).episodes.single { it.episodeId == id(2) }.stage != EpisodeStage.DOWNLOADING)
    }

    @Test
    fun `A115 a found media whose source is removed counts as not on the version and an episode asked for is picked on all sources`() {
        // 查到的那条在这一路的源上, 源删了: 当这一路没有, 你要的集在所有来源里挑 (J2.4)
        val asked = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m2", meow.key, now - day))
        val gone = input(subject = subject(episodes = mapOf(id(2) to asked)), sources = sources.filter { it.id != meow.lineage.mediaSourceId })
        assertNull(gone.episodeViews(now).single { it.episodeId == id(2) }.found)
        assertEquals(listOf(id(2)), gone.judged<Verdict.SearchNeeded>().map { it.episodeId })
        // 这一路跨几个站, 只删了查到那条所在的站: 不再认它, 照这一路在留下的站上重查
        val elsewhere = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m2", meow.key, now - day, sourceId = "mikan"))
        val siteGone = input(subject = subject(episodes = mapOf(id(2) to elsewhere)), sources = sources.filter { it.id != "mikan" })
        assertNull(siteGone.episodeViews(now).single { it.episodeId == id(2) }.found)
        assertTrue(needsOf(siteGone, now).any { it.key == NeedKey.Look(siteGone.subjectId, id(2)) })
    }

    @Test
    fun `A115 a picked media that cannot be taken again is a failure waiting for a new pick`() {
        val picked = episodeRecord(state = EpisodeState.WANT, media = TestPick("p2", "mikan", now - day, byUser = true))
        // 它所在的源删掉了: 当场算下不成 (所选资源已无法获取, J6.4), 不记失效
        val removed = input(subject = subject(episodes = mapOf(id(2) to picked)), sources = sources.filter { it.id != "mikan" })
        val gone = removed.judged<Verdict.Failed>().single()
        assertEquals(FailWhy.RELEASE_GONE, gone.why)
        assertEquals("J6.4", gone.row)
        assertEquals(true, gone.remind)
        assertEquals(false, gone.dead)
        // 连着没取成: 前两次隔 30 分钟再取, 第 3 次算下不成
        fun tried(failures: Int) = input(
            subject = subject(episodes = mapOf(id(2) to picked.withRequest(picked.request?.copy(refetch = Refetch(failures, now - hour))))),
        ).copy(picks = mapOf(id(2) to PickAnswer(now - hour, got = false)))
        assertTrue(tried(1).judged<Verdict.Failed>().isEmpty())
        assertEquals(1, tried(1).judged<Verdict.RefetchFailed>().size)
        assertEquals(FailWhy.RELEASE_GONE, tried(2).judged<Verdict.Failed>().single().why)
        // 取回来了的不判
        val got = tried(2).copy(picks = mapOf(id(2) to PickAnswer(now - hour, got = true)))
        assertTrue(got.judged<Verdict.Failed>().isEmpty())
    }

    // 第十一轮审查 P1-5: 这一路查到的那条在这台设备上被拒的线路上 —— 能不能看照旧 (不拿下载那头的挡来算), 只有要下的集不拿它建、去所有来源里找
    @Test
    fun `J6_7 a found media on a line denied here is still there and only an episode to download looks elsewhere`() {
        val onLine = createTestDefaultMedia(
            mediaId = "w2", mediaSourceId = "dmhy", originalUrl = "https://example.com/w2",
            download = ResourceLocation.HttpStreamingFile("https://example.com/w2.m3u8"), originalTitle = "孤独摇滚 第2集", publishedTime = 0,
            properties = createTestMediaProperties(alliance = "线路二"), episodeRange = EpisodeRange.single(EpisodeSort(2)),
            location = MediaSourceLocation.Online, kind = MediaSourceKind.WEB,
        )
        val blocked = mapOf(id(2) to setOf(checkNotNull(lineKeyOf(onLine))))
        val found = FoundMedia("w2", meow.key, now - hour)
        // 要下的集: 查到的那条不拿来建, 去所有来源里找
        val wanted = input(subject = subject(episodes = mapOf(id(2) to episodeRecord(state = EpisodeState.WANT, found = found))))
            .copy(media = mapOf("w2" to onLine), blockedLines = blocked)
        val view = wanted.episodeViews(now).single { it.episodeId == id(2) }
        assertEquals(found, view.found, "it is still found on the version")
        assertNull(view.wantedMediaId)
        assertEquals(listOf(id(2)), wanted.judged<Verdict.SearchNeeded>().map { it.episodeId })
        // 替你挑的那条在这条线路上 (如别的集正在试它): 换掉重挑, 不一直挂着
        val appPicked = episodeRecord(state = EpisodeState.WANT, media = TestPick("w2", "dmhy", now - hour, byUser = false))
        val repick = input(subject = subject(episodes = mapOf(id(2) to appPicked))).copy(media = mapOf("w2" to onLine), blockedLines = blocked)
        val needed = repick.judged<Verdict.SearchNeeded>().single()
        val started = EpisodeEdit.SearchStarted(RequestRef(appPicked.request!!.id, appPicked.request!!.chosenAt), now, needed.deniedPick).applyTo(appPicked)
        assertNull(started.request?.appPick)
        assertEquals(now, started.request?.search?.sinceMillis)
        // 不要下的集 (只盯着): 照旧算查到了, 不另找
        val tracked = input(subject = subject(download = DownloadSwitch(on = false), episodes = mapOf(id(2) to episodeRecord(found = found))))
            .copy(media = mapOf("w2" to onLine), blockedLines = blocked)
        assertEquals(found, tracked.episodeViews(now).single { it.episodeId == id(2) }.found)
        assertTrue(tracked.judged<Verdict.SearchNeeded>().isEmpty())
    }

    // 验收 A167 (第十三轮审查 #32): 手动缓存了 a2, 换成 n2 (卡着), 之后整部换到 a2 那一组、要的又是 a2: 本机那一份就是要的, 替换到此为止, 照它交付, 不再交下载
    @Test
    fun `A167 R6_1a a replacement whose wanted release is already finished here is delivered from it`() {
        val manual = copy("c-a2", mediaId = "a2", owner = DownloadOwner.Other, finished = true)
        val stuck = copy("c-n2", mediaId = "n2")
        val record = episodeRecord(state = EpisodeState.REPLACE, found = FoundMedia("a2", meow.key, now - hour))
        val input = input(subject = subject(episodes = mapOf(id(2) to record)), downloads = listOf(manual, stuck), media = listOf(media("a2")))
        assertEquals(listOf(id(2)), input.judged<Verdict.Delivered>().map { it.episodeId })
        assertTrue(requestsOf(input, now).submit.none { it.episodeId == id(2) })
    }

    // 验收 A115: 提醒「所选资源已无法获取」以后照旧隔 30 分钟再取 (不用重启), 取回来了照它下
    @Test
    fun `A115 a picked media judged gone is still taken again every half hour without a restart`() {
        val reminded = episodeRecord(state = EpisodeState.WANT, media = TestPick("p2", "mikan", now - day, byUser = true))
            .copyWith(trouble = EpisodeTrouble(TroubleKind.FAILED, now - 2 * hour, mediaId = "p2", failWhy = FailWhy.RELEASE_GONE))
        val stillGone = reminded.withRequest(reminded.request?.copy(refetch = Refetch(3, now - hour)))
        val input = input(subject = subject(episodes = mapOf(id(2) to stillGone))).copy(picks = mapOf(id(2) to PickAnswer(now - hour, got = false)))
        // 提醒已经在了: 不再提醒, 但排下一次取回
        assertTrue(input.judged<Verdict.Failed>().isEmpty())
        assertEquals(now + 30 * 60_000L, input.judged<Verdict.RefetchFailed>().single().retryAtMillis)
    }

    // 第十轮审查 #8: 判过取不回的你挑的, 源恢复、重启以后照样取回来接着下 (同「你挑的停滞了接着等、恢复了提醒消失」), 不用重挑
    @Test
    fun `A115 a picked media judged gone is taken again and downloaded once its source is back`() {
        val picked = episodeRecord(state = EpisodeState.WANT, media = TestPick("p2", "mikan", now - day, byUser = true))
        val ref = RequestRef(picked.request!!.id, picked.request!!.chosenAt)
        val judgedGone = EpisodeEdit.Failed(ref, "p2", FailWhy.RELEASE_GONE, now - hour, dead = false, remind = true).applyTo(picked)
        assertEquals(FailWhy.RELEASE_GONE, judgedGone.request?.trouble?.failWhy)
        // 源恢复了, 重启后取回来了 (手里有那条)
        val back = input(subject = subject(episodes = mapOf(id(2) to judgedGone)), media = listOf(media("p2", sourceId = "mikan")))
            .copy(picks = mapOf(id(2) to PickAnswer(now, got = true)))
        assertTrue(back.judged<Verdict.Failed>().isEmpty())
        assertEquals("p2", requestsOf(back, now).submit.single().request.media.mediaId)
    }

    // 验收 A135 (第十轮审查 #3): 重启后到备用站取回查到的那条, 这一次取回能自己结束
    @Test
    fun `A135 taking a found media again from the other site ends on its own answer`() {
        // 重启后只剩备用站 (mikan) 上查到的 m2 (手里没有); 平时问的那个站 (dmhy) 没问
        val wanted = episodeRecord(state = EpisodeState.WANT, found = FoundMedia("m2", meow.key, now - day, sourceId = "mikan"))
        fun answered(outcome: LookOutcome) = input(subject = subject(episodes = mapOf(id(2) to wanted)))
            .copy(looksElsewhere = mapOf(id(2) to mapOf("mikan" to LookAnswer(meow.key, now - day, outcome))))
        // 备用站答了没有 (撤了): 不再认它, 回到照这一路查
        val gone = answered(LookOutcome.NotFound(now))
        assertEquals(listOf("m2"), gone.judged<Verdict.Unfound>().map { it.mediaId })
        // 备用站改发了同一路的另一条: 核对后记下新的那一条
        val other = answered(LookOutcome.Found(media("m2b", sourceId = "mikan"), now))
        val found = other.judged<Verdict.Found>().single()
        assertEquals("m2b", found.found.mediaId)
        assertEquals("mikan", found.found.sourceId)
    }

    // 验收 A136 (第十轮审查 #7, A63): 下不成以后应用另找到一份, 再换整部版本
    private fun afterFailureThenSwitched(progress: Float): RuleInput {
        // 照喵萌下的 x2 下不成 (J6.5), 在所有来源里另找到 m2 建起来了
        val failed = EpisodeTrouble(TroubleKind.FAILED, now - day, mediaId = "x2", failWhy = FailWhy.FAILED)
        val record = episodeRecord(state = EpisodeState.WANT, media = TestPick("m2", "mikan", now - day, byUser = false), dead = setOf("x2"), trouble = failed)
        val m2 = copy("c-m2", mediaId = "m2", generation = now - day, lineageKey = "found-elsewhere").copy(progress = progress)
        // 之后换成指定桜都 (这一刻选定)
        val switched = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura.copy(pickedAtMillis = now - hour), auto = meow, createdAtMillis = airOf(1))
        return input(subject = subject(version = switched, episodes = mapOf(id(2) to record)), downloads = listOf(m2), requests = listOf(request(media("m2", sourceId = "mikan"), cacheId = "c-m2")))
    }

    @Test
    fun `A136 A63 a copy found elsewhere that never moved is replaced from the new version and the old failure goes`() {
        val view = afterFailureThenSwitched(progress = 0f).episodeViews(now).single { it.episodeId == id(2) }
        assertNull(view.shownTrouble)
        assertTrue(view.leftDownloading, "kept until the new version takes over")
        assertTrue(view.watching)
    }

    @Test
    fun `A136 A63 a copy found elsewhere that has moved keeps downloading and the old failure goes`() {
        val view = afterFailureThenSwitched(progress = 0.1f).episodeViews(now).single { it.episodeId == id(2) }
        assertNull(view.shownTrouble)
        assertFalse(view.leftDownloading)
        assertFalse(view.watching)
        assertEquals("m2", view.request.appPick?.mediaId)
    }

    @Test
    fun `A136 a replacement downloading when the version changes is delivered when it finishes and not made again`() {
        // 要 (换): 照喵萌查到 m2 在下 (这一次请求的), 换成指定桜都; m2 下好
        val record = episodeRecord(state = EpisodeState.REPLACE, found = FoundMedia("m2", meow.key, now - day))
        val m2 = copy("c-m2", mediaId = "m2", finished = true, generation = now - day)
        val old = copy("c-old", mediaId = "old", finished = true, generation = now - 2 * day)
        val switched = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura.copy(pickedAtMillis = now - hour), auto = meow, createdAtMillis = airOf(1))
        val input = input(subject = subject(version = switched, episodes = mapOf(id(2) to record)), downloads = listOf(m2, old), requests = listOf(request(media("m2"), cacheId = "c-m2")))
        assertEquals(listOf(id(2)), input.judged<Verdict.Delivered>().map { it.episodeId })
    }
}
