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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.him188.ani.app.data.repository.player.LeadingTrailingSyncGate
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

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

    /** 电视此刻的用户不是同一个人 (Bangumi 账号不同 / 本地用户名字不同 / 一边本地一边 Bangumi) */
    MISMATCH,

    /** 连不上电视 (稍后自己再试) */
    UNREACHABLE,

    /** 电视上的 Izuko 没有同步接口 */
    OUTDATED,

    /** 电视或手机这边出了错 (稍后自己再试) */
    ERROR,
    ;

    /** 稍后自己再试的那几种 */
    val retries: Boolean get() = this == UNREACHABLE || this == ERROR
}

/**
 * 连上电视时同步观看数据 (docs/contributing/code/tv-remote.md「连上电视时同步」), 手机这一头:
 * - 有了一台连着的电视 (启动时读出的、扫码连上的、换到的、换了 IP 找回来的) 就同步一次, 连不上 / 出错时还连着这台就隔一会儿再试;
 *   「电视」面板里点「同步」马上来一次;
 * - 连着 (上一次同步成了) 时两边有了新的播放记录、或订阅变了也同步: 本机的变了 ([TvSyncEvents], 播放记录仓库的 `onDirtyChanged`;
 *   订阅与本机记的看过是 [TvSyncStore.subscriptions] 的 `changes`),
 *   或手机读电视状态时看到电视的变了 (`api/notice` 的 `historyAt` 比上次同步时电视给的 [TvSyncResponse.marker] 新);
 *   照上游的播放记录同步, 隔 [EVENT_COOLDOWN] 合成一次 ([LeadingTrailingSyncGate]), 不刷「正在同步」那一行。
 * 播放记录每次只发本机上次发给这台电视之后变过的、只要电视上次给的时间点之后变过的 (跟每台电视同步到哪记在 [TvSyncPeer]); 订阅量小, 每次都是全部。
 * 同一时刻只有一次在跑。数据怎么读写在 [TvSyncStore], 合并规则在 TvSyncData。
 */
class TvRemoteSync(
    private val link: TvRemoteLink,
    private val store: () -> TvSyncStore,
    scope: CoroutineScope,
) {
    private val logger = logger<TvRemoteSync>()
    private val _status = MutableStateFlow<TvSyncStatus>(TvSyncStatus.Idle)
    val status: StateFlow<TvSyncStatus> = _status.asStateFlow()

    /** 哪台电视 (控制台地址) 上是不是别的用户, 照最近一次问到的 ([otherUserAfter]) */
    private val lastAnswer = MutableStateFlow<Pair<String, Boolean>?>(null)

    /** 连着的那台电视上此刻是不是别的用户; null = 还没问清 (刚连上、刚换到这一台、电视上刚换了用户) */
    val otherUser: Flow<Boolean?> = combine(link.target.map { it?.root }, lastAnswer) { root, answer ->
        answer?.second?.takeIf { answer.first == root }
    }.distinctUntilChanged()

    private val running = Mutex()

    /** 「同步」按了几下 (或有了新记录时同步失败了): 变了就在当前这台上从头来一轮 (马上同步, 不成再按间隔重试) */
    private val manual = MutableStateFlow(0)

    /** 上次同步时各台电视给的 [TvSyncResponse.marker] (控制台地址 → 电视的钟): 读电视状态时比它看电视有没有新的记录 */
    private val markers = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** 有了新的播放记录、订阅变了: 隔 [EVENT_COOLDOWN] 合成一次 (同上游的播放记录同步) */
    private val events = LeadingTrailingSyncGate(scope, EVENT_COOLDOWN, "TvRemoteSyncEvents") { syncOnEvent() }

    init {
        scope.launch {
            combine(link.target.map { it?.root }.distinctUntilChanged(), manual) { root, _ -> root }
                .collectLatest { root ->
                    if (root == null) {
                        _status.value = TvSyncStatus.Idle
                        return@collectLatest
                    }
                    for (wait in RETRY_DELAYS) {
                        delay(wait)
                        val result = syncOnce(root, quiet = false)
                        if (result !is TvSyncStatus.Failed || !result.reason.retries) break
                    }
                    // 之后每 10 分钟试一次, 成了就停 (collectLatest: 换了电视 / 断开 / 点了「同步」时这一轮作废)
                    while ((_status.value as? TvSyncStatus.Failed)?.reason?.retries == true) {
                        delay(RETRY_EVERY)
                        syncOnce(root, quiet = false)
                    }
                }
        }
        scope.launch {
            TvSyncEvents.historyChanged.collect { if (_status.value is TvSyncStatus.Done) events.request() }
        }
        scope.launch {
            // 第一次同步成了才开始看 (没连过电视时不去读订阅): 那一次已经发过全部, 合进来的也已经写好
            _status.first { it is TvSyncStatus.Done }
            store().subscriptions.changes.collect { if (_status.value is TvSyncStatus.Done) events.request() }
        }
        scope.launch {
            var userOn: Pair<String, String?>? = null
            link.polledAppStates.collect { state ->
                val root = link.target.value?.root ?: return@collect
                val before = userOn
                userOn = root to state.user
                if (before != null && before.first == root && before.second != state.user) {
                    logger.info { "TV sync: the user on the TV changed, asking again" }
                    lastAnswer.value = null
                    manual.value++
                    return@collect
                }
                val seen = markers.value[root] ?: return@collect
                if (state.historyAt > seen && _status.value is TvSyncStatus.Done) events.request()
            }
        }
    }

    /** 「电视」面板里点「同步」: 正在同步时不另起 */
    fun syncNow() {
        if (_status.value == TvSyncStatus.Running) return
        manual.value++
    }

    /** 有了新记录时的那一次: 只在连着 (上一次成了) 时做; 不成 (人出门了、电视关了) 就回到重试的节奏 */
    private suspend fun syncOnEvent() {
        val root = link.target.value?.root ?: return
        if (_status.value !is TvSyncStatus.Done) return
        val result = syncOnce(root, quiet = true)
        if (result is TvSyncStatus.Failed && result.reason.retries) manual.value++
    }

    /** [quiet] = 有了新记录时的那种, 不把「电视」面板那一行刷成「正在同步」 */
    private suspend fun syncOnce(root: String, quiet: Boolean): TvSyncStatus = running.withLock {
        if (!quiet) _status.value = TvSyncStatus.Running
        val result = try {
            attempt(root, retryWhenProfileChanged = true)
        } catch (e: CancellationException) {
            if (!quiet) _status.value = TvSyncStatus.Idle
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "TV sync failed" }
            TvSyncStatus.Failed(TvSyncFailure.ERROR)
        }
        _status.value = result
        otherUserAfter(result, before = lastAnswer.value?.takeIf { it.first == root }?.second)?.let { lastAnswer.value = root to it }
        result
    }

    private suspend fun attempt(root: String, retryWhenProfileChanged: Boolean): TvSyncStatus {
        val store = store()
        val identity = store.identity() ?: run {
            logger.info { "TV sync skipped: phone profile is not signed in to Bangumi" }
            return TvSyncStatus.Failed(TvSyncFailure.SIGNED_OUT)
        }
        val console = link.console(root)
        // 先确认这个地址上还是那台电视, 再发观看记录与收藏: 电视换了 IP 后旧地址可能落到另一台 Izuko 上 (正式包的控制台端口都一样),
        // 它不认这个 token. 不认时当连不上 (稍后再试), 同时按设备编号去找回 (见 TvRemoteConsole.verifyToken)
        when (console.verifyToken()) {
            true -> {}
            false -> return TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)
            null -> {
                logger.info { "TV sync: ${console.host} unreachable" }
                return TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)
            }
        }
        val peer = store.peer(root)
        // 发之前的时刻: 之后 (含正在发的这会儿) 本机再变的下次照样发
        val sentAt = store.now()
        val history = store.changedHistory(peer?.up)
        val collections = store.readCollections()
        // 一时读不出来为 null: 这次不同步订阅, 别的照常
        val subscriptions = store.subscriptions.read()
        val request = TvSyncRequest(
            identity,
            history,
            since = peer?.down,
            tvProfileId = peer?.tvProfileId.takeIf { peer?.down != null },
            collections = collections,
            subscriptions = subscriptions,
        )
        val (code, body) = console.postForStatus(
            TV_SYNC_PATH,
            TV_SYNC_FIELD to TvSyncJson.encodeToString(TvSyncRequest.serializer(), request),
            timeout = SYNC_TIMEOUT,
        ) ?: run {
            logger.info { "TV sync: ${console.host} unreachable" }
            return TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)
        }
        if (code == 404 || code == 405) {
            logger.info { "TV sync: ${console.host} has no $TV_SYNC_PATH ($code), the Izuko on the TV predates sync" }
            return TvSyncStatus.Failed(TvSyncFailure.OUTDATED)
        }
        val response = body?.let { runCatching { TvSyncJson.decodeFromString(TvSyncResponse.serializer(), it) }.getOrNull() } ?: run {
            logger.info { "TV sync: ${console.host} answered $code without a readable body" }
            return TvSyncStatus.Failed(TvSyncFailure.ERROR)
        }
        if (!response.ok) {
            if (response.reason == TV_SYNC_PROFILE_CHANGED && retryWhenProfileChanged) {
                // 电视换了用户: 记的时间点是另一个用户的, 清掉全部重来一次
                logger.info { "TV sync: ${console.host} switched user, starting over" }
                store.setPeer(root, null)
                return attempt(root, retryWhenProfileChanged = false)
            }
            val reason = when (TvSyncMismatch.ofCode(response.reason)) {
                TvSyncMismatch.TV_SIGNED_OUT -> TvSyncFailure.TV_SIGNED_OUT
                TvSyncMismatch.MISMATCH -> TvSyncFailure.MISMATCH
                null -> TvSyncFailure.ERROR
            }
            logger.info { "TV sync: ${console.host} refused (${response.reason})" }
            return TvSyncStatus.Failed(reason, local = identity.local, localName = if (identity.local) identity.name else "")
        }
        val gotHistory = store.mergeHistory(response.history).size
        val gotCollections = response.collections?.let { store.mergeCollections(it) } ?: 0
        // 没回订阅的: 电视上的 Izuko 不同步订阅 (旧版本), 或它这次没合成
        response.subscriptions?.let { store.subscriptions.merge(it) }
        store.setPeer(
            root,
            TvSyncPeer(
                response.tvProfileId,
                down = response.cursor,
                up = sentAt - TV_SYNC_CURSOR_OVERLAP_MILLIS,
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
        /** 有了电视马上同步; 连不上 / 出错时 1、2、5、10 分钟后再试 */
        val RETRY_DELAYS: List<Duration> = listOf(Duration.ZERO, 1.minutes, 2.minutes, 5.minutes, 10.minutes)

        /** 之后每隔这么久再试 */
        val RETRY_EVERY = 10.minutes

        /** 有了新的播放记录时隔这么久合成一次 (同上游的播放记录同步) */
        val EVENT_COOLDOWN = 5.seconds

        /** 第一次 (全部) 时几千条记录在电视上合库也就几秒, 放宽些 */
        val SYNC_TIMEOUT = 60.seconds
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
