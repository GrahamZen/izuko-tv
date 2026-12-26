/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.domain.subscription.schedule.EpisodeProblem
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.DownloadSwitch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.createTestSubjectCollection
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.resolveEpisodeAirTime
import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.view.SubjectPicking
import me.him188.ani.app.domain.subscription.view.pickingViewOf
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.UTC9
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/** 订阅页一张卡的样子 ([tvSubscribeCardOf]): 卡上那一行、能看而没看的集数, 与判要处理的事 ([tvSubscribeAttention]). */
class TvSubscribeCardsTest {
    /** 2026-10-20 周二 20:15 (东京): 周一播的第 8 集 (只写了日期) 那天过完了, 算播出 */
    private val now = Instant.parse("2026-10-20T11:15:00Z")
    private val old = now.toEpochMilliseconds() - 30.days.inWholeMilliseconds

    private val version = testPicked("Group", subject = "v")
    private val auto = testSubscription(auto = version)
    private val pinned = testSubscription(mode = VersionMode.PINNED, pinned = version)

    /** 不下载的那一份 */
    private fun SubscribedSubject.followOnly(): SubscribedSubject = copy(subscription = subscription.copy(download = DownloadSwitch(on = false)))

    private fun input(
        subscriptions: Map<Int, SubscribedSubject> = emptyMap(),
        prep: SubscriptionStatus? = null,
        subjects: Map<Int, TvSubscribeSubject> = emptyMap(),
    ) = TvSubscribeSnapshot(subscriptions, prep, subjects)

    /** [count] 集正片, 第一集 [first], 一周一集; 前 [watched] 集看过. 分集 id = 番 id × 100 + 集号 */
    private fun weekly(id: Int, first: LocalDate, count: Int, watched: Int = 0): SubjectCollectionInfo {
        val episodes = (1..count).map { n ->
            val date = LocalDate.fromEpochDays(first.toEpochDays() + (n - 1) * 7)
            EpisodeCollectionInfo(
                EpisodeInfo(episodeId = id * 100 + n, type = EpisodeType.MainStory, airDate = PackedDate(date.year, date.month.ordinal + 1, date.day), sort = EpisodeSort(n)),
                if (n <= watched) UnifiedCollectionType.DONE else UnifiedCollectionType.NOT_COLLECTED,
            )
        }
        return createTestSubjectCollection(id, episodes, UnifiedCollectionType.DOING)
    }

    /** 2026-08-31 起每周一播、12 集的一部: 此刻播到第 8 集, 下一集 10-26 */
    private fun airing(id: Int, watched: Int) = weekly(id, LocalDate(2026, 8, 31), 12, watched)

    private fun cardOf(
        info: SubjectCollectionInfo?,
        state: SubjectStatus? = null,
        local: TvSubscribeLocal? = null,
        subscription: SubscribedSubject = auto,
        autoDownload: Boolean = true,
        selection: SubjectPicking? = null,
        at: Instant = now,
    ): TvSubscribeCard? = tvSubscribeCardOf(
        testSubscribed(if (autoDownload) subscription else subscription.followOnly(), state, info).copy(selection = selection),
        info?.let { TvSubscribeSubject("t", null, it) }, local, at, UTC9,
    )

    @Test
    fun `shows that need the user say why on the card`() {
        val subscriptions = mapOf(
            1 to auto.copy(subscription = auto.subscription.copy(subscribedAtMillis = 10)),
            2 to pinned.copy(subscription = pinned.subscription.copy(subscribedAtMillis = 20)),
            3 to auto.copy(subscription = auto.subscription.copy(subscribedAtMillis = 30)),
            4 to pinned.copy(subscription = pinned.subscription.copy(subscribedAtMillis = 40)),
        )
        val prep = SubscriptionStatus(
            subjects = mapOf(
                // 被挡着: 等着下, 不算要处理的
                1 to testSubjectOf(mapOf(11 to testEpisode(0, sort = "3", stage = EpisodeStage.HELD))),
                2 to testSubjectOf(mapOf(21 to testProblemEpisode(0, testProblem(TroubleKind.LATE), sort = "3"))),
                // 在下 (应用在同一路里换资源时也是): 它自己会换
                3 to testSubjectOf(mapOf(31 to testEpisode(0, sort = "3", stage = EpisodeStage.DOWNLOADING))),
                4 to testSubjectOf(mapOf(41 to testProblemEpisode(0, testProblem(TroubleKind.FAILED), sort = "3"))),
            ),
        )
        assertEquals(
            mapOf(2 to TvSubscribePendingReason.LATE, 4 to TvSubscribePendingReason.FAILED),
            tvSubscribePending(input(subscriptions, prep)),
        )
        // 本地条目还没读出来的也写原因; 没有要处理的不写
        val lines = tvSubscribeCards(input(subscriptions, prep), emptyMap(), now, UTC9).associate { it.subjectId to it.line }
        assertEquals(
            mapOf(
                1 to TvSubscribeCardLine.Unknown,
                2 to TvSubscribeCardLine.Attention(TvSubscribePendingReason.LATE),
                3 to TvSubscribeCardLine.Unknown,
                4 to TvSubscribeCardLine.Attention(TvSubscribePendingReason.FAILED),
            ),
            lines,
        )
    }

    @Test
    fun `a subscription with auto download off is told its stuck episodes too`() {
        // 不下载的: 更新延迟的集, 与亲手要下而下不成的集
        val subscriptions = mapOf(1 to pinned.followOnly(), 2 to pinned.followOnly())
        val prep = SubscriptionStatus(
            subjects = mapOf(
                1 to testSubjectOf(mapOf(11 to testProblemEpisode(0, testProblem(TroubleKind.LATE), sort = "3"))),
                2 to testSubjectOf(mapOf(21 to testProblemEpisode(0, testProblem(TroubleKind.FAILED), sort = "3"))),
            ),
        )
        val followOnly = TvSubscribeSnapshot(subscriptions, prep)
        assertEquals(mapOf(1 to TvSubscribePendingReason.LATE, 2 to TvSubscribePendingReason.FAILED), tvSubscribePending(followOnly))
        val lines = tvSubscribeCards(followOnly, emptyMap(), now, UTC9).associate { it.subjectId to it.line }
        assertEquals(
            mapOf(1 to TvSubscribeCardLine.Attention(TvSubscribePendingReason.LATE), 2 to TvSubscribeCardLine.Attention(TvSubscribePendingReason.FAILED)),
            lines,
        )
    }

    @Test
    fun `an aired show without a version says so and an upcoming one still says its premiere`() {
        val missing = testSubscription(miss = VersionMiss(atMillis = 1, found = listOf("720P")))
        assertEquals(TvSubscribeCardLine.NoVersion(), cardOf(airing(1, watched = 3), subscription = missing)!!.line)
        // 还没有能查的集, 告诉过的: 带上为什么
        val unlisted = testSubscription(miss = VersionMiss(atMillis = 1, reason = MissReason.NO_EPISODES))
        assertEquals(TvSubscribeCardLine.NoVersion(MissReason.NO_EPISODES), cardOf(airing(1, watched = 3), subscription = unlisted)!!.line)
        // 订的时候已首播、没告诉的 (订阅的提示说过了) 卡上照样写为什么
        val silent = testSubscription(miss = VersionMiss(atMillis = 1, waiting = true, reason = MissReason.UNDATED))
        assertEquals(TvSubscribeCardLine.NoVersion(MissReason.UNDATED), cardOf(airing(1, watched = 3), subscription = silent)!!.line)
        // 还没查完 (没有 miss) 的照常写
        assertEquals(
            TvSubscribeCardLine.Airing("8", resolveEpisodeAirTime(PackedDate(2026, 10, 26), null)),
            cardOf(airing(1, watched = 8), subscription = testSubscription())!!.line,
        )
        // 刚开播还在等资源的不算查不到: 同还没查完的照常写
        val waiting = testSubscription(miss = VersionMiss(atMillis = 1, waiting = true))
        assertEquals(
            TvSubscribeCardLine.Airing("8", resolveEpisodeAirTime(PackedDate(2026, 10, 26), null)),
            cardOf(airing(1, watched = 8), subscription = waiting)!!.line,
        )
        val later = weekly(1, LocalDate(2027, 4, 5), 12)
        assertEquals(TvSubscribeCardLine.Premiere(resolveEpisodeAirTime(PackedDate(2027, 4, 5), null)), cardOf(later, subscription = missing)!!.line)
    }

    @Test
    fun `a show without a version in the selection queue says its place before the missing version`() {
        val missing = testSubscription(miss = VersionMiss(atMillis = 1, found = listOf("720P")))
        val queued = SubjectPicking.Queued(SelectionKind.NEW, userAsked = false, position = 3, total = 9)
        assertEquals(TvSubscribeCardLine.Selecting(queued), cardOf(airing(1, watched = 3), subscription = missing, selection = queued)!!.line)
        val unpicked = testSubscription()
        val checking = SubjectPicking.Checking(SelectionKind.NEW, userAsked = false, sourcesChecked = 2, sourcesTotal = 10)
        assertEquals(
            TvSubscribeCardLine.Selecting(checking),
            cardOf(airing(1, watched = 8), subscription = unpicked, selection = checking)!!.line,
        )
        // 有版本的 (重挑、重查) 照常写; 未开播的照写首播
        assertEquals(
            TvSubscribeCardLine.Airing("8", resolveEpisodeAirTime(PackedDate(2026, 10, 26), null)),
            cardOf(airing(1, watched = 8), selection = queued)!!.line,
        )
        val later = weekly(1, LocalDate(2027, 4, 5), 12)
        assertEquals(TvSubscribeCardLine.Premiere(resolveEpisodeAirTime(PackedDate(2027, 4, 5), null)), cardOf(later, subscription = unpicked, selection = queued)!!.line)
    }

    @Test
    fun `the card writes where a show is in the selection and why it is paused`() {
        val progress = SelectionProgress(
            current = listOf(SelectionItem(5, "e", SelectionKind.NEW)),
            queued = listOf(SelectionItem(1, "a", SelectionKind.NEW), SelectionItem(2, "b", SelectionKind.RELIST, retryAtMillis = 99)),
        )
        val snapshot = TvSubscribeSnapshot(mapOf(1 to testSubscription(), 3 to testSubscription()), null, selection = pickingViewOf(progress).subjects)
        assertNull(snapshot.of(3)!!.selection)
        val texts = TvSubscribePickingTexts("正在查找版本", "排队查找版本 · 第 %1\$d/%2\$d", "播放时暂停查找", "联网后继续", "内存不足，稍后继续", "部分数据源无法访问，稍后重新查找")
        // 第几 / 共几把正在查的算在前面
        assertEquals("排队查找版本 · 第 2/3", tvSubscribePickingText(snapshot.of(1)!!.selection!!, texts))
        assertEquals("正在查找版本", tvSubscribePickingText(pickingViewOf(progress).subjects.getValue(5), texts))
        // 上次查不成、等着再来的不写排在第几
        assertEquals("部分数据源无法访问，稍后重新查找", tvSubscribePickingText(pickingViewOf(progress).subjects.getValue(2), texts))
        // 停着时写原因 (同动作面板的三句)
        val playing = pickingViewOf(progress.copy(pausedBy = QueryHold.Playing)).subjects
        assertEquals("播放时暂停查找", tvSubscribePickingText(playing.getValue(1), texts))
        assertEquals("播放时暂停查找", tvSubscribePickingText(playing.getValue(5), texts))
        assertEquals("播放时暂停查找", tvSubscribePickingText(playing.getValue(2), texts))
        assertEquals("联网后继续", tvSubscribePickingText(pickingViewOf(progress.copy(pausedBy = QueryHold.Offline)).subjects.getValue(1), texts))
        // 只挡几个源的不写停着
        assertEquals("排队查找版本 · 第 2/3", tvSubscribePickingText(pickingViewOf(progress.copy(pausedBy = QueryHold.DriveLogin("d"))).subjects.getValue(1), texts))
    }

    @Test
    fun `only main episodes and specials tell whether a sequel has premiered`() {
        val now = Instant.parse("2026-11-05T00:00:00Z")
        fun episode(id: Int, type: EpisodeType, airDate: PackedDate = PackedDate.Invalid) = EpisodeCollectionInfo(
            EpisodeInfo(episodeId = id, type = type, airDate = airDate, sort = EpisodeSort(1, type)),
            UnifiedCollectionType.NOT_COLLECTED,
        )
        val undated = episode(71, EpisodeType.MainStory)
        // 刚公布的续作: 正片没写日期, 写了日期的只有 PV / OP (调试设置「显示所有剧集」开着时才在条目里) —— 还没开播, 不提醒
        val trailers = createTestSubjectCollection(7, listOf(undated, episode(72, EpisodeType.PV, PackedDate(2026, 10, 1)), episode(73, EpisodeType.OP, PackedDate(2026, 10, 2))), UnifiedCollectionType.WISH)
        assertEquals(false, trailers.hasPremiered(now))
        // 写了日期的特别篇照旧算开播
        for (type in listOf(EpisodeType.SP, EpisodeType.OVA, EpisodeType.OAD)) {
            val special = createTestSubjectCollection(8, listOf(undated, episode(81, type, PackedDate(2026, 10, 1))), UnifiedCollectionType.WISH)
            assertEquals(true, special.hasPremiered(now), "$type")
        }
    }

    @Test
    fun `an airing show says the latest episode and when the next one airs`() {
        val card = cardOf(airing(1, watched = 8))!!
        assertEquals(TvSubscribeTab.Airing, card.tab)
        assertEquals(TvSubscribeCardLine.Airing("8", resolveEpisodeAirTime(PackedDate(2026, 10, 26), null)), card.line)
        assertNull(card.badgeCount)
    }

    @Test
    fun `a date only episode on its own day is still the next one on the card`() {
        // 周一当天: 第 8 集只写了日期, 那天过完才算播出: 卡上还是第 7 集, 下一集写今天的第 8 集; 看了 5 集的角上数第 6、7 集
        val onAirDay = now - 1.days
        assertEquals(TvSubscribeCardLine.Airing("7", resolveEpisodeAirTime(PackedDate(2026, 10, 19), null)), cardOf(airing(1, watched = 7), at = onAirDay)!!.line)
        assertEquals(2, cardOf(airing(1, watched = 5), at = onAirDay)!!.badgeCount)
        assertEquals(3, cardOf(airing(1, watched = 5))!!.badgeCount)
    }

    @Test
    fun `an episode downloading shows its progress on an airing show`() {
        val local = TvSubscribeLocal(completed = setOf(107), downloading = setOf(108, 106), started = setOf(108, 106))
        // 有几集在下写最新那一集 (下到多少另读, 见 tvSubscribeProgressOf)
        assertEquals(TvSubscribeCardLine.Downloading("8", 108), cardOf(airing(1, watched = 6), local = local)!!.line)
        // 订阅这一集没有任务、本机那份还没下到字节的不写 (播放器刚建的那份): 写下一集在下的
        val unstarted = local.copy(started = setOf(106))
        assertEquals(TvSubscribeCardLine.Downloading("6", 106), cardOf(airing(1, watched = 6), local = unstarted)!!.line)
        // 订阅这一集在下的, 还没下到字节也写 (同订阅详情的「下载中 0%」)
        val requested = testSubjectOf(mapOf(108 to testEpisode(0, sort = "8", stage = EpisodeStage.DOWNLOADING, download = testDownload("m8", progress = 0f))))
        assertEquals(TvSubscribeCardLine.Downloading("8", 108), cardOf(airing(1, watched = 6), state = requested, local = unstarted)!!.line)
    }

    @Test
    fun `something that needs the user wins the card line but keeps the show in its tab`() {
        // 第 8 集断更
        val late = testSubjectOf(mapOf(108 to testEpisode(0, sort = "8", dueMillis = 0, stage = EpisodeStage.PROBLEM, problem = testProblem(TroubleKind.LATE))))
        val card = cardOf(airing(1, watched = 6), state = late, local = TvSubscribeLocal(downloading = setOf(107)), subscription = pinned)!!
        assertEquals(TvSubscribeCardLine.Attention(TvSubscribePendingReason.LATE), card.line)
        assertEquals(TvSubscribeTab.Airing, card.tab)
        // 不下载的也写
        assertEquals(
            TvSubscribeCardLine.Attention(TvSubscribePendingReason.LATE),
            cardOf(airing(1, watched = 8), state = late, subscription = pinned, autoDownload = false)!!.line,
        )
    }

    @Test
    fun `episodes still missing on the version in use count as waiting for update`() {
        // 不下载的订阅, 第 8 集播出了、没看, 调度盯着它 (不下的集)
        fun followed(stage: EpisodeStage, problem: EpisodeProblem? = null) =
            testSubscribed(auto.followOnly(), testSubject(1, testEpisode(108, "8", stage, wanted = false, problem = problem)), airing(1, watched = 7))
        val late = testProblem(TroubleKind.LATE)
        for (stage in listOf(EpisodeStage.WAITING, EpisodeStage.NO_VERSION)) {
            assertEquals(listOf("8"), tvSubscribeWaitingSorts(followed(stage), now, UTC9), "$stage")
        }
        assertEquals(listOf("8"), tvSubscribeWaitingSorts(followed(EpisodeStage.PROBLEM, late), now, UTC9), "断更")
        assertEquals(emptyList(), tvSubscribeWaitingSorts(followed(EpisodeStage.AVAILABLE), now, UTC9))
        fun line(stage: EpisodeStage, problem: EpisodeProblem? = null) =
            tvSubscribeCardOf(followed(stage, problem), TvSubscribeSubject("t", null, airing(1, watched = 7)), null, now, UTC9)!!.line
        assertEquals(TvSubscribeCardLine.Waiting(listOf("8")), line(EpisodeStage.WAITING))
        // 断更的卡上写要处理的事
        assertEquals(TvSubscribeCardLine.Attention(TvSubscribePendingReason.LATE), line(EpisodeStage.PROBLEM, late))
    }

    @Test
    fun `an episode the version went past is not waiting and does not keep a finished work airing`() {
        fun subscribed(info: SubjectCollectionInfo, missing: Boolean) =
            testSubscribed(auto.followOnly(), testSubject(1, testEpisode(108, "8", EpisodeStage.WAITING, wanted = false).copy(missingOnRoute = missing)), info)
        assertEquals(emptyList(), tvSubscribeWaitingSorts(subscribed(airing(1, watched = 7), missing = true), now, UTC9))
        val eight = weekly(1, LocalDate(2026, 8, 31), 8, watched = 7)
        fun tab(missing: Boolean) = tvSubscribeCardOf(subscribed(eight, missing), TvSubscribeSubject("t", null, eight), null, now, UTC9)!!.tab
        assertEquals(TvSubscribeTab.Airing, tab(missing = false))
        assertEquals(TvSubscribeTab.Finished, tab(missing = true))
    }

    @Test
    fun `an episode auto download wants but the version has not released yet is waiting and keeps a finale airing`() {
        // 自动下载的作品, 看到第 7 集, 第 8 集播出了而用的那一路上还没有 (要下, 还没建下载)
        fun subscribed(info: SubjectCollectionInfo, stage: EpisodeStage) =
            testSubscribed(auto, testSubject(1, testEpisode(108, "8", stage, wanted = true)), info)
        fun card(info: SubjectCollectionInfo, stage: EpisodeStage) =
            tvSubscribeCardOf(subscribed(info, stage), TvSubscribeSubject("t", null, info), null, now, UTC9)!!
        val twelve = airing(1, watched = 7)
        assertEquals(listOf("8"), tvSubscribeWaitingSorts(subscribed(twelve, EpisodeStage.WAITING), now, UTC9))
        assertEquals(TvSubscribeCardLine.Waiting(listOf("8")), card(twelve, EpisodeStage.WAITING).line)
        // 第 8 集是大结局 (刚播出): 还在等它, 照旧留在连载中, 不写已完结
        val eight = weekly(1, LocalDate(2026, 8, 31), 8, watched = 7)
        val finale = card(eight, EpisodeStage.WAITING)
        assertEquals(TvSubscribeTab.Airing, finale.tab)
        assertEquals(TvSubscribeCardLine.Waiting(listOf("8")), finale.line)
        // 建了下载的 (在下、等待下载) 不算等待更新
        for (stage in listOf(EpisodeStage.DOWNLOADING, EpisodeStage.HELD)) {
            assertEquals(emptyList(), tvSubscribeWaitingSorts(subscribed(twelve, stage), now, UTC9), "$stage")
        }
    }

    @Test
    fun `the card says the latest episode one can watch rather than the schedule`() {
        // 第 7 集下好了, 第 8 集播出了而还在排着下: 更新到第 7 集
        val state = testSubjectOf(mapOf(
                107 to testEpisode(0, sort = "7", dueMillis = 0, stage = EpisodeStage.DOWNLOADED),
                108 to testEpisode(0, sort = "8", dueMillis = 1, stage = EpisodeStage.HELD),
            ),
        )
        assertEquals(
            TvSubscribeCardLine.Airing("7", resolveEpisodeAirTime(PackedDate(2026, 10, 26), null)),
            cardOf(airing(1, watched = 6), state = state, local = TvSubscribeLocal(completed = setOf(107)))!!.line,
        )
    }

    @Test
    fun `an episode out before its scheduled air time is the latest and the next one is the episode after it`() {
        // 第 9 集放送表上 10-26 才播, 资源已经出了 (不下载, 用的那一路上有了): 更新到第 9 集, 下一集写第 10 集
        val early = testSubjectOf(mapOf(109 to testEpisode(0, sort = "9", stage = EpisodeStage.AVAILABLE, wanted = false, tracked = true, availableAtMillis = old)))
        assertEquals(
            TvSubscribeCardLine.Airing("9", resolveEpisodeAirTime(PackedDate(2026, 11, 2), null)),
            cardOf(airing(1, watched = 8), state = early, autoDownload = false)!!.line,
        )
    }

    @Test
    fun `episodes the profile watched count on the card though the engine never looked for them`() {
        // 追平到第 8 集, 不下的几集领域层写成可播放而没给时刻 (没在用的那一路上找过): 卡上照样更新到第 8 集, 不写第 1 集等待更新
        val watched = testSubjectOf((1..8).associate { n -> 100 + n to testEpisode(0, sort = "$n", stage = EpisodeStage.AVAILABLE, wanted = false, watchableAtMillis = null) })
        assertEquals(
            TvSubscribeCardLine.Airing("8", resolveEpisodeAirTime(PackedDate(2026, 10, 26), null)),
            cardOf(airing(1, watched = 8), state = watched, autoDownload = false)!!.line,
        )
    }

    @Test
    fun `an auto downloaded work with nothing downloaded yet says how far the version has got`() {
        // 订上时追平到第 8 集、之后的才下: 本机一集都没有, 不写第 1 集等待更新
        fun released(vararg episodes: Int, byAiring: Boolean = false) = testSubjectOf(
            episodes.associate { n -> 100 + n to testEpisode(0, sort = "$n", stage = EpisodeStage.AVAILABLE, wanted = false, watchableAtMillis = null).copy(byAiring = byAiring) },
        )
        val next = resolveEpisodeAirTime(PackedDate(2026, 10, 26), null)
        val all = released(1, 2, 3, 4, 5, 6, 7, 8)
        assertEquals(TvSubscribeCardLine.Airing("8", next), cardOf(airing(1, watched = 8), state = all)!!.line)
        // 没看、没勾下载的: 用的那一路上有的也算
        assertEquals(TvSubscribeCardLine.Airing("8", next), cardOf(airing(1, watched = 0), state = all)!!.line)
        // 封面上的数字照旧只数能看的
        assertEquals(0, cardOf(airing(1, watched = 0), state = all)!!.newCount)
        // 看过的集, 还看不出用的那一路上有哪几集
        val unknown = testSubjectOf((1..8).associate { n -> 100 + n to testEpisode(0, sort = "$n", stage = EpisodeStage.WAITING, wanted = false) })
        assertEquals(TvSubscribeCardLine.Airing("8", next), cardOf(airing(1, watched = 8), state = unknown)!!.line)
        // 不下载的、第 1 集刚到播出时刻而资源大概还没出的不算
        val premiered = weekly(1, LocalDate(2026, 10, 19), 12)
        assertEquals(TvSubscribeCardLine.Waiting(listOf("1")), cardOf(premiered, state = released(1, byAiring = true), autoDownload = false)!!.line)
    }

    @Test
    fun `a show with nothing to watch yet waits for its first episode`() {
        // 10-12 开播, 第 1 集播出了、还在排着下: 一集都还不能看
        val info = weekly(1, LocalDate(2026, 10, 12), 12)
        val state = testSubjectOf(mapOf(
                101 to testEpisode(0, sort = "1", dueMillis = 0, stage = EpisodeStage.HELD),
                102 to testEpisode(0, sort = "2", dueMillis = 1, stage = EpisodeStage.HELD),
            ),
        )
        val card = cardOf(info, state = state)!!
        assertEquals(TvSubscribeTab.Airing, card.tab)
        assertEquals(TvSubscribeCardLine.Waiting(listOf("1")), card.line)
    }

    @Test
    fun `an upcoming show says its premiere and a finished one its episodes`() {
        val later = weekly(1, LocalDate(2027, 4, 5), 12)
        assertEquals(TvSubscribeCardLine.Premiere(resolveEpisodeAirTime(PackedDate(2027, 4, 5), null)), cardOf(later)!!.line)
        // 没有分集也没写开播日期
        assertEquals(TvSubscribeCardLine.Premiere(null), cardOf(createTestSubjectCollection(1, emptyList(), UnifiedCollectionType.WISH))!!.line)
        val finished = weekly(1, LocalDate(2026, 1, 5), 12, watched = 12)
        assertEquals(TvSubscribeCardLine.Finished(12, 0), cardOf(finished)!!.line)
        assertEquals(TvSubscribeCardLine.Finished(12, 3), cardOf(finished, local = TvSubscribeLocal(completed = setOf(101, 102, 103)))!!.line)
    }

    @Test
    fun `an episode auto downloading counts as watchable once it is downloaded`() {
        // 2026-09-01 起每周二播: 此刻播到第 7 集 (10-13), 看了 6 集
        val info = weekly(1, LocalDate(2026, 9, 1), 12, watched = 6)
        val subscription = auto
        val doneAt = Instant.parse("2026-10-19T10:00:00Z").toEpochMilliseconds()
        fun state(stage: EpisodeStage) = testSubjectOf(mapOf(
                107 to testEpisode(0, sort = "7", dueMillis = 0, stage = stage, availableAtMillis = doneAt,
                    download = testDownload("m", progress = 1f, finished = true).takeIf { stage == EpisodeStage.DOWNLOADED },
                ),
            ),
        )
        // 第 7 集还在下: 能看的都看了, 没有角标
        val downloading = cardOf(info, state(EpisodeStage.DOWNLOADING), TvSubscribeLocal(downloading = setOf(107)), subscription)!!
        assertEquals(TvSubscribeTab.Airing, downloading.tab)
        assertNull(downloading.badgeCount)
        // 下好了: 有没看的, 从用的那一路上有了的时刻算 (晚于播出)
        val watchables = tvSubscribeWatchables(testSubscribed(subscription, state(EpisodeStage.DOWNLOADED), info), TvSubscribeLocal(completed = setOf(107)), now)!!
        assertEquals(TvSubscribeWatchable(107, "7", doneAt, watched = false), watchables.last())
        assertEquals(6, watchables.count { it.watched })
        val done = cardOf(info, state(EpisodeStage.DOWNLOADED), TvSubscribeLocal(completed = setOf(107)), subscription)!!
        assertEquals(TvSubscribeTab.Airing, done.tab)
        assertEquals(1, done.badgeCount)
        assertEquals(doneAt, done.orderMillis)
        // 不在自动下载里的 (只订阅着): 播出了就能看
        val followed = cardOf(info, state(EpisodeStage.DOWNLOADING), subscription = subscription, autoDownload = false)!!
        assertEquals(TvSubscribeTab.Airing, followed.tab)
    }

    @Test
    fun `a deleted or skipped episode is not watchable unless a copy here is done`() {
        // 2026-09-01 起每周二播: 此刻播到第 7 集 (10-13), 看了 6 集; 第 7 集删过或跳过了
        val info = weekly(1, LocalDate(2026, 9, 1), 12, watched = 6)
        fun state(stage: EpisodeStage, wanted: Boolean = true) = testSubjectOf(mapOf(107 to testEpisode(0, sort = "7", dueMillis = 0, stage = stage, wanted = wanted)))
        for (stage in listOf(EpisodeStage.DELETED, EpisodeStage.SKIPPED)) {
            // 自动下载着的作品: 不算能看, 没有角标; 本机还有下好的另一份照样算
            val downloading = testSubscribed(auto, state(stage), info)
            assertEquals((101..106).toList(), tvSubscribeWatchables(downloading, TvSubscribeLocal(), now)!!.map { it.episodeId }, "$stage")
            assertEquals((101..106).toList(), tvSubscribeWatchables(downloading, null, now)!!.map { it.episodeId }, "$stage")
            assertNull(cardOf(info, state(stage), TvSubscribeLocal())!!.badgeCount, "$stage")
            assertEquals(107, tvSubscribeWatchables(downloading, TvSubscribeLocal(completed = setOf(107)), now)!!.last().episodeId, "$stage")
            // 只订阅不下载的: 同样不算
            val followed = testSubscribed(auto.followOnly(), state(stage, wanted = false), info)
            assertEquals((101..106).toList(), tvSubscribeWatchables(followed, null, now)!!.map { it.episodeId }, "$stage")
        }
    }

    @Test
    fun `the downloads on this device count by episode`() {
        fun download(episodeId: Int, completed: Boolean, progress: Float?) = TvSubscribeDownload(episodeId, "m$episodeId$completed$progress", "m$episodeId$completed$progress", completed, null, progress, 0)
        val downloads = listOf(
            download(1, completed = true, progress = 1f), download(1, completed = false, progress = 0.2f),
            download(2, completed = false, progress = 0.2f), download(2, completed = false, progress = 0.6f),
            download(3, completed = false, progress = null),
        )
        val local = tvSubscribeLocalOf(downloads)
        assertEquals(setOf(1), local.completed)
        assertEquals(setOf(2, 3), local.downloading)
        assertEquals(setOf(2), local.started)
        // 下到多少另读: 订阅没有任务的一集几份取下得最多的, 不知道进度的不列
        assertEquals(mapOf(2 to TvSubscribeShownProgress(0.6f)), tvSubscribeProgressOf(downloads))
    }

    @Test
    fun `focus follows the subject or lands near its old place`() {
        val cards = listOf(card(1), card(2), card(3))
        assertEquals(2, tvSubscribeLanding(cards, 3, index = 0))
        assertEquals(1, tvSubscribeLanding(cards, 9, index = 1))
        assertEquals(2, tvSubscribeLanding(cards, 9, index = 5))
        assertNull(tvSubscribeLanding(emptyList(), 9, index = 0))
    }

    private fun card(id: Int, tab: TvSubscribeTab = TvSubscribeTab.Airing) = TvSubscribeCard(id, "t$id", null, tab)

    @Test
    fun `the wall frozen in the details comes back in its old order after returning from the player`() {
        // 进订阅详情时「连载中」这一格是 1 2 3; 在详情里看完了 2 的最后一集, 它挪到了「已完结」, 又有 4 排进了这一格
        val saved = tvSubscribeFrozenKey(TvSubscribeTab.Airing, listOf(card(1), card(2), card(3)))
        val cards = listOf(card(4), card(1), card(3), card(2, TvSubscribeTab.Finished))
        val restored = tvSubscribeRestoreFrozen(saved, TvSubscribeTab.Airing, cards)
        // 照离开前的先后拼回来, 每部用它现在的卡: 骨架照位置恢复的第 2 张还是 2
        assertEquals(listOf(1, 2, 3), restored?.map { it.subjectId })
        assertEquals(TvSubscribeTab.Finished, restored?.get(1)?.tab)
        // 别的格、没存的不拼
        assertNull(tvSubscribeRestoreFrozen(saved, TvSubscribeTab.Finished, cards))
        assertNull(tvSubscribeRestoreFrozen(null, TvSubscribeTab.Airing, cards))
        // 取消了订阅的拼不回来
        assertEquals(listOf(1, 3), tvSubscribeRestoreFrozen(saved, TvSubscribeTab.Airing, cards.filter { it.subjectId != 2 })?.map { it.subjectId })
    }

    @Test
    fun `the details of a show name the tab of its card`() {
        val snapshot = TvSubscribeSnapshot(
            subscriptions = mapOf(1 to testSubscription(), 2 to testSubscription()),
            status = null,
            subjects = mapOf(1 to TvSubscribeSubject("a", null, airing(1, watched = 3)), 2 to TvSubscribeSubject("b", null, weekly(2, LocalDate(2024, 1, 5), 1))),
        )
        val cards = tvSubscribeCards(snapshot, emptyMap(), now, UTC9).associateBy { it.subjectId }
        for (subscribed in snapshot.all) {
            val detail = tvSubscribeCardOf(subscribed, snapshot.subjects[subscribed.subjectId], null, now, UTC9)
            assertEquals(cards.getValue(subscribed.subjectId).tab, detail?.tab, "subject ${subscribed.subjectId}")
        }
        assertEquals(TvSubscribeTab.Finished, cards.getValue(2).tab)
    }

    @Test
    fun `only shows subscribed get a card`() {
        // 单独一页的订阅详情补上的一部 (没订阅) 不在订阅页
        val snapshot = TvSubscribeSnapshot(mapOf(1 to testSubscription()), null).with(2, airing(2, watched = 0))
        assertEquals(listOf(1), tvSubscribeCards(snapshot, emptyMap(), now, UTC9).map { it.subjectId })
    }
}
