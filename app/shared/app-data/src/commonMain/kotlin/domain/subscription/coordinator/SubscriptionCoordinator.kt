/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlin.concurrent.Volatile
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.servesWholeSubject
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.encodedKey
import me.him188.ani.app.domain.media.download.supervisor.CreateHolds
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.media.query.FailureKind
import me.him188.ani.app.domain.media.query.Query
import me.him188.ani.app.domain.media.query.QueryCenter
import me.him188.ani.app.domain.media.query.QueryHold
import me.him188.ani.app.domain.media.query.QueryResult
import me.him188.ani.app.domain.media.query.QueryState
import me.him188.ani.app.domain.media.query.QueryWhat
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.media.selection.LineagePick
import me.him188.ani.app.domain.media.selection.SelectionInput
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SelectionScope
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.mediasource.search.TitleForms
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.facts.SubscriptionFacts
import me.him188.ani.app.domain.subscription.rules.everyEpisodeOf
import me.him188.ani.app.domain.subscription.rules.PickAnswer
import me.him188.ani.app.domain.subscription.rules.RequestRef
import me.him188.ani.app.domain.subscription.rules.airedFeedSourcesOf
import me.him188.ani.app.domain.subscription.rules.airedFeedWaitsOf
import me.him188.ani.app.domain.subscription.rules.answeredOutside
import me.him188.ani.app.domain.subscription.rules.localSourceIds
import me.him188.ani.app.domain.subscription.rules.notAwaited
import me.him188.ani.app.domain.subscription.rules.notOthers
import me.him188.ani.app.domain.subscription.rules.withdrawnHits
import me.him188.ani.app.domain.subscription.toWant
import me.him188.ani.app.domain.subscription.rules.EpisodeEdit
import me.him188.ani.app.domain.subscription.rules.EpisodeView
import me.him188.ani.app.domain.subscription.rules.FeedMatch
import me.him188.ani.app.domain.subscription.rules.FeedWait
import me.him188.ani.app.domain.subscription.rules.LookAnswer
import me.him188.ani.app.domain.subscription.rules.LookOutcome
import me.him188.ani.app.domain.subscription.rules.Need
import me.him188.ani.app.domain.subscription.rules.NeedKey
import me.him188.ani.app.domain.subscription.rules.NeedWhat
import me.him188.ani.app.domain.subscription.rules.Replacing
import me.him188.ani.app.domain.subscription.rules.RouteEpisodes
import me.him188.ani.app.domain.subscription.rules.RouteSites
import me.him188.ani.app.domain.subscription.rules.RuleInput
import me.him188.ani.app.domain.subscription.rules.RuleTimes
import me.him188.ani.app.domain.subscription.rules.SameRelease
import me.him188.ani.app.domain.subscription.rules.ScheduledEpisode
import me.him188.ani.app.domain.subscription.rules.SearchAnswer
import me.him188.ani.app.domain.subscription.rules.SelectionBatchState
import me.him188.ani.app.domain.subscription.rules.SelectionQueue
import me.him188.ani.app.domain.subscription.rules.SelectionRun
import me.him188.ani.app.domain.subscription.rules.SelectionWant
import me.him188.ani.app.domain.subscription.rules.SubjectDebug
import me.him188.ani.app.domain.subscription.rules.SubjectMemory
import me.him188.ani.app.domain.subscription.rules.Verdict
import me.him188.ani.app.domain.subscription.rules.VersionsAnswer
import me.him188.ani.app.domain.subscription.rules.alignedBatches
import me.him188.ani.app.domain.subscription.rules.answeredForNow
import me.him188.ani.app.domain.subscription.rules.episodeViews
import me.him188.ani.app.domain.subscription.rules.DeadMedia
import me.him188.ani.app.domain.subscription.rules.excludedMediaOf
import me.him188.ani.app.domain.subscription.rules.excludingFinishedAlternatives
import me.him188.ani.app.domain.subscription.rules.feedWaitOf
import me.him188.ani.app.domain.subscription.rules.judge
import me.him188.ani.app.domain.subscription.rules.lateNotifyOnly
import me.him188.ani.app.domain.subscription.rules.latestAndPrevious
import me.him188.ani.app.domain.subscription.rules.listingDueOf
import me.him188.ani.app.domain.subscription.rules.lineKeyOf
import me.him188.ani.app.domain.subscription.rules.lookWhatOf
import me.him188.ani.app.domain.subscription.rules.needsOf
import me.him188.ani.app.domain.subscription.rules.nextWakeAt
import me.him188.ani.app.domain.subscription.rules.ofOneSource
import me.him188.ani.app.domain.subscription.rules.requestsOf
import me.him188.ani.app.domain.subscription.rules.scheduledEpisodesOf
import me.him188.ani.app.domain.subscription.rules.selectionSourcesOf
import me.him188.ani.app.domain.subscription.rules.selectionWantOf
import me.him188.ani.app.domain.subscription.rules.startOfDayMillis
import me.him188.ani.app.domain.subscription.rules.versionFeedSourcesOf
import me.him188.ani.app.domain.subscription.rules.versionWaitOf
import me.him188.ani.app.domain.subscription.rules.statusOf
import me.him188.ani.app.domain.subscription.rules.unansweredReason
import me.him188.ani.app.domain.subscription.rules.unlisted
import me.him188.ani.app.domain.subscription.rules.unlistedMissOf
import me.him188.ani.app.domain.subscription.rules.unlistedOf
import me.him188.ani.app.domain.subscription.rules.unlistedToldAtOf
import me.him188.ani.app.domain.subscription.rules.withoutCancelledReplacing
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SelectionBatch
import me.him188.ani.app.domain.subscription.schedule.SelectionItem
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.SelectionProgress
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.domain.subscription.schedule.SubscriptionDecision
import me.him188.ani.app.domain.subscription.schedule.SubscriptionDecisions
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.schedule.SubscriptionWakeup
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.schedule.versionPreferenceKindOf
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * 订阅的协调器: 单循环, 照记录与事实算规则 (`rules/`), 对齐想要的状态 ——
 * - 规则给的需要 ([needsOf]) 与在等的查询比: 新出现的起一个子协程向查询中心 [QueryCenter.answer], 不要了的取消 (查询中心没人等了就撤);
 *   答回来、别处交的同键查询到头了 (有了更新的结果) 都叫醒重算;
 * - 查回来的经选源服务认 (这一路上有没有、分成哪些版本、挑哪个), 交给规则判 ([judge]), 结论写回记录 (origin = Engine) 并记进决定日志 (带查询的键);
 * - 规则要的请求 ([requestsOf]) 交给下载监督 (`submit`), 不再要的撤回 (`withdraw`): 名额、设备挡、建、停、删都在下载那边;
 * - 选版本照先后 ([SelectionQueue]) 一次一部开始 (不另算数目: 请求的多少、快慢由查询中心管);
 * - 全站列表: 在等单集 BT 的源到点交 `Latest`, 标题对上了 ([FeedMatch]) 当事件, 当场顺着用的那一路去查;
 * - 从 bgm 取的都在循环外: 每天的刷新与对进度 ([syncCollections]), 新订上的作品第一次要联网补的 ([ready]); 办完叫醒, 不挡循环与给界面的进度.
 * 输入任何一样变了 (记录、看过的集、下载、查询到头、前后台、偏好) 就重算; 否则睡到规则给的下一个时刻 ([nextWakeAt]), 平台照它定闹钟.
 * 不判忙、不判额度、不管缓存、不合并请求: 查询中心挡着的就是挡着.
 *
 * 界面读 [status] 与 [selection]; 用户的操作 (产品设计 O1–O14) 经记录的命令记下, 这里照记录跟着办.
 */
class SubscriptionCoordinator internal constructor(
    private val records: CoordinatorRecords,
    private val facts: SubscriptionFacts,
    private val queries: QueryCenter,
    private val selector: SourceSelectionService,
    private val downloads: DownloadSupervisor,
    private val memory: CoordinatorMemory,
    /** 这一部选版本、顺着版本找时交给选源服务的那一套偏好 */
    private val preferences: suspend (subjectId: Int) -> SelectionPreferences,
    /** 这几部播到哪 (订阅的放送判法) */
    private val airing: suspend (subjectIds: Collection<Int>) -> Map<Int, AiringState>,
    /** 系列关系表上一部作品的首播日期 (见 [SubscriptionAiring.seriesAirDateOf]); 还没首播的订阅照它发现首播日期变了 */
    private val seriesAirDate: (subjectId: Int) -> PackedDate? = { null },
    /** E16 版本列表列着的里 (内存里那一份, 不联网) 那一路上看得出已经有的集 (见 VersionListing.routeEpisodes); 没列过为 null */
    private val routeListed: (subjectId: Int, versionKey: String) -> Set<EpisodeSort>? = { _, _ -> null },
    /** J4.1 版本列表列着的里 (内存里那一份, 不联网) 这一路 BT 在别的哪几个站上也有 (见 VersionListing.routeSites); 没列过为 null */
    private val routeSitesListed: (subjectId: Int, route: TorrentLineage) -> Set<String>? = { _, _ -> null },
    /** J5.2 版本列表列着的里 (内存里那一份, 不联网) 用的那一路 (版本的键) 以外出到这一集的版本 (见 VersionListing.otherVersionWith); 没有为 null */
    private val otherListed: (subjectId: Int, versionKey: String, sort: EpisodeSort) -> OtherVersion? = { _, _, _ -> null },
    /** 版本列表列完了一份 (见 VersionListing.listedChanges): 当场重算一轮, J5.2 照它写 */
    private val listingChanges: Flow<Unit> = emptyFlow(),
    /** 这个进程的用户档; R5a 只在打开下载的那个档里补定 (E14) */
    private val profileId: () -> Int = { UserProfiles.currentId },
    /** 这个用户档还在不在 (被删了的 R5a 照这个进程的档补定) */
    private val profileExists: (profileId: Int) -> Boolean = { UserProfiles.registry.find(it) != null },
    /** 两套版本偏好哪一套变了 */
    private val preferenceChanges: Flow<VersionPreferenceKind>,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    private val mutableStatus = MutableStateFlow(SubscriptionStatus())
    private val mutableSelection = MutableStateFlow(SelectionProgress())
    private val decisionLog = SubscriptionDecisions(clock)

    /** 整个订阅现在的样子 (每集阶段现算, 规则的 stageOf), 界面与通知读它 */
    val status: StateFlow<SubscriptionStatus> = mutableStatus.asStateFlow()

    /** 选版本的进度 (按部: 正在查的、排着的; 停着的原因读查询中心的挡) */
    val selection: StateFlow<SelectionProgress> = mutableSelection.asStateFlow()

    /** 最近的决定, 最近的在前; 每行带查询的键 */
    val decisions: StateFlow<List<SubscriptionDecision>> get() = decisionLog.decisions

    // ---------------------------------------------------------------- 只在内存里的

    private val lock = SynchronizedObject()

    /** J6.7 这一轮各条被拒线路上在试的那几集 (每一轮开头照下载那边现算, 见 [DeniedLines.tries]) */
    @Volatile
    private var lineTries: Map<String, Set<LineTry>> = emptyMap()
    private val recomputing = Mutex()
    private val wakes = Channel<Unit>(Channel.CONFLATED)

    /** 在等的查询 (按需要): 那个需要与交的查询、等它的子协程 */
    private class Asking(val need: Need, val job: Job)

    /** 到头了的查询 (按需要): 对哪一个需要、交的什么、到头的状态 */
    /** [asked] = 真去问了这个源 (这一集的查询资料读不出时为 false: 本机还没准备好, 不算这个源的事, J3a) */
    private class Settled(val need: Need, val query: Query, val state: QueryState, val asked: Boolean = true)

    private val asking = HashMap<NeedKey, Asking>()
    private val settled = SettledAnswers<NeedKey, Settled>()

    /** J3a 长期不通的站 ([SourceOutages]); [longDown] 是这一遍算的那几个 */
    private val outages = SourceOutages()

    @Volatile
    private var longDown: Set<String> = emptySet()
    private val trace = CoordinatorTrace()

    /** 认过的 (这一路上有没有、选版本的分组): 同一份结果、同一份不选的不重认; 每一遍算完只留这一遍用到的 */
    private val digests = HashMap<Any, Any?>()
    private val digestsUsed = HashSet<Any>()

    /** 手里有的资源 (建下载要它; 重启后照存着的结果认回来) */
    private val mediaById = HashMap<String, Media>()

    /** 全站列表里出现了的集 (作品 → 集 → 看到的时刻): 当场去查的触发. 「播出后」通知等的记在 [SubjectMemory.feedSeen] */
    private val feedHits = HashMap<Int, MutableMap<Int, Long>>()

    /** 各源的全站列表上次拉的时刻与隔多久再拉 */
    private val feedPolls = HashMap<String, Pair<Long, Duration>>()

    /** 控制台拨的 (作品 → 拨给规则的) */
    private val debug = HashMap<Int, SubjectDebug>()

    /** 两套偏好各在什么时候变了 */

    /** 选版本这一批 (按为什么): 有哪几部、挑完了哪几部 (通知「N 部已查到版本」照它) */
    private var batches = emptyMap<SelectionKind, SelectionBatchState>()

    /** 这个进程里从 bgm 对过进度的作品 (取不成的照本机的, 也算对过; 每天轮到的刷新刷成了也算) */
    private val progressSynced = HashSet<Int>()

    /** 可能发新剧集通知而这个进程里还没对过进度的作品 (每一遍算完给出, [syncCollections] 照它对) */
    private val progressWanted = MutableStateFlow<Set<Int>>(emptySet())

    /** 每一遍算完叫一声 [syncCollections], 带上此刻订阅着的作品 */
    private val collectionKicks = Channel<Set<Int>>(Channel.CONFLATED)

    /**
     * 要按「继续观看」的频率重读条目与分集的作品 (见 [episodeRefreshesDue]): 在播的、记着没有能查的集的 ([unlistedMissOf])、本地连条目都没有的;
     * 每一遍照此刻换, [syncCollections] 照它读 (经 [lock])
     */
    private var liveSubjects: Set<Int> = emptySet()

    /** 播完不久、每天重读一次的作品 (见 [finishedLately]); 同 [liveSubjects] 每一遍照此刻换 (经 [lock]) */
    private var finishedSubjects: Set<Int> = emptySet()

    /** 这个进程里上次重读各部条目与分集的时刻 (见 [episodeRefreshesDue]; 经 [lock]) */
    private val episodesRefreshedAt = HashMap<Int, Long>()

    /** 还没首播的订阅里首播日期变了、要重读一次的 (作品 → 表上的首播日期, 见 [premiereChangesOf]); 每一遍照此刻换 (经 [lock]) */
    private var premiereChanges: Map<Int, PackedDate> = emptyMap()

    /** 这个进程里照系列关系表重读过的首播日期 (作品 → 那一次表上的日期; 经 [lock]) */
    private val premiereChecked = HashMap<Int, PackedDate>()

    /** 这个进程里算过的作品 (只在循环里读写, 见 [ready]) */
    private val seen = HashSet<Int>()

    /** 新订上的作品第一次要联网补的: 办好了的、正在办的 (见 [ready]) */
    private val prepared = HashSet<Int>()
    private val preparing = HashSet<Int>()

    /** 这一轮各段花的时间 (段名 → 毫秒, 几遍累加; 只在循环里读写): 一轮太慢 ([SLOW_ROUND]) 时写进日志 */
    private val roundPhases = LinkedHashMap<String, Long>()

    /** 正在选版本的那一次什么时候到头 (没网的那段不算) */
    private val selectionClock = SelectionClock()

    private var foregroundAt = 0L

    /** 这个进程里协调器起来的时刻 (本地分集在这之后取过的算这个进程里对过进度) */
    private var startedAt = 0L
    private var wakeup: SubscriptionWakeup? = null
    private var plannedWake: Long? = null
    private var roundsRun = 0
    private var lastRoundAt: Long? = null
    private var lastSnapshot = CoordinatorSnapshot()

    // ---------------------------------------------------------------- 起停与叫醒

    /** 应用起来时调一次: 进应用算回一次前台 (在等的集都当场查一次) */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        foregroundAt = clock()
        startedAt = foregroundAt
        scope.launch { loop() }
        scope.launch { syncCollections() }
        scope.launch {
            merge(
                records.changes,
                // 起来时先按现有的作品盯看过的集 (变更流不重放), 之后照订阅的变化换
                records.changes.onStart { emit(Unit) }.map { records.snapshot().subjects.keys }.distinctUntilChanged()
                    .flatMapLatest { facts.watchedFlow(it).drop(1) }.map { },
                // 下载那边只在样子变了时叫醒 (多一份少一份、下完、出了问题、在不在、在删、归属、开始下到数据); 别的进度变化不算:
                // 规则不读进度, 卡住由下载监督按时间判成问题 (见 DownloadProblems); 开始下到数据那一下给「新集通知时间」的「开始下载时」(产品设计 11.1)
                downloads.downloads.map { list -> list?.map { it.wakeShape() } }.distinctUntilChanged().map { },
                downloads.deviceHold.map { },
                downloads.createHolds.map { },
                downloads.requests.map { },
                settled.flow.map { },
                queries.holds.changes,
                // 数据源启用、停用、增删 (J4.4 当场判、启用回来那句当场去掉) 与版本列表列完一份 (J5.2): 只重算, 查照各自的时刻
                facts.sourcesChanged,
                listingChanges,
                // 放送时刻改了 (改早了的不等照旧时刻定的那一次醒)
                facts.timesChanged,
            ).collect { wake() }
        }
        scope.launch {
            preferenceChanges.collect { kind ->
                // 变的那一刻存下 (这一轮读不出来的作品、进程结束都不丢), 各部在之后的一轮里补
                val at = clock()
                memory.update { it.copy(preferenceChanges = it.preferenceChanges + (kind to at)) }
                wake()
            }
        }
        scope.launch {
            facts.signedInToDrive.collect {
                val at = clock()
                memory.update { it.copy(driveSignedInAt = at) }
                logger.info { "Subscription coordinator: a cloud drive was signed in, checking what had no result once more" }
                wake()
            }
        }
    }

    private fun wake() {
        wakes.trySend(Unit)
    }

    /** 接上后台运行的叫醒 (平台提供时调一次): 照下次醒的时刻定闹钟, 闹钟到了马上重算 */
    fun attachWakeup(wakeup: SubscriptionWakeup) {
        this.wakeup = wakeup
        wake()
    }

    /** 回到前台 (从后台回来): 记下这一刻, 在等的集都当场查一次 */
    fun foregrounded() {
        foregroundAt = clock()
        wake()
    }

    /** 开着后台运行; 平台没提供叫醒时为 false */
    fun backgroundAllowed(): Boolean = wakeup?.allowed == true

    /** 开着后台运行而应用不在前台 */
    fun inBackground(): Boolean = wakeup?.let { it.allowed && !it.inForeground } == true

    /** 马上重算一遍, 不等下一次醒 */
    fun recomputeNow(@Suppress("UNUSED_PARAMETER") subjectId: Int? = null) = wake()

    // ---------------------------------------------------------------- 命令

    /** 用户按了订阅: 记录的命令已经记下按的时刻, 这里只叫醒 */
    fun userRequested(@Suppress("UNUSED_PARAMETER") subjectIds: Set<Int>) = wake()

    // ---------------------------------------------------------------- 循环

    private suspend fun loop() {
        while (true) {
            guardRound()
            val wakeAt = try {
                recomputing.withLock { recompute() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Subscription coordinator: recomputing failed" }
                clock() + MIN_SLEEP.inWholeMilliseconds
            }
            plannedWake = wakeAt
            trace.sleeping(wakeAt)
            sleep(wakeAt)
        }
    }

    /** 一轮算完之前先排保底的叫醒 ([SubscriptionWakeup.GUARD]), 盖掉上一个时刻; 算完由 [sleep] 换成真正的下一个时刻 */
    private fun guardRound() {
        wakeup?.takeIf { it.allowed }?.schedule(clock() + SubscriptionWakeup.GUARD.inWholeMilliseconds) { wake() }
    }

    /** 睡到 [wakeAt] 或有动静. 醒来时不撤闹钟, 由下一轮的 [guardRound] 换掉; 没有下一个时刻 (或关了后台运行) 才撤 */
    private suspend fun sleep(wakeAt: Long?) {
        val now = clock()
        val target = (wakeAt ?: (now + MAX_SLEEP.inWholeMilliseconds)).coerceIn(now + MIN_GAP.inWholeMilliseconds, now + MAX_SLEEP.inWholeMilliseconds)
        wakeup?.let { if (it.allowed && wakeAt != null) it.schedule(target) { wake() } else it.cancel() }
        select {
            wakes.onReceive { }
            onTimeout((target - now).milliseconds) { }
        }
    }

    /** 读记录与事实算一遍, 对齐; 照写回的再算, 直到不再有新的结论 (至多几遍). 返回下次醒的时刻 */
    private suspend fun recompute(): Long? {
        val background = wakeup?.takeIf { it.allowed }
        background?.holdAwake(ROUND_WAKE_LOCK)
        val roundStart = clock()
        var passes = 0
        roundPhases.clear()
        try {
            var wakeAt: Long? = null
            repeat(MAX_PASSES) {
                passes++
                val pass = pass()
                wakeAt = pass.wakeAt
                if (!pass.changed) return wakeAt
            }
            return wakeAt
        } finally {
            background?.releaseAwake()
            roundsRun++
            val endedAt = clock()
            lastRoundAt = endedAt
            val took = endedAt - roundStart
            if (took >= SLOW_ROUND.inWholeMilliseconds) {
                logger.info { "Subscription coordinator: a round took ${took}ms in $passes passes: " + roundPhases.entries.joinToString { "${it.key} ${it.value}ms" } }
            }
        }
    }

    /** 量这一段花的时间, 记进 [roundPhases] */
    private inline fun <T> phase(name: String, block: () -> T): T {
        val start = clock()
        try {
            return block()
        } finally {
            roundPhases[name] = (roundPhases[name] ?: 0) + (clock() - start)
        }
    }

    private class Pass(val changed: Boolean, val wakeAt: Long?)

    private suspend fun pass(): Pass {
        val now = clock()
        selectionClock.update(offline = queries.holds.holdOf(Urgency.Bulk, null) == QueryHold.Offline, now)
        val snapshot = records.snapshot()
        if (snapshot.readFailed) {
            // 订阅记录这会儿没读出来 (空的不是真没有): 什么都不做 —— 照它撤回就是把在下的都停了删了; 过一会儿再读
            logger.warn { "Subscription coordinator: the records did not read, doing nothing until they read again" }
            return Pass(changed = false, wakeAt = now + RECORDS_REREAD.inWholeMilliseconds)
        }
        if (snapshot.subjects.isEmpty()) {
            alignNeeds(emptyList())
            withdrawOrphans(snapshot)
            synchronized(lock) { batches = emptyMap() }
            mutableStatus.value = SubscriptionStatus(roundsRun = roundsRun, lastRoundAtMillis = lastRoundAt)
            mutableSelection.value = SelectionProgress()
            progressWanted.value = emptySet()
            lastSnapshot = CoordinatorSnapshot()
            return Pass(changed = false, wakeAt = null)
        }
        // E14 打开下载时已播出那一批没读出来的 (R5a): 再读一次, 读到了照打开下载那一刻定那一批记「要」, 照记下的重算 (下载列表还没读出来时先不读: 读的时候要等它).
        // 只在打开下载的那个用户档里定 (照它的进度; 那个档被删了照这个档), 只算打开那一刻以前播出的, 「下载已看剧集」照那一刻的
        var airedResolved = false
        phase("aired") {
            for ((subjectId, subject) in snapshot.subjects) {
                val switch = subject.download
                if (!switch.airedUnread || downloads.downloads.value == null || !ready(subjectId)) continue
                val by = switch.airedBy
                if (by != null && by.profileId != profileId() && profileExists(by.profileId)) continue
                val aired = facts.aired(subjectId)?.toWant(by?.includeWatched ?: snapshot.settings.downloadWatched, airedBefore = switch.onAtMillis) ?: continue
                records.airedRead(subjectId, aired)
                decisionLog.record(subjectId, "aired-read", "E14: the aired episodes to download are read now: ${aired.sorted()}")
                airedResolved = true
            }
        }
        if (airedResolved) return Pass(changed = true, wakeAt = null)
        // 等下载那边的请求读出来 (一个小文件): 不然在下的几集会被当成没有一份
        downloads.requests.filterNotNull().first()
        val (sources, disabledSources) = phase("sources") { facts.sources() to facts.disabledSources() }
        // J3a 长期不通的站: 照记的补上、写回, 定这一遍不等的那几个
        val failing = outages.merged(memory.state().failingSince)
        if (failing != memory.state().failingSince) memory.update { it.copy(failingSince = failing) }
        longDown = outages.longDown(now)
        val listed = downloads.downloads.value
        val all = listed.orEmpty()
        val hold = downloads.deviceHold.value ?: CreateHolds.shown(downloads.createHolds.value, now)?.hold
        // J4.7 判断更照这一路的源核各样挡 (展示的只是其中一个)
        val holds = CreateHolds.withDevice(downloads.createHolds.value, downloads.deviceHold.value, now)
        val requested = downloads.requests.value.orEmpty().groupBy { it.owner }
        // J6.7 被拒线路此刻有哪一集在试: 照下载那边此刻的请求现算 (这一轮都照它)
        lineTries = DeniedLines.tries(memory.state().deniedLines, downloads.requests.value.orEmpty(), listed, now)
        val airingOf = phase("airing") { airing(snapshot.subjects.keys) }

        // 记的跟着订阅走: 不订了的去掉, 取消再订的从头记; 取消了的集正在换的去掉 (O6)
        val stored = memory.update { state ->
            state.copy(
                subjects = snapshot.subjects.mapValues { (id, subject) ->
                    state.subjects[id]?.takeIf { it.subscribedAtMillis == subject.subscribedAtMillis }?.withoutCancelledReplacing(subject)
                        ?: SubjectMemory(subscribedAtMillis = subject.subscribedAtMillis)
                },
            )
        }

        // 各部的输入 (新订上的第一次要联网补的还没办好的这一遍不算, 见 [ready]); 本地连条目都没有的不算, 只看要不要记成没有能查的集
        val inputs = LinkedHashMap<Int, RuleInput>()
        val infos = HashMap<Int, SubjectCollectionInfo>()
        val unreadSubjects = ArrayList<Int>()
        var unreadToldAt: Long? = null
        phase("inputs") {
            for ((subjectId, subject) in snapshot.subjects) {
                if (!ready(subjectId)) continue
                val info = facts.collection(subjectId)
                if (info == null) {
                    unreadSubjects += subjectId
                    continue
                }
                infos[subjectId] = info
                val finished = airingOf[subjectId] == AiringState.FINISHED
                val episodes = scheduledEpisodesOf(
                    info,
                    sinceMillis = startOfDayMillis(subject.subscribedAtMillis, facts.timeZone()),
                    now = Instant.fromEpochMilliseconds(now),
                    hints = facts.timeHints(subjectId, info),
                    finished = finished,
                    // 「播出后」通知的不下载作品每集播出就提醒 (11.1a): 盯最近播出的那一批与下一批, 不论追没追平
                    everyEpisode = everyEpisodeOf(snapshot.settings, subject),
                )
                val unlisted = unlistedOf(info, episodes, facts.unread(subjectId))
                val owner = DownloadOwner.Subscription(subjectId, subject.subscribedAtMillis)
                val remembered = stored.subjects[subjectId] ?: SubjectMemory(subscribedAtMillis = subject.subscribedAtMillis)
                val base = RuleInput(
                    subject = subject,
                    settings = snapshot.settings,
                    airing = airingOf[subjectId] ?: AiringState.AIRING,
                    title = info.subjectInfo.displayName,
                    episodes = episodes,
                    unlisted = unlisted,
                    listingDueMillis = listingDueOf(info, unlisted, subject.subscribedAtMillis),
                    sources = sources,
                    disabledSources = disabledSources,
                    downloads = all.filter { it.subjectId == subjectId },
                    downloadsRead = listed != null,
                    deviceHold = hold,
                    holds = holds,
                    requests = requested[owner].orEmpty().associateBy { it.episodeId },
                    memory = remembered,
                    salt = stored.salt,
                    driveSignedInAtMillis = stored.driveSignedInAt,
                    debug = synchronized(lock) { debug[subjectId] } ?: SubjectDebug(),
                    foregroundAtMillis = foregroundAt,
                    // J4.2: 最近 1 小时里用的那一路所在的源以外的数据源答上来过 (本机的不算)
                    othersAnswered = facts.answeredSince(
                        now - RuleTimes.OTHERS_ANSWERED_WITHIN.inWholeMilliseconds,
                        notOthers(subject.version.inUse?.lineage?.mediaSourceId, sources),
                    ),
                    blockedLines = DeniedLines.blockedByEpisode(memory.state().deniedLines, lineTries, subjectId, episodes.map { it.episodeId }, now),
                )
                inputs[subjectId] = answersOf(base, now)
            }
        }

        // 在播的、记着没有能查的集的、本地连条目都没有的, 交给 syncCollections 照「继续观看」的频率重读; 还没首播的只在系列关系表上的首播日期变了时读一次
        @Suppress("DEPRECATION")
        val localPremieres = infos.filterKeys { airingOf[it] == AiringState.NOT_AIRED }.mapValues { (_, info) -> info.subjectInfo.airDate }
        val listedPremieres = localPremieres.keys.mapNotNull { id -> seriesAirDate(id)?.let { id to it } }.toMap()
        synchronized(lock) {
            premiereChanges = premiereChangesOf(localPremieres, listedPremieres, premiereChecked)
            liveSubjects = snapshot.subjects.filter { (id, subject) ->
                airingOf[id] == AiringState.AIRING || subject.version.unlisted || id in unreadSubjects
            }.keys
            finishedSubjects = inputs.filter { (id, input) -> id !in liveSubjects && airingOf[id] == AiringState.FINISHED && finishedLately(input.episodes, now) }.keys.toSet()
            episodesRefreshedAt.keys.retainAll(snapshot.subjects.keys)
        }

        inputs.putAll(applyPreferenceChanges(inputs))
        var changed = trackWanted(inputs, now)
        changed = phase("selection") { startSelection(inputs, stored, now) } || changed
        val finalInputs = if (changed) inputs.mapValues { (id, input) -> answersOf(input.copy(memory = memory.state().subjects[id] ?: input.memory), now) } else inputs
        synchronized(lock) {
            digests.keys.retainAll(digestsUsed)
            digestsUsed.clear()
        }
        // 选版本的进度这一遍就给 (开始查了的那一刻界面就有), 不等这一轮算定
        publishSelection(finalInputs, snapshot.subjects.keys, now)

        // 需要: 跟在等的对齐; 全站列表到点的拉
        phase("needs") {
            alignNeeds(finalInputs.values.flatMap { needsOf(it, now) })
            pollFeeds(finalInputs.values, infos, now)
        }

        // 结论
        phase("judge") {
            for (input in finalInputs.values) {
                val verdicts = judge(input, now)
                if (verdicts.isNotEmpty() && apply(input, verdicts, now)) changed = true
            }
            // 本地连条目都没有的: 读不到, 从订上的那一刻算 (见 listingDueOf); 到了告诉的时刻醒 (见 unlistedToldAtOf)
            for (subjectId in unreadSubjects) {
                val subject = snapshot.subjects.getValue(subjectId)
                // 「播出后」通知的不下载作品不选版本, 也就不记没有能查的集 (同 judge)
                if (everyEpisodeOf(snapshot.settings, subject)) continue
                val due = listingDueOf(null, MissReason.UNREAD, subject.subscribedAtMillis)
                val toasted = subject.request?.userAsked == true
                unlistedToldAtOf(due, subject.subscribedAtMillis, toasted)?.takeIf { it > now }?.let { unreadToldAt = minOf(unreadToldAt ?: it, it) }
                val miss = unlistedMissOf(subject.version, MissReason.UNREAD, due, subject.subscribedAtMillis, now, toasted) ?: continue
                records.versionMissed(subjectId, miss)
                decisionLog.record(subjectId, "unlisted", "no episodes to look for: nothing local about it" + if (miss.waiting) ", waiting" else "")
                changed = true
            }
        }
        if (changed) return Pass(changed = true, wakeAt = null)

        // 下载: 交给下载那边的请求对齐 (该交的交, 不再要的撤回)
        phase("downloads") { alignRequests(finalInputs, snapshot, now) }

        publish(finalInputs, stored, hold, snapshot.subjects.keys, snapshot.noticed, now)
        val wakeAt = listOfNotNull(
            finalInputs.values.mapNotNull { nextWakeAt(it, now) }.minOrNull(),
            nextSelectionAt(finalInputs, stored, now),
            finalInputs.values.mapNotNull { input -> input.memory.selection?.let { selectionClock.deadlineOf(it.startedAtMillis) } }.filter { it > now }.minOrNull(),
            nextFeedAt(now),
            unreadToldAt,
            synchronized(lock) { nextEpisodeRefreshAt(liveSubjects, episodesRefreshedAt, now) }?.takeIf { it > now },
            synchronized(lock) { nextEpisodeRefreshAt(finishedSubjects, episodesRefreshedAt, now, FINISHED_REFRESH_EVERY) }?.takeIf { it > now },
        ).minOrNull()
        lastSnapshot = lastSnapshot.copy(nextWakeAtMillis = wakeAt)
        return Pass(changed = false, wakeAt = wakeAt)
    }

    // ---------------------------------------------------------------- 输入里查回来的

    /** 把查回来的认好放进这一部的输入 */
    /**
     * 这一部的各个答案 (见 [withAnswers]). 算的时候出了错 (偏好写错、选源抛出): 只这一部这一轮不算 (不拿它的答案判), 别的作品与这一轮别的判断照常;
     * 正在选版本的照没答上来到头 ([VersionsAnswer.failed]: 放开名额, 隔 [SelectionQueue.RETRY] 再来), 不每一轮都卡在它上面
     */
    private suspend fun answersOf(input: RuleInput, now: Long): RuleInput = try {
        withAnswers(input, now)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn(e) { "Subscription coordinator: working out subject ${input.subjectId} failed, the other works go on" }
        val run = input.memory.selection
        input.copy(selection = run?.let { VersionsAnswer(it.fetchedAfter, emptyList(), null, it.sources.size, 0, 0, failed = "${e::class.simpleName}: ${e.message}") })
    }

    private suspend fun withAnswers(input: RuleInput, now: Long): RuleInput {
        val subjectId = input.subjectId
        val answers = settled.value.filterKeys { it.subjectId == subjectId }
        if (answers.isEmpty()) {
            // 这一轮没有查回来的 (这一路的源停用着、还没问): 断更的集照样看存着的、版本列表列着的别的版本 (J5.2, 不发请求)
            val views = input.episodeViews(now)
            return withMemory(input).copy(
                routeSeen = routeSeenOf(input, views, answers, null).keys,
                otherVersions = otherVersionsOf(input, views, answers, null),
            )
        }
        val prefs = preferences(subjectId)
        val views = input.episodeViews(now).associateBy { it.episodeId }

        val looks = HashMap<Int, LookAnswer>()
        for ((key, answer) in answers) {
            if (key !is NeedKey.Look) continue
            val view = views[key.episodeId] ?: continue
            // 认的是这一集此刻用的那一路, 只拿问这一路交回来的: 同一个源上换了版本, 查询照旧是同一个, 照样认;
            // 换到别的源、别的位置, 先前问那一路的答案不算 (问这一路的回来以前, 这一集还没有结果)
            val version = view.version ?: continue
            val lineage = version.lineage
            if (answer.need.sourceId != lineage.mediaSourceId || answer.need.what != lookWhatOf(lineage)) continue
            // 顺着这一路看有没有这一集 (能不能看、提醒): 不管这台设备上下不了的线路 (只在建下载时挡, J6.7)
            val outcome = lookOutcome(answer, lineage, input.excludedMediaOf(view), input.followsUnfiltered, prefs) ?: continue
            looks[key.episodeId] = LookAnswer(lineage.encodedKey(), answer.need.fetchedAfter, outcome)
            if (outcome is LookOutcome.Found) synchronized(lock) { mediaById[outcome.media.mediaId] = outcome.media }
        }
        // E17 跨集复核: 这一路照位置取回来的整部列表 (查完了、不是重搜的) 里没有别的集查到过的那一条 (撤了): 当成这一路查了说没有那一集
        for ((key, answer) in answers) {
            if (key !is NeedKey.Look) continue
            val version = views[key.episodeId]?.version ?: continue
            val lineage = version.lineage
            val what = answer.query.what as? QueryWhat.Location ?: continue
            if (answer.need.sourceId != lineage.mediaSourceId || answer.need.what != lookWhatOf(lineage) || !what.request.servesWholeSubject) continue
            val state = answer.state as? QueryState.Done ?: continue
            if ((state.result as? QueryResult.Found)?.relocated != false) continue
            val withdrawn = withdrawnHits(views.values, version.key, state.fetchedAt, looks.keys) { view ->
                lookOutcome(answer, lineage, input.excludedMediaOf(view), input.followsUnfiltered, prefs, view.episodeId)
            }
            for ((episodeId, outcome) in withdrawn) looks[episodeId] = LookAnswer(lineage.encodedKey(), answer.need.fetchedAfter, outcome)
        }
        // J4.1 平时问的那个站没答上来时问的这一路别的站: 照这一路在那个站上的样子认 (同一字幕组、同分辨率、同字幕语言)
        val elsewhere = HashMap<Int, HashMap<String, LookAnswer>>()
        for ((key, answer) in answers) {
            if (key !is NeedKey.LookElsewhere) continue
            val version = views[key.episodeId]?.version ?: continue
            val route = version.lineage as? TorrentLineage ?: continue
            val onSite = route.copy(mediaSourceId = key.sourceId)
            val outcome = lookOutcome(answer, onSite, input.excludedMediaOf(views.getValue(key.episodeId)), input.followsUnfiltered, prefs) ?: continue
            elsewhere.getOrPut(key.episodeId) { HashMap() }[key.sourceId] = LookAnswer(version.key, answer.need.fetchedAfter, outcome)
            if (outcome is LookOutcome.Found) synchronized(lock) { mediaById[outcome.media.mediaId] = outcome.media }
        }
        // R6.4 当前请求的那一条 (你挑的、替你挑的): 重启后照存着的结果认回来; 取回到头了的记下取回来没有 (7.1b, 没取成的规则隔一会儿再取)
        val picks = HashMap<Int, PickAnswer>()
        for ((key, answer) in answers) {
            if (key !is NeedKey.Picked) continue
            val view = views[key.episodeId] ?: continue
            val picked = view.userPicked ?: view.appPicked ?: continue
            val media = resultsOf(answer.state).firstOrNull { it.mediaId == picked.mediaId }
            media?.let { synchronized(lock) { mediaById[it.mediaId] = it } }
            // 这一集的查询资料读不出 (没问到站): 不算没取成 (J3a)
            if (answer.state.isSettled && answer.asked) picks[key.episodeId] = PickAnswer(answer.need.fetchedAfter, got = media != null)
        }

        val run = input.memory.selection
        val selectionAnswer = run?.let { selectionAnswerOf(input, it, answers, prefs, now) }
        // J3.2 查所有来源: 后台能查的各源都到头了才认 (同「自动选择」)
        val searchable = input.sources.filter { it.searchable }.mapTo(HashSet()) { it.id }
        val searches = HashMap<Int, SearchAnswer>()
        for ((episodeId, group) in answers.entries.filter { it.key is NeedKey.Search }.groupBy { (it.key as NeedKey.Search).episodeId }) {
            val view = views[episodeId] ?: continue
            // 这一集的查询资料读不出、没问到站的不算答了 (读得出了接着问, J3a)
            if (!group.filter { it.value.asked }.answersAll(searchable)) continue
            searches[episodeId] = pickedOnAllSources(input, view, group.map { it.value }, prefs, now) ?: continue
        }
        val others = otherVersionsOf(input, views.values, answers, prefs)
        val routeSeen = routeSeenOf(input, views.values, answers, prefs)
        return withMemory(input).copy(
            looks = looks, looksElsewhere = elsewhere, selection = selectionAnswer, searches = searches, picks = picks, otherVersions = others,
            routeSeen = routeSeen.keys, routePublished = routeSeen.filterValues { it > 0 },
        )
    }

    /**
     * J5.2 断更只通知的作品 ([lateNotifyOnly]) 断更的集: 顺着用的那一路查回来的结果里 (BT、网盘一次搜索本来就带回别的字幕组、文件夹, J1.6) 看得出别的版本已经有了的;
     * 这一次没答上来 (超时、打不开、还在问、这一轮没问) 的照这个查询存着的上一份结果看; 都看不出的照版本列表列着的 (这一路停用着没查过、
     * 在线源只带回同一个站的线路时也有) —— 都不发请求. [prefs] 没给时用到了再读.
     */
    private suspend fun otherVersionsOf(input: RuleInput, views: Collection<EpisodeView>, answers: Map<NeedKey, Settled>, prefs: SelectionPreferences?): Map<Int, OtherVersion> {
        if (!input.lateNotifyOnly) return emptyMap()
        val others = HashMap<Int, OtherVersion>()
        var read = prefs
        for (view in views) {
            if (view.shownTrouble?.kind != TroubleKind.LATE) continue
            val version = view.version ?: continue
            val answer = answers[NeedKey.Look(input.subjectId, view.episodeId)]
                ?.takeIf { it.state is QueryState.Done && it.need.sourceId == version.lineage.mediaSourceId }
                ?: storedLook(input, view, version)
            val other = answer?.let { otherVersionOf(input, view, it, read ?: preferences(input.subjectId).also { p -> read = p }) }
                ?: otherListed(input.subjectId, version.key, EpisodeSort(view.episode.sort))
            other?.let { others[view.episodeId] = it }
        }
        return others
    }

    /**
     * E16 (R10, J7.8 只用来算阶段): 手上的结果看得出用的那一路上已经有的已播出集, 不另发请求 —— 版本列表列着的 ([routeListed])、
     * 顺着这一路查回来的 (一次查询本来就带回这一路的各集)、挑版本那一轮查回来的 (挑定后那一轮还留着). BT 的这一路在别的站上的也看 (J4.1 那几个站):
     * 有的站一次搜索只给最近若干条, 较早的集只在别的站上看得到. 只算看不出来的:
     * 已播出、不下 (要下的照查到的写阶段)、没查到过、R10 还没记的. [prefs] 为 null 时不看查回来的.
     * 交出集 → 顺着这一路查回来的那一条在什么时候发布 (版本列表上、别的站上看出来的、没写发布时刻的为 0; 学这一路晚多久用, R8).
     */
    private suspend fun routeSeenOf(input: RuleInput, views: Collection<EpisodeView>, answers: Map<NeedKey, Settled>, prefs: SelectionPreferences?): Map<Int, Long> {
        val version = input.subject.version.inUse ?: return emptyMap()
        val known = input.memory.onRoute?.takeIf { it.key == version.key }?.episodes.orEmpty()
        val unknown = views.filter { it.episode.aired && !it.wanted && it.found == null && it.episodeId !in known }
        if (unknown.isEmpty()) return emptyMap()
        val seen = HashMap<Int, Long>()
        routeListed(input.subjectId, version.key)?.let { sorts -> unknown.filter { EpisodeSort(it.episode.sort) in sorts }.associateTo(seen) { it.episodeId to 0L } }
        if (prefs == null) return seen
        val lineage = version.lineage
        val sameRoute = answers.filter { (key, answer) ->
            answer.need.sourceId == lineage.mediaSourceId && (key is NeedKey.Select || key is NeedKey.Look && answer.need.what == lookWhatOf(lineage))
        }.values
        for (view in unknown) {
            val excluded = input.excludedMediaOf(view)
            val found = sameRoute.firstNotNullOfOrNull { lookOutcome(it, lineage, excluded, input.followsUnfiltered, prefs, view.episodeId) as? LookOutcome.Found }
            if (found != null) seen[view.episodeId] = found.media.publishedTime
        }
        if (lineage !is TorrentLineage || lineage.packMediaId != null) return seen
        for (site in input.memory.routeSites?.takeIf { it.key == version.key }?.sites.orEmpty()) {
            val onSite = lineage.copy(mediaSourceId = site)
            val fromSite = answers.filter { (key, answer) -> answer.need.sourceId == site && (key is NeedKey.Select || key is NeedKey.LookElsewhere) }.values
            for (view in unknown) {
                if (view.episodeId in seen) continue
                val excluded = input.excludedMediaOf(view)
                if (fromSite.any { lookOutcome(it, onSite, excluded, input.followsUnfiltered, prefs, view.episodeId) is LookOutcome.Found }) seen[view.episodeId] = 0L
            }
        }
        return seen
    }

    /** 这几个回答里 [sourceIds] 这几个源都有 (到头了才进回答; 按源认, 不按个数) */
    private fun List<Map.Entry<NeedKey, Settled>>.answersAll(sourceIds: Set<String>): Boolean =
        mapTo(HashSet()) { it.value.need.sourceId }.containsAll(sourceIds)

    /** 在全部源里为 [view] 那一集挑 (先顺着用的那一路, 没有就只照偏好挑, 不满足偏好的不挑; 不要失效的与同一个种子的); 读不出这一集为 null */
    private suspend fun pickedOnAllSources(input: RuleInput, view: EpisodeView, group: List<Settled>, prefs: SelectionPreferences, now: Long): SearchAnswer? {
        val episodeInput = facts.episode(input.subjectId, view.episodeId) ?: return null
        val results = group.flatMap { resultsOf(it.state) }
        val selection = SelectionInput(episodeInput.bundle, results, episodeInput.request)
        val excluded = input.excludedWithLines(view, memory.state().deniedLines, lineTries, now)
        val dead = SameRelease.excludedMedia(excluded, results)
        // 用的那一路照 J1.4 只核对作品、季、集 (不套偏好里的排除); 这一路没有再照偏好挑
        val pinned = view.version?.let { selector.pickOnPinned(selection, prefs.settings, it.lineage, dead) }
        val pick = pinned?.takeIf { it is LineagePick.NotReady || (it as LineagePick.Done).media != null } ?: run {
            val alternatives = input.excludingFinishedAlternatives(view, excluded)
            val skip = if (alternatives === excluded) dead else SameRelease.excludedMedia(alternatives, results)
            selector.pickPreferred(selection, prefs, skip)
        }
        // J3a 选源器还没准备好: 照一个外站都没答上来办 (不算查完没有、不消费查到的结果, 30 分钟后再来)
        if (pick is LineagePick.NotReady) return SearchAnswer(group.minOf { it.need.fetchedAfter }, null, 0)
        val media = (pick as LineagePick.Done).media
        media?.let { synchronized(lock) { mediaById[it.mediaId] = it } }
        // J3a 没挑到时外站都答了才算没有 (长期不通的站、没登录的网盘不等); 有外站查不成、没去问的照一个都没答上来办 (30 分钟后再来)
        val skipped = notAwaited(input.sources, longDown)
        val outside = group.filter { it.need.sourceId !in skipped }
        val allAnswered = outside.isNotEmpty() && outside.all { it.state is QueryState.Done }
        val answered = if (media == null && !allAnswered) 0 else answeredOutside(group.filter { it.state is QueryState.Done }.map { it.need.sourceId }, input.sources)
        return SearchAnswer(group.minOf { it.need.fetchedAfter }, media, answered, outsidePreference = pick.outsidePreference)
    }

    /** J6.7 应用挑的 [verdict] 那一条被视频服务器拒了 (地区不允许、拒绝访问): 它那条线路这台设备上再等一天 (在试的那一集这一回算试过了) */
    private suspend fun noteDeniedLines(input: RuleInput, verdicts: List<Verdict>, now: Long) {
        var lines = memory.state().deniedLines
        for (verdict in verdicts) {
            if (verdict !is Verdict.Failed || !verdict.dead || !DeniedLines.deniable(verdict.why)) continue
            val media = input.media[verdict.mediaId] ?: input.requests[verdict.episodeId]?.request?.media?.takeIf { it.mediaId == verdict.mediaId }
            val key = media?.let(::lineKeyOf) ?: continue
            lines = DeniedLines.denied(lines, key, verdict.why, now)
        }
        if (lines != memory.state().deniedLines) memory.update { it.copy(deniedLines = lines) }
    }

    /** J6.7 被拒线路上有一份下到了字节或下好了 (在试的那一份, 或你挑的): 这台设备上能下, 去掉 ([DeniedLines.working]) */
    private suspend fun clearWorkingLines() {
        val lines = memory.state().deniedLines
        val kept = DeniedLines.working(lines, downloads.requests.value.orEmpty(), downloads.downloads.value)
        if (kept != lines) memory.update { it.copy(deniedLines = DeniedLines.working(it.deniedLines, downloads.requests.value.orEmpty(), downloads.downloads.value)) }
    }

    /**
     * J5.2 顺着用的那一路查 [view] 那一集查回来的 ([answer]) 里, 别的版本有没有这一集 (同一份结果按线索分版本, 不联网): 有的话那一路 (照偏好排在最前的);
     * 没有、读不出为 null
     */
    /** J5.2 [view] 那一集顺着用的那一路 [version] 查的那个查询存着的上一份结果 (这一次没答上来、还在问时用; 不排队、不发请求); 没存着为 null */
    private suspend fun storedLook(input: RuleInput, view: EpisodeView, version: PickedVersion): Settled? {
        val lineage = version.lineage
        val need = Need(NeedKey.Look(input.subjectId, view.episodeId), lineage.mediaSourceId, lookWhatOf(lineage), view.episodeId, 0, Urgency.Periodic, "the stored look")
        val query = queryOf(need) ?: return null
        val state = queries.stored(query) ?: return null
        return Settled(need, query, state)
    }

    private suspend fun otherVersionOf(input: RuleInput, view: EpisodeView, answer: Settled, prefs: SelectionPreferences): OtherVersion? {
        val state = answer.state as? QueryState.Done ?: return null
        val current = view.version?.key ?: return null
        val key = DigestKey("others", answer.query.key.toString(), state.fetchedAt, DeadMedia.None, false, prefs, episodeId = view.episodeId, lineage = current)
        synchronized(lock) { digestsUsed += key; digests[key] }?.let { return it as OtherVersion }
        val episodeInput = facts.episode(input.subjectId, view.episodeId) ?: return null
        val selection = SelectionInput(episodeInput.bundle, resultsOf(state), episodeInput.request)
        val other = selector.versions(selection, prefs, purpose = "coordinator: another version with the episode").orEmpty()
            .firstOrNull { it.key != current }?.let { OtherVersion(it.lineage, it.name) }
        synchronized(lock) { digests[key] = other }
        return other
    }

    /** 内存里记的 (全站列表、资源、控制台拨的) 放进输入 */
    private suspend fun withMemory(input: RuleInput): RuleInput {
        val id = input.subjectId
        // J4.1 用的那一路 (BT) 在别的哪几个站上也有: 记着的没有这一路的 (你指定的、挑的时候只在一个站上看到的) 照版本列表列着的
        val inUse = input.subject.version.inUse
        val route = (inUse?.lineage as? TorrentLineage)?.takeIf { it.packMediaId == null && input.memory.routeSites?.key != inUse.key }
        val listedSites = route?.let { routeSitesListed(id, it) }?.takeIf { it.isNotEmpty() }?.let { RouteSites(inUse.key, it) }
        val media = synchronized(lock) { HashMap(mediaById) }
        // R6.4 记的那一条 (你挑的、替你挑的) 是哪一路的 (认得出才记; 同一条只认一次)
        val picked = HashMap<String, String>()
        for (record in input.subject.episodes.values) {
            val request = record.request ?: continue
            val mediaId = (request.pick ?: request.appPick)?.mediaId ?: continue
            val known = synchronized(lock) { if (mediaId in lineageKeys) lineageKeys[mediaId] else null }
            val key = known ?: media[mediaId]?.let { found -> selector.lineageKeyOf(found).also { synchronized(lock) { lineageKeys[mediaId] = it } } }
            key?.let { picked[mediaId] = it }
        }
        return synchronized(lock) {
            input.copy(
                feedHits = feedHits[id].orEmpty().toMap(),
                media = media,
                listedRouteSites = listedSites,
                pickedLineages = picked,
            )
        }
    }

    /** 认过的资源是哪一路的 (资源 → 线索的键, 认不出为 null); 同一条只认一次 */
    private val lineageKeys = HashMap<String, String?>()

    /**
     * 顺着一路看查回来的: 这一路上第 [episodeId] 集 (默认是查的那一集; 一次查询本来就带回这一路的各集, E16 照它看别的集)
     * (不要 [excluded] 里的, 与它们同一个种子的也不要); [unfiltered] = 顺着用的那一路 (指定的、自动挑定的), 作品、季、集照常核对、不套偏好里的排除 (见 [RuleInput.followsUnfiltered]、[SourceSelectionService.onPinned]); 没到头为 null
     */
    private suspend fun lookOutcome(
        answer: Settled,
        lineage: PlaybackLineage,
        excluded: DeadMedia,
        unfiltered: Boolean,
        prefs: SelectionPreferences,
        episodeId: Int = answer.need.episodeId,
    ): LookOutcome? = when (val state = answer.state) {
        is QueryState.Done -> {
            val key = DigestKey(
                "look", answer.query.key.toString(), state.fetchedAt, excluded, unfiltered, prefs,
                episodeId = episodeId, lineage = lineage.encodedKey(),
            )
            @Suppress("UNCHECKED_CAST")
            (synchronized(lock) { digestsUsed += key; digests[key] } as LookOutcome?) ?: run {
                val episodeInput = facts.episode(answer.need.key.subjectId, episodeId) ?: return null
                val results = resultsOf(state)
                val input = SelectionInput(episodeInput.bundle, results, episodeInput.request)
                val dead = SameRelease.excludedMedia(excluded, results)
                val pick = if (unfiltered) selector.pickOnPinned(input, prefs.settings, lineage, dead) else selector.pickOnLineage(input, prefs, lineage, dead)
                // J3a 选源器还没准备好: 不算这一路没有 (不记查完没有、不判断更、不去掉查到的), 不记下这次的结果, 准备好了再判
                val media = when (pick) {
                    LineagePick.NotReady -> return LookOutcome.Unanswered("the source selector is not ready", blocked = true)
                    is LineagePick.Done -> pick.media
                }
                val outcome = media?.let { LookOutcome.Found(it, state.fetchedAt) } ?: LookOutcome.NotFound(state.fetchedAt)
                synchronized(lock) { digests[key] = outcome }
                outcome
            }
        }

        // J3a 这一集的查询资料读不出: 没问到站, 不算这一路的事 (不判断更、不计取回失败), 读得出了接着问
        is QueryState.Failed -> LookOutcome.Unanswered(state.reason, blocked = !answer.asked)
        is QueryState.Cooling -> LookOutcome.Unanswered("the site is cooling down", state.untilMillis)
        QueryState.NeedsCaptcha -> LookOutcome.Unanswered("the site wants a captcha")
        is QueryState.NotAllowed -> LookOutcome.Unanswered(state.reason)
        // 网盘要登录: 被整机的事挡着 (J4.7); 这个站这一小时的次数用完: 没真问 (同冷却)
        is QueryState.Held -> when (val hold = state.hold) {
            is QueryHold.DriveLogin -> LookOutcome.Unanswered(state.unansweredReason().orEmpty(), blocked = true, hold = DeviceHold.DRIVE_LOGIN)
            is QueryHold.Budget -> LookOutcome.Unanswered(state.unansweredReason().orEmpty(), coolingUntil = hold.untilMillis)
            else -> null
        }
        else -> null
    }

    /**
     * 正在选的那一次: 各源都答过了或被它自己的挡拦着 (见 answeredForNow), 或超时了 (见 [SelectionClock]), 认成版本; 排在前面的类别先答完、其中挑得出的先定下
     * (见 [leadingAnswerOf]); 还没到头为 null
     */
    private suspend fun selectionAnswerOf(input: RuleInput, run: SelectionRun, answers: Map<NeedKey, Settled>, prefs: SelectionPreferences, now: Long): VersionsAnswer? {
        val mine = run.sources.mapNotNull { answers[NeedKey.Select(input.subjectId, it)]?.takeIf { a -> a.need.fetchedAfter == run.fetchedAfter } }
        val timedOut = selectionClock.timedOut(run.startedAtMillis, now)
        if (mine.size < run.sources.size && !timedOut) return leadingAnswerOf(input, run, mine, prefs)
        // J3a 外站都答了 (本机的不算; 查不成、冷却、额度用完的是没答上来): 挑不出来才算查完没有, 不然照没答上来办 (见 VersionsAnswer.complete)
        // 长期不通的站、没登录的网盘 (J3a) 不等: 其余外站都答了就算; 这一次选到一半有网盘登录上了 (没问到它) 不算都答了, 隔一会儿连它一起再选. J3.3 只等「数据源类型的先后」里那几类的源 (不限时等全部): 别的类别答不答都挑不出满足偏好的
        val skipped = notAwaited(input.sources, longDown)
        val order = prefs.settings.effectiveKindOrder
        val categoryOf = input.sources.associate { it.id to it.category }
        val awaited = run.sources.filter { it !in skipped && (order.isEmpty() || categoryOf[it]?.let { category -> category in order } ?: true) }
        val complete = input.driveSignedInAtMillis <= run.startedAtMillis && awaited.all { source -> mine.any { it.need.sourceId == source && it.state is QueryState.Done } }
        val answer = versionsAnswerOf(input, run.episodeId, mine, prefs, run.sources.size, run.fetchedAfter, behind = true)?.copy(complete = complete)
        // 过了时限还认不出 (要查的那一集读不出来): 照一个源都没答上来到头, 放开名额, 隔一会儿重新定查哪一集再来 (J3.3)
        return answer ?: if (timedOut) {
            VersionsAnswer(run.fetchedAfter, emptyList(), null, run.sources.size, 0, 0, failures = mapOf("episode ${run.episodeId}" to "not readable"), notReady = true)
        } else {
            null
        }
    }

    /**
     * 还有源没答上来时: 照这一套的「数据源类型的先后」一类一类看, 排在前面的那几类都答过了 (或这一轮答不了)、其中挑得出满足偏好的版本
     * (不是不选的), 照它们先定下, 不等后面的类别; 不然 null (接着等). 不限类别先后的照旧等全部源.
     */
    private suspend fun leadingAnswerOf(input: RuleInput, run: SelectionRun, mine: List<Settled>, prefs: SelectionPreferences): VersionsAnswer? {
        val order = prefs.settings.effectiveKindOrder
        if (order.isEmpty()) return null
        val categoryOf = input.sources.associate { it.id to it.category }
        val answered = mine.filter { it.state.answeredForNow }.associateBy { it.need.sourceId }
        val leading = ArrayList<Settled>()
        for (category in order) {
            val sources = run.sources.filter { categoryOf[it] == category }
            if (sources.any { it !in answered }) return null
            sources.mapTo(leading) { answered.getValue(it) }
            if (leading.none { it.state is QueryState.Done }) continue
            val answer = versionsAnswerOf(input, run.episodeId, leading.toList(), prefs, run.sources.size, run.fetchedAfter, behind = true) ?: return null
            if (answer.chosen == null) continue
            return answer
        }
        return null
    }

    /**
     * 一次对很多源的查询到头了: 分成版本、只按偏好挑一个; [asked] 问了几个源.
     * [behind] 时连载中的还没发这一集的版本 (上一集有) 也算 (同一份结果照上一集认, 不多发请求); 晚没晚交给挑定以后的断更判断.
     */
    private suspend fun versionsAnswerOf(
        input: RuleInput,
        episodeId: Int,
        answers: List<Settled>,
        prefs: SelectionPreferences,
        asked: Int = answers.size,
        fetchedAfter: Long = answers.minOfOrNull { it.need.fetchedAfter } ?: 0,
        behind: Boolean = false,
    ): VersionsAnswer? {
        if (answers.isEmpty() && asked > 0) return VersionsAnswer(fetchedAfter, emptyList(), null, asked, 0, 0)
        val done = answers.filter { it.state is QueryState.Done }
        // 一个源都没答上来: 不用读这一集、不用分版本 (要查的那一集读不出来时各源都记成没答上来, 照这样到头, 不卡住选版本)
        if (done.isEmpty()) {
            // 这一集的查询资料读不出、一个站都没问到 (J3a 没准备好): 不当查完, 照存着的重挑的也不当没存着
            val notReady = answers.none { it.asked }
            return VersionsAnswer(fetchedAfter, emptyList(), null, asked, 0, 0, failures = answers.associate { it.need.sourceId to reasonOf(it.state) }, notReady = notReady)
        }
        val previousEpisode = if (behind) input.latestAndPrevious(episodeId)?.second else null
        // 这部作品在看的那一路 (自己的播放线索): 一样好的里优先它; 线索换了要重认
        val followed = facts.playbackLineage(input.subjectId)
        val key = DigestKey(
            "versions:${followed?.encodedKey()}", answers.map { it.query.key.toString() to (it.state as? QueryState.Done)?.fetchedAt }.toString(), asked.toLong(), DeadMedia.None,
            previousEpisode != null, prefs, fetchedAfter, episodeId = episodeId,
        )
        synchronized(lock) { digestsUsed += key; digests[key] }?.let { return it as VersionsAnswer }
        val episodeInput = facts.episode(input.subjectId, episodeId) ?: return null
        val results = done.flatMap { resultsOf(it.state) }
        // J0 选整部: 完结照订阅自己的播出状态 (正片都播完)
        val selection = SelectionInput(episodeInput.bundle, results, episodeInput.request, SelectionScope.WholeSubject(input.airing == AiringState.FINISHED))
        val previousInput = previousEpisode?.let { facts.episode(input.subjectId, it.episodeId) }
        // J3a 要照上一集认版本而上一集的查询资料读不出: 不当查完没有 (不记、不存这一次), 照没答上来 30 分钟后再选
        if (previousEpisode != null && previousInput == null) {
            return VersionsAnswer(fetchedAfter, emptyList(), null, asked, 0, 0, failures = mapOf("episode ${previousEpisode.sort}" to "not readable"), notReady = true)
        }
        val previous = previousInput?.let { SelectionInput(it.bundle, results, it.request) }
        // J3a 选源那边还没准备好 (偏好、选源上下文还没读出来): 不当查完没有, 照没答上来 30 分钟后再选 (不记、不存这一次).
        // 分好的版本与版本列表共用 (同一份输入谁先分了另一边直接拿, 见 SourceSelectionService)
        val grouped = selector.versionsAndPreferred(selection, prefs, previous, purpose = "coordinator: choosing a version")
            ?: return VersionsAnswer(fetchedAfter, emptyList(), null, asked, 0, 0, failures = mapOf("selection" to "the selector is not ready"), notReady = true)
        val versions = grouped.versions
        val chosen = grouped.preferred
        val failures = answers.filter { it.state !is QueryState.Done }.associate { it.need.sourceId to reasonOf(it.state) }
        val answer = VersionsAnswer(
            fetchedAfter = fetchedAfter,
            versions = versions,
            chosen = chosen,
            asked = asked,
            answered = answeredOutside(done.map { it.need.sourceId }, input.sources),
            fetchedAt = done.minOfOrNull { (it.state as QueryState.Done).fetchedAt } ?: 0,
            failures = failures,
            followedKey = followed?.let { selector.versionOn(versions, it) }?.key,
        )
        synchronized(lock) { digests[key] = answer }
        return answer
    }

    /**
     * 认过的结果的键: 同一份结果 ([text] 与 [at])、同一集 ([episodeId])、同一路 ([lineage], 顺着一路看时)、同一份不选的、同一套偏好、
     * 同一个「要晚于」才是同一次认. 一部的各集共用整部的那一次查询, 结果一样, 认的集与那一路不同; 偏好变了的重挑照存着的结果答,
     * 结果与上一次一样, 偏好与「要晚于」不同: 都要重认.
     */
    private data class DigestKey(
        val kind: String,
        val text: String,
        val at: Long,
        val excluded: DeadMedia,
        val flag: Boolean,
        val preferences: SelectionPreferences,
        val fetchedAfter: Long = 0,
        val episodeId: Int = 0,
        val lineage: String? = null,
    )

    // ---------------------------------------------------------------- 记的

    /** 各集变成要看的时刻 (刚变成要看的当场查一次): 新出现的记下, 不要看了的去掉 */
    private suspend fun trackWanted(inputs: Map<Int, RuleInput>, now: Long): Boolean {
        val views = inputs.mapValues { (_, input) -> input.episodeViews(now) }
        val watching = views.mapValues { (_, list) -> list.filter { it.watching }.mapTo(HashSet()) { it.episodeId } }
        // 还要看的 (要下或在盯、没交付没跳过): 手上那一份在下 (暂时不顺着这一路看) 时照旧记着, 下不成以后接着看不算刚变成要看 (不为它当场再查)
        val stillWanted = views.mapValues { (_, list) ->
            list.filter { (it.wanted || it.episode.tracked) && it.record.state != EpisodeState.DELIVERED && it.record.state != EpisodeState.SKIP }
                .mapTo(HashSet()) { it.episodeId }
        }
        var changed = false
        memory.update { state ->
            state.copy(
                subjects = state.subjects.mapValues { (id, subject) ->
                    val now2 = watching[id] ?: return@mapValues subject
                    val kept = stillWanted[id].orEmpty()
                    val since = subject.wantedSince.filterKeys { it in now2 || it in kept } + (now2 - subject.wantedSince.keys).associateWith { now }
                    if (since != subject.wantedSince) {
                        changed = true
                        subject.copy(wantedSince = since)
                    } else {
                        subject
                    }
                },
            )
        }
        return changed
    }

    /** 想要选版本的照先后与总量开始一部 (一次一部); 开始了为 true */
    private suspend fun startSelection(inputs: Map<Int, RuleInput>, stored: CoordinatorMemoryState, now: Long): Boolean {
        val wants = wantsOf(inputs, now)
        // 想要的起点 (后台排队的先后) 与这一批的成员
        memory.update { state ->
            state.copy(
                subjects = state.subjects.mapValues { (id, subject) ->
                    val want = wants[id]
                    when {
                        want != null && subject.selectionWantedSince == 0L -> subject.copy(selectionWantedSince = now)
                        want == null && subject.selection == null && subject.selectionWantedSince != 0L -> subject.copy(selectionWantedSince = 0)
                        else -> subject
                    }
                },
            )
        }
        // 正在选的只算这一轮拿得到输入的; 拿不到输入 (条目读不出、换了用户档) 的那一部超时照样收回、单独往后推, 不堵别的
        val stale = SelectionRuns.stale(stored, inputs.keys, selectionClock, now)
        if (stale.isNotEmpty()) {
            memory.update { state ->
                state.copy(subjects = state.subjects.mapValues { (id, subject) -> if (id in stale) SelectionRuns.reclaimed(subject, now) else subject })
            }
            for (id in stale) decisionLog.record(id, "select", "the selection timed out without this show's details, trying again later")
        }
        // 后台那一次在选 (播放时被挡着也一样) 而有在这台电视上点的、导入的此刻能开始: 后台那一次让出名额、隔 30 分钟再来, 先办你要的
        val yielding = SelectionRuns.yielding(memory.state(), inputs.filterKeys { it !in stale }, wants.values, now)
        if (yielding.isNotEmpty()) {
            memory.update { state -> state.copy(subjects = state.subjects.mapValues { (id, subject) -> if (id in yielding) SelectionRuns.reclaimed(subject, now) else subject }) }
            for (id in yielding) decisionLog.record(id, "select", "the background selection gives way to one asked for on this TV, trying again later")
        }
        val current = memory.state()
        val queue = if (yielding.isEmpty()) wants else wantsOf(inputs.mapValues { (id, input) -> current.subjects[id]?.let { input.copy(memory = it) } ?: input }, now)
        val running = SelectionRuns.running(current, inputs.keys - stale)
        val next = SelectionQueue.next(queue.values, running, now) ?: return stale.isNotEmpty() || yielding.isNotEmpty()
        val input = inputs.getValue(next.subjectId)
        val run = SelectionRun(
            startedAtMillis = now,
            kind = next.kind,
            userAsked = next.userAsked,
            episodeId = next.episodeId,
            fetchedAfter = next.fetchedAfter,
            sources = selectionSourcesOf(input, next),
            regroup = next.regroup,
            requestedAtMillis = next.requestedAtMillis,
        )
        memory.update { state ->
            val subject = state.subjects[next.subjectId] ?: return@update state
            state.copy(subjects = state.subjects + (next.subjectId to subject.copy(selection = run)))
        }
        val who = if (next.userAsked) " (the user asked)" else ""
        decisionLog.record(next.subjectId, "select", "${next.kind.name.lowercase()}: ${next.reason}$who")
        return true
    }

    private fun wantsOf(inputs: Map<Int, RuleInput>, now: Long): Map<Int, SelectionWant> =
        inputs.mapNotNull { (id, input) -> selectionWantOf(input, now)?.let { id to it } }.toMap()

    /** 一部作品此刻照哪一套版本偏好 (R5 下载开着用下载那套, 没开用播放那套; 见 [versionPreferenceKindOf]) */
    private fun preferenceKindOf(input: RuleInput): VersionPreferenceKind = versionPreferenceKindOf(downloading = input.subject.download.on)

    /**
     * J1.3 偏好变了 (存着的 [CoordinatorMemoryState.preferenceChanges]): 落到这一轮读得出来、用那一套、还没补过这一次的作品上
     * ([SubjectMemory.preferenceSeenAt]), 记进各部的 [SubjectMemory.preferenceChangedAt] (存着, 重启后照旧重挑). 这一轮读不出来的下一轮再补.
     * 规则只让还没有版本的、「已查到版本」里还没看过的照它重挑 (见 [selectionWantOf]). 返回记上以后的输入.
     */
    private suspend fun applyPreferenceChanges(inputs: Map<Int, RuleInput>): Map<Int, RuleInput> {
        val changed = memory.state().preferenceChanges
        if (changed.isEmpty()) return inputs
        val marks = inputs.mapNotNull { (id, input) ->
            changed[preferenceKindOf(input)]?.takeIf { it > input.memory.preferenceSeenAt }?.let { id to it }
        }.toMap()
        if (marks.isEmpty()) return inputs
        fun SubjectMemory.marked(at: Long) = copy(preferenceChangedAt = maxOf(preferenceChangedAt, at), preferenceSeenAt = at)
        memory.update { state -> state.copy(subjects = state.subjects.mapValues { (id, subject) -> marks[id]?.let(subject::marked) ?: subject }) }
        return inputs.mapValues { (id, input) -> marks[id]?.let { at -> input.copy(memory = input.memory.marked(at)) } ?: input }
    }

    private fun nextSelectionAt(inputs: Map<Int, RuleInput>, stored: CoordinatorMemoryState, now: Long): Long? {
        if (SelectionRuns.running(stored, inputs.keys)) return null
        return SelectionQueue.nextStartAt(wantsOf(inputs, now).values, now)?.takeIf { it > now }
    }

    // ---------------------------------------------------------------- 需要与查询

    /** 规则给的需要与在等的对齐: 新出现的、变了的交 (先撤旧的), 不要了的撤 */
    private fun alignNeeds(needs: List<Need>) {
        val wanted = needs.associateBy { it.key }
        val stale = ArrayList<Job>()
        synchronized(lock) {
            for ((key, asked) in asking.entries.toList()) {
                if (wanted[key] != asked.need) {
                    stale += asked.job
                    asking.remove(key)
                    trace.withdrawn(key, changed = key in wanted)
                }
            }
            for ((key, need) in wanted) {
                if (key in asking) continue
                // 同一个需要已经到头了: 照到头的那一次 (时刻、档都没变) 不再交; 别处交的同键查询到头了由那个子协程照着收
                val done = settled.value[key]
                if (done != null && done.need == need && done.state.isSettled) {
                    asking[key] = Asking(need, watchLater(need, done.query, done.state))
                    continue
                }
                asking[key] = Asking(need, ask(need))
            }
        }
        stale.forEach { it.cancel() }
        settled.retain(wanted.keys)
    }

    /** 交一个需要, 等它到头; 之后别处交的同键查询到头了 (有了更新的结果) 照它更新 */
    private fun ask(need: Need): Job = scope.launch {
        // J3a 这一集的查询资料一时读不出 (本机还没准备好, 没问到站): 记成没问到 (选版本照旧当场到头、隔一会儿再来), 越隔越长地再读, 读得出了接着问
        var wait = NOT_READABLE_RETRY_FIRST
        var query = queryOf(need)
        while (query == null) {
            record(need, null, QueryState.Failed("episode ${need.episodeId} is not readable", FailureKind.Error))
            delay(wait)
            wait = minOf(wait * 2, SelectionQueue.RETRY)
            query = queryOf(need)
        }
        trace.asked(need, query)
        if (need.storedOnly) {
            // 重挑版本 (J1.2 / J1.3): 只照存着的答, 没存着的当这个源没答上来, 不联网
            record(need, query, queries.stored(query) ?: QueryState.NotAllowed("nothing stored to pick again from"))
            return@launch
        }
        // 先交 (交的那一刻状态就有了), 再看它被不被这个源自己的挡拦着
        val answer = async(start = CoroutineStart.UNDISPATCHED) {
            try {
                queries.answer(query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                QueryState.Failed(e.message ?: e::class.simpleName.orEmpty(), FailureKind.Error)
            }
        }
        // 网盘要登录、这个站这一小时的次数用完: 可能很久不放开, 先记成这一刻的样子 (规则当这个源这一轮没答上来), 接着等它真到头
        val held = launch {
            queries.stateOf(query.key)?.first { it is QueryState.Held && it.hold.ofOneSource }?.let { record(need, query, it) }
        }
        val state = answer.await()
        held.cancel()
        record(need, query, state)
        followLater(need, query, state)
    }

    private fun watchLater(need: Need, query: Query, state: QueryState): Job = scope.launch { followLater(need, query, state) }

    private suspend fun followLater(need: Need, query: Query, state: QueryState) {
        var last = (state as? QueryState.Done)?.fetchedAt ?: 0L
        queries.stateOf(query.key)?.collect { current ->
            if (current is QueryState.Done && current.fetchedAt > last) {
                last = current.fetchedAt
                record(need, query, current)
            }
        }
    }

    private fun record(need: Need, query: Query?, state: QueryState) {
        trace.answered(need, state)
        // 真问了这个源的才算它通不通 (要查的那一集读不出、只照存着的答的不算)
        if (query != null && !need.storedOnly) outages.observed(need.sourceId, state, clock())
        settled.put(need.key, Settled(need, query ?: placeholderQuery(need), state, asked = query != null))
    }

    private fun placeholderQuery(need: Need) = Query(need.sourceId, QueryWhat.Latest, need.fetchedAfter, need.urgency)

    private suspend fun queryOf(need: Need): Query? {
        val input = facts.episode(need.key.subjectId, need.episodeId) ?: return null
        val what = when (val what = need.what) {
            is NeedWhat.Location -> QueryWhat.Location(what.lineage, input.request)
            NeedWhat.Search -> QueryWhat.Search(input.request)
        }
        return Query(need.sourceId, what, need.fetchedAfter, need.urgency)
    }

    // ---------------------------------------------------------------- 全站列表

    /**
     * 在等单集 BT 的源到点拉一次全站列表 (查询中心的 `Latest`), 标题对上了的集记下 (当事件, 当场顺着用的那一路去查; 还没有版本的当场再选一次).
     * 「播出后」通知在等的集 ([airedFeedWaitsOf]) 在每个有列表的 BT 源上等, 在此刻列表上的全部标题里找 (开始等以前就出现了的也算),
     * 对上了的记下那一条的发布时刻 ([SubjectMemory.feedSeen], 存着)
     */
    private fun pollFeeds(inputs: Collection<RuleInput>, infos: Map<Int, SubjectCollectionInfo>, now: Long) {
        val waits = ArrayList<FeedWait>()
        val airedWaits = ArrayList<FeedWait>()
        val unversioned = ArrayList<(String) -> FeedWait>()
        for (input in inputs) {
            val info = infos[input.subjectId] ?: continue
            val keywords = info.subjectInfo.allNames.map(TitleForms::compact).filter { it.length >= 2 }
            fun sortsOf(episode: ScheduledEpisode) =
                listOfNotNull(EpisodeSort(episode.sort), info.episodes.firstOrNull { it.episodeInfo.episodeId == episode.episodeId }?.episodeInfo?.ep)
            for (view in input.episodeViews(now)) feedWaitOf(input, view, keywords, sortsOf(view.episode))?.let(waits::add)
            versionWaitOf(input, now)?.let { episode ->
                unversioned += { source -> FeedWait(input.subjectId, episode.episodeId, source, keywords, sortsOf(episode)) }
            }
            val aired = airedFeedWaitsOf(input, now)
            if (aired.isNotEmpty()) {
                for (source in airedFeedSourcesOf(input.sources)) {
                    aired.mapTo(airedWaits) { FeedWait(input.subjectId, it.episodeId, source, keywords, sortsOf(it), sinceMillis = it.releaseMillis) }
                }
            }
        }
        if (unversioned.isNotEmpty()) {
            val polled = waits.mapTo(HashSet()) { it.sourceId }
            for (source in versionFeedSourcesOf(inputs.first().sources, polled)) unversioned.mapTo(waits) { it(source) }
        }
        val airedBySource = airedWaits.groupBy { it.sourceId }
        for (sourceId in (waits.map { it.sourceId } + airedBySource.keys).distinct()) {
            val entries = waits.filter { it.sourceId == sourceId }
            val airedEntries = airedBySource[sourceId].orEmpty()
            val due = synchronized(lock) {
                val last = feedPolls[sourceId]
                if (last != null && now - last.first < last.second.inWholeMilliseconds) return@synchronized false
                feedPolls[sourceId] = now to FeedMatch.FAILED_RETRY
                true
            }
            if (!due) continue
            scope.launch {
                val state = try {
                    queries.answer(Query(sourceId, QueryWhat.Latest, now, Urgency.Periodic))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    QueryState.Failed(e.message.orEmpty(), FailureKind.Error)
                }
                val feed = (state as? QueryState.Done)?.result as? QueryResult.Feed ?: return@launch
                val hits = FeedMatch.hits(feed.newTitles, entries).keys
                val aired = FeedMatch.hits(feed.titles, airedEntries)
                val seenAt = clock()
                synchronized(lock) {
                    feedPolls[sourceId] = now to FeedMatch.intervalOf(feed.coverage)
                    for ((subjectId, episodeId) in hits) feedHits.getOrPut(subjectId) { HashMap() }[episodeId] = seenAt
                }
                if (aired.isNotEmpty()) recordFeedSeen(aired.mapValues { (_, published) -> minOf(published ?: seenAt, seenAt) })
                if (hits.isNotEmpty() || aired.isNotEmpty()) {
                    logger.info { "Subscription coordinator: the site-wide feed of $sourceId mentions ${hits + aired.keys}" }
                    wake()
                }
            }
        }
    }

    /** 记下「播出后」通知等到的各集 (作品, 集) 在列表里那一条的发布时刻 */
    private suspend fun recordFeedSeen(seen: Map<Pair<Int, Int>, Long>) {
        val bySubject = seen.entries.groupBy({ it.key.first }) { it.key.second to it.value }
        memory.update { state ->
            state.copy(subjects = state.subjects.mapValues { (id, subject) -> bySubject[id]?.let { subject.withFeedSeen(it.toMap()) } ?: subject })
        }
    }

    private fun nextFeedAt(now: Long): Long? = synchronized(lock) {
        feedPolls.values.map { it.first + it.second.inWholeMilliseconds }.filter { it > now }.minOrNull()
    }

    // ---------------------------------------------------------------- 结论

    /** 写回结论 (每集记录经 [CoordinatorRecords.episodesEdited] 在写锁里照那一刻的记录改); 写了什么为 true */
    private suspend fun apply(input: RuleInput, verdicts: List<Verdict>, now: Long): Boolean {
        val subjectId = input.subjectId
        var changed = false
        val edits = LinkedHashMap<Int, MutableList<EpisodeEdit>>()
        fun edit(episodeId: Int, vararg episodeEdits: EpisodeEdit) {
            edits.getOrPut(episodeId) { ArrayList() } += episodeEdits
        }
        fun updateMemory(transform: (SubjectMemory) -> SubjectMemory) {
            changed = true
            pendingMemory += transform
        }
        pendingMemory.clear()
        noteDeniedLines(input, verdicts, now)
        // 7.1b 规则定下时各集的当前请求: 改当前请求的只改那一个 (你在这期间开了新请求的不改)
        val refs = input.episodeViews(now).associate { it.episodeId to it.ref }
        fun ref(episodeId: Int): RequestRef = refs[episodeId] ?: RequestRef(0, input.subject.version.inUse?.pickedAtMillis ?: 0)
        for (verdict in verdicts) {
            verdict.action?.let { decisionLog.record(subjectId, it, "${verdict.row}: ${verdict.reason}", queryKeyOf(input, verdict)) }
            when (verdict) {
                is Verdict.Found -> {
                    edit(verdict.episodeId, EpisodeEdit.Found(ref(verdict.episodeId), verdict.found, verdict.settled))
                    synchronized(lock) { mediaById[verdict.media.mediaId] = verdict.media }
                    verdict.lagSampleMillis?.let { records.lagLearned(subjectId, verdict.found.lineageKey, it) }
                    updateMemory { it.copy(lastMiss = it.lastMiss - verdict.episodeId, replacing = it.replacing - verdict.episodeId) }
                }

                is Verdict.FoundSettled -> {
                    edit(verdict.episodeId, EpisodeEdit.Found(ref(verdict.episodeId), verdict.found, settled = true))
                    updateMemory { it.copy(lastMiss = it.lastMiss - verdict.episodeId, replacing = it.replacing - verdict.episodeId) }
                }

                is Verdict.Missed -> updateMemory { it.copy(lastMiss = it.lastMiss + (verdict.episodeId to verdict.miss)) }

                is Verdict.Late -> {
                    edit(verdict.episodeId, EpisodeEdit.Late(ref(verdict.episodeId), verdict.lineageKey, verdict.atMillis, verdict.unreachable, verdict.over))
                    // J5.1 自动下载的只为这一集另找
                    if (verdict.search) edit(verdict.episodeId, EpisodeEdit.SearchStarted(ref(verdict.episodeId), now))
                }

                is Verdict.Picked -> {
                    input.memory.selection?.let { keepQuerying(subjectId, it) }
                    records.versionPicked(subjectId, verdict.version)
                    verdict.requestedAtMillis?.let { records.requestHandled(subjectId, it) }
                    selectionDone(subjectId, input)
                    val routeSites = verdict.otherSites.takeIf { it.isNotEmpty() }?.let { RouteSites(verdict.version.key, it) }
                    updateMemory { it.copy(selection = null, selectionRetryAt = 0, selectionWantedSince = 0, routeSites = routeSites) }
                }

                is Verdict.Missing -> {
                    records.versionMissed(subjectId, verdict.miss, verdict.dropAuto)
                    verdict.requestedAtMillis?.let { records.requestHandled(subjectId, it) }
                    selectionDone(subjectId, input)
                    updateMemory { it.copy(selection = null, selectionRetryAt = 0, selectionWantedSince = 0) }
                }

                is Verdict.Unlisted -> {
                    records.versionMissed(subjectId, verdict.miss)
                    changed = true
                }

                is Verdict.SelectionUnanswered -> updateMemory {
                    it.copy(selection = null, selectionRetryAt = verdict.retryAtMillis, selectionRetryFor = it.selection?.requestedAtMillis ?: 0)
                }

                is Verdict.RegroupUnstored -> {
                    selectionDone(subjectId, input)
                    val requested = verdict.requestedAtMillis
                    updateMemory {
                        it.copy(
                            selection = null, selectionRetryAt = 0, selectionWantedSince = 0,
                            // 这一次以后又变的留着, 照它再重挑
                            preferenceChangedAt = it.preferenceChangedAt.takeIf { at -> at > verdict.startedAtMillis } ?: 0,
                            // J1.2 你要的那一次: 改成联网查 (R9 留着, 查完才清)
                            regroupUnstoredFor = requested ?: it.regroupUnstoredFor,
                        )
                    }
                }

                is Verdict.Delivered -> {
                    edit(verdict.episodeId, EpisodeEdit.Delivered(ref(verdict.episodeId), verdict.from))
                    updateMemory { it.copy(replacing = it.replacing - verdict.episodeId) }
                }

                is Verdict.CopyGone -> {
                    edit(verdict.episodeId, EpisodeEdit.CopyGone(ref(verdict.episodeId)))
                    updateMemory { it.copy(replacing = it.replacing - verdict.episodeId) }
                }

                is Verdict.Failed -> {
                    edit(
                        verdict.episodeId,
                        EpisodeEdit.Failed(
                            ref(verdict.episodeId),
                            verdict.mediaId, verdict.why, now, dead = verdict.dead, remind = verdict.remind, stalledAfterHours = verdict.stalledAfterHours,
                            hash = verdict.hash,
                        ),
                    )
                    if (verdict.searchAgain) edit(verdict.episodeId, EpisodeEdit.SearchStarted(ref(verdict.episodeId), now))
                    // J6.5 替你挑的在所有来源里再挑 (searchAgain), 挑不到才提醒; J6.1 的在同一路上换
                    if (verdict.replacing) updateMemory {
                        val replacing = Replacing(
                            now, verdict.mediaId, verdict.why, verdict.stalledAfterHours, pickedForYou = verdict.searchAgain,
                            key = input.subject.version.inUse?.key, requestId = ref(verdict.episodeId).id, chosenAt = ref(verdict.episodeId).chosenAt,
                        )
                        it.copy(replacing = it.replacing + (verdict.episodeId to replacing))
                    }
                }

                is Verdict.Resumed -> edit(verdict.episodeId, EpisodeEdit.Resolved(ref(verdict.episodeId), TroubleKind.FAILED))

                is Verdict.Exhausted -> {
                    val replacing = verdict.replacing
                    edit(
                        verdict.episodeId,
                        EpisodeEdit.Failed(
                            ref(verdict.episodeId), replacing.mediaId, replacing.why, now, dead = false, remind = true, stalledAfterHours = replacing.stalledAfterHours,
                        ),
                    )
                    if (verdict.search) edit(verdict.episodeId, EpisodeEdit.SearchStarted(ref(verdict.episodeId), now))
                    updateMemory { it.copy(replacing = it.replacing - verdict.episodeId) }
                }

                is Verdict.SearchNeeded -> edit(verdict.episodeId, EpisodeEdit.SearchStarted(ref(verdict.episodeId), now, verdict.deniedPick))

                is Verdict.Unfound -> edit(verdict.episodeId, EpisodeEdit.Unfound(ref(verdict.episodeId), verdict.mediaId))

                is Verdict.Searched -> when {
                    verdict.media != null -> {
                        synchronized(lock) { mediaById[verdict.media.mediaId] = verdict.media }
                        edit(verdict.episodeId, EpisodeEdit.SearchFound(ref(verdict.episodeId), EpisodeMedia(verdict.media.mediaId, verdict.media.mediaSourceId, now)))
                        updateMemory { it.copy(replacing = it.replacing - verdict.episodeId) }
                    }

                    verdict.answered == 0 -> edit(verdict.episodeId, EpisodeEdit.SearchRetry(ref(verdict.episodeId), now + SelectionQueue.RETRY.inWholeMilliseconds))
                    else -> edit(verdict.episodeId, EpisodeEdit.SearchLooked(ref(verdict.episodeId), now, verdict.outsidePreference))
                }

                is Verdict.RefetchFailed -> edit(verdict.episodeId, EpisodeEdit.RefetchFailed(ref(verdict.episodeId), verdict.retryAtMillis))

                is Verdict.RequestHandled -> {
                    records.requestHandled(subjectId, verdict.requestedAtMillis)
                    changed = true
                }

                // R10: 同一路的并进去, 换了一路的换掉
                is Verdict.RouteSitesListed -> updateMemory { it.copy(routeSites = verdict.sites) }

                is Verdict.RouteSeen -> {
                    for (sample in verdict.lagSamples) records.lagLearned(subjectId, verdict.key, sample)
                    updateMemory { memory ->
                        val known = memory.onRoute?.takeIf { it.key == verdict.key }?.episodes.orEmpty()
                        memory.copy(onRoute = RouteEpisodes(verdict.key, known + verdict.episodes))
                    }
                }
            }
        }
        if (edits.isNotEmpty()) {
            records.episodesEdited(subjectId, input.subject.subscribedAtMillis, edits)
            changed = true
        }
        if (pendingMemory.isNotEmpty()) {
            val transforms = pendingMemory.toList()
            memory.update { state ->
                val subject = state.subjects[subjectId] ?: return@update state
                state.copy(subjects = state.subjects + (subjectId to transforms.fold(subject) { acc, t -> t(acc) }))
            }
        }
        return changed
    }

    private val pendingMemory = ArrayList<(SubjectMemory) -> SubjectMemory>()

    private fun selectionDone(subjectId: Int, input: RuleInput) {
        val kind = input.memory.selection?.kind ?: return
        synchronized(lock) {
            val batch = batches[kind] ?: SelectionBatchState()
            batches = batches + (kind to batch.copy(members = batch.members + subjectId, done = batch.done + subjectId))
        }
    }

    /** 结论是照哪一次查询定的 (决定日志对得上查询日志) */
    private fun queryKeyOf(input: RuleInput, verdict: Verdict): String? {
        val key: NeedKey = when (verdict) {
            is Verdict.Found -> NeedKey.Look(input.subjectId, verdict.episodeId)
            is Verdict.FoundSettled -> NeedKey.Look(input.subjectId, verdict.episodeId)
            is Verdict.Late -> NeedKey.Look(input.subjectId, verdict.episodeId)
            is Verdict.Exhausted -> NeedKey.Look(input.subjectId, verdict.episodeId)
            is Verdict.SearchNeeded -> NeedKey.Look(input.subjectId, verdict.episodeId)
            else -> return null
        }
        return settled.value[key]?.query?.key?.toString()
    }

    // ---------------------------------------------------------------- 下载

    /**
     * 各部此刻的请求交给下载那边 ([requestsOf]): 交的照交 (一样的下载那边照旧), 不再要的那几集撤回; 不再订着的撤回 ([withdrawOrphans]).
     * 名额、设备挡、建、停、删都在下载那边.
     */
    private suspend fun alignRequests(inputs: Map<Int, RuleInput>, snapshot: RecordSnapshot, now: Long) {
        // J6.7 这一轮交给哪一集去试的被拒线路 (同一条线路这一轮只放一集; 下一轮它已经在下载那边的请求里, 照 lineTries 算)
        val opened = HashMap<String, LineTry>()
        for (input in inputs.values) {
            val planned = requestsOf(input, now)
            for (want in planned.submit) {
                val before = input.requests[want.episodeId]
                val same = before != null && before.request == want.request
                // 交过的同一条照旧 (那一份没了的不重交: 这一集照 E9 记跳过). 你又挑了它的是新请求 (编号变了, 7.1b), 下载那边照新的一回
                if (same) continue
                // J6.7 应用挑的在这台设备上下不了的线路上: 到了再试时刻的, 交的这一集去试 (同一条线路一次只放一集), 别的不交
                if (!want.request.picked && !lineOpenFor(LineTry(input.subjectId, want.episodeId), want.request.media, opened, now)) continue
                decisionLog.record(input.subjectId, "download", want.reason)
                downloads.submit(want.request)
            }
            if (planned.withdraw.isNotEmpty()) {
                decisionLog.record(input.subjectId, "withdraw", "episodes ${planned.withdraw.sorted()} are not wanted now")
                downloads.withdraw(input.owner, planned.withdraw)
            }
        }
        withdrawOrphans(snapshot)
        clearWorkingLines()
    }

    /**
     * J6.7 交 [episode] 那一集要下 [media] 时它那条线路放不放: 没被拒过的放; 还没到再试时刻的不放 (规则那边本来就不挑它);
     * 到了再试时刻的: 此刻在试的 ([lineTries]) 与这一轮已经放过的 ([opened]) 是这一集的放, 是别的集的不放; 都没有的交给这一集 (记进 [opened])
     */
    private suspend fun lineOpenFor(episode: LineTry, media: Media, opened: MutableMap<String, LineTry>, now: Long): Boolean {
        val key = lineKeyOf(media) ?: return true
        val line = memory.state().deniedLines[key] ?: return true
        if (line.retryAtMillis > now) return false
        val trying = lineTries[key].orEmpty() + listOfNotNull(opened[key])
        if (trying.isNotEmpty()) return episode in trying
        opened[key] = episode
        return true
    }

    /**
     * 选版本先定下了 (排在后面的类别还在查, 见 [leadingAnswerOf]): 那几个源的查询改成交了不等 (查询中心的 submit), 照样查完、存下
     * (版本列表之后照存着的出), 不随这一次选版本撤掉.
     */
    private suspend fun keepQuerying(subjectId: Int, run: SelectionRun) {
        for (source in run.sources) {
            val key = NeedKey.Select(subjectId, source)
            if (settled.value[key]?.state?.isSettled == true) continue
            val need = synchronized(lock) { asking[key]?.need } ?: continue
            queryOf(need)?.let { queries.submit(it) }
        }
    }

    /**
     * 记录里写明不订了的那几次订阅的请求撤回: 取消了的 ([RecordSnapshot.ended]; 一部都不订了也是)、取消再订的上一次 (订上时刻对不上).
     * 没下完的由下载那边停下删掉, 下好的留着. 记录里没提到的作品不撤 (记录丢了: 内容坏了读不懂 —— 那几部照旧下完、下好的留着).
     */
    private suspend fun withdrawOrphans(snapshot: RecordSnapshot) {
        downloads.withdrawOwnersExcept { owner ->
            val subject = snapshot.subjects[owner.subjectId]
            if (subject == null) owner.subjectId !in snapshot.ended
            else subject.subscribedAtMillis == owner.subscribedAtMillis
        }
    }

    // ---------------------------------------------------------------- 给界面的

    /**
     * 选版本的进度 ([selection]): 每一遍开始了该开始的选版本之后就给, 不等这一轮算定 —— 开始查的那一刻动作面板就有那一条.
     * 这一批有哪几部照此刻想要的、正在查的对齐: 选完的那一部在应用它的结论时已经记进 done ([selectionDone]), 这时还在查的照样算在里面.
     */
    private fun publishSelection(inputs: Map<Int, RuleInput>, subscribed: Set<Int>, now: Long) {
        val wants = wantsOf(inputs, now)
        val running = inputs.mapNotNull { (id, input) -> input.memory.selection?.let { id to it.kind } }.toMap()
        val aligned = synchronized(lock) { alignedBatches(batches, wants.values, running, subscribed).also { batches = it } }
        val bulkHold = queries.holds.holdOf(Urgency.Bulk, null)
        val current = inputs.values.mapNotNull { input ->
            val run = input.memory.selection ?: return@mapNotNull null
            val checked = run.sources.count { settled.value[NeedKey.Select(input.subjectId, it)]?.need?.fetchedAfter == run.fetchedAfter }
            SelectionItem(input.subjectId, input.title, run.kind, run.userAsked, checked, run.sources.size, run.startedAtMillis)
        }
        val queued = SelectionQueue.ordered(wants.values, now).map { SelectionItem(it.subjectId, it.title, it.kind, it.userAsked, retryAtMillis = it.retryAtMillis) }
        mutableSelection.value = SelectionProgress(
            current = current,
            queued = queued,
            nextStartAtMillis = SelectionQueue.nextStartAt(wants.values, now)?.takeIf { it > now },
            pausedBy = bulkHold?.takeIf { current.isNotEmpty() || queued.isNotEmpty() },
            batches = aligned.mapValues { (_, batch) -> SelectionBatch(batch.members.size, batch.done.size) },
            atMillis = now,
            looked = inputs.keys,
        )
    }

    /** 一轮算定了 (没有再写回的) 才给的: 各部的状态 ([status])、控制台看的; 叫一声循环外从 bgm 取的 ([syncCollections]) */
    private fun publish(inputs: Map<Int, RuleInput>, stored: CoordinatorMemoryState, hold: DeviceHold?, subscribed: Set<Int>, noticed: Set<Int>, now: Long) {
        val wants = wantsOf(inputs, now)
        val synced = synchronized(lock) { progressSynced.toSet() }
        val subjects = HashMap<Int, SubjectStatus>()
        for ((id, input) in inputs) {
            val lookHold = queries.holds.holdOf(Urgency.Periodic, null)?.let { LookHold.Busy(it.toString()) }
            subjects[id] = statusOf(input, now, lookHold).copy(progressSynced = id in synced)
        }
        // 可能发新剧集通知的、可能发已完结通知的 (没追平也算, 11.2), 与当前用户档还留着新剧集通知的 (完结了的也算, 11.1): 这个进程里还没对过进度的对一次
        progressWanted.value = (inputs.filter { (_, input) -> mayNotifyNewEpisodes(input, now) || mayNotifyFinished(input, now) }.keys + noticed.filter { it in subscribed }) - synced
        // E11 数据源都连不上: 有要查的 (在问的, 与没答上来、隔一会儿再查的: 选版本、所有来源里另找), 而这个进程起来以后一小时里没有一个外站答上来过
        // (从那一刻起算; J3a 本机缓存、设备上的文件夹的答复不算)
        val retrying = wants.values.any { it.retryAtMillis > now } ||
            inputs.values.any { input -> input.subject.episodes.values.any { (it.request?.search?.retryAtMillis ?: 0L) > now } }
        val looking = retrying || synchronized(lock) { asking.isNotEmpty() }
        val window = RuleTimes.OTHERS_ANSWERED_WITHIN.inWholeMilliseconds
        unreachableSince = when {
            !looking || facts.answeredSince(maxOf(now - window, startedAt), localSourceIds(inputs.values.firstOrNull()?.sources.orEmpty())) -> 0
            unreachableSince == 0L -> maxOf(now - window, startedAt)
            else -> unreachableSince
        }
        val unreachable = unreachableSince
        val holdSince = when {
            downloads.deviceHold.value != null -> heldSince ?: now.also { heldSince = it }
            CreateHolds.shown(downloads.createHolds.value, now) != null -> CreateHolds.shown(downloads.createHolds.value, now)?.sinceMillis
            else -> null.also { heldSince = null }
        }
        mutableStatus.value = SubscriptionStatus(
            subjects = subjects,
            deviceHold = hold,
            deviceHoldSinceMillis = holdSince ?: 0,
            nextWakeMillis = plannedWake,
            roundsRun = roundsRun,
            lastRoundAtMillis = lastRoundAt,
            unreachableSinceMillis = unreachable,
        )
        trace.published(subjects)
        lastSnapshot = CoordinatorSnapshot(
            nextWakeAtMillis = plannedWake,
            needs = synchronized(lock) { asking.values.map { it.need } },
            downloads = inputs.values.flatMap { input -> requestsOf(input, now).submit.map { w -> "${input.subjectId}/${w.episodeId}: ${w.request.media.mediaId}" } },
            memory = stored.subjects,
        )
        collectionKicks.trySend(subscribed)
    }

    private var heldSince: Long? = null

    /** E11 数据源都连不上从哪一刻起 (只在内存里; 答上来了为 0) */
    private var unreachableSince = 0L

    // ---------------------------------------------------------------- 循环外从 bgm 取的

    /**
     * [subjectId] 这一遍算不算: 这个进程第一轮里订阅着的、算过的都算; 之后新订上的先在循环外办第一次要联网补的 ([prepare]), 办好之前不算它 ——
     * 一部的联网不挡别的作品、不挡给界面的进度. 没算过的作品还没有在问的查询与查回来的, 这一遍不算它不撤掉什么. 只在循环里调.
     */
    private fun ready(subjectId: Int): Boolean {
        if (subjectId in seen || roundsRun == 0) {
            seen += subjectId
            return true
        }
        synchronized(lock) {
            if (subjectId in prepared) {
                seen += subjectId
                return true
            }
            if (!preparing.add(subjectId)) return false
        }
        scope.launch { prepare(subjectId) }
        return false
    }

    /**
     * 新订上的 [subjectId] 第一次要联网补的 (本地没有分集时补取、播出时刻、配信比首播早多久; 见 [SubscriptionFacts.collection] /
     * [SubscriptionFacts.timeHints], 各自在这个进程里只办一次), 办完 (取不成的照本地的) 叫醒循环.
     */
    private suspend fun prepare(subjectId: Int) {
        try {
            facts.collection(subjectId)?.let { facts.timeHints(subjectId, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Subscription coordinator: preparing subject $subjectId failed, going by the local one" }
        }
        synchronized(lock) {
            preparing -= subjectId
            prepared += subjectId
        }
        wake()
    }

    /** [subjectId] 是新订上的、第一次要联网补的还在办 ([prepare]) */
    private fun isPreparing(subjectId: Int): Boolean = synchronized(lock) { isPreparingLocked(subjectId) }

    /** 同 [isPreparing], 已经拿着 [lock] 时用 */
    private fun isPreparingLocked(subjectId: Int): Boolean = subjectId in preparing

    /**
     * 重读条目与分集、对进度, 挨个办 (同一部不会两处同时取; 新订上的还在补的 ([isPreparing]) 先不办, 补好了本地就够新), 每一遍算定了叫一声
     * ([collectionKicks]), 办了的办完一批叫醒循环 (状态与通知照新的):
     * - 在播的、没有能查的集的 ([liveSubjects]) 照「继续观看」的频率重读 (这个进程里一次、之后每小时, 见 [episodeRefreshesDue]), 本地够新的不刷
     *   或只刷条目 (见 [episodeRefreshOf]); 播完不久的每天一次 ([finishedSubjects]); 还没首播的、早已完结的不读. 可能发新剧集通知的排在前面. 刷成了的、本地分集在这个进程里取过的都算对过进度;
     * - 对进度: 可能发新剧集通知 (见 [mayNotifyNewEpisodes])、可能发已完结通知 (见 [mayNotifyFinished])、当前用户档还留着新剧集通知 (完结了的也算)
     *   而这个进程里还没对过的那几部 ([progressWanted]) 从 bgm 只取一次分集与看过进度,
     *   取不成的照本机的; 本地分集在这个进程里已经有人取过的 ([progressFetchedSince]) 不再发请求. 每对完 [PROGRESS_SYNC_AT_ONCE] 部叫醒一次循环.
     */
    private suspend fun syncCollections() {
        while (true) {
            val subscribed = collectionKicks.receive()
            var refreshed = false
            val wanted = progressWanted.value
            val now = clock()
            // 还没首播的: 系列关系表上的首播日期变了, 读一次 (重读的时候又算了一轮的, 那一轮还把它列着: 照读过的去掉)
            val premieres = synchronized(lock) {
                premiereChanges.filter { (id, date) -> id in subscribed && premiereChecked[id] != date && !isPreparingLocked(id) }
            }
            for ((id, date) in premieres) {
                val read = facts.refreshCollection(id)
                synchronized(lock) { premiereChecked[id] = date }
                decisionLog.record(id, "premiere", "the series table says it premieres on $date, re-read" + if (read) "" else " failed")
                refreshed = true
            }
            val (due, daily) = synchronized(lock) {
                val daily = finishedSubjects.intersect(subscribed)
                val due = episodeRefreshesDue(liveSubjects.intersect(subscribed), episodesRefreshedAt, now) +
                    episodeRefreshesDue(daily, episodesRefreshedAt, now, FINISHED_REFRESH_EVERY)
                due to daily
            }
            for (id in due.filter { !isPreparing(it) }.sortedBy { it !in wanted }) {
                val fetchedAt = facts.fetchedAt(id)
                val at = clock()
                val refresh = episodeRefreshOf(fetchedAt, at, if (id in daily) FINISHED_REFRESH_EVERY else EPISODE_REFRESH_EVERY)
                // 本地分集够新、这次不读的: 下一次从本地分集取的那一刻算 (重启后第一遍也是), 不从现在算
                val readAt = episodesReadAtOf(refresh, fetchedAt, at)
                val fresh = when (refresh) {
                    EpisodeRefresh.NONE -> false
                    EpisodeRefresh.SUBJECT -> {
                        facts.refreshSubject(id)
                        false
                    }
                    EpisodeRefresh.ALL -> facts.refreshCollection(id)
                }
                synchronized(lock) { episodesRefreshedAt[id] = readAt }
                if (fresh || progressFetchedSince(fetchedAt, startedAt)) synchronized(lock) { progressSynced += id }
                refreshed = true
            }
            if (refreshed) wake()
            var synced = 0
            for (id in progressWanted.value.sorted()) {
                if (synchronized(lock) { id in progressSynced } || isPreparing(id)) continue
                val result = when {
                    progressFetchedSince(facts.fetchedAt(id), startedAt) -> "was fetched in this process already (continue watching, details or playback), no request"
                    facts.refreshProgress(id) -> "is synced from bangumi"
                    else -> "could not be synced, going by the local one"
                }
                decisionLog.record(id, "progress", "the watched progress $result")
                synchronized(lock) { progressSynced += id }
                if (++synced % PROGRESS_SYNC_AT_ONCE == 0) wake()
            }
            if (synced % PROGRESS_SYNC_AT_ONCE != 0) wake()
        }
    }

    // ---------------------------------------------------------------- 控制台

    /** 控制台: 此刻的需要、要下的、协调器记的、下次醒的时刻 */
    suspend fun snapshot(): CoordinatorSnapshot = lastSnapshot

    /**
     * 调试: 把第 [episodeId] 集在用的那一路上当场算成断更 (只拨给规则的时刻, 放在内存里), 下一次重算就为这一集另找.
     * 不行的 (没订、没有版本、没播出、不下也不盯、订阅已经建了那一份) 返回原因, 行为 null.
     */
    suspend fun debugMarkLate(subjectId: Int, episodeId: Int): String? {
        val subject = records.snapshot().subjects[subjectId] ?: return "not subscribed"
        subject.version.inUse ?: return "no version in use"
        val info = facts.collection(subjectId) ?: return "the subject is not loaded"
        val now = clock()
        val episodes = scheduledEpisodesOf(info, startOfDayMillis(subject.subscribedAtMillis, facts.timeZone()), Instant.fromEpochMilliseconds(now))
        val episode = episodes.firstOrNull { it.episodeId == episodeId } ?: return "not a main episode"
        if (!episode.aired) return "not aired yet"
        val owner = DownloadOwner.Subscription(subjectId, subject.subscribedAtMillis)
        if (downloads.downloads.value.orEmpty().any { it.owner == owner && it.episodeId == episodeId && it.presence != Presence.GONE }) {
            return "the subscription already made its download"
        }
        synchronized(lock) {
            val current = debug[subjectId] ?: SubjectDebug()
            debug[subjectId] = current.copy(lateNow = current.lateNow + (episodeId to now))
        }
        // 记成断更的那一条由规则记 (带着是哪一路)
        wake()
        return null
    }

    /** 调试: 第 [episodeId] 集各个需要在查询中心存着的结果不要了 (下一次真查); 没有为 false */
    suspend fun debugForgetQueries(subjectId: Int, episodeId: Int): Boolean {
        val keys = synchronized(lock) {
            settled.value.filter { (key, _) ->
                key.subjectId == subjectId && when (key) {
                    is NeedKey.Look -> key.episodeId == episodeId
                    is NeedKey.LookElsewhere -> key.episodeId == episodeId
                    is NeedKey.Picked -> key.episodeId == episodeId
                    is NeedKey.Search -> key.episodeId == episodeId
                    is NeedKey.Select -> false
                }
            }
        }
        if (keys.isEmpty()) return false
        for ((_, answer) in keys) queries.forget(answer.query.key)
        settled.remove(keys.keys)
        synchronized(lock) { keys.keys.forEach { key -> asking.remove(key)?.job?.cancel() } }
        wake()
        return true
    }

    /** 调试: 协调器记的全清 (错峰的数留着), 内存里的也清; 每轮测试从干净状态开始 */
    suspend fun debugReset() {
        memory.update { CoordinatorMemoryState(salt = it.salt) }
        synchronized(lock) {
            asking.values.forEach { it.job.cancel() }
            asking.clear()
            digests.clear()
            digestsUsed.clear()
            mediaById.clear()
            lineageKeys.clear()
            feedHits.clear()
            feedPolls.clear()
            debug.clear()
            batches = emptyMap()
        }
        settled.clear()
        decisionLog.clear()
        wake()
    }

    private companion object {
        private val logger = logger<SubscriptionCoordinator>()

        /** 至少隔这么久重算一次; 有动静马上算 */
        private val MIN_GAP = 1.seconds

        /** 这一集的查询资料读不出时第一次隔多久再读 (之后每次翻倍, 至多 [SelectionQueue.RETRY]) */
        private val NOT_READABLE_RETRY_FIRST = 1.minutes

        /** 没有要做的事时至多睡这么久 */
        private val MAX_SLEEP = 15.minutes
        private val MIN_SLEEP = 1.minutes

        /** 一轮至多算几遍 (写回的结论再算一遍) */
        private const val MAX_PASSES = 5

        /** 一轮算了这么久以上, 日志写各段花了多久 */
        private val SLOW_ROUND = 3.seconds

        /** 后台运行时一轮持锁至多这么久 */
        private val ROUND_WAKE_LOCK = 10.minutes

        /** 订阅记录没读出来 (IO 错) 时隔多久再来 */
        private val RECORDS_REREAD = 1.minutes

        /** 对进度一次至多几部 */
        private const val PROGRESS_SYNC_AT_ONCE = 3
    }
}

/** 查询到头的结果里交出的资源 */
private fun resultsOf(state: QueryState): List<Media> = when (state) {
    is QueryState.Done -> (state.result as? QueryResult.Found)?.media.orEmpty()
    is QueryState.Running -> state.results
    else -> emptyList()
}

private fun reasonOf(state: QueryState): String = state.unansweredReason().orEmpty()

/**
 * [SubscriptionCoordinator.snapshot] 的结果 (控制台看): 下次醒的时刻、在等的需要、要下的、协调器为各部记的.
 */
data class CoordinatorSnapshot(
    val nextWakeAtMillis: Long? = null,
    val needs: List<Need> = emptyList(),
    val downloads: List<String> = emptyList(),
    val memory: Map<Int, SubjectMemory> = emptyMap(),
)

/** 一份下载叫醒协调器的样子: 进度只分下到数据没有 (协调器照它判下载那边变没变; 下到数据以后进度再变不重算) */
private fun SupervisedDownload.wakeShape(): SupervisedDownload = copy(progress = if (progress > 0f) 1f else 0f)
