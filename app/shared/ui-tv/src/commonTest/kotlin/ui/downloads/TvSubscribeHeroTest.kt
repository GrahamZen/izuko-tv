/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.selection.VersionMismatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectProgressInfo
import me.him188.ani.app.domain.episode.episodeTimeline
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.media.continuation.DriveShareLineage
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareLocation
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.schedule.CopyOwner
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.domain.subscription.view.SubjectPicking
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_action_choose
import me.him188.ani.app.ui.lang.tv_subscribe_action_replace
import me.him188.ani.app.ui.lang.tv_subscribe_toast_changed
import me.him188.ani.app.ui.lang.tv_subscribe_toast_download_version
import me.him188.ani.app.ui.lang.tv_subscribe_toast_download_version_all
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.UTC9
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

class TvSubscribeHeroTest {
    /** 2026-10-20 周二 20:15 (东京): 周一播的第 8 集 (只写了日期) 那天过完了, 算播出 */
    private val now = Instant.parse("2026-10-20T11:15:00Z")

    /** 8 月 31 日 (周一) 起每周一集 */
    private val first = LocalDate(2026, 8, 31)

    /** 每周一 23:30 (东京) */
    private val mondayNight = SubjectRecurrence(Instant.parse("2026-08-31T14:30:00Z"), 7.days)

    private val texts = testHeroTexts

    private val groupA = testPicked("Group A", subject = "v1")

    /** 指定了 Group A 的订阅 */
    private val pinned = testSubscription(mode = VersionMode.PINNED, pinned = groupA)

    /** 自动选择的订阅 (此刻用 Group A) */
    private val auto = testSubscription(auto = groupA)

    private fun episode(n: Int, watched: Boolean) = EpisodeCollectionInfo(
        EpisodeInfo(
            episodeId = 100 + n, type = EpisodeType.MainStory, sort = EpisodeSort(n),
            airDate = LocalDate.fromEpochDays(first.toEpochDays() + (n - 1) * 7).let { PackedDate(it.year, it.month.ordinal + 1, it.day) },
        ),
        if (watched) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
    )

    /**
     * 收藏进度 (接着看哪一集) 照 [now] 算 (每一集播没播出照 [now] 看), 同播放目标看的是同一刻
     * (审查第 37 条: 工厂照真实的今天算, 第 9 集早就播出了, 追平时退回上一集的情形测不到)
     */
    private fun weekly(count: Int = 12, watched: Int = 0, recurrence: SubjectRecurrence? = null): SubjectCollectionInfo =
        createTestSubjectCollection(1, (1..count).map { episode(it, it <= watched) }, UnifiedCollectionType.DOING).copy(recurrence = recurrence).let { info ->
            info.copy(
                progressInfo = SubjectProgressInfo.compute(
                    subjectStarted = true,
                    episodes = info.episodes.map {
                        SubjectProgressInfo.Episode(
                            it.episodeId, it.collectionType, it.episodeInfo.ep, it.episodeInfo.sort, it.episodeInfo.airDate,
                            isKnownCompleted = info.episodeTimeline().isReleased(it.episodeId, now),
                        )
                    },
                    subjectAirDate = info.subjectInfo.airDate,
                ),
            )
        }

    /** 不下载的那一份 */
    private fun SubscribedSubject.followOnly(): SubscribedSubject = copy(subscription = subscription.copy(download = DownloadSwitch(on = false)))

    private fun input(
        subscription: SubscribedSubject = pinned,
        state: SubjectStatus? = null,
        info: SubjectCollectionInfo? = weekly(),
        downloads: List<TvSubscribeDownload> = emptyList(),
        at: Instant = now,
        selection: SubjectPicking? = null,
    ) = TvSubscribeHeroInput(testSubscribed(subscription, state, info).copy(selection = selection), downloads, at.toEpochMilliseconds(), UTC9)

    @Test
    fun `an episode holds the media of its request and of every copy on this device`() {
        fun held(finished: Boolean = false, downloads: List<TvSubscribeDownload> = emptyList()) = tvSubscribeHeldMedia(
            input(state = testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", download = testDownload("m8", finished = finished)))), downloads = downloads),
            108,
        )
        // 在下的、卡住的、没下成的照样算手上的 (换资源)
        assertEquals(setOf("m8"), held())
        assertEquals(setOf("m8"), held(finished = true))
        // 本机别处的一份也算; 下载那边在删的那几份不在本机的各份里, 就不算
        assertEquals(setOf("m8", "c8"), held(downloads = listOf(TvSubscribeDownload(108, "c8", "c8", completed = true, totalBytes = 1, progress = 1f, speedBytes = 0))))
    }

    /** 更换资源只是再下一份, 本机已有的都不动: 列表顶上只在行上那份还在下时说「将停止当前下载」 */
    @Test
    fun `replacing a release only stops the copy on the row while it is still downloading`() {
        val finished = TvSubscribeDownload(108, "c8", "m8", completed = true, totalBytes = 1, progress = 1f, speedBytes = 0, key = MediaCacheKey("m8", "1", "108"))
        assertFalse(tvSubscribeReplaceStops(finished))
        assertTrue(tvSubscribeReplaceStops(finished.copy(completed = false)))
        assertFalse(tvSubscribeReplaceStops(null))
    }

    @Test
    fun `an episode held back after a failed attempt is replaced from its details and its row plays`() {
        val failed = testDownload("m1")
        val state = testSubjectOf(mapOf(
                101 to testEpisode(0, sort = "01", dueMillis = 0, stage = EpisodeStage.HELD, download = failed),
                102 to testEpisode(0, sort = "02", dueMillis = 0, stage = EpisodeStage.HELD),
            ),
        )
        val input = input(state = state)
        val rows = tvSubscribeEpisodeRows(input, texts).associateBy { it.key }
        // 上次没建成的那份还记着, 手上算有 (详情里选资源是换一条); 还没下过的手上没有
        assertEquals(setOf("m1"), tvSubscribeHeldMedia(input, 101))
        assertEquals(emptySet(), tvSubscribeHeldMedia(input, 102))
        // 行上按确定照样播放 (已播出), 长按开详情
        for (id in listOf(101, 102)) {
            assertEquals(TvSubscribePanelAction.Play(id), rows.getValue("episode-$id").action)
            assertEquals("OK play", rows.getValue("episode-$id").focusHint)
            assertEquals(TvSubscribePanelAction.ShowDetails(id), rows.getValue("episode-$id").longAction)
        }
    }

    @Test
    fun `preferences read in a fixed order with kinds as stored and long keyword lists cut`() {
        val prefs = TvSubscribeMediaPrefs(kinds = listOf(SourceCategory.DRIVE, SourceCategory.BT), minHeight = 1080, include = listOf("a", "b", "c", "d"), exclude = listOf("x"))
        assertEquals("1080P+ · Drive、BT · want a、b、c and 4 · not x", tvSubscribeRuleSummary(prefs, texts))
        assertEquals("any · Web", tvSubscribeRuleSummary(TvSubscribeMediaPrefs(kinds = listOf(SourceCategory.WEB)), texts))
        assertEquals("4K+ · BT", tvSubscribeRuleSummary(TvSubscribeMediaPrefs(kinds = listOf(SourceCategory.BT), minHeight = 2160), texts))
        // 类别不限、分辨率在设置里自定义过
        assertEquals("custom · any kind", tvSubscribeRuleSummary(TvSubscribeMediaPrefs(customResolutions = true), texts))
    }

    @Test
    fun `the version line says how the version is chosen and why a show has none`() {
        assertEquals(TvSubscribeLine("pinned · Web · Group A", label = "version"), tvSubscribeVersionLine(input(), texts))
        assertEquals(TvSubscribeLine("auto pick · Web · Group A", label = "version"), tvSubscribeVersionLine(input(auto), texts))
        // 还没定下的: 找到后自动选择
        assertEquals(TvSubscribeLine("auto", label = "version"), tvSubscribeVersionLine(input(testSubscription()), texts))
        // 查完了也定不下: 直接写具体原因 (见 TvSubscribeMissReasonsTest)
        assertEquals(TvSubscribeLine("nothing", label = "version"), tvSubscribeVersionLine(input(testSubscription(miss = VersionMiss(atMillis = 1))), texts))
        val misfit = VersionMiss(atMillis = 1, found = listOf("720P", "480P"), others = 2, mismatches = setOf(VersionMismatch.RESOLUTION))
        assertEquals(
            TvSubscribeLine("2 not fit (res 720P、480P)", label = "version"),
            tvSubscribeVersionLine(input(testSubscription(miss = misfit)), texts),
        )
        // 还没有能查的集: 写为什么
        val undated = testSubscription(miss = VersionMiss(atMillis = 1, reason = MissReason.UNDATED))
        assertEquals(TvSubscribeLine("can't look · no dates", label = "version"), tvSubscribeVersionLine(input(undated), texts))
        val silent = testSubscription(miss = VersionMiss(atMillis = 1, waiting = true, reason = MissReason.UNDATED))
        assertEquals(TvSubscribeLine("can't look · no dates", label = "version"), tvSubscribeVersionLine(input(silent), texts), "没告诉的也写")
        // 刚开播还在等资源的: 同还没定下的
        val waiting = testSubscription(miss = VersionMiss(atMillis = 1, waiting = true))
        assertEquals(TvSubscribeLine("auto", label = "version"), tvSubscribeVersionLine(input(waiting), texts))
        // 在查版本的队里: 盖过还没定下、查完了也定不下的那两句
        fun selecting(subscription: SubscribedSubject, picking: SubjectPicking) = input(subscription, selection = picking)
        assertEquals(
            TvSubscribeLine("queued 3/9", label = "version"),
            tvSubscribeVersionLine(selecting(testSubscription(), SubjectPicking.Queued(SelectionKind.NEW, userAsked = false, position = 3, total = 9)), texts),
        )
        assertEquals(TvSubscribeLine("checking", label = "version"), tvSubscribeVersionLine(selecting(testSubscription(miss = VersionMiss(atMillis = 1)), SubjectPicking.Checking(SelectionKind.NEW, userAsked = false, sourcesChecked = 0, sourcesTotal = 0)), texts))
        // 有版本的 (重挑、重查) 照写用着的
        assertEquals(TvSubscribeLine("auto pick · Web · Group A", label = "version"), tvSubscribeVersionLine(selecting(auto, SubjectPicking.Checking(SelectionKind.NEW, userAsked = false, sourcesChecked = 0, sourcesTotal = 0)), texts))
    }

    @Test
    fun `the update line warns everyone following the show even when nobody downloads it`() {
        val lateEpisode = lateEpisode(expected = now - 3.days)
        // 不下载的: 断更的是领域层只盯不下的集; 不另找也不下, 后面不接话
        val followOnly = input(pinned.followOnly(), testSubjectOf(mapOf(108 to lateEpisode.copy(wanted = false, problem = testProblem(TroubleKind.LATE).copy(search = SearchState.NOT_SEARCHED)))))
        assertEquals(TvSubscribeLine("", "ep 08 3 days late", "update"), tvSubscribeUpdateLine(followOnly, texts))
        // 版本那一行不写断更
        assertEquals(TvSubscribeLine("pinned · Web · Group A", label = "version"), tvSubscribeVersionLine(followOnly, texts))
    }

    /**
     * 断更的第 8 集, 照领域层给的样子: 预计更新的时刻 [expected] (null = 不知道), 还在查它, 下一次去查在一小时后 (每查一次往后挪, 不是该有的时刻)
     */
    private fun lateEpisode(expected: Instant?) = testEpisode(
        0, sort = "08", stage = EpisodeStage.PROBLEM, problem = testProblem(TroubleKind.LATE),
        dueMillis = (now + 1.hours).toEpochMilliseconds(), expectedAtMillis = expected?.toEpochMilliseconds(),
    )

    @Test
    fun `the update line says how late an episode is and how the search for it goes`() {
        fun lateBy(expected: Instant?, search: SearchState = SearchState.LOOKING) =
            testSubjectOf(mapOf(108 to lateEpisode(expected).copy(wanted = true, problem = testProblem(TroubleKind.LATE).copy(search = search))))
        fun line(state: SubjectStatus, subscription: SubscribedSubject = pinned) = tvSubscribeUpdateLine(input(subscription, state = state), texts)
        assertEquals(TvSubscribeLine("looking", "ep 08 3 days late", "update"), line(lateBy(now - 3.days)))
        assertEquals("switched", line(lateBy(now - 3.days, SearchState.FOUND)).normal)
        assertEquals("none", line(lateBy(now - 3.days, SearchState.NONE)).normal)
        assertEquals("outside", line(lateBy(now - 3.days, SearchState.OUTSIDE_PREFERENCE)).normal)
        // 选了「只通知」而要下的: 当前版本更新后照常下
        assertEquals("downloads after", line(lateBy(now - 3.days, SearchState.NOT_SEARCHED)).normal)
        // 不到一天的写小时, 满一天写天
        assertEquals("ep 08 7 hours late", line(lateBy(now - 7.hours)).warn)
        assertEquals("ep 08 23 hours late", line(lateBy(now - 23.hours - 59.minutes)).warn)
        assertEquals("ep 08 1 day late", line(lateBy(now - 24.hours)).warn)
        // 预计更新的时刻里已带上这一路晚多久 (先行配信的往前推过了): 这一路记的晚多久不再加一遍
        val early = testSubscription(mode = VersionMode.PINNED, pinned = groupA.copy(lagMillis = -6.days.inWholeMilliseconds))
        assertEquals("ep 08 7 hours late", line(lateBy(now - 7.hours), early).warn)
        // 不知道预计更新的时刻 (没写放送日期): 只写哪一集
        assertEquals("ep 08 late", line(lateBy(null)).warn)
        // 自动选的同样照写; 还没有版本的不写 (版本那一行写着为什么)
        assertEquals("ep 08 3 days late", line(lateBy(now - 3.days), auto).warn)
        assertEquals(true, line(lateBy(now - 3.days), testSubscription()).isEmpty)
        // 下不成的集不算断更, 这一行不写
        assertEquals(true, line(testSubjectOf(mapOf(108 to testProblemEpisode(0, sort = "08")))).isEmpty)
    }

    @Test
    fun `the update line tells about the episode being waited for and leaves the row when there is none`() {
        val waiting = testEpisode(0, sort = "08", stage = EpisodeStage.WAITING, lateAtMillis = (now + 1.days + 5.hours).toEpochMilliseconds()).copy(searchedWhenLate = true)
        val fourDays = testSubscription(mode = VersionMode.PINNED, pinned = groupA.copy(lagMillis = 4.days.inWholeMilliseconds))
        fun line(episode: EpisodeStatus, subscription: SubscribedSubject = pinned) = tvSubscribeUpdateLine(input(subscription, state = testSubjectOf(mapOf(108 to episode))), texts)
        assertEquals(TvSubscribeLine("ep 08 aired 20 h · usually 4 days · search in 1 day", label = "update"), line(waiting, fourDays))
        // 估计的与还没到的四舍五入, 已经过了的不四舍五入
        val twoDays = testSubscription(mode = VersionMode.PINNED, pinned = groupA.copy(lagMillis = 42.hours.inWholeMilliseconds))
        val later = waiting.copy(lateAtMillis = (now + 1.days + 20.hours).toEpochMilliseconds())
        assertEquals("ep 08 aired 20 h · usually 2 days · search in 2 days", line(later, twoDays).normal)
        // 只通知的 (不下载的作品, 或选了「只通知」) 只提醒; 通常晚多久不知道时不写
        assertEquals("ep 08 aired 20 h · alert in 1 day", line(waiting.copy(searchedWhenLate = false)).normal)
        val soon = waiting.copy(wanted = false, searchedWhenLate = false, lateAtMillis = (now + 5.hours).toEpochMilliseconds())
        assertEquals("ep 08 aired 20 h · alert in 5 h", line(soon, pinned.followOnly()).normal)
        // 到时不判断更的只写播出多久
        assertEquals("ep 08 aired 20 h", line(waiting.copy(lateAtMillis = null)).normal)
        // 没有在等的集: 空着, 这一行让给版本偏好
        assertEquals(true, line(testEpisode(0, sort = "08", stage = EpisodeStage.DOWNLOADED)).isEmpty)
    }

    @Test
    fun `the version line starts with the kind and drops the show title from a share name`() {
        val share = DriveShareLineage("s", "drive", DriveShareLocation("share", "", "Show Title (2026) 1080P up to 5", "folder", listOf("a")))
        val info = weekly().let { it.copy(subjectInfo = it.subjectInfo.copy(nameCn = "Show Title")) }
        val version = PickedVersion(share, "Show Title (2026) 1080P up to 5")
        val subscription = testSubscription(mode = VersionMode.PINNED, pinned = version)
        assertEquals(TvSubscribeLine("pinned · Drive · (2026) 1080P up to 5", label = "version"), tvSubscribeVersionLine(input(subscription, info = info), texts))
        assertEquals(TvSubscribeLine("1080P+ · BT", label = "pref"), tvSubscribePreferenceLine(TvSubscribeMediaPrefs(kinds = listOf(SourceCategory.BT), minHeight = 1080), texts))
    }

    @Test
    fun `a version name keeps its words when no title is in it`() {
        assertEquals("(2026) 1080P", tvSubscribeShortVersionLabel("Show Title / (2026) 1080P", listOf("Show", "Show Title")))
        assertEquals("Group A 1080P", tvSubscribeShortVersionLabel("Group A 1080P", listOf("Show Title", "")))
        // 名字就是番名: 原样
        assertEquals("Show Title", tvSubscribeShortVersionLabel("Show Title", listOf("Show Title")))
    }

    @Test
    fun `the airing line gives the weekly slot with the time when known`() {
        // 第 8 集周一 23:30 才播: 播到第 7 集, 下一集与上一集差一周
        assertEquals("every Mon 23:30 · 12", tvSubscribeAiringLine(input(info = weekly(recurrence = mondayNight)), texts))
        // 只知道日期: 按日本那天写周几
        assertEquals("every Mon · 12", tvSubscribeAiringLine(input(info = weekly()), texts))
    }

    @Test
    fun `the airing line says premiere finished or nothing known`() {
        assertEquals("8/31 Mon premiere · 12", tvSubscribeAiringLine(input(at = Instant.parse("2026-08-01T00:00:00Z")), texts))
        assertEquals("done · 8", tvSubscribeAiringLine(input(info = weekly(count = 8)), texts))
        assertEquals("no episodes", tvSubscribeAiringLine(input(info = null), texts))
    }

    @Test
    fun `the airing line of a show whose next episode has no date yet does not say finished`() {
        // 8 集里只有前 4 集写了播出日期 (后面的集 Bangumi 上常常还没填), 第 4 集是 9 月 21 日播的
        val dated = (1..4).map { episode(it, watched = false) }
        val undated = (5..8).map { n ->
            EpisodeCollectionInfo(EpisodeInfo(episodeId = 100 + n, type = EpisodeType.MainStory, sort = EpisodeSort(n)), UnifiedCollectionType.NOT_COLLECTED)
        }
        val info = createTestSubjectCollection(1, dated + undated, UnifiedCollectionType.DOING)
        // 上一集刚播几天: 还在连载, 只是下一集哪天播还不知道
        assertEquals("next unknown · 8", tvSubscribeAiringLine(input(info = info, at = Instant.parse("2026-09-25T00:00:00Z")), texts))
        // 上一集播了几个月了: 列着没日期的集而早就停了, 照播完写
        assertEquals("done · 8", tvSubscribeAiringLine(input(info = info, at = Instant.parse("2026-12-25T00:00:00Z")), texts))
    }

    @Test
    fun `a title a few letters long is not cut out of other words in a version name`() {
        assertEquals("KitaujiSub 1080P", tvSubscribeShortVersionLabel("KitaujiSub 1080P", listOf("K")))
        assertEquals("KitaujiSub 1080P", tvSubscribeShortVersionLabel("K / KitaujiSub 1080P", listOf("K")))
        // 中文番名后面直接跟着别的字的照去 (网盘分享名常这样写)
        assertEquals("第二季 1080P", tvSubscribeShortVersionLabel("葬送的芙莉莲第二季 1080P", listOf("葬送的芙莉莲")))
    }

    @Test
    fun `play goes to the next episode to watch and nothing before the premiere`() {
        assertEquals(TvSubscribePlay(104, "04"), tvSubscribePlayTarget(input(info = weekly(watched = 3))))
        // 看到了最新一集之后: 停在最新播出的那集
        assertEquals(TvSubscribePlay(108, "08"), tvSubscribePlayTarget(input(info = weekly(watched = 8))))
        assertNull(tvSubscribePlayTarget(input(at = Instant.parse("2026-08-01T00:00:00Z"))))
    }

    @Test
    fun `an episode released ahead of the schedule plays from the button and its row`() {
        // 看完第 1 到 8 集; 第 9 集放送表上下周一才播, 订阅的那一路先放出来了 (不下载, 订阅说能看了), 本机没有
        val ahead = testSubjectOf(
            mapOf(109 to testEpisode(0, sort = "09", stage = EpisodeStage.AVAILABLE, wanted = false, tracked = true, availableAtMillis = now.toEpochMilliseconds())),
        )
        val released = input(subscription = pinned.followOnly(), info = weekly(watched = 8), state = ahead)
        assertEquals(TvSubscribePlay(109, "09"), tvSubscribePlayTarget(released))
        assertEquals(TvSubscribePanelAction.Play(109), tvSubscribeEpisodeRows(released, texts).first { it.key == "episode-109" }.action)
        assertEquals(setOf(109), tvSubscribeEarlyIds(released))

        // 没放出来 (等更新) 的照旧停在第 8 集, 第 9 集那一行开介绍
        val waiting = input(
            subscription = pinned.followOnly(), info = weekly(watched = 8),
            state = testSubjectOf(mapOf(109 to testEpisode(0, sort = "09", stage = EpisodeStage.NOT_AIRED, wanted = false, tracked = true))),
        )
        assertEquals(TvSubscribePlay(108, "08"), tvSubscribePlayTarget(waiting))
        assertEquals(TvSubscribePanelAction.ShowIntro(109), tvSubscribeEpisodeRows(waiting, texts).first { it.key == "episode-109" }.action)

        // 第 9 集也看过了: 停在最新能看的第 9 集, 不退回第 8 集
        assertEquals(TvSubscribePlay(109, "09"), tvSubscribePlayTarget(input(subscription = pinned.followOnly(), info = weekly(watched = 9), state = ahead)))
        // 新剧集通知同样指向第 9 集 (通知、卡片、播放键是同一个目标)
        assertEquals(listOf(109 to "9"), tvSubscribeNewEpisodesOf(released.subscribed.copy(progressSynced = true), "s", now, UTC9)?.episodes)

        // 本机先有一份第 9 集的 (下好了、在下) 也能播
        val cached = TvSubscribeDownload(109, "c9", "m9", completed = false, totalBytes = null, progress = 0.1f, speedBytes = 0)
        assertEquals(TvSubscribePlay(109, "09"), tvSubscribePlayTarget(input(info = weekly(watched = 8), downloads = listOf(cached))))
    }

    @Test
    fun `a premiered show without dated main episodes still plays`() {
        // 本篇没写日期的剧场版 (2005 年上映)
        val movie = released(PackedDate(2005, 8, 20), listOf(episodeOf(301, EpisodeSort(1), PackedDate.Invalid, watched = false)))
        assertEquals(TvSubscribePlay(301, "01"), tvSubscribePlayTarget(input(info = movie)))
        assertEquals("play 01", tvSubscribePlayLabel(input(info = movie), tvSubscribePlayTarget(input(info = movie)), texts))
        // 只有特别篇的: 第一集没看过的, 键上写「播放 SP2」; 都看过了停在最后一集
        fun specials(watched: Int) = released(
            PackedDate(2020, 1, 1),
            (1..3).map { episodeOf(400 + it, EpisodeSort(it, EpisodeType.SP), PackedDate(2020, 1, it), it <= watched, EpisodeType.SP) },
        )
        val sp2 = tvSubscribePlayTarget(input(info = specials(watched = 1)))
        assertEquals(TvSubscribePlay(402, EpisodeSort(2, EpisodeType.SP).toString(), special = true), sp2)
        assertEquals("play special ${EpisodeSort(2, EpisodeType.SP)}", tvSubscribePlayLabel(input(info = specials(watched = 1)), sp2, texts))
        assertEquals(403, tvSubscribePlayTarget(input(info = specials(watched = 3)))?.episodeId)
        // 还没上映的剧场版 (日期在以后) 照旧不能播, 写「尚未开播」
        val upcoming = released(PackedDate(2027, 3, 1), listOf(episodeOf(501, EpisodeSort(1), PackedDate.Invalid, watched = false)))
        assertNull(tvSubscribePlayTarget(input(info = upcoming)))
        assertEquals("not aired", tvSubscribePlayLabel(input(info = upcoming), null, texts))
        // 正片写了日期、都还没播: 照旧「尚未开播」, 不拿特别篇顶
        val early = Instant.parse("2026-08-01T00:00:00Z")
        assertNull(tvSubscribePlayTarget(input(at = early)))
        assertEquals("not aired", tvSubscribePlayLabel(input(at = early), null, texts))
        // 上映了而分集还没取到: 没有能播的集, 不说没开播
        val noEpisodes = released(PackedDate(2005, 8, 20), emptyList())
        assertNull(tvSubscribePlayTarget(input(info = noEpisodes)))
        assertEquals("no episodes", tvSubscribePlayLabel(input(info = noEpisodes), null, texts))
    }

    private fun episodeOf(id: Int, sort: EpisodeSort, airDate: PackedDate, watched: Boolean, type: EpisodeType = EpisodeType.MainStory) = EpisodeCollectionInfo(
        EpisodeInfo(episodeId = id, type = type, sort = sort, airDate = airDate),
        if (watched) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
    )

    private fun released(airDate: PackedDate, episodes: List<EpisodeCollectionInfo>): SubjectCollectionInfo =
        createTestSubjectCollection(2, episodes, UnifiedCollectionType.WISH).let { it.copy(subjectInfo = it.subjectInfo.copy(airDate = airDate)) }

    @Test
    fun `stats count an episode once and add up the finished sizes`() {
        // 第 101 集本机下好了两份: 算一集, 大小两份都算 (同下载管理、取消订阅确认的口径)
        val downloads = listOf(
            TvSubscribeDownload(101, "a", "a", completed = true, totalBytes = 100, progress = 1f, speedBytes = 0),
            TvSubscribeDownload(101, "b", "b", completed = true, totalBytes = 200, progress = 1f, speedBytes = 0),
            TvSubscribeDownload(102, "c", "c", completed = true, totalBytes = 300, progress = 1f, speedBytes = 0),
            TvSubscribeDownload(103, "d", "d", completed = false, totalBytes = 400, progress = 0.5f, speedBytes = 10),
        )
        assertEquals("downloaded 2 · ${600L.bytes} · downloading 1", tvSubscribeStats(downloads, texts))
        assertEquals("downloaded 0 · downloading 0", tvSubscribeStats(emptyList(), texts))
        // 下好了一份、另一个版本还在下的那一集: 已下载与下载中两边都算
        val newCopy = listOf(
            TvSubscribeDownload(101, "a", "a", completed = true, totalBytes = 100, progress = 1f, speedBytes = 0),
            TvSubscribeDownload(101, "b", "b", completed = false, totalBytes = 200, progress = 0.3f, speedBytes = 10),
        )
        assertEquals("downloaded 1 · ${100L.bytes} · downloading 1", tvSubscribeStats(newCopy, texts))
    }

    @Test
    fun `the download aired episodes dialog lists every aired episode with what this tv has of it`() {
        // 第 3 集下好了, 第 4 集本机有 (别处缓存的, 领域层没列), 第 6、7 集删了, 第 8 集在下, 第 2 集要下而还在等更新
        val subscription = pinned
        val done = testDownload("m3", progress = 1f, finished = true)
        val state = testSubjectOf(mapOf(
                102 to testEpisode(0, sort = "02", dueMillis = 0),
                103 to testEpisode(0, sort = "03", dueMillis = 0, stage = EpisodeStage.DOWNLOADED, download = done),
                106 to testEpisode(0, sort = "06", dueMillis = 0, stage = EpisodeStage.DELETED),
                107 to testEpisode(0, sort = "07", dueMillis = 0, stage = EpisodeStage.DELETED),
                108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.DOWNLOADING, download = testDownload("m8")),
            ),
        )
        val downloads = listOf(
            TvSubscribeDownload(103, "m3", "m3", completed = true, totalBytes = 3, progress = 1f, speedBytes = 0),
            TvSubscribeDownload(104, "m", "m", completed = true, totalBytes = 1, progress = 1f, speedBytes = 0),
        )
        val episodes = tvDownloadEpisodes(input(subscription, state, weekly(watched = 5), downloads))
        // 按集号的先后, 已播出的 8 集都在
        assertEquals((1..8).map { "0$it" }, episodes.map { it.sort })
        assertEquals(
            listOf(
                TvDownloadEpisodeState.NONE, TvDownloadEpisodeState.WANTED, TvDownloadEpisodeState.DONE, TvDownloadEpisodeState.DONE,
                TvDownloadEpisodeState.NONE, TvDownloadEpisodeState.NONE, TvDownloadEpisodeState.NONE, TvDownloadEpisodeState.DOWNLOADING,
            ),
            episodes.map { it.state },
        )
        assertEquals(listOf(true, true, true, true, true, false, false, false), episodes.map { it.watched })
        // 有下载的: 让下了的、下好的、在下的
        assertEquals(listOf("02", "03", "04", "08"), episodes.filter { it.hasDownload }.map { it.sort })
        assertEquals(1L, episodes.single { it.sort == "04" }.bytes)
    }

    @Test
    fun `episodes wanted and not handed to the download side count as wanted`() {
        // 自动下载: 等版本、被整机的事挡着、断更、下不成、等更新的都算让下了
        val subscription = auto
        val state = testSubjectOf(mapOf(
                102 to testEpisode(0, sort = "02", dueMillis = 0, stage = EpisodeStage.NO_VERSION),
                103 to testEpisode(0, sort = "03", dueMillis = 0, stage = EpisodeStage.HELD, hold = DeviceHold.LOW_SPACE),
                106 to testEpisode(0, sort = "06", dueMillis = 0, stage = EpisodeStage.PROBLEM, problem = testProblem(TroubleKind.LATE)),
                107 to testEpisode(0, sort = "07", dueMillis = 0, stage = EpisodeStage.WAITING),
                101 to testProblemEpisode(0, sort = "01"),
                // 跳过的、不下的、只盯不下的不算
                105 to testEpisode(0, sort = "05", dueMillis = 0, stage = EpisodeStage.SKIPPED, wanted = false),
                104 to testEpisode(0, sort = "04", dueMillis = 0, stage = EpisodeStage.AVAILABLE, wanted = false),
                108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.WAITING, wanted = false),
            ),
        )
        val wanted = tvDownloadEpisodes(input(subscription, state)).filter { it.state == TvDownloadEpisodeState.WANTED }
        assertEquals(listOf("01", "02", "03", "06", "07"), wanted.map { it.sort })
        // 刚删的: 领域层当场记成删了, 下载那边还在删的那份已经不在本机的各份里, 当场算没有
        val removing = testSubjectOf(mapOf(101 to testEpisode(0, sort = "01", dueMillis = 0, stage = EpisodeStage.DELETED)))
        assertEquals(emptyList(), tvDownloadEpisodes(input(subscription, removing)).filter { it.hasDownload }.map { it.sort })
    }

    @Test
    fun `every stage has a row kind and the row writes its name`() {
        fun episode(state: EpisodeStatus?, aired: Boolean = true, watched: Boolean = false) =
            TvSubscribeEpisode(108, "08", "", null, aired, watched, state, copies = emptyList())
        for (stage in EpisodeStage.entries) {
            val state = testEpisode(108, sort = "08", dueMillis = 0, stage = stage, problem = testProblem().takeIf { stage == EpisodeStage.PROBLEM })
            assertEquals(stage, tvSubscribeEpisodeKind(episode(state)).stage, stage.name)
        }
        // 出了问题的照问题分断更与下不成, 能看的照看没看分
        val late = testEpisode(108, stage = EpisodeStage.PROBLEM, problem = testProblem(TroubleKind.LATE))
        assertEquals(TvEpisodeRowKind.LATE, tvSubscribeEpisodeKind(episode(late)))
        assertEquals(TvEpisodeRowKind.FAILED, tvSubscribeEpisodeKind(episode(testProblemEpisode(108))))
        val available = testEpisode(108, stage = EpisodeStage.AVAILABLE, wanted = false)
        assertEquals(TvEpisodeRowKind.UNWATCHED, tvSubscribeEpisodeKind(episode(available)))
        assertEquals(TvEpisodeRowKind.WATCHED, tvSubscribeEpisodeKind(episode(available, watched = true)))
        // 领域层没列的照播没播出
        assertEquals(TvEpisodeRowKind.UNWATCHED, tvSubscribeEpisodeKind(episode(null)))
        assertEquals(TvEpisodeRowKind.UPCOMING, tvSubscribeEpisodeKind(episode(null, aired = false)))
        // 每一种都写它那个阶段的名字 (没有挡着的事、没有进度、没有原因时)
        for (kind in TvEpisodeRowKind.entries.filter { it.stage != EpisodeStage.PROBLEM && it != TvEpisodeRowKind.DOWNLOADING }) {
            val state = testEpisode(0, sort = "08", dueMillis = 0, stage = kind.stage, wanted = kind.stage != EpisodeStage.AVAILABLE)
            val shown = input(auto, testSubjectOf(mapOf(108 to state)), weekly(watched = if (kind == TvEpisodeRowKind.WATCHED) 8 else 0))
            val status = tvSubscribeEpisodeStatus(shown, tvSubscribeEpisodes(shown).first { it.id == 108 }, texts)
            assertEquals(kind, status.kind)
            assertEquals(kind.stage.name.lowercase(), status.text, kind.name)
        }
    }

    @Test
    fun `the release button of an episode says replace only when there is a copy to replace`() {
        // 手上有一份 (订阅下的那份、本机任何一份): 更换资源; 没有: 选择资源 (资源列表是「下载第 N 集」)
        val failed = input(state = testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", download = testDownload("m8")))))
        assertTrue(tvSubscribeHeldMedia(failed, 108).isNotEmpty())
        assertEquals(Lang.tv_subscribe_action_replace, tvSubscribeEpisodeVersionsLabel(tvSubscribeHeldMedia(failed, 108).isNotEmpty()))
        val nothing = input(state = testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", stage = EpisodeStage.AVAILABLE, wanted = false))))
        assertTrue(tvSubscribeHeldMedia(nothing, 108).isEmpty())
        assertEquals(Lang.tv_subscribe_action_choose, tvSubscribeEpisodeVersionsLabel(tvSubscribeHeldMedia(nothing, 108).isNotEmpty()))
    }

    @Test
    fun `OK plays what is on this tv or aired and opens the details of an episode not aired yet`() {
        fun episode(aired: Boolean, copy: TvSubscribeDownload? = null) = TvSubscribeEpisode(1, "1", "", null, aired, watched = false, state = null, copies = listOfNotNull(copy))
        for (kind in TvEpisodeRowKind.entries) assertTrue(tvSubscribeEpisodePlays(kind, episode(aired = true), emptySet()), kind.name)
        assertFalse(tvSubscribeEpisodePlays(TvEpisodeRowKind.UPCOMING, episode(aired = false), emptySet()))
        // 没播出而本机有的 (先放出来的资源) 照样播
        val cached = TvSubscribeDownload(1, "m", "m", completed = false, totalBytes = null, progress = 0.1f, speedBytes = 0)
        assertTrue(tvSubscribeEpisodePlays(TvEpisodeRowKind.UPCOMING, episode(aired = false, copy = cached), emptySet()))
        // 没播出、本机没有, 而资源早出、订阅说能看了的也播
        assertTrue(tvSubscribeEpisodePlays(TvEpisodeRowKind.UNWATCHED, episode(aired = false), setOf(1)))
        assertTrue(tvSubscribeEpisodePlays(TvEpisodeRowKind.DONE, episode(aired = false), emptySet()))
    }

    @Test
    fun `an episode being replaced reads as downloading and a failed one says how it failed`() {
        fun status(episode: EpisodeStatus): TvEpisodeStatus {
            val held = input(state = testSubjectOf(mapOf(108 to episode)))
            return tvSubscribeEpisodeStatus(held, tvSubscribeEpisodes(held).first { it.id == 108 }, texts)
        }
        // 换资源时这一集订阅的请求在下: 写下载中, 不用提醒色
        val replacing = status(testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.DOWNLOADING, deadMediaIds = setOf("m8")))
        assertEquals(TvEpisodeRowKind.DOWNLOADING, replacing.kind)
        assertEquals(TvPanelTone.Normal, replacing.kind.tone)
        // 下不成的: 只写怎么下不成的 (同通知右栏那一句)
        for ((why, text) in listOf(FailWhy.NO_INFO to "no info", FailWhy.STUCK to "stalled", FailWhy.FAILED to "failed")) {
            val failed = status(testProblemEpisode(0, testProblem(failWhy = why), sort = "08"))
            assertEquals(TvEpisodeRowKind.FAILED, failed.kind)
            assertEquals(text, failed.text)
            assertEquals(TvPanelTone.Warn, failed.kind.tone)
        }
        // 订阅的 BT 照「BT 下载停滞时限」判的: 写判的那一档
        assertEquals("stalled 6 hours", status(testProblemEpisode(0, testProblem(failWhy = FailWhy.STUCK, stalledAfterHours = 6), sort = "08")).text)
        // 没记原因的同别的
        assertEquals("failed", status(testProblemEpisode(0, testProblem(failWhy = null), sort = "08")).text)
    }

    @Test
    fun `an episode held back by the limit of its site says why and when it goes on`() {
        // 第 8 集按了下载, 订的版本那个站这一小时查满了, 20:47:10 (东九区) 放行: 行尾写到整分, 详情里一整句
        val until = Instant.parse("2026-10-20T11:47:10Z")
        val episode = testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.WAITING, lookHold = LookHold.SiteBudget(until.toEpochMilliseconds()))
        val status = { held: TvSubscribeHeroInput -> tvSubscribeEpisodeStatus(held, tvSubscribeEpisodes(held).first { it.id == 108 }, texts) }
        val held = input(state = testSubjectOf(mapOf(108 to episode)))
        assertEquals(TvEpisodeRowKind.WAITING, status(held).kind)
        assertEquals("limit until 20:48", status(held).fact)
        assertEquals("limit note 20:48", status(held).note)
        assertEquals("limit until 20:48", tvSubscribeEpisodeRows(held, texts).first { it.key == "episode-108" }.tag?.text)
        // 站点拦了请求的是另一句; 放行在第二天的带上日子
        val nextDay = LookHold.Cooling(Instant.parse("2026-10-20T15:10:00Z").toEpochMilliseconds())
        val blocked = input(state = testSubjectOf(mapOf(108 to episode.copy(lookHold = nextDay))))
        assertEquals("blocked until 10/21 Wed 00:10", status(blocked).fact)
        assertEquals("blocked note 10/21 Wed 00:10", status(blocked).note)
        // 放行的时刻过了就不写, 靠右照等更新写播出多久了
        val later = input(state = testSubjectOf(mapOf(108 to episode)), at = until + 1.minutes)
        val laterEpisode = tvSubscribeEpisodes(later).first { it.id == 108 }
        assertEquals(tvSubscribeAirFact(laterEpisode.air, later, texts), status(later).fact)
        assertEquals("", status(later).note)
    }

    @Test
    fun `a skipped episode reads as not downloading and plays on OK`() {
        val skipped = testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.SKIPPED, wanted = false)
        val row = tvSubscribeEpisodeRows(input(state = testSubjectOf(mapOf(108 to skipped))), texts).first { it.key == "episode-108" }
        assertEquals("skipped", row.cells[2].text)
        assertEquals(TvPanelTone.Faint, row.cells[2].tone)
        assertEquals(TvPanelIcon.REMOVED, row.icon)
        assertEquals(TvSubscribePanelAction.Play(108), row.action)
        assertEquals("OK play", row.focusHint)
    }

    @Test
    fun `a row reads the stage the domain gives not the copies listed`() {
        // 第 7 集下好了, 用户刚删: 领域层当场记成删了, 下载那边还在删的那份已经不在本机的各份里
        val local = listOf(TvSubscribeDownload(107, "m7", "m7", completed = true, totalBytes = 1, progress = 1f, speedBytes = 0))
        fun row(stage: EpisodeStage, downloads: List<TvSubscribeDownload>): TvSubscribePanelRow.Line {
            val state = testSubjectOf(mapOf(107 to testEpisode(0, sort = "07", dueMillis = 0, stage = stage)))
            return tvSubscribeEpisodeRows(input(pinned, state, downloads = downloads), texts).first { it.key == "episode-107" }
        }
        assertEquals("downloaded", row(EpisodeStage.DOWNLOADED, local).cells[2].text)
        val deleted = row(EpisodeStage.DELETED, emptyList())
        assertEquals("deleted", deleted.cells[2].text)
        assertEquals(TvPanelTone.Faint, deleted.cells[2].tone)
        assertEquals(TvPanelIcon.REMOVED, deleted.icon)
    }

    @Test
    fun `each episode row says its status and plays on OK`() {
        val ms = { hours: Int -> (now - hours.hours).toEpochMilliseconds() }
        val state = testSubjectOf(mapOf(
                101 to testEpisode(0, sort = "01", dueMillis = ms(60), stage = EpisodeStage.DOWNLOADED, download = testDownload("m1", progress = 1f, finished = true)),
                102 to testEpisode(0, sort = "02", dueMillis = ms(50), stage = EpisodeStage.DOWNLOADING, download = testDownload("m2")),
                103 to testProblemEpisode(0, testProblem(failWhy = FailWhy.STUCK), sort = "03"),
                104 to testEpisode(0, sort = "04", stage = EpisodeStage.PROBLEM, problem = testProblem(failWhy = FailWhy.FAILED), deadMediaIds = setOf("m5a", "m5b", "m5c")),
                105 to testEpisode(0, sort = "05", dueMillis = ms(20), stage = EpisodeStage.PROBLEM, problem = testProblem(TroubleKind.LATE)),
                106 to testEpisode(0, sort = "06", dueMillis = ms(10), stage = EpisodeStage.DELETED),
            ),
        )
        val downloads = listOf(
            TvSubscribeDownload(101, "m1", "m1", completed = true, totalBytes = 1000, progress = 1f, speedBytes = 0),
            TvSubscribeDownload(102, "m2", "m2", completed = false, totalBytes = 1200, progress = 0.5f, speedBytes = 1),
        )
        val rows = tvSubscribeEpisodeRows(input(state = state, downloads = downloads), texts)
        // 已播出的每集一行 (第 7、8 集领域层没列), 新的在前
        assertEquals((108 downTo 101).map { "episode-$it" }, rows.map { it.key })
        val byKey = rows.associateBy { it.key }
        // 已播出的每一集按确定播放, 长按开详情 (下载、更换资源、删除、取消下载在那里)
        for (row in rows) {
            val id = row.key.removePrefix("episode-").toInt()
            assertEquals(TvSubscribePanelAction.Play(id), row.action, row.key)
            assertEquals("OK play", row.focusHint, row.key)
            assertEquals(TvSubscribePanelAction.ShowDetails(id), row.longAction, row.key)
        }
        // 领域层没列、已播出的照能看写
        assertEquals("available", byKey.getValue("episode-108").cells[2].text)
        // 删了的写已删除; 不整行压淡, 只把「到了哪一步」降到第三级
        assertEquals("deleted", byKey.getValue("episode-106").cells[2].text)
        assertEquals(TvPanelTone.Normal, byKey.getValue("episode-106").cells[0].tone)
        assertEquals(TvPanelTone.Faint, byKey.getValue("episode-106").cells[2].tone)
        // 断更、下不成 (卡住的、建不成的) 写出了问题与原因 (提醒色)
        assertEquals("late", byKey.getValue("episode-105").cells[2].text)
        assertEquals("failed", byKey.getValue("episode-104").cells[2].text)
        assertEquals("tried 3", byKey.getValue("episode-104").tag?.text)
        assertEquals("stalled", byKey.getValue("episode-103").cells[2].text)
        assertEquals(TvPanelTone.Warn, byKey.getValue("episode-103").cells[2].tone)
        assertEquals(TvPanelIcon.PROBLEM, byKey.getValue("episode-103").icon)
        assertEquals(TvPanelTone.Warn, byKey.getValue("episode-103").iconTone)
        assertEquals(TvPanelIcon.REMOVED, byKey.getValue("episode-106").icon)
        assertEquals(TvPanelIcon.LATE, byKey.getValue("episode-105").icon)
        // 在下的写进度, 下好了的写已下载与本机那份的大小
        val downloading = byKey.getValue("episode-102")
        assertEquals(TvPanelIcon.DOWNLOADING, downloading.icon)
        assertEquals("downloading 50%", downloading.cells[2].text)
        assertEquals("10 min left", downloading.tag?.text)
        val done = byKey.getValue("episode-101")
        assertEquals(TvPanelIcon.DONE, done.icon)
        assertEquals("downloaded", done.cells[2].text)
        assertEquals(1000L.bytes.toString(), done.tag?.text)
    }

    @Test
    fun `an episode held back by the device says why and plays on OK`() {
        fun row(hold: DeviceHold?) = tvSubscribeEpisodeRows(
            input(state = testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.HELD, hold = hold)))), texts,
        ).first { it.key == "episode-108" }
        assertEquals(TvSubscribePanelAction.Play(108), row(DeviceHold.LOW_SPACE).action)
        assertEquals("held · low space", row(DeviceHold.LOW_SPACE).cells[2].text)
        assertEquals("held", row(null).cells[2].text)
        assertEquals(TvPanelIcon.QUEUED, row(null).icon)
    }

    @Test
    fun `aired episodes the version in use does not have yet wait for an update and say how long ago they aired`() {
        // 第 1~7 集 (8 月 31 日 ~ 10 月 12 日) 早就播了, 第 8 集 10 月 19 日播, 用的那一路上还没有
        val waiting = { sort: String -> testEpisode(0, sort = sort, dueMillis = 0, stage = EpisodeStage.WAITING) }
        val state = testSubjectOf(mapOf(107 to waiting("07"), 108 to waiting("08")))
        val at = Instant.parse("2026-10-21T00:00:00Z")
        val rows = tvSubscribeEpisodeRows(input(auto, state, at = at), texts).associateBy { it.key }
        for (key in listOf("episode-107", "episode-108")) {
            val row = rows.getValue(key)
            assertEquals("waiting", row.cells[2].text, key)
            assertEquals(TvPanelIcon.WAITING, row.icon, key)
            assertTrue(row.tag?.text.orEmpty().startsWith("aired"), key)
            assertEquals(TvSubscribePanelAction.Play(key.removePrefix("episode-").toInt()), row.action, key)
        }
        // 这一部还没有版本的写等待版本, 靠右不写
        val noVersion = testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.NO_VERSION)))
        val row = tvSubscribeEpisodeRows(input(testSubscription(), noVersion, at = at), texts).first { it.key == "episode-108" }
        assertEquals("no_version", row.cells[2].text)
        assertNull(row.tag)
    }

    @Test
    fun `an aired episode not downloaded reads as available with its watched mark`() {
        val state = testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.AVAILABLE, wanted = false)))
        val row = tvSubscribeEpisodeRows(input(state = state, info = weekly(watched = 8)), texts).first { it.key == "episode-108" }
        assertEquals("available", row.cells[2].text)
        assertEquals("watched", row.tag?.text)
        assertEquals(TvPanelTone.Muted, row.cells[2].tone)
        assertEquals(TvPanelIcon.WATCHED, row.icon)
        assertEquals(TvSubscribePanelAction.Play(108), row.action)
    }

    @Test
    fun `an episode not aired yet opens its details on OK and a paused download says so`() {
        val next = (now + 2.days).toEpochMilliseconds()
        val paused = testDownload("m", pausedForSpace = true)
        val state = testSubjectOf(mapOf(
                108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.DOWNLOADING, download = paused),
                110 to testEpisode(0, sort = "10", dueMillis = next, stage = EpisodeStage.NOT_AIRED),
            ),
        )
        val downloads = listOf(TvSubscribeDownload(108, "m", "m", completed = false, totalBytes = 100, progress = 0.5f, speedBytes = 0))
        val rows = tvSubscribeEpisodeRows(input(state = state, downloads = downloads), texts).associateBy { it.key }
        assertEquals(TvSubscribePanelAction.ShowIntro(110), rows.getValue("episode-110").action)
        assertEquals("OK details", rows.getValue("episode-110").focusHint)
        assertEquals("not_aired", rows.getValue("episode-110").cells[2].text)
        assertEquals("paused 50%", rows.getValue("episode-108").cells[2].text)
    }

    @Test
    fun `an episode cached elsewhere reads as downloaded with the size of that copy`() {
        // 别处有缓存的 (订阅没下): 领域层照本机有下好的一份算已下载
        val cached = testSubjectOf(
            mapOf(108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.DOWNLOADED, wanted = false, copies = listOf(testCopy("c", owner = CopyOwner.OTHER)))),
        )
        val local = TvSubscribeDownload(108, "c", "c", completed = true, totalBytes = 2000, progress = 1f, speedBytes = 0, title = "Group 1080P 08")
        val done = tvSubscribeEpisodeRows(input(state = cached, downloads = listOf(local)), texts).first { it.key == "episode-108" }
        assertEquals("downloaded", done.cells[2].text)
        assertEquals(2000L.bytes.toString(), done.tag?.text)
        assertEquals(TvSubscribePanelAction.Play(108), done.action)
    }


    @Test
    fun `with auto download off aired episodes read as available and play`() {
        // 第 7 集本机有 (别处下好的)
        val local = TvSubscribeDownload(107, "m", "m", completed = true, totalBytes = 100, progress = 1f, speedBytes = 0, title = "file 07")
        val state = testSubjectOf(mapOf(107 to testEpisode(0, sort = "07", stage = EpisodeStage.DOWNLOADED, wanted = false, copies = listOf(testCopy("m", owner = CopyOwner.OTHER)))))
        val rows = tvSubscribeEpisodeRows(input(testSubscription().followOnly(), state, weekly(watched = 6), listOf(local)), texts)
        // 已播的正片和下一集, 新的在前
        assertEquals((109 downTo 101).map { "episode-$it" }, rows.map { it.key })
        val byKey = rows.associateBy { it.key }
        assertEquals(TvSubscribePanelAction.ShowIntro(109), byKey.getValue("episode-109").action)
        assertEquals("not_aired", byKey.getValue("episode-109").cells[2].text)
        assertEquals("available", byKey.getValue("episode-108").cells[2].text)
        assertEquals(TvPanelIcon.UNWATCHED, byKey.getValue("episode-108").icon)
        assertEquals(TvSubscribePanelAction.Play(108), byKey.getValue("episode-108").action)
        // 本机有的写已下载
        assertEquals("downloaded", byKey.getValue("episode-107").cells[2].text)
        assertEquals(TvSubscribePanelAction.Play(107), byKey.getValue("episode-107").action)
        assertEquals("available", byKey.getValue("episode-106").cells[2].text)
        assertEquals("watched", byKey.getValue("episode-106").tag?.text)
        assertEquals(TvPanelIcon.WATCHED, byKey.getValue("episode-106").icon)
        // 不下载的作品列表图标都用次要色
        assertEquals(TvPanelTone.Muted, byKey.getValue("episode-108").iconTone)
        val stats = input(testSubscription().followOnly(), info = weekly(watched = 6), downloads = listOf(local))
        assertEquals("aired 8 · unwatched 2", tvSubscribeFollowStats(stats, texts))
        // 跳着看 (只看了第 8 集): 同封面角上的数字, 看到第 8 集前面的都算看过
        val skipped = createTestSubjectCollection(1, (1..12).map { episode(it, it == 8) }, UnifiedCollectionType.DOING)
        val skippedInput = input(testSubscription().followOnly(), info = skipped)
        assertEquals("aired 8 · unwatched 0", tvSubscribeFollowStats(skippedInput, texts))
    }

    @Test
    fun `an episode downloaded to a drive that is not connected still reads as downloaded`() {
        // 第 8 集下好的那一份在没接上的盘上 (缓存层读不到, 只报失败), 调度记着下好过; 第 7 集照常读得到
        val unplugged = TvSubscribeDownload(108, "c8", "m8", completed = false, totalBytes = null, progress = null, speedBytes = 0, unreadable = true)
        val readable = TvSubscribeDownload(107, "c7", "m7", completed = true, totalBytes = 400, progress = 1f, speedBytes = 0)
        // 调度记着两份都下好了; 第 8 集那份调度也不知道多大
        val downloads = tvSubscribeWithUnreadableFinished(listOf(unplugged, readable), finished = mapOf("c8" to 0L, "c7" to 400L))
        val state = testSubjectOf(
            mapOf(
                108 to testEpisode(0, sort = "08", stage = EpisodeStage.DOWNLOADED, download = testDownload("m8", finished = true), unplugged = true),
                107 to testEpisode(0, sort = "07", stage = EpisodeStage.DOWNLOADED, download = testDownload("m7", finished = true)),
            ),
        )
        val shown = input(state = state, downloads = downloads)
        val rows = tvSubscribeEpisodeRows(shown, texts).associateBy { it.key }
        assertEquals("done · no storage", rows.getValue("episode-108").cells[2].text)
        assertEquals(TvSubscribePanelAction.Play(108), rows.getValue("episode-108").action)
        assertEquals("downloaded", rows.getValue("episode-107").cells[2].text)
        // 播放键下: 下好的都在没接上的盘上时写同一句
        assertEquals("done · no storage", tvSubscribePlayNote(shown, TvSubscribePlay(108, "08"), texts))
        assertEquals("local", tvSubscribePlayNote(shown, TvSubscribePlay(107, "07"), texts))
        // 调度没记着下好过的: 读不到时不知道下没下好, 不算下好了
        assertEquals(false, tvSubscribeWithUnreadableFinished(listOf(unplugged), emptyMap()).single().completed)
        // 「剧集」右边: 有一集不知道多大时不写大小 (不拿知道的加起来顶); 调度知道大小的照它写
        assertEquals("downloaded 2 · downloading 0", tvSubscribeStats(downloads, texts))
        val known = tvSubscribeWithUnreadableFinished(listOf(unplugged, readable), finished = mapOf("c8" to 600L, "c7" to 400L))
        assertEquals(600L, known.first { it.cacheId == "c8" }.totalBytes)
        assertEquals("downloaded 2 · ${1000L.bytes} · downloading 0", tvSubscribeStats(known, texts))
    }

    @Test
    fun `an episode being waited for says how long since it aired and its details say what happens next`() {
        val waiting = testEpisode(0, sort = "08", stage = EpisodeStage.WAITING, lateAtMillis = (now + 1.days + 5.hours).toEpochMilliseconds())
            .copy(searchedWhenLate = true)
        val fourDays = testSubscription(mode = VersionMode.PINNED, pinned = groupA.copy(lagMillis = 4.days.inWholeMilliseconds))
        fun status(input: TvSubscribeHeroInput) = tvSubscribeEpisodeStatus(input, tvSubscribeEpisodes(input).single { it.id == 108 }, texts)
        // 断更时换其他版本的: 到时找其他版本
        val downloading = status(input(fourDays, state = testSubjectOf(mapOf(108 to waiting))))
        assertEquals("aired 20 h", downloading.fact)
        assertEquals(listOf("usually 4 days after", "searches after 10/22"), downloading.note.lines().map { it.take(20) })
        // 通常晚多久不知道时详情里不写那一句
        val following = status(input(pinned.followOnly(), state = testSubjectOf(mapOf(108 to waiting.copy(wanted = false, searchedWhenLate = false, lateAtMillis = (now + 5.hours).toEpochMilliseconds())))))
        assertEquals("aired 20 h", following.fact)
        assertEquals(1, following.note.lines().size)
        // 到时不判断更的只写播出多久
        val plain = status(input(state = testSubjectOf(mapOf(108 to waiting.copy(lateAtMillis = null)))))
        assertEquals("aired 20 h", plain.fact)
        assertEquals("", plain.note)
        // 断更了照旧写播出多久
        assertEquals("aired 20 h", status(input(state = testSubjectOf(mapOf(108 to lateEpisode(expected = now - 1.hours))))).fact)
    }

    @Test
    fun `an episode the version went past reads as not found and never waits in the update line`() {
        fun waiting(sort: String, missing: Boolean) = testEpisode(0, sort = sort, stage = EpisodeStage.WAITING).copy(missingOnRoute = missing)
        fun shown(vararg states: Pair<Int, EpisodeStatus>, watched: Int = 0) =
            input(pinned.followOnly(), info = weekly(watched = watched), state = testSubjectOf(mapOf(*states)))
        fun status(input: TvSubscribeHeroInput, id: Int) = tvSubscribeEpisodeStatus(input, tvSubscribeEpisodes(input).single { it.id == id }, texts)
        val gap = shown(106 to waiting("06", missing = true), 108 to waiting("08", missing = false))
        assertEquals("not on this version", status(gap, 106).text)
        assertEquals("", status(gap, 106).fact)
        assertEquals("", status(gap, 106).note)
        assertEquals("waiting", status(gap, 108).text)
        assertEquals(true, tvSubscribeUpdateLine(gap, texts).normal.startsWith("ep 08"))
        // 只剩这一种时更新状态不写它
        val only = shown(106 to waiting("06", missing = true))
        assertEquals(false, "06" in tvSubscribeUpdateLine(only, texts).normal)
        // 看过的靠右写「已看过」
        assertEquals("watched", status(shown(106 to waiting("06", missing = true), watched = 6), 106).fact)
    }

    @Test
    fun `a date only episode counts as aired in the details only once its day ends`() {
        // 第 8 集 10 月 19 日 (周一, 只写了日期): 那天 (东京) 过完才算播出, 同订阅弹窗与引擎
        val onAirDay = now - 1.days
        val follow = testSubscription().followOnly()
        fun stats(at: Instant) = tvSubscribeFollowStats(input(follow, info = weekly(watched = 5), at = at), texts)
        assertEquals("aired 7 · unwatched 2", stats(onAirDay))
        assertEquals("aired 8 · unwatched 3", stats(now))
        // 各集行: 当天还写哪天播, 过完了从那天结束算播出多久, 满 24 小时写天
        fun fact(at: Instant) = tvSubscribeEpisodes(input(follow, at = at)).single { it.id == 108 }.let { tvSubscribeAirFact(it.air, input(follow, at = at), texts) }
        assertEquals("airs 10/19 Mon", fact(onAirDay))
        assertEquals("aired 20 h", fact(now))
        assertEquals("aired 1 day", fact(now + 4.hours))
        assertEquals("aired 2 days", fact(now + 1.days + 4.hours))
        // 当天那一行还没播出: 按确定开介绍, 不播放
        assertEquals(TvSubscribePanelAction.ShowIntro(108), tvSubscribeEpisodeRows(input(follow, at = onAirDay), texts).single { it.key == "episode-108" }.action)
    }

    @Test
    fun `an episode not downloaded reads as available once the version in use has it`() {
        // 第 8 集用的那一路上有了, 第 7 集 (看过) 也有了, 第 6 集还没有
        val episodes = testSubjectOf(mapOf(
                108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.AVAILABLE, wanted = false),
                107 to testEpisode(0, sort = "07", dueMillis = 0, stage = EpisodeStage.AVAILABLE, wanted = false),
                106 to testEpisode(0, sort = "06", dueMillis = 0, stage = EpisodeStage.WAITING, wanted = false),
            ),
        )
        for (subscription in listOf(testSubscription().followOnly(), testSubscription())) {
            // 不下载的作品, 与自动下载的作品里打开下载时没勾的已播出集, 都是同一种
            val rows = tvSubscribeEpisodeRows(input(subscription, episodes, weekly(watched = 7)), texts).associateBy { it.key }
            assertEquals("available", rows.getValue("episode-108").cells[2].text)
            assertEquals(TvPanelIcon.UNWATCHED, rows.getValue("episode-108").icon)
            assertEquals("available", rows.getValue("episode-107").cells[2].text)
            assertEquals("watched", rows.getValue("episode-107").tag?.text)
            assertEquals("waiting", rows.getValue("episode-106").cells[2].text)
        }
    }

    @Test
    fun `each row carries the episode title`() {
        val info = weekly().let { subject ->
            subject.copy(episodes = subject.episodes.map { if (it.episodeInfo.episodeId == 108) it.copy(episodeInfo = it.episodeInfo.copy(nameCn = "Title Eight")) else it })
        }
        val state = testSubjectOf(mapOf(108 to testEpisode(0, sort = "08", dueMillis = 0, stage = EpisodeStage.DOWNLOADED)))
        assertEquals("Title Eight", tvSubscribeEpisodeRows(input(state = state, info = info), texts).first { it.key == "episode-108" }.cells[1].text)
    }

    @Test
    fun `the note under play says whether the episode plays from this tv`() {
        val play = TvSubscribePlay(104, "04")
        assertEquals("online", tvSubscribePlayNote(input(), play, texts))
        val done = TvSubscribeDownload(104, "m", "m", completed = true, totalBytes = 1, progress = 1f, speedBytes = 0)
        assertEquals("local", tvSubscribePlayNote(input(downloads = listOf(done)), play, texts))
        val half = done.copy(completed = false, progress = 0.4f)
        assertEquals("downloading 40%", tvSubscribePlayNote(input(downloads = listOf(half)), play, texts))
        assertEquals("", tvSubscribePlayNote(input(), null, texts))
    }

    @Test
    fun `fill replaces positional placeholders`() {
        assertEquals("BT 3", tvFill("%1\$s %2\$d", "BT", 3))
    }

    /** 本机第 8 集的一份 (资源 [mediaId], 下到 [progress]; 播放时缓存的、别处建的都是这样一份) */
    private fun copy8(mediaId: String = "p8", progress: Float? = 0.56f, completed: Boolean = false, paused: Boolean = false) =
        TvSubscribeDownload(108, "c-$mediaId", mediaId, completed = completed, totalBytes = 1000, progress = progress, speedBytes = 0, paused = paused)

    /** 第 8 集那一行与卡上那一集写的进度 (订阅这一集的状态 [episode], 本机的各份 [copies]) */
    private fun row8(episode: EpisodeStatus, copies: List<TvSubscribeDownload>, subscription: SubscribedSubject = pinned): Pair<TvSubscribePanelRow.Line, TvSubscribeShownProgress?> {
        val state = testSubjectOf(mapOf(108 to episode))
        val row = tvSubscribeEpisodeRows(input(subscription = subscription, state = state, downloads = copies), texts).first { it.key == "episode-108" }
        val card = tvSubscribeProgressOf(copies, state.episodes.associateBy { it.episodeId })[108]
        return row to card
    }

    @Test
    fun `an episode the subscription has no task for shows the copy on this device downloading`() {
        // 不下载的作品, 第 8 集能看: 播放时缓存的那份在下, 行上整句换成它下到哪了, 卡上同一个数
        val available = testEpisode(0, sort = "08", stage = EpisodeStage.AVAILABLE, wanted = false)
        val (row, card) = row8(available, listOf(copy8()), pinned.followOnly())
        assertEquals("downloading 56%", row.cells[2].text)
        assertEquals(TvSubscribeShownProgress(0.56f), card)
        // 种类、按确定不变: 图标照能看没看, 按确定播放
        assertEquals(TvEpisodeRowKind.UNWATCHED.icon, row.icon)
        assertEquals(TvSubscribePanelAction.Play(108), row.action)
        // 断更的字也换掉, 提醒色照旧
        val late = testEpisode(0, sort = "08", stage = EpisodeStage.PROBLEM, problem = testProblem(TroubleKind.LATE))
        val (lateRow, _) = row8(late, listOf(copy8()))
        assertEquals("downloading 56%", lateRow.cells[2].text)
        assertEquals(TvPanelTone.Warn, lateRow.cells[2].tone)
        assertEquals(TvEpisodeRowKind.LATE.icon, lateRow.icon)
    }

    @Test
    fun `without a task the furthest copy is shown and a paused or empty one is not downloading`() {
        val waiting = testEpisode(0, sort = "08", stage = EpisodeStage.WAITING)
        // 几份取下得最多的
        val (two, twoCard) = row8(waiting, listOf(copy8("a8", 0.2f), copy8("b8", 0.6f)))
        assertEquals("downloading 60%", two.cells[2].text)
        assertEquals(TvSubscribeShownProgress(0.6f), twoCard)
        // 停着的写已暂停, 卡上一样
        val (paused, pausedCard) = row8(waiting, listOf(copy8(paused = true)))
        assertEquals("paused 56%", paused.cells[2].text)
        assertEquals(TvSubscribeShownProgress(0.56f, paused = true), pausedCard)
        // 还没下到字节的不写 (播放器刚建、退出时删掉的那份), 卡上也不写
        for (empty in listOf(copy8(progress = 0f), copy8(progress = null))) {
            val (row, card) = row8(waiting, listOf(empty))
            assertEquals("waiting", row.cells[2].text)
            assertNull(card)
        }
        // 有下好的一份: 不写在下
        val (done, doneCard) = row8(waiting, listOf(copy8("a8", completed = true, progress = 1f), copy8("b8", 0.6f)))
        assertEquals("waiting", done.cells[2].text)
        assertNull(doneCard)
    }

    @Test
    fun `an episode the subscription is downloading shows its own copy on the row and the card`() {
        // 订阅在下第 8 集 (m8 下到 3%), 本机还有一份别人的 56%: 行上、卡上都照订阅那份
        val requested = testEpisode(0, sort = "08", stage = EpisodeStage.DOWNLOADING, download = testDownload("m8", progress = 0.01f))
        val copies = listOf(copy8("m8", 0.03f), copy8("p8", 0.56f))
        val (row, card) = row8(requested, copies)
        assertEquals("downloading 3%", row.cells[2].text)
        assertEquals(TvSubscribeShownProgress(0.03f), card)
        // 订阅那份还没列出来: 照领域层这一轮读到的
        val (unlisted, unlistedCard) = row8(requested, listOf(copy8("p8", 0.56f)))
        assertEquals("downloading 1%", unlisted.cells[2].text)
        assertEquals(TvSubscribeShownProgress(0.01f), unlistedCard)
        // 因空间停着: 已暂停
        val held = testEpisode(0, sort = "08", stage = EpisodeStage.DOWNLOADING, download = testDownload("m8", pausedForSpace = true))
        val (pausedRow, pausedCard) = row8(held, copies)
        assertEquals("paused 3%", pausedRow.cells[2].text)
        assertEquals(TvSubscribeShownProgress(0.03f, paused = true), pausedCard)
        // 等待下载、下不成的照旧照订阅那份写, 不换成别人那份的进度
        val blocked = testEpisode(0, sort = "08", stage = EpisodeStage.HELD, hold = DeviceHold.LOW_SPACE)
        assertFalse("56%" in row8(blocked, listOf(copy8("p8", 0.56f))).first.cells[2].text)
    }
}


class TvSubscribeHeroDialogsTest {
    /** 一个版本 (名字 [name]); [matches] = 满足偏好 (选源服务判的) */
    private fun version(name: String, matches: Boolean = true, kind: SourceCategory = SourceCategory.BT) = testVersion(name, kind, latestSort = "5", matches = matches)

    private val prefKinds = listOf(SourceCategory.BT, SourceCategory.DRIVE)

    /** 读模型分好的组 (怎么分见 app-data 的 VersionChoicesTest): 正在用的网盘 c, 满足偏好的 a、不满足的 b (BT) */
    private val a = version("a")
    private val b = version("b", matches = false)
    private val c = version("c", kind = SourceCategory.DRIVE)
    private val choices = TvSubscribeVersionChoices(current = c, matched = listOf(a), below = listOf(b))

    private fun List<TvSubscribeVersion>.names() = map { it.label }

    @Test
    fun `the kind filter counts every kind in preference order and keeps only the chosen one`() {
        assertEquals(listOf(SourceCategory.BT to 2, SourceCategory.DRIVE to 1), tvSubscribeKindCounts(choices.all, prefKinds))
        val bt = choices.ofKind(SourceCategory.BT)
        assertNull(bt.current)
        assertEquals(listOf("a"), bt.matched.names())
        assertEquals(listOf("b"), bt.below.names())
        val drive = choices.ofKind(SourceCategory.DRIVE)
        assertEquals(c, drive.current)
        assertTrue(drive.matched.isEmpty() && drive.below.isEmpty())
        assertEquals(choices, choices.ofKind(null))
    }

    @Test
    fun `versions are grouped by kind with the current kind first`() {
        assertEquals(
            listOf(SourceCategory.DRIVE to listOf("c"), SourceCategory.BT to listOf("a")),
            tvSubscribeVersionSections(choices).map { (kind, list) -> kind to list.names() },
        )
        val none = TvSubscribeVersionChoices(current = null, matched = listOf(a, c), below = listOf(b))
        assertEquals(listOf(SourceCategory.BT, SourceCategory.DRIVE), tvSubscribeVersionSections(none).map { it.first })
    }

    @Test
    fun `episodes in a drive version are written as runs`() {
        assertEquals("1–14", tvEpisodeRuns((14 downTo 1).map { EpisodeSort(it) }, "、"))
        assertEquals("15–17、19", tvEpisodeRuns(listOf(15, 16, 17, 19, 15).map { EpisodeSort(it) }, "、"))
        assertEquals("15–17, 19", tvEpisodeRuns(listOf(15, 16, 17, 19, 15).map { EpisodeSort(it) }, ", "))
        assertEquals("", tvEpisodeRuns(emptyList(), "、"))
    }

    @Test
    fun `setting a version in the list says which episodes download from now on`() {
        // 换版本: 只说改成了哪个
        assertEquals(Lang.tv_subscribe_toast_changed, tvSubscribeVersionSetToast(change = true, autoDownload = false))
        assertEquals(Lang.tv_subscribe_toast_changed, tvSubscribeVersionSetToast(change = true, autoDownload = true))
        // 原来没定版本: 新剧集自动下载开着的说新剧集会用它; 只下挑的集的只说定了哪个
        assertEquals(Lang.tv_subscribe_toast_download_version, tvSubscribeVersionSetToast(change = false, autoDownload = true))
        assertEquals(Lang.tv_subscribe_toast_download_version_all, tvSubscribeVersionSetToast(change = false, autoDownload = false))
    }

    @Test
    fun `the airing line starts with the tab name unless it already does`() {
        assertEquals("有新集 · 连载中 · 共 12 集", tvSubscribeAiringWithTab("有新集", "连载中 · 共 12 集"))
        assertEquals("已完结 · 共 28 集", tvSubscribeAiringWithTab("已完结", "已完结 · 共 28 集"))
        assertEquals("即将开播", tvSubscribeAiringWithTab("即将开播", ""))
        assertEquals("连载中", tvSubscribeAiringWithTab(null, "连载中"))
    }
}
