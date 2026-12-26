/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.supervisor.CreateHolds
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeSearch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.LateWaitFrom
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.airOf
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.copy
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.day
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.episode
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.hour
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.id
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.input
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.look
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.media
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.meow
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.record
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.sources
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.otherSitesDown
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.subject
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.unanswered
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.trouble
import me.him188.ani.app.domain.subscription.search
import me.him188.ani.app.domain.subscription.rules.RuleFixtures.bareRef

/** 产品设计 J4 断更、T10 断更等待时间、T10a 预计更新时刻; J5 断更以后另不另找 */
class LatenessTest {
    /** 第 2 集播出满 1 天多一小时 (BT 出厂等 1 天) */
    private val late = airOf(2) + day + hour

    private fun judgedAt(at: Long, input: RuleInput): List<Verdict.Late> = judge(input, at).filterIsInstance<Verdict.Late>()

    private fun lateInput(at: Long = late, vararg looks: Pair<Int, LookAnswer>, settings: SubscriptionSettings = SubscriptionSettings(), othersAnswered: Boolean = true) =
        input(episodes = (1..3).map { episode(it, at) }, looks = looks.toMap(), settings = settings, othersAnswered = othersAnswered)

    @Test
    fun `A21 J4_1 past the expected time the version says it is not there - late and searched elsewhere`() {
        val verdict = judgedAt(late, lateInput(late, look(2, null, at = late))).single()
        assertEquals(id(2), verdict.episodeId)
        assertEquals("J4.1", verdict.row)
        assertEquals(false, verdict.unreachable)
        // J5.1 自动下载的只为这一集另找
        assertEquals(true, verdict.search)
    }

    @Test
    fun `before the expected time it is not late`() {
        val at = airOf(2) + day - hour
        assertTrue(judgedAt(at, lateInput(at, look(2, null, at = at))).isEmpty())
    }

    @Test
    fun `a look from before the expected time does not count`() {
        assertTrue(judgedAt(late, lateInput(late, look(2, null, at = airOf(2) + hour))).isEmpty())
    }

    @Test
    fun `A22 J4_2 the version did not answer while other sources did - late with the source unreachable`() {
        val verdict = judgedAt(late, lateInput(late, unanswered(2, at = late)).otherSitesDown(2, late)).single()
        assertEquals("J4.2", verdict.row)
        assertEquals(true, verdict.unreachable)
    }

    @Test
    fun `A23 J4_3 nothing answered - nothing is judged`() {
        assertTrue(judgedAt(late, lateInput(late, unanswered(2, at = late), othersAnswered = false)).isEmpty())
    }

    @Test
    fun `a cooling site counts as not answering while a drive that needs a login is held and not late`() {
        // J3a 站点冷却 (没去问) 顺着这一路看时同没答上来: 别的源最近答上来过照 J4.2, 都没答上来照 J4.3 等
        assertEquals("J4.2", judgedAt(late, lateInput(late, unanswered(2, at = late, coolingUntil = late + hour)).otherSitesDown(2, late)).single().row)
        assertTrue(judgedAt(late, lateInput(late, unanswered(2, at = late, coolingUntil = late + hour), othersAnswered = false)).isEmpty())
        // J4.7 被整机的事挡着
        assertTrue(judgedAt(late, lateInput(late, unanswered(2, at = late, blocked = true))).isEmpty())
    }

    @Test
    fun `A59 J4_1 the version site not answering asks the other sites of the version and judges by the first that answers`() {
        val elsewhere = SubjectMemory(subscribedAtMillis = airOf(1), routeSites = RouteSites(meow.key, setOf("mikan")))
        val down = lateInput(late, unanswered(2, at = late)).copy(memory = elsewhere)
        // 平时问的那个站没答上来: 问这一路也出现过的站, 答之前不判
        val asking = needsOf(down, late).filter { it.key is NeedKey.LookElsewhere }
        assertEquals(listOf("mikan"), asking.map { it.sourceId })
        assertTrue(judgedAt(late, down).isEmpty())
        fun answered(outcome: LookOutcome) = down.copy(looksElsewhere = mapOf(id(2) to mapOf("mikan" to LookAnswer(meow.key, late, outcome))))
        // 那个站有: 查到了, 不算断更
        val found = answered(LookOutcome.Found(media("x2", sourceId = "mikan"), late))
        assertTrue(judgedAt(late, found).isEmpty())
        assertEquals("x2", judge(found, late).filterIsInstance<Verdict.Found>().single().media.mediaId)
        // 那个站说没有: J4.1
        assertEquals("J4.1", judgedAt(late, answered(LookOutcome.NotFound(late))).single().row)
        // 都没答上来: J4.2
        assertEquals("J4.2", judgedAt(late, answered(LookOutcome.Unanswered("down too"))).single().row)
        // 平时那个站答了没有: 照它, 不另问
        val notThere = lateInput(late, look(2, null, at = late)).copy(memory = elsewhere)
        assertTrue(needsOf(notThere, late).none { it.key is NeedKey.LookElsewhere })
        assertEquals("J4.1", judgedAt(late, notThere).single().row)
    }

    @Test
    fun `A212 J3_1 the version site not answering asks the other sites at once - not only when the episode is late`() {
        val soon = airOf(2) + hour
        val elsewhere = SubjectMemory(subscribedAtMillis = airOf(1), routeSites = RouteSites(meow.key, setOf("mikan")))
        fun asked(input: RuleInput) = needsOf(input, soon).filter { it.key is NeedKey.LookElsewhere }.map { it.sourceId }
        // 打不开、冷却着 (没去问): 播出后第一次查就问这一路别的站
        val down = lateInput(soon, unanswered(2, at = soon)).copy(memory = elsewhere)
        assertEquals(listOf("mikan"), asked(down))
        assertEquals(listOf("mikan"), asked(lateInput(soon, unanswered(2, at = soon, coolingUntil = soon + hour)).copy(memory = elsewhere)))
        // 那个站有: 照它下
        fun answered(outcome: LookOutcome) = down.copy(looksElsewhere = mapOf(id(2) to mapOf("mikan" to LookAnswer(meow.key, soon, outcome))))
        assertEquals("x2", judge(answered(LookOutcome.Found(media("x2", sourceId = "mikan"), soon)), soon).filterIsInstance<Verdict.Found>().single().media.mediaId)
        // 那个站也没有、也没答上来: 还没到预计更新时刻, 不判断更
        assertTrue(judgedAt(soon, answered(LookOutcome.NotFound(soon))).isEmpty())
        assertTrue(judgedAt(soon, answered(LookOutcome.Unanswered("down too"))).isEmpty())
        // 平时那个站答了、被整机的事挡着、断网时别的站也问不了以外的情况: 不另问
        assertTrue(asked(lateInput(soon, look(2, null, at = soon)).copy(memory = elsewhere)).isEmpty())
        assertTrue(asked(lateInput(soon, unanswered(2, at = soon, blocked = true)).copy(memory = elsewhere)).isEmpty())
    }

    @Test
    fun `A212 a version never seen on another site asks every other torrent source`() {
        // 挑的时候只在一个站上看到 (没记下别的站): 问开着的别的 BT 站, 不问在线站
        val soon = airOf(2) + hour
        val down = lateInput(soon, unanswered(2, at = soon))
        assertEquals(listOf("mikan"), needsOf(down, soon).filter { it.key is NeedKey.LookElsewhere }.map { it.sourceId })
        // 记着的站都停用了: 同没记下
        val gone = down.copy(memory = down.memory.copy(routeSites = RouteSites(meow.key, setOf("removed"))))
        assertEquals(listOf("mikan"), needsOf(gone, soon).filter { it.key is NeedKey.LookElsewhere }.map { it.sourceId })
    }

    @Test
    fun `A59 J4_1 a version without remembered sites asks the other sites the version list shows it on and remembers them`() {
        // 你指定的、挑的时候只在一个站上看到的: 版本列表列着这一路也在 mikan 上
        val down = lateInput(late, unanswered(2, at = late)).copy(listedRouteSites = RouteSites(meow.key, setOf("mikan")))
        assertEquals(listOf("mikan"), needsOf(down, late).filter { it.key is NeedKey.LookElsewhere }.map { it.sourceId })
        assertEquals(RouteSites(meow.key, setOf("mikan")), judge(down, late).filterIsInstance<Verdict.RouteSitesListed>().single().sites)
        // 记下了的不再记
        val remembered = down.copy(memory = down.memory.copy(routeSites = RouteSites(meow.key, setOf("mikan"))))
        assertTrue(judge(remembered, late).none { it is Verdict.RouteSitesListed })
    }

    @Test
    fun `A59 J4_1 the media found on another site of the version is taken again from that site after a restart`() {
        val elsewhere = SubjectMemory(subscribedAtMillis = airOf(1), routeSites = RouteSites(meow.key, setOf("mikan")))
        val down = lateInput(late, unanswered(2, at = late)).copy(
            memory = elsewhere,
            looksElsewhere = mapOf(id(2) to mapOf("mikan" to LookAnswer(meow.key, late, LookOutcome.Found(media("x2", sourceId = "mikan"), late)))),
        )
        val found = judge(down, late).filterIsInstance<Verdict.Found>().single()
        assertEquals("mikan", found.found.sourceId, "记下实际查到的那个站")
        // 重启后手里没有那条资源 (只记了查到的), 要下: 到那个站再取, 不回平时那个站 (它还打不开)
        val record = EpisodeEdit.Found(bareRef, found.found, found.settled).applyTo(episodeRecord(state = EpisodeState.WANT))
        val restarted = input(subject = subject(episodes = mapOf(id(2) to record)), episodes = (1..3).map { episode(it, late) }, memory = elsewhere)
        val taking = needsOf(restarted, late).filter { it.episodeId == id(2) }
        assertEquals(listOf(NeedKey.LookElsewhere(restarted.subjectId, id(2), "mikan")), taking.map { it.key })
        assertEquals(late, taking.single().fetchedAfter)
        // 平时那个站查到的照旧到平时那个站取
        val usual = EpisodeEdit.Found(bareRef, FoundMedia("m2", meow.key, late), settled = true).applyTo(episodeRecord(state = EpisodeState.WANT))
        val fromUsual = input(subject = subject(episodes = mapOf(id(2) to usual)), episodes = (1..3).map { episode(it, late) }, memory = elsewhere)
        assertEquals(listOf(NeedKey.Look(fromUsual.subjectId, id(2))), needsOf(fromUsual, late).filter { it.episodeId == id(2) }.map { it.key })
    }

    @Test
    fun `A44 J4_7 every hold on the source of the version counts not only the one shown`() {
        // 网盘没登录 (先挡上的, 展示的是它) 与 BT 服务连不上同时挡着: BT 的一路照样不判断更
        val drive = media("d", sourceId = "drive")
        val onRoute = media("b", sourceId = meow.lineage.mediaSourceId)
        val holds = CreateHolds.held(CreateHolds.held(emptyMap(), drive, DeviceHold.DRIVE_LOGIN, late - hour), onRoute, DeviceHold.BT_SERVICE, late)
        val bothHeld = lateInput(late, unanswered(2, at = late)).copy(deviceHold = DeviceHold.DRIVE_LOGIN, holds = holds)
        assertTrue(judgedAt(late, bothHeld).isEmpty())
        // 只有别的网盘没登录: 这一路照判
        val otherOnly = lateInput(late, unanswered(2, at = late)).copy(deviceHold = DeviceHold.DRIVE_LOGIN, holds = CreateHolds.held(emptyMap(), drive, DeviceHold.DRIVE_LOGIN, late))
        assertEquals("J4.2", judgedAt(late, otherOnly.otherSitesDown(2, late)).single().row)
    }

    @Test
    fun `A44 J4_7 a device problem blocking the source of the version is not late and one that does not is`() {
        // 存储用不了挡所有路; BT 服务没连上挡 BT 的一路: 这一路没答上来、查了说没有都不算断更
        for (hold in listOf(DeviceHold.STORAGE, DeviceHold.BT_SERVICE)) {
            assertTrue(judgedAt(late, lateInput(late, unanswered(2, at = late)).copy(deviceHold = hold)).isEmpty(), "$hold")
            assertTrue(judgedAt(late, lateInput(late, look(2, null, at = late)).copy(deviceHold = hold)).isEmpty(), "$hold")
        }
        // 网盘没登录不挡 BT 的一路; 空间不足 J4.7 不算
        for (hold in listOf(DeviceHold.DRIVE_LOGIN, DeviceHold.LOW_SPACE)) {
            assertEquals("J4.2", judgedAt(late, lateInput(late, unanswered(2, at = late)).copy(deviceHold = hold).otherSitesDown(2, late)).single().row, "$hold")
        }
    }

    @Test
    fun `A24 J4_4 the source of the version is disabled - late past the wait time`() {
        val input = input(episodes = (1..3).map { episode(it, late) }, sources = sources.filter { it.id != "dmhy" })
        assertEquals("J4.4", judgedAt(late, input).single().row)
        val early = input(episodes = (1..3).map { episode(it, airOf(2) + hour) }, sources = sources.filter { it.id != "dmhy" })
        assertTrue(judgedAt(airOf(2) + hour, early).isEmpty())
    }

    @Test
    fun `A29 T10 the wait starts from the usual time of the version and from the airing before that is known`() {
        val slow = meow.copy(recentLags = List(4) { 3 * day })
        val slowSubject = subject(version = SubscribedVersion(auto = slow))
        val episode = episode(2)
        // 出厂: 平时更新的时刻 (播出 + 3 天) 再等 1 天
        assertEquals(airOf(2) + 4 * day, input(subject = slowSubject).expectedAt(episode, slow))
        // 还不知道这一路平时晚多久: 从播出算
        assertEquals(airOf(2) + day, input().expectedAt(episode, meow))
        // 刚指定的一路, 只有版本列表上写的晚多久: 照它
        assertEquals(airOf(2) + 3 * day, input().expectedAt(episode, meow.copy(lagMillis = 2 * day)))
        // 选了从播出算: 平时晚多久不算进去
        val aired = SubscriptionSettings(lateWait = LateWaits(from = LateWaitFrom.AIRED))
        assertEquals(airOf(2) + day, input(subject = slowSubject, settings = aired).expectedAt(episode, slow))
        // 满平时的 3 天再加 1 天以前不算断更, 过了才算
        fun judgedSlow(at: Long) = judgedAt(at, input(subject = slowSubject, episodes = (1..3).map { episode(it, at) }, looks = mapOf(look(2, null, at = at, version = slow))))
        assertTrue(judgedSlow(airOf(2) + 4 * day - hour).isEmpty())
        assertEquals(id(2), judgedSlow(airOf(2) + 4 * day + hour).single().episodeId)
    }

    @Test
    fun `A30 changing the wait time takes effect at once`() {
        val longer = SubscriptionSettings(lateWait = LateWaits(btHours = 72))
        assertEquals(airOf(2) + 3 * day, input(settings = longer).expectedAt(episode(2), meow))
        assertTrue(judgedAt(late, lateInput(late, look(2, null, at = late), settings = longer)).isEmpty())
    }

    @Test
    fun `A27 J5_2 a show not downloading is told but not searched`() {
        val input = input(
            subject = subject(download = DownloadSwitch()),
            episodes = (1..3).map { episode(it, late, tracked = it == 2) },
            looks = mapOf(look(2, null, at = late)),
        )
        val verdict = judgedAt(late, input).single()
        assertEquals(false, verdict.search)
    }

    @Test
    fun `A290 J5_2 with only notify set a late episode is told but not searched`() {
        val verdict = judgedAt(late, lateInput(late, look(2, null, at = late), settings = SubscriptionSettings(lateAction = LateAction.NOTIFY))).single()
        assertEquals(id(2), verdict.episodeId)
        assertEquals(false, verdict.search)
    }

    @Test
    fun `A49 A84 episodes aired before the version was in use are not late and wanted ones are searched on all sources`() {
        val later = meow.copy(pickedAtMillis = airOf(3))
        val at = airOf(3) + 2 * day
        val input = input(
            subject = subject(version = SubscribedVersion(auto = later), episodes = mapOf(id(1) to record(EpisodeState.WANT))),
            episodes = (1..3).map { episode(it, at) },
            looks = mapOf(look(1, null, at = at, version = later), look(2, null, at = at, version = later)),
        )
        val verdicts = judge(input, at)
        assertTrue(verdicts.none { it is Verdict.Late && it.episodeId in setOf(id(1), id(2)) })
        // J2.4 (7.1a): 要的第 1 集、开着下载自己要的第 2 集 (都早于这一路成了用的那一路) 在这一路上没有, 在所有来源里替你挑
        assertEquals(listOf(id(1), id(2)), verdicts.filterIsInstance<Verdict.SearchNeeded>().map { it.episodeId })
    }

    @Test
    fun `A49 J2_4 wanted episodes aired before the version are searched on all sources when the source of the version is disabled`() {
        val later = meow.copy(pickedAtMillis = airOf(3))
        val at = airOf(3) + 2 * day
        // 这一路的源关掉了: 问不了这一路, 没有回答; 要的第 1 集照旧在所有来源里替你挑
        val input = input(
            subject = subject(version = SubscribedVersion(auto = later), episodes = mapOf(id(1) to record(EpisodeState.WANT))),
            episodes = (1..3).map { episode(it, at) },
            sources = sources.filter { it.id != later.lineage.mediaSourceId },
        )
        val verdicts = judge(input, at)
        assertEquals(listOf(id(1), id(2)), verdicts.filterIsInstance<Verdict.SearchNeeded>().map { it.episodeId })
        assertTrue(verdicts.none { it is Verdict.Late && it.episodeId in setOf(id(1), id(2)) }, "以前播出的不算断更")
    }

    @Test
    fun `a version picked again on the same lineage keeps judging the episodes aired before and does not search them`() {
        // 第 1 集以前挑定喵萌; 第 2 集播出后打开下载 (J1.2, R9), 重挑挑回喵萌: 成了用的那一路的时刻照旧, 挑定的时刻是重挑那一刻.
        // 第 2 集没要 (在盯): 照这一路等, 过了预计更新时刻照 J4 判
        val switchedAt = airOf(2) + hour
        val repicked = meow.copy(chosenAtMillis = switchedAt + 1)
        val input = input(
            subject = subject(
                version = SubscribedVersion(auto = repicked),
                download = DownloadSwitch(on = true, onAtMillis = switchedAt),
                request = SelectionRequest(SubscriptionOrigin.User, switchedAt),
            ),
            episodes = (1..3).map { episode(it, late, tracked = it == 2) },
            looks = mapOf(look(2, null, at = airOf(2) + 2 * hour)),
        )
        val early = judge(input, airOf(2) + 2 * hour)
        assertTrue(early.none { it is Verdict.SearchNeeded }, "还没到预计更新时刻: 照这一路等, 不替你挑")
        assertTrue(early.any { it is Verdict.RequestHandled }, "R9 那一次已经重挑过了")
        assertNull(selectionWantOf(input, airOf(2) + 2 * hour))
        assertFalse(input.regroupPending)
        // 过了预计更新时刻照 J4 判断更
        val verdict = judgedAt(late, input.copy(looks = mapOf(look(2, null, at = late)))).single()
        assertEquals(id(2), verdict.episodeId)
    }

    @Test
    fun `an episode already late is not judged again`() {
        val troubled = episodeRecord(trouble = EpisodeTrouble(TroubleKind.LATE, late, lineageKey = meow.key))
        val input = input(subject = subject(episodes = mapOf(id(2) to troubled)), episodes = (1..3).map { episode(it, late) }, looks = mapOf(look(2, null, at = late)))
        assertNull(judgedAt(late, input).firstOrNull())
    }

    /** 第 2 集在 [late] 以前已判断更 (出厂等 1 天), 正在为它另找, 另找到了 x2 还没建 */
    private fun judgedLate(settings: SubscriptionSettings, download: DownloadSwitch = DownloadSwitch(on = true, onAtMillis = airOf(2) - hour), copies: List<SupervisedDownload> = emptyList()): RuleInput {
        val judged = airOf(2) + day
        val record = episodeRecord(
            media = TestPick("x2", "dmhy", judged + hour / 2, byUser = false),
            trouble = EpisodeTrouble(TroubleKind.LATE, judged, lineageKey = meow.key),
            search = EpisodeSearch(judged),
        )
        return input(
            subject = subject(download = download, episodes = mapOf(id(2) to record)),
            episodes = (1..3).map { episode(it, late) },
            looks = mapOf(look(2, null, at = late)),
            settings = settings,
            media = listOf(media("x2")),
            downloads = copies,
        )
    }

    private fun RuleInput.view2(at: Long = late) = episodeViews(at).single { it.episodeId == id(2) }

    @Test
    fun `A104 J4_8 a late episode no longer due after the wait is made longer hides its notice and stops its search`() {
        val longer = judgedLate(SubscriptionSettings(lateWait = LateWaits(btHours = 72)))
        val view = longer.view2()
        assertNull(view.shownTrouble)
        assertNull(view.search)
        assertNull(view.appPicked)
        assertNull(view.wantedMediaId)
        // 另找到了还没建的不建, 另找也不再查
        assertTrue(requestsOf(longer, late).submit.none { it.episodeId == id(2) })
        assertTrue(needsOf(longer, late).none { it.key is NeedKey.Search })
        val verdicts = judge(longer, late)
        assertTrue(verdicts.filterIsInstance<Verdict.Late>().none { it.episodeId == id(2) })
        assertTrue(verdicts.filterIsInstance<Verdict.SearchNeeded>().none { it.episodeId == id(2) })
        // 不下载的作品一样不显示
        assertNull(judgedLate(SubscriptionSettings(lateWait = LateWaits(btHours = 72)), download = DownloadSwitch()).view2().shownTrouble)
        // 已经照另找到的建了的那一份照旧下完
        val built = judgedLate(SubscriptionSettings(lateWait = LateWaits(btHours = 72)), copies = listOf(copy("c2", mediaId = "x2"))).view2()
        assertEquals("x2", built.wantedMediaId)
        // 到了新的预计更新时刻: 照旧显示、接着办
        val due = airOf(2) + 3 * day
        val again = longer.view2(due)
        assertEquals(TroubleKind.LATE, again.shownTrouble?.kind)
        assertEquals("x2", again.wantedMediaId)
    }

    @Test
    fun `A291 J5_2 changing to only notify stops the search and keeps the notice - changing back goes on`() {
        val notify = SubscriptionSettings(lateAction = LateAction.NOTIFY)
        val held = judgedLate(notify)
        val view = held.view2()
        assertEquals(TroubleKind.LATE, view.shownTrouble?.kind)
        assertNull(view.search)
        assertNull(view.wantedMediaId, "另找到了还没建的不建")
        assertTrue(requestsOf(held, late).submit.none { it.episodeId == id(2) })
        assertTrue(needsOf(held, late).none { it.key is NeedKey.Search })
        assertTrue(judge(held, late).filterIsInstance<Verdict.SearchNeeded>().none { it.episodeId == id(2) })
        // 接着顺着这一路看, 出了照常下
        assertTrue(view.watching)
        // 已经照另找到的建了的那一份照旧下完
        assertEquals("x2", judgedLate(notify, copies = listOf(copy("c2", mediaId = "x2"))).view2().wantedMediaId)
        // 改回换其他版本: 接着办
        assertEquals("x2", judgedLate(SubscriptionSettings()).view2().wantedMediaId)
    }

    @Test
    fun `J2_4 an episode you asked for is still searched with only notify set`() {
        val held = judgedLate(SubscriptionSettings(lateAction = LateAction.NOTIFY))
        val record = held.subject.episode(id(2)).copy(state = EpisodeState.WANT)
        val asked = held.copy(subject = held.subject.copy(episodes = held.subject.episodes + (id(2) to record))).view2()
        assertEquals("x2", asked.wantedMediaId)
        assertTrue(asked.search != null)
    }

    @Test
    fun `A105 J4_8 a late episode still past the longer wait keeps its notice and search`() {
        // 改成 25 小时: 预计更新时刻 = 播出 + 25 小时, 此刻 (播出 + 1 天 1 小时) 刚好到了
        val view = judgedLate(SubscriptionSettings(lateWait = LateWaits(btHours = 25))).view2()
        assertEquals(TroubleKind.LATE, view.shownTrouble?.kind)
        assertEquals("x2", view.wantedMediaId)
        assertEquals(airOf(2) + day, view.search?.sinceMillis)
    }
}
