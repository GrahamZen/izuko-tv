/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.repository.player.LeadingTrailingSyncGate
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.app.domain.tvremote.sync.TV_SYNC_ITEMS_PATH
import me.him188.ani.app.domain.tvremote.sync.TvSyncConflict
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.tvremote.sync.TvSyncItemsRequest
import me.him188.ani.app.domain.tvremote.sync.TvSyncItemsResponse
import me.him188.ani.app.domain.tvremote.sync.TvSyncSide
import me.him188.ani.app.domain.tvremote.sync.syncWith
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** 这台设备上订着、开着自动下载的那几部 (电视回来的那份用: 记在 [TvSyncPeer.downloading], 在手机上取消它们时写清楚电视上会怎样) */
internal fun SyncedSubscriptions.downloadingSubjects(): Set<Int> =
    subjects.filter { it.subscribed && it.downloading }.mapTo(HashSet()) { it.subjectId }

/** 手机这边同步到哪一步了 (「电视」面板里那一行) */
sealed interface TvSyncStatus {
    /** 没连电视, 或还没开始 */
    data object Idle : TvSyncStatus

    data object Running : TvSyncStatus

    /** 同步完了: [atMillis] 那一刻 */
    data class Done(val atMillis: Long) : TvSyncStatus

    /** 没同步: [reason]; 对不上时 [local] = 手机上是本地用户, [localName] 是它起的名字 (空 = 没起) */
    data class Failed(val reason: TvSyncFailure, val local: Boolean = false, val localName: String = "") : TvSyncStatus
}

enum class TvSyncFailure {
    /** 手机上是没登录的 Bangumi 用户 */
    SIGNED_OUT,

    /** 电视此刻的用户没登录 Bangumi */
    TV_SIGNED_OUT,

    /** 上面两种里能用另一方的账号帮忙登录的 (见 [TvSyncLogins]) */
    CAN_SIGN_IN,

    /** 电视此刻的用户不是同一个人 (Bangumi 账号不同 / 本地用户名字不同 / 一边本地一边 Bangumi) */
    MISMATCH,

    /** 连不上电视 (稍后自己再试) */
    UNREACHABLE,

    /** 电视上的 Izuko 没有同步接口: 什么都不同步 (稍后自己再试: 它更新了就能同步) */
    OUTDATED,

    /** 电视或手机这边出了错 (稍后自己再试) */
    ERROR,
    ;

    /** 稍后自己再试的那几种 */
    val retries: Boolean get() = this == UNREACHABLE || this == OUTDATED || this == ERROR
}

/**
 * 观看数据以外的内容 (见 TvSyncItem) 上次与一台电视同步的情况, 「电视」面板里同步那一页用。
 *
 * @property others 勾选了但没同步的: 在电视 (或这台设备) 上几个用户共用一份, 归另一个用户
 * @property declined 勾选了但没同步的: 对面是手机或平板, 那台上没勾选
 * @property conflicts 账号第一次开启同步, 两边都改过又不一样、要用户选用哪边的
 * @property conflictsWith [conflicts] 是跟哪台 (控制台地址) 的
 */
data class TvSyncItemsState(
    val others: Set<TvSyncItem> = emptySet(),
    val declined: Set<TvSyncItem> = emptySet(),
    val conflicts: List<TvSyncConflict> = emptyList(),
    val conflictsWith: String? = null,
)

/**
 * 与电视同步 (docs/contributing/code/tv-remote.md「连上电视时同步」), 手机这一头。内容跟着账号走: 配对过的每台电视, 用户对得上、连得上就同步,
 * 同步哪几项照这台设备上的勾选 ([TvSyncItems.chosen]): 播放记录与订阅走 `api/sync`, 别的走 `api/sync/items` (在手机上合并, 见 [syncWith]; 一边变了才来)。
 * 配对过的也可以是另一台手机或平板 (两边都记着对方, 见 [TvPeers]), 其中 iPhone 与 iPad 只能同步 ([KnownTv.syncOnly]), 不会是连着的那台, 都在 [followOthers] 里同步。
 *
 * 连着的那台 ([TvRemoteLink.target]):
 * - 有了 (启动时读出的、扫码连上的、换到的、换了 IP 找回来的) 就同步一次, 连不上 / 出错时还连着这台就隔一会儿再试; 「电视」面板里点「同步」马上来一次;
 * - 上一次同步成了之后, 两边有了新的播放记录、或订阅变了也同步: 本机的变了 ([TvSyncEvents], 播放记录仓库的 `onDirtyChanged`;
 *   订阅与本机记的看过是 [TvSyncStore.subscriptions] 的 `changes`),
 *   或手机读电视状态时看到电视的变了 (`api/notice` 的 `historyAt` 比上次同步时电视给的 [TvSyncResponse.marker] 新);
 *   照上游的播放记录同步, 隔 [EVENT_COOLDOWN] 合成一次 ([LeadingTrailingSyncGate]), 不刷「正在同步」那一行。
 *   观看数据以外的内容同样: 本机改了 ([TvSyncItems.changedHere]) 或电视的 `itemsAt` 新了就同步。
 * 别的几台 ([followOthers]): 应用在前台时每 [OTHERS_EVERY] 看一次, 有一边变了就同步。
 *
 * 播放记录每次只发本机上次发给这台电视之后变过的、只要电视上次给的时间点之后变过的 (跟每台电视同步到哪记在 [TvSyncPeer]); 订阅量小, 每次都是全部。
 * 同一时刻只有一次在跑。数据怎么读写在 [TvSyncStore], 合并规则在 TvSyncData。
 */
class TvRemoteSync(
    private val link: TvRemoteLink,
    private val store: () -> TvSyncStore,
    private val items: () -> TvSyncItems,
    val logins: TvSyncLogins,
    private val scope: CoroutineScope,
) {
    private val logger = logger<TvRemoteSync>()

    private val _devices = MutableStateFlow<Map<String, TvSyncStatus>>(emptyMap())

    /** 各台电视 (控制台地址) 同步到哪一步了 */
    val devices: StateFlow<Map<String, TvSyncStatus>> = _devices.asStateFlow()

    /** 「电视」面板里写的: 连着的那台同步到哪一步了; 没连着电视时是配对过的第一台 */
    val status: StateFlow<TvSyncStatus> = combine(link.target, link.known, _devices) { target, known, devices ->
        devices[target?.root ?: known.firstOrNull()?.root] ?: TvSyncStatus.Idle
    }
        .stateIn(scope, SharingStarted.Eagerly, TvSyncStatus.Idle)

    /** 各台电视上此刻是不是别的用户, 照最近一次问到的 ([otherUserAfter]) */
    private val answers = MutableStateFlow<Map<String, Boolean>>(emptyMap())

    /** 连着的那台电视上此刻是不是别的用户; null = 还没问清 (刚连上、电视上刚换了用户) */
    val otherUser: Flow<Boolean?> = combine(link.target, answers) { target, answers -> answers[target?.root] }.distinctUntilChanged()

    private val running = Mutex()

    /** 「同步」按了几下 (或有了新记录时同步失败了): 变了就从头来一轮 (马上同步, 不成再按间隔重试) */
    private val manual = MutableStateFlow(0)

    private val earlyRetry = TvSyncEarlyRetry()

    /** 上次同步时各台电视给的 [TvSyncResponse.marker] (控制台地址 → 电视的钟): 读电视状态时比它看电视有没有新的记录 */
    private val markers = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** 上次读各台电视时它的 [TvSyncItemsResponse.changedAt] */
    private val itemMarkers = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** 本机的播放记录、订阅变了以后还没同步过的电视 (连着的那台以外的) */
    private val watchingPending = MutableStateFlow<Set<String>>(emptySet())

    /** 观看数据以外的内容有一边变了、还没同步的电视 (手动、刚连上时总带上这些内容) */
    private val itemsPending = MutableStateFlow<Set<String>>(emptySet())

    private val itemStates = MutableStateFlow<Map<String, TvSyncItemsState>>(emptyMap())

    /** 要用户选的 ([TvSyncItemsState.conflicts]) 是跟哪台电视的: 先是连着的那台; 选过之后就是账号里的了, 别的电视照它, 不再问 */
    private fun askedBy(target: String?, states: Map<String, TvSyncItemsState>): String? =
        target?.takeIf { states[it]?.conflicts?.isNotEmpty() == true } ?: states.entries.firstOrNull { it.value.conflicts.isNotEmpty() }?.key

    /** 「电视」面板里写的: [status] 说的那台的情况, 与要用户选的 */
    val itemsState: StateFlow<TvSyncItemsState> = combine(link.target, link.known, itemStates) { target, known, states ->
        val asking = askedBy(target?.root, states)
        (states[target?.root ?: known.firstOrNull()?.root] ?: TvSyncItemsState())
            .copy(conflicts = states[asking]?.conflicts.orEmpty(), conflictsWith = asking)
    }.stateIn(scope, SharingStarted.Eagerly, TvSyncItemsState())

    /** 勾选了、但配对过的哪几台 (控制台地址) 上没勾选 ([TvSyncItemsState.declined]) */
    val declinedBy: Flow<Map<TvSyncItem, List<String>>> = itemStates.map { states ->
        states.entries.flatMap { (root, state) -> state.declined.map { it to root } }.groupBy({ it.first }, { it.second })
    }.distinctUntilChanged()

    /** 用户对 [TvSyncItemsState.conflicts] 选了哪边 (哪台电视 → 选的): 下一次与那台同步照它写 */
    private val decided = MutableStateFlow<Pair<String, Map<TvSyncItem, Map<String, TvSyncSide>>>?>(null)

    /** 有了新的播放记录、订阅变了: 隔 [EVENT_COOLDOWN] 合成一次 (同上游的播放记录同步) */
    private val events = LeadingTrailingSyncGate(scope, EVENT_COOLDOWN, "TvRemoteSyncEvents") { syncOnEvent() }

    init {
        scope.launch {
            combine(link.target.map { it?.root }.distinctUntilChanged(), manual) { root, _ -> root }
                .collectLatest { root ->
                    root ?: return@collectLatest
                    for (wait in RETRY_DELAYS) {
                        delay(wait)
                        val result = syncOnce(root, quiet = false)
                        if (result !is TvSyncStatus.Failed || !result.reason.retries) break
                    }
                    // 之后每 10 分钟试一次, 成了就停 (collectLatest: 换了电视 / 断开 / 点了「同步」时这一轮作废)
                    while ((statusOf(root) as? TvSyncStatus.Failed)?.reason?.retries == true) {
                        delay(RETRY_DELAYS.last())
                        syncOnce(root, quiet = false)
                    }
                }
        }
        scope.launch {
            // 配对过的删掉以后不留着它的
            link.known.collect { known ->
                val roots = known.mapTo(HashSet()) { it.root } + setOfNotNull(link.target.value?.root)
                _devices.update { it.filterKeys(roots::contains) }
                itemStates.update { it.filterKeys(roots::contains) }
                logins.keepOnly(roots)
            }
        }
        scope.launch {
            TvSyncEvents.historyChanged.collect { onWatchingChangedHere() }
        }
        scope.launch {
            // 第一次同步成了才开始看 (没连过电视时不去读订阅): 那一次已经发过全部, 合进来的也已经写好
            _devices.first { devices -> devices.values.any { it is TvSyncStatus.Done } }
            store().subscriptions.changes.collect { onWatchingChangedHere() }
        }
        scope.launch {
            // 没配对过电视就不去读
            link.known.first { it.isNotEmpty() }
            launch {
                items().changedHere.collect {
                    itemsPending.value = roots()
                    if (current is TvSyncStatus.Done) events.request()
                }
            }
            // 登录了 (换了账号): 马上照新账号来一次
            var before: Int? = null
            store().accountIds.filterNotNull().collect { id ->
                val waiting = _devices.value.values.any { (it as? TvSyncStatus.Failed)?.reason?.retries == false }
                if (waiting || before != null && before != id) manual.value++
                before = id
            }
        }
        scope.launch {
            var userOn: Pair<String, String?>? = null
            link.polledAppStates.collect { state ->
                val root = link.target.value?.root ?: return@collect
                val before = userOn
                userOn = root to state.user
                if (before != null && before.first == root && before.second != state.user) {
                    logger.info { "TV sync: the user on the TV changed, asking again" }
                    answers.update { it - root }
                    manual.value++
                    return@collect
                }
                // 读到了它的状态: 连得上了
                retryIfUnreachable()
                if (hasNewer(root, state) && current is TvSyncStatus.Done) events.request()
            }
        }
    }

    /** 配对过的几台与连着的那台 */
    private fun roots(): Set<String> = link.known.value.mapTo(LinkedHashSet()) { it.root } + setOfNotNull(link.target.value?.root)

    private fun statusOf(root: String): TvSyncStatus = _devices.value[root] ?: TvSyncStatus.Idle

    /** 连着的那台此刻的 (同 [status], 不等它跟上) */
    private val current: TvSyncStatus get() = link.target.value?.root?.let(::statusOf) ?: TvSyncStatus.Idle

    /** 照刚读到的状态 [state], [root] 那台电视上有没有上次同步之后变过的 */
    private fun hasNewer(root: String, state: TvAppState): Boolean {
        // 还没同步过的由第一次同步带上
        val newItems = itemMarkers.value[root]?.let { state.itemsAt > it } == true
        if (newItems) itemsPending.update { it + root }
        return newItems || markers.value[root]?.let { state.historyAt > it } == true
    }

    private fun onWatchingChangedHere() {
        watchingPending.value = roots()
        if (current is TvSyncStatus.Done) events.request()
    }

    /** 从 [root] 那台拿到了新的: 别的几台也要有 */
    private fun spread(root: String, pending: MutableStateFlow<Set<String>>) {
        pending.update { it + (roots() - root) }
        if (link.target.value?.root != root && current is TvSyncStatus.Done) events.request()
    }

    /** 「电视」面板里点「同步」: 正在同步时不另起 */
    fun syncNow() {
        if (current == TvSyncStatus.Running) return
        manual.value++
    }

    /**
     * 上次同步停在连不上时马上再试一次, 不等重试的间隔 ([RETRY_DELAYS], 电视关得久时有 10 分钟): 读到了电视的状态,
     * 或后台要知道电视上是不是同一个人 ([TvRemoteNotices.refresh]). 隔多久见 [TvSyncEarlyRetry]
     */
    fun retryIfUnreachable() {
        if (!earlyRetry.take(current)) return
        logger.info { "TV sync: trying again without waiting for the next retry" }
        manual.value++
    }

    /** 「电视」面板的同步那一页: 这台设备改成同步 [chosen] 这几项, 马上同步 */
    suspend fun choose(chosen: Set<TvSyncItem>) {
        items().choose(chosen)
        manual.value++
    }

    private var signingIn: Job? = null

    /**
     * 同 [choose], 再照 [offers] 帮对方 (或这台) 登录, 登好马上同步. 面板收起了也接着办, 到哪一步在 [TvSyncLogins.progress].
     */
    fun chooseAndSignIn(chosen: Set<TvSyncItem>, offers: List<TvLoginOffer>) {
        if (signingIn?.isActive == true) return
        signingIn = scope.launch {
            choose(chosen)
            if (!logins.signIn(offers)) return@launch
            // 登录前选的记在上一个账号 (或还没有账号) 名下: 换到这个账号后再记一次
            store().identity()?.let { items().claim(it, begin = false) }
            choose(chosen)
        }
    }

    /** 只照 [offers] 登录, 不动勾选 (登录页的「通过其他设备登录」); 界面收起了也接着办 */
    fun signIn(offers: List<TvLoginOffer>) {
        if (signingIn?.isActive == true) return
        signingIn = scope.launch { logins.signIn(offers) }
    }

    /** 打开面板时: 上次因为没登录停下的再看一次 (可能在那台上自己登录了); 没停下的问一下连着的那台, 上次同步之后有一方退出登录的也重新来 */
    suspend fun recheckLogins() {
        if (signingIn?.isActive == true) return
        logins.clearFailure()
        val stopped = _devices.value.values.any { (it as? TvSyncStatus.Failed)?.reason in SIGNED_OUT_REASONS }
        if (stopped || link.target.value?.let { logins.check(it.root) } == true) manual.value++
    }

    /** [sides] 那几处 ([TvSyncItemsState.conflicts] 里的) 用选的那一边的, 马上同步; 没选的照旧列着 */
    fun resolve(sides: Map<TvSyncConflict, TvSyncSide>) {
        val root = askedBy(link.target.value?.root, itemStates.value)
        if (sides.isEmpty() || root == null) return
        decided.update { before ->
            root to sides.entries.groupBy { it.key.item }.entries.fold(before?.takeIf { it.first == root }?.second.orEmpty()) { all, (item, chosen) ->
                all + (item to all[item].orEmpty() + chosen.associate { (conflict, side) -> conflict.key to side })
            }
        }
        // 选过的就是账号里的了: 还没轮到同步的别的电视不再问这几处
        val answered = sides.keys.mapTo(HashSet()) { it.item to it.key }
        itemStates.update { states ->
            states.mapValues { (other, state) -> if (other == root) state else state.copy(conflicts = state.conflicts.filter { it.item to it.key !in answered }) }
        }
        manual.value++
    }

    /** 有了新记录时的那一次: 只在连着 (上一次成了) 时做; 不成 (人出门了、电视关了) 就回到重试的节奏 */
    private suspend fun syncOnEvent() {
        val root = link.target.value?.root ?: return
        if (statusOf(root) !is TvSyncStatus.Done) return
        val result = syncOnce(root, quiet = true)
        if (result is TvSyncStatus.Failed && result.reason.retries) manual.value++
    }

    private val othersRunning = Mutex()

    /** 别的几台: 上次看到的用户, 与同步的时候「同步」按到了第几下 */
    private val othersSeen = HashMap<String, Pair<String?, Int>>()

    /**
     * 配对过、此刻没连着的几台也跟着同步, 应用在前台时由界面根部一直收着: 每 [OTHERS_EVERY] 读一次它的状态, 有一边变了就同步;
     * 连不上的隔得越来越久 ([RETRY_DELAYS]) 再试; 只能同步的那几台 (iPhone、iPad) 只在自己开着时连得上, 每分钟都试。点了「同步」、改了勾选时马上都来一次, 手机上的设置变了 (含从连着的那台同步来的) 也提前去。
     */
    suspend fun followOthers() = othersRunning.withLock {
        combine(
            link.target.map { it?.root }.distinctUntilChanged(),
            link.known.map { known -> known.map { it.root } }.distinctUntilChanged(),
            manual,
        ) { target, known, _ -> known - setOfNotNull(target) }
            .collectLatest { others ->
                val misses = HashMap<String, Int>()
                val retryAt = HashMap<String, TimeMark>()
                while (others.isNotEmpty()) {
                    for (root in others) {
                        if (retryAt[root]?.hasNotPassedNow() == true) continue
                        if (syncOther(root)) {
                            misses -= root
                            retryAt -= root
                        } else {
                            val missed = misses.getOrElse(root) { 0 } + 1
                            misses[root] = missed
                            val longest = if (link.isSyncOnly(root)) 1 else RETRY_DELAYS.lastIndex
                            retryAt[root] = TimeSource.Monotonic.markNow() + RETRY_DELAYS[missed.coerceAtMost(longest)]
                        }
                    }
                    withTimeoutOrNull(OTHERS_EVERY) {
                        itemsPending.first { pending -> others.any { it in pending && it !in retryAt && statusOf(it) is TvSyncStatus.Done } }
                        delay(EVENT_COOLDOWN)
                    }
                }
            }
    }

    /** 看一次 [root] 那台, 要同步就同步; 连不上、出错为 false */
    private suspend fun syncOther(root: String): Boolean {
        val state = link.console(root).appState(link.me) ?: run {
            // 眼下连不上, 上一次同步成了的照旧写着那次
            if (statusOf(root) !is TvSyncStatus.Done) _devices.update { it + (root to TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)) }
            return false
        }
        if (!link.settlePeer(root, state.peer)) return true
        val seen = state.user to manual.value
        val changed = hasNewer(root, state) || root in watchingPending.value || root in itemsPending.value
        val due = when (val status = statusOf(root)) {
            is TvSyncStatus.Done -> changed || othersSeen[root] != seen
            is TvSyncStatus.Failed -> status.reason.retries || othersSeen[root] != seen
            else -> true
        }
        if (!due) return true
        val result = syncOnce(root, quiet = othersSeen[root] == seen && statusOf(root) is TvSyncStatus.Done)
        othersSeen[root] = seen
        return (result as? TvSyncStatus.Failed)?.reason?.retries != true
    }

    /** [quiet] = 有了新记录时的那种, 不把「电视」面板那一行刷成「正在同步」 */
    private suspend fun syncOnce(root: String, quiet: Boolean): TvSyncStatus = running.withLock {
        // 同步着的时候删掉的不再列
        fun show(status: TvSyncStatus) = _devices.update { if (root in roots()) it + (root to status) else it - root }
        val before = statusOf(root)
        if (!quiet) show(TvSyncStatus.Running)
        var canSignIn = false
        val result = try {
            attempt(root, quiet).also {
                if ((it as? TvSyncStatus.Failed)?.reason in SIGNED_OUT_REASONS) canSignIn = logins.check(root) else logins.forget(root)
            }
        } catch (e: CancellationException) {
            if (!quiet) show(before.takeUnless { it == TvSyncStatus.Running } ?: TvSyncStatus.Idle)
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "TV sync failed" }
            TvSyncStatus.Failed(TvSyncFailure.ERROR)
        }
        show(if (canSignIn) TvSyncStatus.Failed(TvSyncFailure.CAN_SIGN_IN) else result)
        otherUserAfter(result, before = answers.value[root])?.let { other -> answers.update { it + (root to other) } }
        result
    }

    private suspend fun attempt(root: String, quiet: Boolean): TvSyncStatus {
        val store = store()
        val items = items()
        val identity = store.identity() ?: run {
            logger.info { "TV sync skipped: phone profile is not signed in to Bangumi" }
            // 两台互相记住、一起删掉与登没登录无关
            link.meet(root)
            return TvSyncStatus.Failed(TvSyncFailure.SIGNED_OUT)
        }
        if (!store.claim(identity)) return TvSyncStatus.Failed(TvSyncFailure.ERROR)
        // 几个用户共用的那几项在这台设备上归不归这个用户
        val notMine = items.claim(identity) ?: return TvSyncStatus.Failed(TvSyncFailure.ERROR)
        val console = link.console(root)
        // 先确认这个地址上还是那台电视, 再发观看记录与收藏: 电视换了 IP 后旧地址可能落到另一台 Izuko 上 (正式包的控制台端口都一样),
        // 它不认这个 token. 不认时当连不上 (稍后再试), 同时按设备编号去找回 (见 TvRemoteConsole.verifyToken)
        when (link.meet(root)) {
            true -> {}
            false -> return TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)
            null -> {
                logger.info { "TV sync: ${console.host} unreachable" }
                return TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)
            }
        }
        // 先同步设置一类的: 照账号里已有的勾选加入、对面那台没勾选哪几项, 都在这一步知道
        val failure = if (!quiet || root in itemsPending.value) syncItems(root, console, identity, notMine) else null
        // 用户对不上、连不上、对面的 Izuko 太旧: 观看数据也一样
        if (failure != null && failure.reason != TvSyncFailure.ERROR) return failure
        val chosen = items.choice()
        val watching = (chosen intersect TvSyncItem.watching) - itemStates.value[root]?.declined.orEmpty()
        watchingPending.update { it - root }
        if (watching.isNotEmpty()) {
            val result = syncWatching(root, console, identity, watching, retryWhenProfileChanged = true)
            if (result is TvSyncStatus.Failed) return result.also { watchingPending.update { it + root } }
        }
        if (TvSyncItem.SUBSCRIPTIONS !in watching) store.forgetDownloading(root)
        return when {
            failure != null -> failure
            chosen.isEmpty() -> TvSyncStatus.Idle
            else -> TvSyncStatus.Done(currentTimeMillis())
        }
    }

    /** 观看数据以外的 (一轮怎么对见 [syncWith])。成了 (或没有要同步的) 为 null */
    private suspend fun syncItems(
        root: String,
        console: TvRemoteConsole,
        identity: TvSyncIdentity,
        notMine: Set<TvSyncItem>,
    ): TvSyncStatus.Failed? {
        val items = items()
        val decisions = decided.value?.takeIf { it.first == root }
        itemsPending.update { it - root }
        val held = itemStates.value.filterKeys { it != root }.values.flatMap { it.conflicts }.groupBy({ it.item }, { it.key }).mapValues { it.value.toSet() }
        var failure: TvSyncStatus.Failed? = null
        val round = items.syncWith(identity, notMine, decisions?.second.orEmpty(), held) { request ->
            requestItems(console, request).also { failure = it.second }.first
        }
        if (round == null) {
            itemsPending.update { it + root }
            return failure ?: TvSyncStatus.Failed(TvSyncFailure.ERROR)
        }
        // 电视照写之后它的标记又新了, 手机看到会再来一次, 那一次没有要改的就停
        itemMarkers.update { it + (root to round.marker) }
        itemStates.update { it + (root to TvSyncItemsState(others = round.others, declined = round.declined, conflicts = round.conflicts)) }
        decided.update { current -> current.takeIf { it != decisions } }
        if (round.changed) spread(root, itemsPending)
        return null
    }

    private suspend fun requestItems(console: TvRemoteConsole, request: TvSyncItemsRequest): Pair<TvSyncItemsResponse?, TvSyncStatus.Failed?> {
        val (body, failure) = post(console, TV_SYNC_ITEMS_PATH, TvSyncJson.encodeToString(TvSyncItemsRequest.serializer(), request))
        val response = body?.let { runCatching { TvSyncJson.decodeFromString(TvSyncItemsResponse.serializer(), it) }.getOrNull() }
        return when {
            response == null -> null to (failure ?: TvSyncStatus.Failed(TvSyncFailure.ERROR))
            !response.ok -> null to refused(console, response.reason, request.identity)
            else -> response to null
        }
    }

    /** 发到电视的 [path]; 没成时第二个是原因 */
    private suspend fun post(console: TvRemoteConsole, path: String, json: String): Pair<String?, TvSyncStatus.Failed?> {
        val (code, body) = console.postForStatus(path, TV_SYNC_FIELD to json, timeout = SYNC_TIMEOUT) ?: run {
            logger.info { "TV sync: ${console.host} unreachable" }
            return null to TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)
        }
        if (code == 404 || code == 405) {
            logger.info { "TV sync: ${console.host} has no $path ($code), the Izuko on the TV predates it" }
            return null to TvSyncStatus.Failed(TvSyncFailure.OUTDATED)
        }
        if (body == null) {
            logger.info { "TV sync: ${console.host} answered $code without a body" }
            return null to TvSyncStatus.Failed(TvSyncFailure.ERROR)
        }
        return body to null
    }

    /** 电视没同步 ([reason] 是回包里的原因码) */
    private fun refused(console: TvRemoteConsole, reason: String?, identity: TvSyncIdentity): TvSyncStatus.Failed {
        val failure = when (TvSyncMismatch.ofCode(reason)) {
            TvSyncMismatch.TV_SIGNED_OUT -> TvSyncFailure.TV_SIGNED_OUT
            TvSyncMismatch.MISMATCH -> TvSyncFailure.MISMATCH
            null -> TvSyncFailure.ERROR
        }
        logger.info { "TV sync: ${console.host} refused ($reason)" }
        return TvSyncStatus.Failed(failure, local = identity.local, localName = if (identity.local) identity.name else "")
    }

    /** 观看数据里的 [what] ([TvSyncItem.watching] 里的一项或两项; 本地用户的收藏与评分跟着播放记录) */
    private suspend fun syncWatching(
        root: String,
        console: TvRemoteConsole,
        identity: TvSyncIdentity,
        what: Set<TvSyncItem>,
        retryWhenProfileChanged: Boolean,
    ): TvSyncStatus {
        val withHistory = TvSyncItem.HISTORY in what
        val store = store()
        val peer = store.peer(root)
        // 发之前的时刻: 之后 (含正在发的这会儿) 本机再变的下次照样发
        val sentAt = store.now()
        val history = if (withHistory) store.changedHistory(peer?.up) else emptyList()
        val collections = if (withHistory) store.readCollections() else null
        // 一时读不出来为 null: 这次不同步订阅, 别的照常
        val subscriptions = if (TvSyncItem.SUBSCRIPTIONS in what) store.subscriptions.read() else null
        val request = TvSyncRequest(
            identity,
            history,
            since = peer?.down,
            tvProfileId = peer?.tvProfileId.takeIf { peer?.down != null },
            collections = collections,
            subscriptions = subscriptions,
            withoutHistory = !withHistory,
        )
        val (body, failure) = post(console, TV_SYNC_PATH, TvSyncJson.encodeToString(TvSyncRequest.serializer(), request))
        if (body == null) return failure ?: TvSyncStatus.Failed(TvSyncFailure.ERROR)
        val response = runCatching { TvSyncJson.decodeFromString(TvSyncResponse.serializer(), body) }.getOrNull() ?: run {
            logger.info { "TV sync: ${console.host} answered without a readable body" }
            return TvSyncStatus.Failed(TvSyncFailure.ERROR)
        }
        if (!response.ok) {
            if (response.reason == TV_SYNC_PROFILE_CHANGED && retryWhenProfileChanged) {
                // 电视换了用户: 记的时间点是另一个用户的, 清掉全部重来一次
                logger.info { "TV sync: ${console.host} switched user, starting over" }
                store.setPeer(root, null)
                return syncWatching(root, console, identity, what, retryWhenProfileChanged = false)
            }
            return refused(console, response.reason, identity)
        }
        val declined = TvSyncItem.ofCodes(response.declined)
        if (declined.isNotEmpty()) itemStates.update { it + (root to (it[root] ?: TvSyncItemsState()).let { state -> state.copy(declined = state.declined + declined) }) }
        val syncedHistory = withHistory && TvSyncItem.HISTORY !in declined
        val gotHistory = if (syncedHistory) store.mergeHistory(response.history).size else 0
        // 订阅变了的经 subscriptions.changes
        if (gotHistory > 0) spread(root, watchingPending)
        val gotCollections = if (syncedHistory) response.collections?.let { store.mergeCollections(it) } ?: 0 else 0
        // 没回订阅的: 对面没勾选订阅, 或它这次没合成
        response.subscriptions?.let { store.subscriptions.merge(it) }
        store.setPeer(
            root,
            // 没同步播放记录的不动同步到哪: 之后勾上了从那里接着
            TvSyncPeer(
                response.tvProfileId,
                down = if (syncedHistory) response.cursor else peer?.down,
                up = if (syncedHistory) sentAt - TV_SYNC_CURSOR_OVERLAP_MILLIS else peer?.up,
                downloading = response.subscriptions?.downloadingSubjects() ?: peer?.downloading.orEmpty(),
            ),
        )
        markers.update { it + (root to response.marker) }
        logger.info {
            "TV sync with ${console.host} done (${if (peer?.down == null) "full" else "incremental"}): " +
                    "sent ${history.size} records + ${collections?.size ?: 0} collections + ${subscriptions?.subjects?.size ?: "no"} subscriptions, " +
                    "TV took ${response.received}, got back ${response.history.size} records + ${response.collections?.size ?: 0} collections + " +
                    "${response.subscriptions?.subjects?.size ?: "no"} subscriptions, " +
                    "merged $gotHistory records + $gotCollections collections"
        }
        return TvSyncStatus.Done(currentTimeMillis())
    }

    private companion object {
        /** 有了电视马上同步; 连不上 / 出错时 1、2、5、10 分钟后再试, 之后每 10 分钟 */
        val RETRY_DELAYS: List<Duration> = listOf(Duration.ZERO, 1.minutes, 2.minutes, 5.minutes, 10.minutes)

        /** 没连着的几台隔这么久看一次有没有变 */
        val OTHERS_EVERY = 1.minutes

        /** 有了新的播放记录时隔这么久合成一次 (同上游的播放记录同步) */
        val EVENT_COOLDOWN = 5.seconds

        val SIGNED_OUT_REASONS = setOf(TvSyncFailure.SIGNED_OUT, TvSyncFailure.TV_SIGNED_OUT, TvSyncFailure.CAN_SIGN_IN)

        /** 第一次 (全部) 时几千条记录在电视上合库也就几秒, 放宽些 */
        val SYNC_TIMEOUT = 60.seconds
    }
}

/** 上次停在连不上的同步要不要提前重试 (见 [TvRemoteSync.retryIfUnreachable]): 两次至少隔 [GAP], 状态读得到、同步却总是半路断开的不会一遍遍重来 */
internal class TvSyncEarlyRetry(private val timeSource: TimeSource = TimeSource.Monotonic) {
    private var last: TimeMark? = null

    /** 上次同步是 [status] 时此刻要不要重试; 要的话从现在起重新计时 */
    fun take(status: TvSyncStatus): Boolean {
        if ((status as? TvSyncStatus.Failed)?.reason != TvSyncFailure.UNREACHABLE) return false
        if (last?.let { it.elapsedNow() < GAP } == true) return false
        last = timeSource.markNow()
        return true
    }

    companion object {
        val GAP = 1.minutes
    }
}

/** 同步出了结果 [result] 之后, 那台电视上是不是别的用户; [before] = 之前问到的, null = 问不出来 (连不上) */
internal fun otherUserAfter(result: TvSyncStatus, before: Boolean?): Boolean? = when ((result as? TvSyncStatus.Failed)?.reason) {
    TvSyncFailure.MISMATCH -> true
    TvSyncFailure.UNREACHABLE -> before
    TvSyncFailure.ERROR -> before ?: false
    // 同步成了、电视上的 Izuko 没有同步接口、两边有一边没登录
    else -> false
}
