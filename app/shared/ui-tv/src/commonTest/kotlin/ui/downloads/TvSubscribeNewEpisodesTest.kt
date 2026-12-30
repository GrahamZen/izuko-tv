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
import me.him188.ani.app.domain.subscription.schedule.CopyOwner
import me.him188.ani.app.domain.subscription.PickedVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.resolveEpisodeAirTime
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.NewEpisodeMark
import me.him188.ani.app.domain.subscription.schedule.EpisodeDownload
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.domain.tvremote.TvReadyEpisodes
import me.him188.ani.app.ui.notice.TvSubscribeNewEpisodeNotice
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.UTC9
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/**
 * 新剧集通知界面那一半: 交给规则的是什么 (能看了的集、该盯的集、哪些作品判, [tvSubscribeNewEpisodesOf])、记录怎么改交给谁 ([tvSubscribeNewEpisodeMarkChanges])
 * 与被盯着的集什么时候算能看. 判法本身 (一批一条、留着的那一条、没追平不发) 在 app-data 的 NoticesTest.
 */
class TvSubscribeNewEpisodesTest {
    /** 2026-10-20 周二 12:00 (东京): 第 8 集 (10 月 19 日) 播出了, 下一集 10 月 26 日 */
    private val now = Instant.parse("2026-10-20T03:00:00Z")
    private val old = now.toEpochMilliseconds() - 60.days.inWholeMilliseconds

    /** 第 8 集算播出的时刻 (只知道日期: 日本时间 10 月 19 日结束时) */
    private val air8 = Instant.parse("2026-10-19T15:00:00Z").toEpochMilliseconds()
    private val found = air8 + 2.hours.inWholeMilliseconds

    private fun episode(id: Int, sort: Int, date: LocalDate, watched: Boolean) = EpisodeCollectionInfo(
        EpisodeInfo(episodeId = id, type = EpisodeType.MainStory, airDate = PackedDate(date.year, date.month.ordinal + 1, date.day), sort = EpisodeSort(sort)),
        if (watched) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
    )

    /** 2026-08-31 起每周一播、12 集, 前 [watched] 集看过; 分集 id = 100 + 集号 */
    private fun weekly(watched: Int): SubjectCollectionInfo {
        val first = LocalDate(2026, 8, 31)
        val episodes = (1..12).map { n -> episode(100 + n, n, LocalDate.fromEpochDays(first.toEpochDays() + (n - 1) * 7), n <= watched) }
        return createTestSubjectCollection(1, episodes, UnifiedCollectionType.DOING)
    }

    /** 不下的集, 用的那一路上有了 (从 [since] 起) */
    private fun matched(sort: String, since: Long = found) =
        testEpisode(0, sort = sort, stage = EpisodeStage.AVAILABLE, wanted = false, availableAtMillis = since)

    /** 不下的集, 用的那一路上还没有 */
    private fun searching(sort: String) = testEpisode(0, sort = sort, dueMillis = (now + 1.hours).toEpochMilliseconds(), stage = EpisodeStage.WAITING, wanted = false)

    /** 一部不下载的订阅: 两个月前订的; 调度给的各集照 [tracked] (分集 id → 状态); 这个进程里对过看过进度没有照 [progressSynced] */
    private fun followed(
        info: SubjectCollectionInfo,
        tracked: Map<Int, EpisodeStatus> = emptyMap(),
        mark: NewEpisodeMark? = null,
        subscribedAt: Long = old,
        progressSynced: Boolean = true,
    ) = testSubscribed(
        testSubscription(downloading = false, subscribedAtMillis = subscribedAt), testSubjectOf(tracked, progressSynced = progressSynced), info, mark = mark,
    )

    private fun noticeOf(subscribed: TvSubscribed, at: Instant = now) = tvSubscribeNewEpisodesOf(subscribed, "作品", at, UTC9)

    @Test
    fun `a tracked episode counts once the version in use has it`() {
        // 追平了, 第 8 集播出了; 引擎还没管到、用的那一路上还没有: 还不能看, 没有通知
        assertEquals(7, tvSubscribeWatchables(followed(weekly(7)), null, now, UTC9)!!.size)
        assertNull(noticeOf(followed(weekly(7))))
        assertNull(noticeOf(followed(weekly(7), mapOf(108 to searching("08")))))
        // 用的那一路上有了: 能看, 从有了的时刻算; 发一条, 按确定播第 8 集
        val subscribed = followed(weekly(7), mapOf(108 to matched("08")))
        assertEquals(TvSubscribeWatchable(108, "8", found, watched = false), tvSubscribeWatchables(subscribed, null, now, UTC9)!!.last())
        val notice = noticeOf(subscribed)!!
        assertEquals(listOf(108 to "8"), notice.episodes)
        assertEquals(found, notice.atMillis)
        assertEquals(NewEpisodeMark(listOf(108), found), notice.mark)
        // 只关注不下载: 说明写找到了资源
        assertFalse(notice.downloaded)
        // 本机有别处下好的一份也算 (调度给的能看的时刻是 0)
        val cached = testEpisode(0, sort = "08", stage = EpisodeStage.DOWNLOADED, wanted = false, watchableAtMillis = 0, copies = listOf(testCopy("c", owner = CopyOwner.OTHER)))
        assertEquals(listOf(108 to "8"), noticeOf(followed(weekly(7), mapOf(108 to cached)))!!.episodes)
    }

    @Test
    fun `an episode counted by air time says it has aired and may not play yet`() {
        // 「不下载作品的新集通知」选「播出后」(产品设计 11.1a): 调度照首发时刻给了能看、标了 byAiring
        val subscribed = followed(weekly(7), mapOf(108 to matched("08").copy(byAiring = true)))
        val notice = noticeOf(subscribed)!!
        assertEquals(listOf(108 to "8"), notice.episodes)
        assertTrue(notice.aired)
        assertTrue(TvSubscribeNewEpisodeNotice.airedOf(TvSubscribeNewEpisodeNotice.noticesOf(listOf(notice)).single()))
        // 对照: 用的那一路上找到的照旧写找到了资源
        val plain = noticeOf(followed(weekly(7), mapOf(108 to matched("08"))))!!
        assertFalse(plain.aired)
        assertFalse(TvSubscribeNewEpisodeNotice.airedOf(TvSubscribeNewEpisodeNotice.noticesOf(listOf(plain)).single()))
    }

    @Test
    fun `a copy finished elsewhere on this tv notifies with or without a version in use`() {
        // 追平到第 7 集, 第 8 集本机从别处下好了 (播放时缓存的): 本机有了就发, 有没有订阅版本一样
        val cached = testEpisode(0, sort = "08", stage = EpisodeStage.DOWNLOADED, wanted = false, watchableAtMillis = 0, copies = listOf(testCopy("c", owner = CopyOwner.OTHER)))
        fun subscribed(version: PickedVersion?) = testSubscribed(
            testSubscription(auto = version, downloading = false, subscribedAtMillis = old), testSubjectOf(mapOf(108 to cached)), weekly(7),
        )
        val withVersion = subscribed(testPicked("Group A", subject = "v1"))
        assertNotNull(withVersion.subscription.version.inUse)
        assertEquals(listOf(108 to "8"), noticeOf(withVersion)!!.episodes)
        val noVersion = subscribed(null)
        assertNull(noVersion.subscription.version.inUse)
        assertEquals(listOf(108 to "8"), noticeOf(noVersion)!!.episodes)
    }

    /** 第 9 集 (10 月 26 日) 放送表上还没播出: 10 月 25 日 22:00 (东京); 调度因为平台先行配信已经在盯它 */
    private val beforeAir9 = Instant.parse("2026-10-25T13:00:00Z")
    private val early9 = beforeAir9.toEpochMilliseconds() - 1.hours.inWholeMilliseconds

    /** 不下的集, 放送表上还没播出, 调度已经在盯、用的那一路上从 [since] 起有了 */
    private fun earlyMatched(sort: String, since: Long = early9) =
        testEpisode(0, sort = sort, stage = EpisodeStage.AVAILABLE, wanted = false, tracked = true, availableAtMillis = since)

    @Test
    fun `an episode out before its scheduled air time is notified once the version in use has it`() {
        // 追平到第 8 集; 第 9 集放送表上明天才播, 资源已经出了: 能看, 从有了的那一刻算, 发一条
        val subscribed = followed(weekly(8), mapOf(109 to earlyMatched("09")))
        assertEquals(TvSubscribeWatchable(109, "9", early9, watched = false), tvSubscribeWatchables(subscribed, null, beforeAir9, UTC9)!!.last())
        val notice = noticeOf(subscribed, beforeAir9)!!
        assertEquals(listOf(109 to "9"), notice.episodes)
        assertEquals(early9, notice.atMillis)
        // 用的那一路上还没有: 不算能看, 不发
        val waiting = testEpisode(0, sort = "09", stage = EpisodeStage.WAITING, wanted = false, tracked = true)
        assertNull(noticeOf(followed(weekly(8), mapOf(109 to waiting)), beforeAir9))
    }

    /** 2026-10-19 周一 20:15 (东京): 第 8 集当天, 只写了日期, 那天过完才算播出 */
    private val onAirDay = Instant.parse("2026-10-19T11:15:00Z")

    @Test
    fun `a date only episode is not aired on its own day but counts once out early`() {
        // 追平到第 7 集; 第 8 集今天播 (只写了日期): 还不算播出, 不算能看, 不发
        assertEquals(7, tvSubscribeWatchables(followed(weekly(7)), null, onAirDay, UTC9)!!.size)
        assertNull(noticeOf(followed(weekly(7)), onAirDay))
        // 资源今天上午就出了 (调度已经在盯): 照提前出的规矩能看, 从有了的那一刻算, 发一条
        val morning = Instant.parse("2026-10-19T01:00:00Z").toEpochMilliseconds()
        val subscribed = followed(weekly(7), mapOf(108 to earlyMatched("08", since = morning)))
        assertEquals(TvSubscribeWatchable(108, "8", morning, watched = false), tvSubscribeWatchables(subscribed, null, onAirDay, UTC9)!!.last())
        val notice = noticeOf(subscribed, onAirDay)!!
        assertEquals(listOf(108 to "8"), notice.episodes)
        assertEquals(morning, notice.atMillis)
        // 那天过完: 算播出了, 能看的时刻照播出与有了取晚的 (通知留着的那一条时间不变, 见 newEpisodeNoticeOf)
        assertEquals(TvSubscribeWatchable(108, "8", air8, watched = false), tvSubscribeWatchables(subscribed, null, now, UTC9)!!.last())
    }

    @Test
    fun `an episode out early is not notified while an aired one is still unwatched`() {
        // 第 8 集播出了没看 (没追平), 第 9 集早出了: 能看的集里有它, 但不发通知
        val subscribed = followed(weekly(7), mapOf(108 to matched("08"), 109 to earlyMatched("09")))
        assertEquals(listOf(108, 109), tvSubscribeWatchables(subscribed, null, beforeAir9, UTC9)!!.filter { !it.watched }.map { it.episodeId })
        assertNull(noticeOf(subscribed, beforeAir9))
    }

    @Test
    fun `only the next batch counts when several episodes are out early`() {
        // 第 9、10 集都早出了 (整季提前上线): 只算紧接着的下一批 (第 9 集), 通知照它发; 第 10 集等它那一批
        val subscribed = followed(weekly(8), mapOf(109 to earlyMatched("09"), 110 to earlyMatched("10")))
        assertEquals(listOf(109), tvSubscribeWatchables(subscribed, null, beforeAir9, UTC9)!!.filter { !it.watched }.map { it.episodeId })
        assertEquals(listOf(109 to "9"), noticeOf(subscribed, beforeAir9)!!.episodes)
    }

    @Test
    fun `no notice before the watched progress of the show is synced in this process`() {
        // 第 8 集用的那一路上有了; 这个进程里还没从 Bangumi 对过看过进度 (别的设备上可能已经看了): 先不发
        assertNull(noticeOf(followed(weekly(7), mapOf(108 to matched("08")), progressSynced = false)))
        // 对过了、第 8 集确实没看: 照常发
        assertEquals(listOf(108 to "8"), noticeOf(followed(weekly(7), mapOf(108 to matched("08"))))!!.episodes)
        // 对过以后才知道别的设备上看了第 8 集: 不发
        assertNull(noticeOf(followed(weekly(8), mapOf(108 to matched("08")))))
    }

    @Test
    fun `a show without a notice says why for the log`() {
        val decide = { subscribed: TvSubscribed -> tvSubscribeNewEpisodesDecision(subscribed, "作品", now, UTC9) }
        assertTrue(decide(followed(weekly(7), mapOf(108 to matched("08")), progressSynced = false)).why.contains("not synced"))
        val watched = decide(followed(weekly(8), mapOf(108 to matched("08"))))
        assertNull(watched.notice)
        assertTrue(watched.why.startsWith("none: by the rules") && watched.why.contains("watched up to 8"), watched.why)
        val told = decide(followed(weekly(7), mapOf(108 to matched("08"))))
        assertEquals(listOf(108 to "8"), told.notice!!.episodes)
        assertTrue(told.why.startsWith("notice: episodes [8]"), told.why)
    }

    @Test
    fun `a tracked episode never counts by time alone`() {
        // 用的那一路上一直没有: 播出多久都不算能看, 不发
        val later = Instant.fromEpochMilliseconds(air8) + 5.days
        assertNull(noticeOf(followed(weekly(7), mapOf(108 to searching("08"))), later))
        val late = testEpisode(0, sort = "08", dueMillis = air8, stage = EpisodeStage.PROBLEM, wanted = false, problem = testProblem(TroubleKind.LATE))
        assertNull(noticeOf(followed(weekly(7), mapOf(108 to late)), later))
        assertNull(noticeOf(followed(weekly(7)), later))
        // 这一路断更、应用换了一路后那一路上有了: 从那一刻算
        val elsewhere = air8 + 7.hours.inWholeMilliseconds
        val out = followed(weekly(7), mapOf(108 to matched("08", elsewhere)))
        val notice = noticeOf(out, Instant.fromEpochMilliseconds(elsewhere) + 1.hours)!!
        assertEquals(listOf(108 to "8"), notice.episodes)
        assertEquals(elsewhere, notice.atMillis)
    }

    @Test
    fun `only shows followed and read locally are judged and the tracked episodes start on the subscribing day`() {
        // 第 8 集是订阅那天以前播出的: 播出了就能看 (不用盯), 但交给规则的「该盯的」里没有它, 不算新剧集
        val lateSubscriber = followed(weekly(7), subscribedAt = (now + 1.days).toEpochMilliseconds())
        assertEquals(8, tvSubscribeWatchables(lateSubscriber, null, now + 2.days, UTC9)!!.size)
        assertNull(noticeOf(lateSubscriber, now + 2.days))
        // 没在盯的、本地条目还没读出来的不判
        assertNull(noticeOf(followed(weekly(7), mapOf(108 to matched("08"))).copy(follow = false)))
        val unread = testSubscribed(testSubscription(downloading = false, subscribedAtMillis = old), testSubjectOf(mapOf(108 to matched("08"))))
        assertNull(noticeOf(unread))
    }

    @Test
    fun `mark changes leave a show alone until its local entry is read`() {
        val mark = NewEpisodeMark(listOf(108), found)
        val unread = TvSubscribeSnapshot(
            mapOf(1 to testSubscription(downloading = false, subscribedAtMillis = old)),
            status = null,
            subjects = mapOf(1 to TvSubscribeSubject("作品", null, null)),
            newEpisodeMarks = mapOf(1 to mark),
        )
        // 本地条目还没读出来: 不知道看没看完, 记着的不动
        assertEquals(emptyMap(), tvSubscribeNewEpisodeMarkChanges(unread, emptyList()))
        // 读出来了、那一批看完了: 清掉
        assertEquals(mapOf<Int, NewEpisodeMark?>(1 to null), tvSubscribeNewEpisodeMarkChanges(snapshotOf(followed(weekly(8), mark = mark)), emptyList()))
        // 新发的一条: 记下
        val next = followed(weekly(7), mapOf(108 to matched("08")))
        assertEquals(mapOf<Int, NewEpisodeMark?>(1 to mark), tvSubscribeNewEpisodeMarkChanges(snapshotOf(next), listOfNotNull(noticeOf(next))))
    }

    @Test
    fun `an auto downloaded episode is announced once it is downloaded`() {
        // 开着自动下载: 第 8 集在下时不算, 下好了发
        fun owner(stage: EpisodeStage) = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(
                mapOf(
                    108 to testEpisode(
                        0, sort = "08", dueMillis = air8, stage = stage, availableAtMillis = found,
                        download = testDownload("m", progress = 1f, finished = true).takeIf { stage == EpisodeStage.DOWNLOADED },
                    ),
                ),
            ),
            weekly(7),
        )
        assertNull(noticeOf(owner(EpisodeStage.DOWNLOADING)))
        assertEquals(listOf(108 to "8"), noticeOf(owner(EpisodeStage.DOWNLOADED))!!.episodes)
        // 说明写已自动下载完成
        assertTrue(noticeOf(owner(EpisodeStage.DOWNLOADED))!!.downloaded)
    }

    @Test
    fun `with notify on download start an episode counts once its download has data`() {
        // 「新集通知时间」选「开始下载时」: 第 8 集在等种子信息、排着队还没数据、因空间或被暂停停着时都不发; 下到数据就发, 时间照查到它的时刻, 说明写正在下载
        fun owner(download: EpisodeDownload, stage: EpisodeStage = EpisodeStage.DOWNLOADING, mark: NewEpisodeMark? = null) = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", dueMillis = air8, stage = stage, availableAtMillis = found, download = download))),
            weekly(7),
            mark = mark,
        )
        fun early(subscribed: TvSubscribed) = tvSubscribeNewEpisodesOf(subscribed, "作品", now, UTC9, downloadStart = true)
        val waiting = listOf(
            testDownload(bt = true, awaitingInfo = true),
            testDownload(bt = true),
            testDownload(progress = 0.3f, pausedForSpace = true),
            testDownload(progress = 0.3f, pausedByUser = true),
        )
        for (download in waiting) assertNull(early(owner(download)), download.toString())
        val started = owner(testDownload(progress = 0.05f, bt = true))
        val notice = early(started)!!
        assertEquals(listOf(108 to "8"), notice.episodes)
        assertEquals(found, notice.atMillis)
        assertTrue(notice.downloading)
        assertFalse(notice.downloaded)
        // 关着时照旧下好了才发
        assertNull(noticeOf(started))
        // 下好以后还是这一条: 集与时间不变, 记录不改, 说明换成已下载
        val done = owner(testDownload(progress = 1f, finished = true), EpisodeStage.DOWNLOADED, mark = notice.mark)
        val after = early(done)!!
        assertEquals(notice.episodes, after.episodes)
        assertEquals(notice.atMillis, after.atMillis)
        assertTrue(after.downloaded)
        assertFalse(after.downloading)
        assertEquals(emptyMap(), tvSubscribeNewEpisodeMarkChanges(snapshotOf(done), listOf(after)))
    }

    @Test
    fun `a batch still downloading names only the episodes not yet downloaded`() {
        // 第 7、8 集同一天播出 (一批两集), 第 7 集下好了、第 8 集还在下: 说明只写第 8 集正在下载
        val first = LocalDate(2026, 8, 31)
        val doubled = createTestSubjectCollection(
            1,
            (1..12).map { n ->
                // 第 7 集与第 8 集都在 10 月 19 日 (第 8 周), 之后每周一集
                val week = if (n <= 6) n - 1 else maxOf(n - 1, 7)
                episode(100 + n, n, LocalDate.fromEpochDays(first.toEpochDays() + week * 7), n <= 6)
            },
            UnifiedCollectionType.DOING,
        )
        val subscribed = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(
                mapOf(
                    107 to testEpisode(
                        0, sort = "07", dueMillis = air8, stage = EpisodeStage.DOWNLOADED, availableAtMillis = found,
                        download = testDownload("m7", progress = 1f, finished = true),
                    ),
                    108 to testEpisode(0, sort = "08", dueMillis = air8, stage = EpisodeStage.DOWNLOADING, availableAtMillis = found, download = testDownload("m8", progress = 0.4f)),
                ),
            ),
            doubled,
        )
        val decision = tvSubscribeNewEpisodesDecision(subscribed, "作品", now, UTC9, downloadStart = true)
        val work = assertNotNull(decision.notice, decision.why)
        assertEquals(listOf("7", "8"), work.episodes.map { it.second })
        assertTrue(work.downloading)
        assertEquals(listOf("8"), work.downloadingSorts)
        val notice = TvSubscribeNewEpisodeNotice.noticesOf(listOf(work)).single()
        assertEquals(listOf("8"), TvSubscribeNewEpisodeNotice.downloadingSortsOf(notice))
        // 对照: 没记还在下的集时照这一批全部
        val bare = TvSubscribeNewEpisodeNotice.noticesOf(listOf(TvSubscribeNewEpisodes(1, "作品", listOf(101 to "1", 102 to "2"), 5L, downloading = true))).single()
        assertEquals(listOf("1", "2"), TvSubscribeNewEpisodeNotice.downloadingSortsOf(bare))
    }

    @Test
    fun `notify on download start leaves shows that do not download alone`() {
        // 不下载的作品照旧: 用的那一路上有了才算, 与这项设置无关
        val online = followed(weekly(7), mapOf(108 to matched("08")))
        assertEquals(noticeOf(online), tvSubscribeNewEpisodesOf(online, "作品", now, UTC9, downloadStart = true))
        assertNull(tvSubscribeNewEpisodesOf(followed(weekly(7), mapOf(108 to searching("08"))), "作品", now, UTC9, downloadStart = true))
    }

    @Test
    fun `an episode still downloading under a standing notice says it is downloading`() {
        // 先发了 (不下载时用的那一路上有了), 之后打开自动下载、第 8 集下到数据: 设置关着也照此刻写正在下载
        val sent = noticeOf(followed(weekly(7), mapOf(108 to matched("08"))))!!
        val subscribed = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", dueMillis = air8, stage = EpisodeStage.DOWNLOADING, availableAtMillis = found, download = testDownload(progress = 0.4f)))),
            weekly(7),
            mark = sent.mark,
        )
        val notice = noticeOf(subscribed)!!
        assertTrue(notice.downloading)
        assertFalse(notice.downloaded)
    }

    @Test
    fun `an auto downloaded episode no longer wanted still counts as downloaded`() {
        // 下好的一集记成交付, 领域层不再算它要下 (wanted = false): 说明照样写已下载, 不写找到了资源
        val subscribed = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(
                mapOf(
                    108 to testEpisode(
                        0, sort = "08", dueMillis = air8, stage = EpisodeStage.DOWNLOADED, availableAtMillis = found, wanted = false,
                        download = testDownload("m", progress = 1f, finished = true),
                    ),
                ),
            ),
            weekly(7),
        )
        assertTrue(noticeOf(subscribed)!!.downloaded)
    }

    @Test
    fun `an episode being created is not watchable yet`() {
        // 开着自动下载, 第 8 集找到了: 被整机的事挡着、在下 (本机已冒出没下完的一份), 都不发; 下好才发 (能看照调度给的, 不照阶段推)
        fun owner(stage: EpisodeStage) = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(
                mapOf(108 to testEpisode(0, sort = "08", dueMillis = air8, stage = stage, availableAtMillis = found, copies = listOfNotNull(testCopy("c", finished = false).takeIf { stage == EpisodeStage.DOWNLOADING }))),
            ),
            weekly(7),
        )
        for (stage in listOf(EpisodeStage.HELD, EpisodeStage.DOWNLOADING)) {
            assertNull(noticeOf(owner(stage)), stage.name)
        }
        assertEquals(listOf(108 to "8"), noticeOf(owner(EpisodeStage.DOWNLOADED))!!.episodes)
    }

    @Test
    fun `a notice already sent keeps its identity and time while the batch is downloaded`() {
        // 没开自动下载时第 8 集用的那一路上有了, 发了一条 (记下)
        val online = followed(weekly(7), mapOf(108 to matched("08")))
        val sent = noticeOf(online)!!
        val mark = sent.mark
        // 打开自动下载, 第 8 集在下 (此刻不能播): 通知照旧留着, 集与时间不变, 记录不改
        fun downloading(stage: EpisodeStage) = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(
                mapOf(
                    108 to testEpisode(
                        0, sort = "08", dueMillis = air8, stage = stage, availableAtMillis = found,
                        download = testDownload("m", progress = if (stage == EpisodeStage.DOWNLOADED) 1f else 0.4f, finished = stage == EpisodeStage.DOWNLOADED),
                        watchableAtMillis = found.takeIf { stage == EpisodeStage.DOWNLOADED },
                    ),
                ),
            ),
            weekly(7),
            mark = mark,
        )
        for (stage in listOf(EpisodeStage.DOWNLOADING, EpisodeStage.DOWNLOADED)) {
            val subscribed = downloading(stage)
            val notice = noticeOf(subscribed)
            assertNotNull(notice, stage.name)
            assertEquals(sent.episodes, notice.episodes, stage.name)
            assertEquals(sent.atMillis, notice.atMillis, stage.name)
            assertEquals(emptyMap(), tvSubscribeNewEpisodeMarkChanges(snapshotOf(subscribed), listOf(notice)), stage.name)
        }
        // 下好了说明换成已下载, 还是同一条
        assertTrue(noticeOf(downloading(EpisodeStage.DOWNLOADED))!!.downloaded)
        assertFalse(noticeOf(downloading(EpisodeStage.DOWNLOADING))!!.downloaded)
    }

    @Test
    fun `an aired episode left unchecked under auto download is not a new episode`() {
        // 开着自动下载, 第 8 集播出了、用的那一路上有了, 但没勾 (不下): 领域层照 T13 不给能看的时刻. 单集行写「可播放」, 不算能看、不发通知
        val unchecked = testEpisode(0, sort = "08", stage = EpisodeStage.AVAILABLE, wanted = false, availableAtMillis = found, watchableAtMillis = null)
        val subscribed = testSubscribed(testSubscription(subscribedAtMillis = old), testSubjectOf(mapOf(108 to unchecked)), weekly(7))
        assertTrue(subscribed.autoDownload)
        assertEquals(7, tvSubscribeWatchables(subscribed, null, now, UTC9)!!.size)
        assertNull(noticeOf(subscribed))
        // 不下载的作品同一个样子: 用的那一路上有了就算能看
        val followedOnly = followed(weekly(7), mapOf(108 to unchecked))
        assertEquals(listOf(108 to "8"), noticeOf(followedOnly)!!.episodes)
    }

    @Test
    fun `the notice says downloaded whenever this tv really has the batch`() {
        // 第 8 集本机从别处下好了: 有没有版本、开没开自动下载, 说明都写已下载
        val cached = testEpisode(0, sort = "08", stage = EpisodeStage.DOWNLOADED, wanted = false, watchableAtMillis = 0, copies = listOf(testCopy("c", owner = CopyOwner.OTHER)))
        for (version in listOf(testPicked("Group A", subject = "v1"), null)) {
            for (downloading in listOf(true, false)) {
                val subscribed = testSubscribed(
                    testSubscription(auto = version, downloading = downloading, subscribedAtMillis = old), testSubjectOf(mapOf(108 to cached)), weekly(7),
                )
                val notice = noticeOf(subscribed)
                assertNotNull(notice, "version=${version != null} downloading=$downloading")
                assertTrue(notice.downloaded, "version=${version != null} downloading=$downloading")
            }
        }
        // 只是用的那一路上有了: 写找到了资源
        assertFalse(noticeOf(followed(weekly(7), mapOf(108 to matched("08"))))!!.downloaded)
    }

    @Test
    fun `an episode downloaded before its air time is announced as downloaded`() {
        // 自动下载, 追平到第 8 集; 第 9 集比放送表早出, 播出前就下好了 (阶段还是还没播出): 说明写已下载
        val ready = testEpisode(
            0, sort = "09", stage = EpisodeStage.NOT_AIRED, tracked = true, availableAtMillis = early9, watchableAtMillis = early9,
            copies = listOf(testCopy("c")),
        )
        val subscribed = testSubscribed(testSubscription(subscribedAtMillis = old), testSubjectOf(mapOf(109 to ready)), weekly(8))
        val notice = noticeOf(subscribed, beforeAir9)!!
        assertEquals(listOf(109 to "9"), notice.episodes)
        assertTrue(notice.downloaded)
    }

    @Test
    fun `an auto downloaded episode is dated when the version in use had it`() {
        // 放送后 4 小时用的那一路上有了: 通知的时间是那一刻 (调度记的), 不是放送时
        val foundAt = air8 + 4.hours.inWholeMilliseconds
        val owner = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(
                mapOf(
                    108 to testEpisode(
                        0, sort = "08", dueMillis = air8, stage = EpisodeStage.DOWNLOADED, availableAtMillis = foundAt,
                        download = testDownload("m", progress = 1f, finished = true),
                    ),
                ),
            ),
            weekly(7),
        )
        assertEquals(foundAt, noticeOf(owner)!!.atMillis)
    }

    @Test
    fun `a followed show with an episode added by hand counts once the version in use has it`() {
        // 没开自动下载, 第 8 集是亲手加的 (在下载计划里): 不等它下好 (调度给的能看的时刻是用的那一路上找到它的时刻)
        fun added(stage: EpisodeStage) = followed(
            weekly(7),
            mapOf(108 to testEpisode(0, sort = "08", dueMillis = air8, stage = stage, availableAtMillis = found, watchableAtMillis = found.takeIf { stage != EpisodeStage.WAITING })),
        )
        // 那一路上还没有: 播出多久都不算能看, 不发
        val later = Instant.fromEpochMilliseconds(air8) + 2.days
        assertNull(noticeOf(added(EpisodeStage.WAITING), later))
        // 那一路上有了 (在下): 从那一刻算, 发; 说明写找到了资源 (不是自动下载下好的)
        val notice = noticeOf(added(EpisodeStage.DOWNLOADING))!!
        assertEquals(listOf(108 to "8"), notice.episodes)
        assertEquals(found, notice.atMillis)
        assertFalse(notice.downloaded)
        // 本机下好了也算
        assertEquals(listOf(108 to "8"), noticeOf(added(EpisodeStage.DOWNLOADED))!!.episodes)
    }

    /** 2026-11-17 12:00 (东京): 第 12 集 (最后一集, 11 月 16 日) 播出了 */
    private val afterFinale = Instant.parse("2026-11-17T03:00:00Z")

    /** 第 12 集算播出的时刻 (只知道日期: 日本时间 11 月 16 日结束时) */
    private val finaleAir = Instant.parse("2026-11-16T15:00:00Z").toEpochMilliseconds()

    /** [weekly] 那部, 条目写了总集数 12 */
    private fun finishedShow(watched: Int) = weekly(watched).let { it.copy(subjectInfo = it.subjectInfo.copy(totalEpisodes = 12)) }

    @Test
    fun `a finished show not caught up gets the finished notice from Bangumi alone`() {
        // 第 9 集看完, 第 12 集播出 (完结): 不看用的那一路, 当场发已完结通知, 写没看的全部正片, 时间是最后一集播出的时刻
        val notice = tvSubscribeNewEpisodesOf(followed(finishedShow(9)), "作品", afterFinale, UTC9)!!
        assertTrue(notice.finished)
        assertEquals(12, notice.total)
        assertEquals(listOf(110 to "10", 111 to "11", 112 to "12"), notice.episodes)
        assertEquals(finaleAir, notice.atMillis)
        // 条目没写总集数 (长篇只列到最新一集的那种): 不算完结, 没追平也就没有通知
        assertNull(tvSubscribeNewEpisodesOf(followed(weekly(9)), "作品", afterFinale, UTC9))
        // 完结以后才订的: 不发
        assertNull(tvSubscribeNewEpisodesOf(followed(finishedShow(9), subscribedAt = finaleAir + 1), "作品", afterFinale, UTC9))
        // 这个进程里还没对过进度: 不发新的
        assertNull(tvSubscribeNewEpisodesOf(followed(finishedShow(9), progressSynced = false), "作品", afterFinale, UTC9))
    }

    @Test
    fun `a caught up finished show waits for the last episode before the finished notice`() {
        // 追平到第 11 集: 第 12 集播出了、用的那一路上还没有时不发; 有了才发已完结通知 (不是「第 12 集已更新」), 时间是有了的时刻
        assertNull(tvSubscribeNewEpisodesOf(followed(finishedShow(11), mapOf(112 to searching("12"))), "作品", afterFinale, UTC9))
        val found = finaleAir + 5.hours.inWholeMilliseconds
        val notice = tvSubscribeNewEpisodesOf(followed(finishedShow(11), mapOf(112 to matched("12", since = found))), "作品", afterFinale, UTC9)!!
        assertTrue(notice.finished)
        assertEquals(listOf(112 to "12"), notice.episodes)
        assertEquals(found, notice.atMillis)
    }

    @Test
    fun `the finished notice carries the total and the downloaded count`() {
        val work = TvSubscribeNewEpisodes(1, "作品", listOf(110 to "10", 111 to "11"), 5L, finished = true, total = 12, downloadedCount = 3)
        val notice = TvSubscribeNewEpisodeNotice.noticesOf(listOf(work)).single()
        assertEquals(12, TvSubscribeNewEpisodeNotice.finishedTotalOf(notice))
        assertEquals(110, TvSubscribeNewEpisodeNotice.firstEpisodeOf(notice))
        assertNull(TvSubscribeNewEpisodeNotice.finishedTotalOf(TvSubscribeNewEpisodeNotice.noticesOf(listOf(work.copy(finished = false))).single()))
        assertEquals(NewEpisodeMark(listOf(110, 111), 5L, finished = true), work.mark)
        // 没看的几集都下好了才算在电视上能播 (下好的总数里有看过的)
        assertNull(TvSubscribeNewEpisodeNotice.readyOf(notice))
        val ready = TvSubscribeNewEpisodeNotice.noticesOf(listOf(work.copy(downloaded = true))).single()
        assertEquals(TvReadyEpisodes(1, listOf(110, 111), listOf("10", "11")), TvSubscribeNewEpisodeNotice.readyOf(ready))
    }

    @Test
    fun `the notice carries what the list and the play action need`() {
        val notice = TvSubscribeNewEpisodeNotice.noticesOf(listOf(TvSubscribeNewEpisodes(1, "作品", listOf(101 to "1", 102 to "2"), 5L))).single()
        assertEquals("subscription.newEpisode:1", notice.key)
        assertEquals(5L, notice.atMillis)
        assertEquals(listOf("1", "2"), TvSubscribeNewEpisodeNotice.sortsOf(notice))
        assertEquals(101, TvSubscribeNewEpisodeNotice.firstEpisodeOf(notice))
        assertFalse(TvSubscribeNewEpisodeNotice.downloadedOf(notice))
        val downloaded = TvSubscribeNewEpisodes(1, "作品", listOf(101 to "1"), 5L, downloaded = true)
        assertTrue(TvSubscribeNewEpisodeNotice.downloadedOf(TvSubscribeNewEpisodeNotice.noticesOf(listOf(downloaded)).single()))
        assertFalse(TvSubscribeNewEpisodeNotice.downloadingOf(notice))
        val downloading = TvSubscribeNewEpisodeNotice.noticesOf(listOf(TvSubscribeNewEpisodes(1, "作品", listOf(101 to "1"), 5L, downloading = true))).single()
        assertTrue(TvSubscribeNewEpisodeNotice.downloadingOf(downloading))
        assertFalse(TvSubscribeNewEpisodeNotice.downloadedOf(downloading))
    }

    /** [subscribed] 一部的订阅快照 (调度给的各集、对没对过进度照它) */
    private fun snapshotOf(subscribed: TvSubscribed): TvSubscribeSnapshot = TvSubscribeSnapshot(
        mapOf(1 to subscribed.subscription),
        status = testStatus(testSubjectOf(subscribed.tracked + subscribed.download.episodes, progressSynced = subscribed.progressSynced)),
        subjects = mapOf(1 to TvSubscribeSubject("作品", null, subscribed.info)),
        newEpisodeMarks = subscribed.newEpisodeMark?.let { mapOf(1 to it) }.orEmpty(),
    )

    /** 第 9 集算播出的时刻 (10 月 26 日结束时) 与它出现在用的那一路上的时刻; 那之后一天 */
    private val air9 = Instant.parse("2026-10-26T15:00:00Z").toEpochMilliseconds()
    private val found9 = air9 + 2.hours.inWholeMilliseconds
    private val afterAir9 = Instant.parse("2026-10-27T03:00:00Z")

    @Test
    fun `episodes watched on this tv move a show that is not collected to the next episode`() {
        // 审查第 20 条: 只订阅、Bangumi 上没收藏的一部 (各集都没收藏); 第 8 集提醒过, 看完以后本机记下 1 到 8 集看过; 第 9 集也出了
        val uncollected = createTestSubjectCollection(
            1, weekly(0).episodes, UnifiedCollectionType.NOT_COLLECTED,
        )
        val tracked = mapOf(108 to matched("08"), 109 to matched("09", found9))
        val base = snapshotOf(followed(uncollected, tracked, mark = NewEpisodeMark(listOf(108), found)))
        val snapshot = TvSubscribeSnapshot(
            base.subscriptions, base.status, base.subjects, newEpisodeMarks = base.newEpisodeMarks,
            watchedHere = mapOf(1 to (101..108).toSet()),
        )
        // 新剧集通知轮到第 9 集, 按确定播第 9 集
        val notice = tvSubscribeNewEpisodes(snapshot, afterAir9, UTC9).single()
        assertEquals(listOf(109 to "9"), notice.episodes)
        val subscribed = snapshot.of(1)!!
        val input = TvSubscribeHeroInput(subscribed, emptyList(), afterAir9.toEpochMilliseconds(), UTC9)
        assertEquals(109, tvSubscribePlayTarget(input)?.episodeId)
        // 订阅详情第 8 集写看过, 第 9 集没看; 卡片能看而没看的只有第 9 集
        val rows = tvSubscribeEpisodes(input).associateBy { it.id }
        assertTrue(rows.getValue(108).watched)
        assertFalse(rows.getValue(109).watched)
        assertEquals(listOf(109), tvSubscribeWatchables(subscribed, null, afterAir9, UTC9)!!.filterNot { it.watched }.map { it.episodeId })
        // 本机没记的: 照收藏 (都没看过), 通知还停在第 8 集
        assertEquals(listOf(108 to "8"), tvSubscribeNewEpisodes(base, afterAir9, UTC9).single().episodes)
    }

    @Test
    fun `a standing notice survives a cold start until the progress is synced`() {
        // 第 8 集提醒过、还没看; 第 9 集也出了. 冷启动, 这个进程里还没从 Bangumi 对过进度
        val mark = NewEpisodeMark(listOf(108), found)
        val tracked = mapOf(108 to matched("08"), 109 to matched("09", found9))
        val cold = snapshotOf(followed(weekly(7), tracked, mark = mark, progressSynced = false))
        val coldNotices = tvSubscribeNewEpisodes(cold, afterAir9, UTC9)
        // 记着的那一条照旧显示 (时间不变), 不发新的; 记录不动 (不知道看没看完)
        assertEquals(listOf(108 to "8"), coldNotices.single().episodes)
        assertEquals(found, coldNotices.single().atMillis)
        assertEquals(emptyMap(), tvSubscribeNewEpisodeMarkChanges(cold, coldNotices))
        // 没有记着的: 对过进度以前不发
        assertEquals(emptyList(), tvSubscribeNewEpisodes(snapshotOf(followed(weekly(7), tracked, progressSynced = false)), afterAir9, UTC9))
        // 对过了、第 8 集确实没看: 还是原来那一条, 时间不变, 记录不改
        val synced = snapshotOf(followed(weekly(7), tracked, mark = mark))
        val notices = tvSubscribeNewEpisodes(synced, afterAir9, UTC9)
        assertEquals(listOf(108 to "8"), notices.single().episodes)
        assertEquals(found, notices.single().atMillis)
        assertEquals(emptyMap(), tvSubscribeNewEpisodeMarkChanges(synced, notices))
        // 对过以后才知道第 8 集在别的设备上看了: 那一条清掉, 第 9 集照常发
        val watchedElsewhere = snapshotOf(followed(weekly(8), tracked, mark = mark))
        val next = tvSubscribeNewEpisodes(watchedElsewhere, afterAir9, UTC9)
        assertEquals(listOf(109 to "9"), next.single().episodes)
        assertEquals(mapOf<Int, NewEpisodeMark?>(1 to next.single().mark), tvSubscribeNewEpisodeMarkChanges(watchedElsewhere, next))
    }

    @Test
    fun `a standing notice is kept while the show has no title yet`() {
        // 第 8 集提醒过、还没看; 条目与进度都有了, 作品名还没有: 不发, 记着的那一条也不动
        val mark = NewEpisodeMark(listOf(108), found)
        val subscribed = followed(weekly(7), mapOf(108 to matched("08")), mark = mark)
        val untitled = snapshotOf(subscribed).let { snapshot ->
            TvSubscribeSnapshot(
                snapshot.subscriptions, snapshot.status,
                subjects = mapOf(1 to TvSubscribeSubject("", null, subscribed.info)),
                newEpisodeMarks = snapshot.newEpisodeMarks,
            )
        }
        val notices = tvSubscribeNewEpisodes(untitled, now, UTC9)
        assertEquals(emptyList(), notices)
        assertEquals(emptyMap(), tvSubscribeNewEpisodeMarkChanges(untitled, notices))
        // 名字有了: 还是原来那一条, 记录不改
        val titled = snapshotOf(subscribed)
        val listed = tvSubscribeNewEpisodes(titled, now, UTC9)
        assertEquals(found, listed.single().atMillis)
        assertEquals(emptyMap(), tvSubscribeNewEpisodeMarkChanges(titled, listed))
    }

    @Test
    fun `the card says a tracked episode is waiting until the followed version has it`() {
        fun card(subscribed: TvSubscribed, at: Instant = now) = tvSubscribeCardOf(subscribed, null, null, at, UTC9)!!
        val next = resolveEpisodeAirTime(PackedDate(2026, 10, 26), null)
        // 追平了, 第 8 集播出了、订阅的版本上还没有: 写等待更新, 不算有新集
        val waiting = card(followed(weekly(7), mapOf(108 to searching("08"))))
        assertEquals(TvSubscribeCardLine.Waiting(listOf("8")), waiting.line)
        assertEquals(0, waiting.newCount)
        assertEquals(TvSubscribeTab.Airing, waiting.tab)
        // 调度还没给状态的也一样
        assertEquals(TvSubscribeCardLine.Waiting(listOf("8")), card(followed(weekly(7))).line)
        // 有了: 照常写更新到第几集, 算一集新的
        val out = card(followed(weekly(7), mapOf(108 to matched("08"))))
        assertEquals(TvSubscribeCardLine.Airing("8", next), out.line)
        assertEquals(1, out.newCount)
        // 播出多久都一样: 调度没说有了就还在等
        val late = card(followed(weekly(7), mapOf(108 to searching("08"))), Instant.fromEpochMilliseconds(air8) + 3.days + 1.hours)
        assertEquals(TvSubscribeCardLine.Waiting(listOf("8")), late.line)
        // 没追平的不盯, 没有等待更新
        assertEquals(TvSubscribeCardLine.Airing("8", next), card(followed(weekly(5))).line)
    }

    @Test
    fun `a finale the followed version lacks keeps the show among the airing ones`() {
        // 12 集, 最后一集 11 月 16 日; 11 月 17 日中午 (东京): 大结局播出了, 用的那一路上还没有
        val at = Instant.parse("2026-11-17T03:00:00Z")
        val air12 = Instant.parse("2026-11-16T15:00:00Z").toEpochMilliseconds()
        val finale = testEpisode(0, sort = "12", dueMillis = air12, stage = EpisodeStage.WAITING, wanted = false)
        val card = tvSubscribeCardOf(followed(weekly(11), mapOf(112 to finale)), null, null, at, UTC9)!!
        assertEquals(TvSubscribeTab.Airing, card.tab)
        assertEquals(TvSubscribeCardLine.Waiting(listOf("12")), card.line)
    }

    /** 同一天一起播出 4 集 (第 9~12 集, 10 月 19 日), 前 8 集看过 */
    private fun batchOfFour(watchedThrough: Int): SubjectCollectionInfo {
        val first = LocalDate(2026, 8, 31)
        val episodes = (1..12).map { n ->
            val date = if (n >= 9) LocalDate(2026, 10, 19) else LocalDate.fromEpochDays(first.toEpochDays() + (n - 1) * 7)
            episode(100 + n, n, date, n <= watchedThrough)
        }
        return createTestSubjectCollection(1, episodes, UnifiedCollectionType.DOING)
    }

    @Test
    fun `a batch of four with only the first watchable notifies that one and never plays a waiting one`() {
        // 第 9~12 集一起播出, 用的那一路上只有第 9 集: 通知只说第 9 集
        val tracked = mapOf(109 to matched("09"), 110 to searching("10"), 111 to searching("11"), 112 to searching("12"))
        val sent = noticeOf(followed(batchOfFour(8), tracked))!!
        assertEquals(listOf(109 to "9"), sent.episodes)
        // 下一次照记着的那一条算: 还是只有第 9 集, 不补出还在等的几集, 时间不变
        val again = noticeOf(followed(batchOfFour(8), tracked, mark = sent.mark))!!
        assertEquals(listOf(109 to "9"), again.episodes)
        assertEquals(sent.atMillis, again.atMillis)
        // 看完第 9 集: 没有能看没看的了, 通知不留着, 播放目标不会落到还在等的第 10 集
        val watched = noticeOf(followed(batchOfFour(9), tracked, mark = sent.mark))
        assertTrue(watched == null || watched.episodes.none { (id, _) -> id in setOf(110, 111, 112) }, "$watched")
    }

    @Test
    fun `an early notified episode downloaded before its air time is not notified again`() {
        // 第 9 集平台先行, 放送表上明天才播: 在线能看了, 发了一条 (记下)
        val sent = noticeOf(followed(weekly(8), mapOf(109 to earlyMatched("09"))), beforeAir9)!!
        assertEquals(listOf(109 to "9"), sent.episodes)
        // 正式播出前打开自动下载, 第 9 集在下、下好
        fun downloading(stage: EpisodeStage) = testSubscribed(
            testSubscription(subscribedAtMillis = old),
            testSubjectOf(
                mapOf(
                    109 to testEpisode(
                        0, sort = "09", stage = stage, tracked = true, availableAtMillis = early9,
                        download = testDownload("m9", progress = if (stage == EpisodeStage.DOWNLOADED) 1f else 0.4f, finished = stage == EpisodeStage.DOWNLOADED),
                        watchableAtMillis = early9.takeIf { stage == EpisodeStage.DOWNLOADED },
                    ),
                ),
            ),
            weekly(8),
            mark = sent.mark,
        )
        // 在下、下好, 正式播出前后: 一直是同一条, 集与时间不变, 记录不改 (不重弹)
        for (stage in listOf(EpisodeStage.DOWNLOADING, EpisodeStage.DOWNLOADED)) {
            for (at in listOf(beforeAir9, afterAir9)) {
                val subscribed = downloading(stage)
                val notice = noticeOf(subscribed, at)
                assertNotNull(notice, "$stage $at")
                assertEquals(sent.episodes, notice.episodes, "$stage $at")
                assertEquals(sent.atMillis, notice.atMillis, "$stage $at")
                assertEquals(emptyMap(), tvSubscribeNewEpisodeMarkChanges(snapshotOf(subscribed), listOf(notice)), "$stage $at")
            }
        }
    }
}
