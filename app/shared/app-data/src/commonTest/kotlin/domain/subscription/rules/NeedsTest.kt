/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareLocation
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.VersionNews
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.now
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.record
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.found

/** 产品设计 J3.1 顺着用的那一路看、J1.2 / J1.3 重挑、认回资源 */
class NeedsTest {
    private fun looks(input: RuleInput, at: Long = now) = needsOf(input, at).filter { it.key is NeedKey.Look }

    @Test
    fun `A20 J3_1 hourly from air until a day after the expected time then every 6 hours for three days then daily`() {
        val air = airOf(2)
        val expected = air + day // BT 出厂等 1 天
        fun pointAt(at: Long): Long? {
            val input = input(episodes = (1..3).map { episode(it, at) })
            return looks(input, at).singleOrNull { it.episodeId == id(2) && it.urgency == Urgency.Periodic }?.fetchedAfter
        }
        val offset = input().offset
        assertEquals(air + offset + 5 * hour, pointAt(air + offset + 5 * hour + 10 * 60_000))
        // 预计更新时刻后一天以内照旧每小时
        assertEquals(expected + offset + 20 * hour, pointAt(expected + offset + 20 * hour + 60_000))
        // 再往后三天每 6 小时一次
        val sparse = expected + offset + day
        assertEquals(sparse, pointAt(sparse + 5 * hour))
        assertEquals(sparse + 6 * hour, pointAt(sparse + 6 * hour))
        assertEquals(sparse + 66 * hour, pointAt(sparse + 71 * hour))
        // 之后每天一次
        val daily = sparse + 3 * day
        assertEquals(daily, pointAt(daily + 23 * hour))
        assertEquals(daily + day, pointAt(daily + day + hour))
    }

    @Test
    fun `A20 J3_1 the next look is the first point of the timetable after now`() {
        val air = airOf(2)
        val offset = 15 * 60_000L
        // 从比播出早 90 分钟起看: 按小时的点跟那一段的终点不对齐
        for (from in listOf(air, air - 90 * 60_000L)) {
            val points = generateSequence(LookTimes.pointAfter(from, air, day, offset, from - hour)) {
                LookTimes.pointAfter(from, air, day, offset, it)
            }.takeWhile { it <= air + 8 * day }.toList()
            assertEquals(from + offset, points.first())
            points.zipWithNext { a, b ->
                assertEquals(a, LookTimes.pointAtOrBefore(from, air, day, offset, a))
                assertEquals(a, LookTimes.pointAtOrBefore(from, air, day, offset, b - 1))
                assertEquals(b, LookTimes.pointAfter(from, air, day, offset, b - 1))
            }
            val hourlyUntil = air + 2 * day + offset
            val later = points.filter { it > hourlyUntil }
            assertEquals((1..12).map { hourlyUntil + it * 6 * hour } + listOf(4, 5).map { hourlyUntil + it * day }, later.filter { it <= hourlyUntil + 5 * day })
        }
    }

    @Test
    fun `nothing is looked at before air`() {
        val before = airOf(3) - 2 * day
        assertTrue(looks(input(episodes = (1..3).map { episode(it, before) }), before).none { it.episodeId == id(3) })
    }

    @Test
    fun `episodes neither wanted nor tracked are not looked at`() {
        val notDownloading = input(subject = subject(download = DownloadSwitch()))
        assertTrue(looks(notDownloading).isEmpty())
        val tracked = input(subject = subject(download = DownloadSwitch()), episodes = (1..3).map { episode(it, tracked = it == 2) })
        assertEquals(listOf(id(2)), looks(tracked).map { it.episodeId })
    }

    @Test
    fun `delivered skipped user picked and already downloading from a media picked for you are not looked at`() {
        val records = mapOf(
            id(1) to record(EpisodeState.DELIVERED),
            id(2) to episodeRecord(state = EpisodeState.WANT, media = TestPick("p2", "dmhy", now, byUser = true)),
        )
        assertTrue(looks(input(subject = subject(episodes = records))).isEmpty())
        val building = input(
            subject = subject(episodes = mapOf(id(2) to episodeRecord(media = TestPick("x2", "mikan", now, byUser = false)))),
            downloads = listOf(copy("c2", mediaId = "x2")),
        )
        assertTrue(looks(building).isEmpty())
        // J4.5: 另找到的还没建下载时照旧顺着这一路看
        val notBuilt = input(subject = subject(episodes = mapOf(id(2) to episodeRecord(media = TestPick("x2", "mikan", now, byUser = false)))))
        assertEquals(listOf(id(2)), looks(notBuilt).map { it.episodeId })
    }

    @Test
    fun `J6_1 the version is still looked at while a stalled copy waits for its replacement`() {
        // 照版本取的 m2 停滞了、记了失效, 那一份留着接着下: 照旧顺着这一路看 (出了新的一条就接替它)
        val stalled = input(
            subject = subject(episodes = mapOf(id(2) to episodeRecord(dead = setOf("m2")))),
            downloads = listOf(copy("c2", mediaId = "m2", problem = DownloadProblem.Stalled(now - hour))),
        )
        assertEquals(listOf(id(2)), looks(stalled).map { it.episodeId })
        // 这次要的就是它 (查到的那一条, 没失效; 还没判下不成) 的照旧不看
        val downloading = input(
            subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("m2", meow.key, now - hour)))),
            downloads = listOf(copy("c2", mediaId = "m2", problem = DownloadProblem.Stalled(now - hour))),
        )
        assertTrue(looks(downloading).none { it.episodeId == id(2) })
        // 查到了接替它的 n2, 重启后手里没有那条资源: 照查到它的那次查询再取一次
        val restarted = input(
            subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("n2", meow.key, now - hour), dead = setOf("m2")))),
            downloads = listOf(copy("c2", mediaId = "m2", problem = DownloadProblem.Stalled(now - hour))),
        )
        assertEquals("take the found media again", looks(restarted).single { it.episodeId == id(2) }.reason)
    }

    @Test
    fun `A211 J3_1 P1 with a version the next episode wakes at its first look time without anything else going on`() {
        // 第 2 集交付了, 在等第 3 集播出: 没有别的要办的事, 照第 3 集播出后错开的第一个查的时刻醒
        val delivered = mapOf(id(1) to record(EpisodeState.DELIVERED), id(2) to record(EpisodeState.DELIVERED))
        val downloading = input(subject = subject(episodes = delivered))
        assertEquals(airOf(3) + downloading.offset, nextWakeAt(downloading, now))
        // 不下载、追平了的: 盯着下一集, 同样醒
        val following = input(
            subject = subject(download = DownloadSwitch(on = false), episodes = delivered),
            episodes = listOf(episode(1, watched = true), episode(2, watched = true), episode(3, tracked = true)),
        )
        assertEquals(airOf(3) + following.offset, nextWakeAt(following, now))
        // 到了那一刻真去查
        val later = airOf(3) + following.offset
        assertEquals(listOf(id(3)), looks(input(subject = subject(episodes = delivered), episodes = (1..3).map { episode(it, later) }), later).map { it.episodeId })
    }

    @Test
    fun `A46 P1 a download in progress alone schedules no wake`() {
        val downloading = input(
            subject = subject(
                episodes = mapOf(
                    id(1) to record(EpisodeState.DELIVERED),
                    id(2) to episodeRecord(state = EpisodeState.WANT, media = TestPick("m2", "dmhy", now - day, byUser = false)),
                ),
            ),
            episodes = (1..2).map { episode(it) },
            airing = AiringState.FINISHED,
            downloads = listOf(copy("c2", mediaId = "m2")),
        )
        assertTrue(looks(downloading).isEmpty())
        assertNull(nextWakeAt(downloading, now))
    }

    @Test
    fun `the found media is taken again after a restart from the stored answer`() {
        val found = input(subject = subject(episodes = mapOf(id(2) to episodeRecord(found = FoundMedia("m2", meow.key, now - hour)))))
        val need = looks(found).single()
        assertEquals(now - hour, need.fetchedAfter)
        assertEquals(Urgency.Event, need.urgency)
    }

    @Test
    fun `the media in R6_4 is taken again after a restart`() {
        val picked = input(subject = subject(episodes = mapOf(id(2) to episodeRecord(state = EpisodeState.WANT, media = TestPick("p2", "mikan", now, byUser = true)))))
        val need = needsOf(picked, now).single { it.key is NeedKey.Picked }
        assertEquals("mikan", need.sourceId)
    }

    // ---------------------------------------------------------------- 选版本

    @Test
    fun `J1_1 a new subscription picks a version`() {
        val want = selectionWantOf(input(subject = subject(version = SubscribedVersion())), now)
        assertEquals(SelectionKind.NEW, want?.kind)
    }

    @Test
    fun `A210 J3_2 a first selection that is tried again wants results of the latest check after the episode aired`() {
        fun wantAt(time: Long) = selectionWantOf(input(subject = subject(version = SubscribedVersion()), episodes = (1..2).map { episode(it, time) }), time)?.fetchedAfter
        assertEquals(airOf(2), wantAt(airOf(2) + hour / 2))
        assertEquals(airOf(2) + hour, wantAt(airOf(2) + hour))
        assertEquals(airOf(2) + 3 * hour, wantAt(airOf(2) + 5 * hour))
        assertEquals(airOf(2) + 2 * day, wantAt(airOf(2) + 4 * day))
    }

    @Test
    fun `A215 J3_2 a show without a version is picked again as soon as the site-wide feed mentions its latest episode`() {
        val at = airOf(2) + 2 * hour
        fun wantOf(version: SubscribedVersion, hit: Long?, memory: SubjectMemory = SubjectMemory(subscribedAtMillis = airOf(1))) = selectionWantOf(
            input(subject = subject(version = version), episodes = (1..2).map { episode(it, at) }, memory = memory)
                .copy(feedHits = hit?.let { mapOf(id(2) to it) }.orEmpty()), at,
        )
        // 1 小时那次查完没有, 下一次是 3 小时: 列表里提到了当场再选, 结果要那以后的
        val missed = SubscribedVersion(miss = VersionMiss(atMillis = airOf(2) + hour))
        assertNull(wantOf(missed, hit = null))
        assertEquals(at - 60_000, wantOf(missed, hit = at - 60_000)?.fetchedAfter)
        assertNull(wantOf(missed, hit = airOf(2) + hour / 2), "查完没有以前提到的不再选")
        // 有源没答上来在等 30 分钟再来的: 上一次以后提到了的当场选, 以前提到的照等
        val retrying = SubjectMemory(subscribedAtMillis = airOf(1), selectionRetryAt = at + 10 * 60_000)
        assertEquals(0, wantOf(SubscribedVersion(), hit = at - 60_000, memory = retrying)?.retryAtMillis)
        assertEquals(retrying.selectionRetryAt, wantOf(SubscribedVersion(), hit = at - 25 * 60_000, memory = retrying)?.retryAtMillis)
    }

    @Test
    fun `J3a a show without a version is checked once more after signing in to a drive and other sites answer from what they gave`() {
        val at = airOf(2) + 2 * hour
        val missedAt = airOf(2) + hour + 60_000
        fun wantOf(signedInAt: Long, time: Long = at) = selectionWantOf(
            input(subject = subject(version = SubscribedVersion(miss = VersionMiss(atMillis = missedAt))), episodes = (1..2).map { episode(it, time) })
                .copy(driveSignedInAtMillis = signedInAt), time,
        )
        assertNull(wantOf(signedInAt = 0))
        assertNull(wantOf(signedInAt = missedAt - 1), "查完没有以前登录的已经问过")
        assertEquals(airOf(2) + hour, wantOf(signedInAt = at - 60_000)?.fetchedAfter)
        // 到了下一个补查的时刻: 照那个时刻重问各站
        assertEquals(airOf(2) + 3 * hour, wantOf(signedInAt = at, time = airOf(2) + 3 * hour)?.fetchedAfter)
    }

    @Test
    fun `J3a a signed out drive is left out of picking and searching but the version on it is still followed`() {
        val drive = QuerySource("pan", "网盘", SourceCategory.DRIVE, webView = false, signedOut = true)
        val base = input(sources = RuleFixtures.sources + drive)
        val asked = SelectionWant(RuleFixtures.SUBJECT, "", SelectionKind.NEW, "", userAsked = true, requestedAtMillis = now, sinceMillis = now, retryAtMillis = 0, episodeId = id(2), fetchedAfter = 0)
        assertEquals(setOf("dmhy", "mikan", "web"), selectionSourcesOf(base, asked))
        val onDrive = PickedVersion(DriveShareLineage("pan", "pan", DriveShareLocation("share", "", "", "folder", emptyList())), "网盘", pickedAtMillis = airOf(1))
        val following = input(subject = subject(version = SubscribedVersion(auto = onDrive, createdAtMillis = airOf(1))), sources = RuleFixtures.sources + drive)
        assertTrue(needsOf(following, now).any { it.key is NeedKey.Look && it.sourceId == "pan" })
    }

    @Test
    fun `A215 a show without a version waits in the feeds for two days after its latest episode`() {
        fun waits(time: Long, version: SubscribedVersion = SubscribedVersion()) =
            versionWaitOf(input(subject = subject(version = version), episodes = (1..2).map { episode(it, time) }), time)?.episodeId
        assertEquals(id(2), waits(airOf(2) + hour))
        assertNull(waits(airOf(2) + 2 * day + 1))
        assertNull(waits(airOf(2) + hour, SubscribedVersion(auto = meow)), "有版本的顺着用的那一路等")
        // 别的作品本来就在拉的列表; 没有在拉的只拉排最前的一个
        fun source(id: String, feed: Boolean, background: Boolean = true) = QuerySource(id, id, SourceCategory.BT, webView = false, background = background, siteFeed = feed)
        val sources = listOf(source("no-feed", feed = false), source("quiet", feed = true, background = false), source("a", feed = true), source("b", feed = true))
        assertEquals(listOf("a"), versionFeedSourcesOf(sources, polled = emptySet()))
        assertEquals(listOf("b"), versionFeedSourcesOf(sources, polled = setOf("b")))
        assertEquals(emptyList(), versionFeedSourcesOf(sources.take(2), polled = emptySet()))
    }

    @Test
    fun `J1_1 J3_3 choosing automatic again after a selection no source answered picks at once`() {
        // 上一次 (asked 那一刻按的) 选到头源都没答上来, retryAt 以后再来
        val asked = now - hour / 2
        val retryAt = now + hour / 4
        val memory = SubjectMemory(subscribedAtMillis = airOf(1), selectionRetryAt = retryAt, selectionRetryFor = asked)
        fun wantFor(request: SelectionRequest?) =
            assertNotNull(selectionWantOf(input(subject = subject(version = SubscribedVersion(), request = request), memory = memory), now))
        // 同一次请求、后台自己的补查: 照旧等到 retryAt
        assertEquals(retryAt, wantFor(SelectionRequest(SubscriptionOrigin.User, asked)).retryAtMillis)
        assertEquals(retryAt, wantFor(null).retryAtMillis)
        assertNull(SelectionQueue.next(listOf(wantFor(SelectionRequest(SubscriptionOrigin.User, asked))), running = false, now))
        assertNull(SelectionQueue.next(listOf(wantFor(null)), running = false, now))
        // 之后又按了一次「自动」、开关了下载 (都记一次新的请求): 当场选
        val again = wantFor(SelectionRequest(SubscriptionOrigin.User, now - 60_000))
        assertEquals(0, again.retryAtMillis)
        assertEquals(again.subjectId, SelectionQueue.next(listOf(again), running = false, now)?.subjectId)
        val switched = selectionWantOf(
            input(subject = subject(version = SubscribedVersion(miss = VersionMiss(atMillis = asked)), request = SelectionRequest(SubscriptionOrigin.User, now - 60_000)), memory = memory),
            now,
        )
        assertEquals(0, assertNotNull(switched).retryAtMillis)
    }

    @Test
    fun `A3 J1_2 switching the download before the version is seen picks again from the stored results`() {
        val switched = subject(news = VersionNews(meow.pickedAtMillis), request = SelectionRequest(SubscriptionOrigin.User, meow.pickedAtMillis + 1))
        val want = assertNotNull(selectionWantOf(input(subject = switched), now))
        assertEquals(true, want.regroup)
        assertEquals(0, want.fetchedAfter)
    }

    @Test
    fun `A5 J1_3 a preference change picks again only what has no version yet`() {
        val changedAt = meow.pickedAtMillis + 1
        // 已经有版本的自动不动, 看没看过 (R7) 一样
        assertNull(selectionWantOf(input(subject = subject(news = VersionNews(meow.pickedAtMillis))), now, preferencesChangedAt = changedAt))
        assertNull(selectionWantOf(input(subject = subject(news = null)), now, preferencesChangedAt = changedAt))
        // 指定的不动
        val pinned = subject(version = SubscribedVersion(mode = VersionMode.PINNED, pinned = meow), news = VersionNews(0))
        assertNull(selectionWantOf(input(subject = pinned), now, preferencesChangedAt = changedAt))
        // 还没有版本的照新偏好挑
        val missing = subject(version = SubscribedVersion(miss = VersionMiss(atMillis = changedAt - 10)))
        assertEquals(true, selectionWantOf(input(subject = missing), now, preferencesChangedAt = changedAt)?.regroup)
    }

    @Test
    fun `A5 J1_3 a preference change remembered across a restart picks again from the stored results only`() {
        // 还没有版本 (查完没有满足的) 的照新偏好在存着的里重挑
        val missing = subject(version = SubscribedVersion(miss = VersionMiss(atMillis = meow.pickedAtMillis)))
        val changed = input(subject = missing, memory = SubjectMemory(subscribedAtMillis = airOf(1), preferenceChangedAt = meow.pickedAtMillis + 1))
        assertEquals(true, assertNotNull(selectionWantOf(changed, now)).regroup)
        val run = SelectionRun(now, SelectionKind.RELIST, userAsked = true, episodeId = id(2), fetchedAfter = 0, sources = setOf("dmhy"), regroup = true)
        val selecting = needsOf(changed.copy(memory = changed.memory.copy(selection = run)), now).filter { it.key is NeedKey.Select }
        assertTrue(selecting.isNotEmpty() && selecting.all { it.storedOnly })
    }

    @Test
    fun `J3_2 no version - picked again after the latest episode aired`() {
        val missing = subject(version = SubscribedVersion(miss = VersionMiss(atMillis = airOf(2) + 30 * 60_000)))
        val at = airOf(2) + 3 * hour + 1
        val want = selectionWantOf(input(subject = missing, episodes = (1..3).map { episode(it, at) }), at)
        assertEquals(airOf(2) + 3 * hour, want?.fetchedAfter)
    }

    @Test
    fun `A61 J3_2 no version - the checks stop two days after the latest episode and start again with the next one`() {
        val checked = subject(version = SubscribedVersion(miss = VersionMiss(atMillis = airOf(2) + 2 * day + 1)))
        val later = airOf(2) + 5 * day
        assertNull(selectionWantOf(input(subject = checked, episodes = (1..3).map { episode(it, later) }), later), "两天的都查过了: 不再补查")
        val next = airOf(3) + 1
        assertEquals(airOf(3), selectionWantOf(input(subject = checked, episodes = (1..3).map { episode(it, next) }), next)?.fetchedAfter, "出了新的一集当场查")
    }
}
