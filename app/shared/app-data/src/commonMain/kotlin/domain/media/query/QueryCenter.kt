/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.domain.media.fetch.SiteCooling
import me.him188.ani.app.domain.media.fetch.siteOf
import me.him188.ani.app.domain.mediasource.MediaSourceTags
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes

/**
 * 查询中心: 接查询 ([Query]), 按站排队, 必要时真发请求, 给出状态与结果. 它不知道请求来自谁, 只认请求的属性. 设计见
 * docs/contributing/code/media/query-center.md.
 *
 * 一个查询的路子 ([submit] / [answer]):
 * 1. 同键 ([QueryKey]) 在查的并进去, 档取急的 (在等挡、等额度、排队的跟着重新看); 在查的那一次已经发出、早于这次要的时刻时,
 *    查完再查一次;
 * 2. 存着的结果够新 (`fetchedAt ≥ fetchedAfter`) 照它答, 不发请求 (存盘, 见 [QueryResultStore]);
 * 3. 源标了不让后台查询 ([MediaSourceTags.NO_BACKGROUND_QUERY]) 而这次不是用户按的: 当场到头 ([QueryState.NotAllowed]);
 *    源打不开记住的位置 ([QueryExecution.canOpen]): 当场改成同档的搜索, 不记账;
 * 4. 被全局挡着 ([QueryHolds]) 时等放开;
 * 5. 站点在冷却 ([SiteCooling]) 时直接给 [QueryState.Cooling], 不发 (用户按的 [Urgency.Interactive] 照查); 站刚连不上
 *    ([UNREACHABLE_FOR] 以内) 时照那一次的原因答 [FailureKind.Unreachable], 不发 (用户按的照查);
 * 6. 这个站这一小时的额度 ([SiteBudget]) 用完了等到能发;
 * 7. 按站排队 ([SiteQueue]), 轮到了真发 ([QueryExecution]), 记账;
 * 8. 记住的位置失效时当场照搜索名对同一个源搜一次 (同档), 结果并到这个查询上; 位置上的集比上一次少也算失效.
 * 每一步记进 [log].
 */
class QueryCenter internal constructor(
    private val instances: suspend () -> List<MediaSourceInstance>,
    private val execution: QueryExecution,
    private val store: QueryResultStore,
    private val budget: SiteBudget,
    private val cooling: SiteCooling?,
    val holds: QueryHolds,
    private val scope: CoroutineScope,
    private val queue: SiteQueue = SiteQueue(scope),
    val log: QueryLog = QueryLog(),
    private val clock: () -> Long = { currentTimeMillis() },
) {
    /**
     * 等一次查询的: 完成点 [answer], 经 [answer] 等着的个数 [waiters], 有没有经 [submit] 交来的 [submitted] (控制台).
     * 经 [answer] 等着的都不等了、又没有 [submit] 交来的, 这一次就撤掉.
     */
    private class Waiting {
        val answer = CompletableDeferred<QueryState>()
        var waiters = 0
        var submitted = false
    }

    /**
     * 在查的一次; 并进来的查询都等它的 [waiting].
     *
     * @property fetchedAfter 等它的里面最严的「要晚于」: 还没定下照什么答 ([answersAt] 为 null) 时并进来更晚的就推后, 判存着的够不够新、
     *   给源的请求都照它
     * @property answersAt 这一次答的结果是几点的: 照存着的答时是那一份查的时刻, 真发时是发的时刻; 还没定下为 null. 在锁里定,
     *   定下以后要求比它晚的不再并进来, 排到查完再查的那一次
     */
    private class Running(urgency: Urgency, var fetchedAfter: Long, val waiting: Waiting) {
        /** 档: 并进来更急的就提高 */
        val urgency = MutableStateFlow(urgency)
        var answersAt: Long? = null
        lateinit var job: Job
    }

    /** 在查的那一次发得早于要的时刻时, 查完再查的那一次: 并进来的查询共用它的 [waiting] */
    private class FollowUp(val query: Query, val waiting: Waiting)

    private val lock = SynchronizedObject()
    private val states = LinkedHashMap<QueryKey, MutableStateFlow<QueryState>>()
    private val running = HashMap<QueryKey, Running>()
    private val followUps = HashMap<QueryKey, FollowUp>()

    /** 刚连不上的站 (排队的键, 见 [queueKeyOf]) → 那一次的原因、到几时为止不再发 (见 [UNREACHABLE_FOR]); 查成了就去掉 */
    private val unreachable = HashMap<String, Pair<String, Long>>()

    /** 各源最近一次答上来的时刻 (订阅判这一路打不开还是断网, 见 [answeredSince]) */
    private val answerTimes = SourceAnswerTimes()

    /** [sinceMillis] 以后有 [except] 以外的数据源的查询答上来过 (谁发的都算; 只在内存里, 不另发请求) */
    fun answeredSince(sinceMillis: Long, except: Set<String> = emptySet()): Boolean = answerTimes.answeredSince(sinceMillis, except)

    /**
     * 只看存着的: [query] 那个键存着的、晚于它要的时刻的结果 ([QueryState.Done], 没发请求); 没存着、存着的太旧为 null. 不排队、不发请求
     * (订阅照新偏好重挑版本只用存着的结果).
     */
    suspend fun stored(query: Query): QueryState? {
        if (query.what is QueryWhat.Latest) return null
        val stored = store.get(query.key)?.takeIf { it.fetchedAt >= query.fetchedAfter } ?: return null
        log.add(query.key, query.urgency, QueryLog.Event.FromStore, "stored only: fetchedAt=${stored.fetchedAt}, ${stored.media.size} media")
        return QueryState.Done(stored.toResult(), stored.fetchedAt, sent = false)
    }

    /** 提交 [query]; 给出这个查询 (按键, 同键的共用一份) 的状态. 这样交来的不会被自动撤 (见 [answer]) */
    fun submit(query: Query): StateFlow<QueryState> = synchronized(lock) {
        val (state, waiting) = enqueueLocked(query)
        waiting.submitted = true
        state
    }

    /**
     * 提交 [query] 并等这一次到头, 给出到头的状态 ([QueryState.isSettled]); 被撤回 ([withdraw]) 时为 [QueryState.Idle].
     * 并进在查的那一次时等它 (还没定下照什么答的, 带上这一次的 [Query.fetchedAfter]); 那一次答的结果早于它时等查完再查的那一次,
     * 不拿前一次的结果.
     *
     * 等的协程被取消时, 这一次再没人经 [answer] 等着、也没有经 [submit] 交来的, 就撤掉 (还没发的不发); 别人还在等时只是自己不等了.
     */
    suspend fun answer(query: Query): QueryState {
        val key = query.key
        val waiting = synchronized(lock) {
            enqueueLocked(query).second.also { it.waiters++ }
        }
        try {
            return waiting.answer.await()
        } finally {
            leave(key, waiting)
        }
    }

    private fun enqueueLocked(query: Query): Pair<StateFlow<QueryState>, Waiting> {
        val key = query.key
        val state = stateLocked(key)
        val current = running[key] ?: return state.asStateFlow() to startLocked(query, state, Waiting())
        val answersAt = current.answersAt
        val waiting = if (answersAt == null || answersAt >= query.fetchedAfter) {
            if (query.urgency < current.urgency.value) current.urgency.value = query.urgency
            // 还没定下照什么答: 带上这一次的「要晚于」, 不拿早于它的结果答
            if (answersAt == null && query.fetchedAfter > current.fetchedAfter) current.fetchedAfter = query.fetchedAfter
            log.add(key, query.urgency, QueryLog.Event.Merged, "into the running one")
            current.waiting
        } else {
            // 在查的那一次答的结果早于这次要的时刻: 查完再查一次
            val followUp = followUps[key]?.let { FollowUp(it.query.merged(query), it.waiting) } ?: FollowUp(query, Waiting())
            followUps[key] = followUp
            log.add(key, query.urgency, QueryLog.Event.Merged, "will run again after the running one")
            followUp.waiting
        }
        return state.asStateFlow() to waiting
    }

    /**
     * 经 [answer] 等着 [waiting] 的少了一个; 再没人等时撤掉它 (是查完再查的那一次就不再查; 是在查的那一次就停下). 有没有人等、让出 [key] 在同一次锁里定:
     * 同一刻又交来的要么赶在前面并进来 (就不撤), 要么另起一次, 不会并进停下的这一次.
     */
    private fun leave(key: QueryKey, waiting: Waiting) {
        val stopped = synchronized(lock) {
            waiting.waiters--
            if (waiting.answer.isCompleted || waiting.waiters > 0 || waiting.submitted) return
            val followUp = followUps[key]?.takeIf { it.waiting === waiting }
            if (followUp != null) {
                followUps.remove(key)
                log.add(key, followUp.query.urgency, QueryLog.Event.Withdrawn, "nobody waits for the run after the running one")
                return
            }
            val entry = running[key]?.takeIf { it.waiting === waiting } ?: return
            log.add(key, entry.urgency.value, QueryLog.Event.Withdrawn, "nobody waits")
            detachLocked(key, entry)
            entry
        }
        stopped.job.cancel()
    }

    /** 停下 [entry] 以前先让出 [key]: 之后交来的另起一次; 排在它后面的那一次当场开始 */
    private fun detachLocked(key: QueryKey, entry: Running) {
        if (running[key] !== entry) return
        running.remove(key)
        states[key]?.value = QueryState.Idle
        followUps.remove(key)?.let { startLocked(it.query, stateLocked(key), it.waiting) }
    }

    private fun startLocked(query: Query, state: MutableStateFlow<QueryState>, waiting: Waiting): Waiting {
        val key = query.key
        val answer = waiting.answer
        log.add(key, query.urgency, QueryLog.Event.Submitted, "fetchedAfter=${query.fetchedAfter}")
        // 等着的人别把上一次的结果当成这一次的
        state.value = QueryState.Submitted
        val entry = Running(query.urgency, query.fetchedAfter, waiting)
        running[key] = entry
        entry.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                process(query, state, entry)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 出错 (比如结果写不进盘) 也要到头, 等着的人才不会一直等
                state.value = QueryState.Failed(e.message ?: e::class.simpleName.orEmpty(), FailureKind.Error)
                log.add(key, entry.urgency.value, QueryLog.Event.Failed, "unexpected: $e")
            } finally {
                answer.complete(state.value)
                finished(key, entry)
            }
        }
        entry.job.start()
        return waiting
    }

    /** [key] 此刻的状态; 没提交过为 null */
    fun stateOf(key: QueryKey): StateFlow<QueryState>? = synchronized(lock) { states[key]?.asStateFlow() }

    /** 各查询此刻的状态, 从早到晚 */
    fun states(): Map<QueryKey, QueryState> = synchronized(lock) { states.mapValues { it.value.value } }

    /** 不要 [key] 了 (谁交的都不要了): 在查的停下 (已经发出的请求照完), 等着它的拿到 [QueryState.Idle] */
    fun withdraw(key: QueryKey) {
        val (entry, followUp) = synchronized(lock) {
            val followUp = followUps.remove(key)
            running[key]?.also { detachLocked(key, it) } to followUp
        }
        followUp?.waiting?.answer?.complete(QueryState.Idle)
        entry ?: return
        log.add(key, entry.urgency.value, QueryLog.Event.Withdrawn)
        entry.waiting.answer.complete(QueryState.Idle)
        entry.job.cancel()
    }

    /** 不要 [key] 存着的结果了 (下次真查); [key] 为 null 时全不要 */
    suspend fun forget(key: QueryKey?) {
        store.forget(key)
        synchronized(lock) {
            val targets = if (key == null) states.keys.toList() else listOf(key)
            for (target in targets) if (target !in running) states[target]?.value = QueryState.Idle
        }
    }

    /** 存着几个键、共多少字节 */
    suspend fun storeUsage(): Pair<Int, Long> = store.usage()

    /** 控制台: 一个站 (没有站的一个源算一个) 此刻的样子 */
    data class SiteStatus(
        val site: String,
        val sources: List<String>,
        val running: Boolean,
        val waiting: Int,
        val sentLastHour: Int,
        val coolingUntil: Long?,
    )

    /** 控制台: 启用着的源所在的各站: 在不在查、排着几个、这一小时真发了几次、冷却到几时 */
    suspend fun sites(): List<SiteStatus> {
        val used = budget.usage()
        return instances().filter { it.isEnabled }.groupBy { queueKeyOf(it) }.map { (queueKey, sources) ->
            val site = siteOf(sources.first())
            SiteStatus(
                site = queueKey,
                sources = sources.map { it.mediaSourceId }.distinct(),
                running = queue.isRunning(queueKey),
                waiting = queue.waitingOf(queueKey),
                sentLastHour = site?.let { used[it] } ?: 0,
                coolingUntil = site?.let { cooling?.coolingUntil(it) },
            )
        }
    }

    private suspend fun process(query: Query, state: MutableStateFlow<QueryState>, entry: Running) {
        val key = query.key
        val stored = if (query.what is QueryWhat.Latest) null else store.get(key)
        // 读存着的那一会儿里可能并进来要求更晚的: 照此刻最严的判, 判定了就在锁里定下照它答
        val fromStore = stored != null && synchronized(lock) {
            (stored.fetchedAt >= entry.fetchedAfter).also { fresh -> if (fresh) entry.answersAt = stored.fetchedAt }
        }
        if (stored != null && fromStore) {
            state.value = QueryState.Done(stored.toResult(), stored.fetchedAt, sent = false)
            log.add(key, entry.urgency.value, QueryLog.Event.FromStore, "fetchedAt=${stored.fetchedAt}, ${stored.media.size} media")
            return
        }
        val instance = instances().firstOrNull { it.mediaSourceId == query.sourceId && it.isEnabled } ?: run {
            state.value = QueryState.Failed("source ${query.sourceId} is not there or not enabled", FailureKind.Error)
            log.add(key, entry.urgency.value, QueryLog.Event.Failed, "source not enabled")
            return
        }
        // 源自己的属性, 不会自己放开: 不等
        if (MediaSourceTags.NO_BACKGROUND_QUERY in instance.config.tags && entry.urgency.value != Urgency.Interactive) {
            state.value = QueryState.NotAllowed("the source takes no background queries")
            log.add(key, entry.urgency.value, QueryLog.Event.NotAllowed, "no-background-query")
            return
        }
        val what = query.what
        if (what is QueryWhat.Location && !execution.canOpen(what.lineage)) {
            relocate(query, entry, state, "this source cannot open the place")
            return
        }
        val site = siteOf(instance)
        val queueKey = queueKeyOf(instance)
        // 报登录过期时换成报出来的那个网盘
        var driveId = driveIdOf(instance)
        while (true) {
            holds.awaitRelease(entry.urgency, driveId) { hold ->
                state.value = QueryState.Held(hold)
                log.add(key, entry.urgency.value, QueryLog.Event.Held, hold.toString())
            }
            val urgency = entry.urgency.value
            if (urgency != Urgency.Interactive) {
                unreachableOf(queueKey)?.let { (reason, until) ->
                    state.value = QueryState.Failed(reason, FailureKind.Unreachable)
                    log.add(key, urgency, QueryLog.Event.Failed, "the site was unreachable a moment ago, not sent until $until")
                    return
                }
            }
            if (site != null && urgency != Urgency.Interactive) {
                cooling?.coolingUntil(site)?.let { until ->
                    state.value = QueryState.Cooling(until)
                    log.add(key, urgency, QueryLog.Event.Cooling, "until $until, not sent")
                    return
                }
            }
            if (site != null) {
                budget.blockedUntil(site, urgency)?.let { until ->
                    state.value = QueryState.Held(QueryHold.Budget(until))
                    log.add(key, urgency, QueryLog.Event.Held, "budget until $until")
                    // 等到能发; 并进来更急的 (留给急的那几次它能用) 就当场重新看
                    withTimeoutOrNull((until - clock()).coerceAtLeast(0)) { entry.urgency.first { it != urgency } }
                    continue
                }
            }
            log.add(key, urgency, QueryLog.Event.Queued, queueKey)
            val attempt = queue.run(queueKey, entry.urgency, onPosition = { state.value = QueryState.Queued(it) }) {
                // 排队时挡、冷却可能又上来了: 轮到了再看一次, 不发就让出去
                val now = entry.urgency.value
                val held = holds.holdOf(now, driveId) != null
                val cooled = site != null && now != Urgency.Interactive && cooling?.coolingUntil(site) != null
                // 排着的时候同一个站刚连不上: 不发, 让出去 (再看一遍时照它答)
                val unreachableNow = now != Urgency.Interactive && unreachableOf(queueKey) != null
                if (held || cooled || unreachableNow) return@run null
                if (site != null) budget.recordSent(site)
                val sentAt = clock()
                // 发的这一刻定下: 带上此刻最严的「要晚于」(源里的内容缓存早于它时重开位置)
                val sending = synchronized(lock) {
                    entry.answersAt = sentAt
                    query.copy(fetchedAfter = entry.fetchedAfter)
                }
                state.value = QueryState.Running(emptyList())
                log.add(key, now, QueryLog.Event.Sent)
                sentAt to execution.run(sending, instance, site) { partial -> state.value = QueryState.Running(partial) }
            } ?: continue
            val (sentAt, outcome) = attempt
            if (outcome is QueryExecution.Outcome.DriveLogin) driveId = outcome.driveId
            rememberReachability(queueKey, outcome)
            answerTimes.record(query.sourceId, outcome, clock())
            val finished = settle(query, entry, state, stored, sentAt, outcome)
            if (finished) return
        }
    }

    /**
     * 真发一次连不上 (超时、站挂了、5xx) 的站, [UNREACHABLE_FOR] 以内不是用户按的查询不再发, 照这一次的原因答 —— 打开版本列表、后台的查询
     * 不一次次去撞同一个挂了的站; 用户按的照查. 查成了就不记.
     */
    private fun rememberReachability(queueKey: String, outcome: QueryExecution.Outcome) {
        when {
            outcome is QueryExecution.Outcome.Failed && outcome.kind == FailureKind.Unreachable ->
                synchronized(lock) { unreachable[queueKey] = outcome.reason to clock() + UNREACHABLE_FOR.inWholeMilliseconds }

            outcome is QueryExecution.Outcome.Found || outcome is QueryExecution.Outcome.Feed ->
                synchronized(lock) { unreachable.remove(queueKey) }
        }
    }

    /** [queueKey] 那个站刚连不上时那一次的原因与到几时为止; 没有或过了为 null */
    private fun unreachableOf(queueKey: String): Pair<String, Long>? = synchronized(lock) {
        val (reason, until) = unreachable[queueKey] ?: return@synchronized null
        if (clock() >= until) {
            unreachable.remove(queueKey)
            null
        } else {
            reason to until
        }
    }

    /** 处理真发一次的结果; 还要再来一轮 (网盘登录过期等放开) 时为 false */
    private suspend fun settle(
        query: Query,
        entry: Running,
        state: MutableStateFlow<QueryState>,
        previous: QueryResultStore.Stored?,
        sentAt: Long,
        outcome: QueryExecution.Outcome,
    ): Boolean {
        val key = query.key
        val took = clock() - sentAt
        when (outcome) {
            is QueryExecution.Outcome.Found -> {
                val request = query.requestOrNull()
                val what = query.what
                if (what is QueryWhat.Location && previous != null && episodesOf(outcome.media) < episodesOf(previous.media)) {
                    return relocate(query, entry, state, "fewer episodes than last time at the place")
                }
                val result = QueryResult.Found(outcome.media, request?.let(::episodesDigestOf).orEmpty())
                if (request != null) store.put(key, result, sentAt, request)
                state.value = QueryState.Done(result, sentAt, sent = true)
                log.add(key, entry.urgency.value, QueryLog.Event.Done, "${outcome.media.size} media in ${took}ms")
            }

            is QueryExecution.Outcome.Feed -> {
                state.value = QueryState.Done(outcome.result, sentAt, sent = true)
                log.add(key, entry.urgency.value, QueryLog.Event.Done, "${outcome.result.newTitles.size} new titles in ${took}ms")
            }

            is QueryExecution.Outcome.LocationGone -> return relocate(query, entry, state, outcome.reason)

            is QueryExecution.Outcome.Cooling -> {
                state.value = QueryState.Cooling(outcome.untilMillis)
                log.add(key, entry.urgency.value, QueryLog.Event.Cooling, "blocked, cooling until ${outcome.untilMillis}")
            }

            QueryExecution.Outcome.Captcha -> {
                state.value = QueryState.NeedsCaptcha
                log.add(key, entry.urgency.value, QueryLog.Event.Captcha)
            }

            is QueryExecution.Outcome.DriveLogin -> {
                holds.driveLoginExpired(outcome.driveId)
                log.add(key, entry.urgency.value, QueryLog.Event.Held, "drive ${outcome.driveId} needs login")
                return false
            }

            is QueryExecution.Outcome.Failed -> {
                state.value = QueryState.Failed(outcome.reason, outcome.kind)
                log.add(key, entry.urgency.value, QueryLog.Event.Failed, "${outcome.kind}: ${outcome.reason} after ${took}ms")
            }
        }
        return true
    }

    /** 记住的位置失效或打不开: 当场照搜索名对同一个源搜一次 (同这一次此刻的档), 结果并到 [query] 上 */
    private suspend fun relocate(query: Query, entry: Running, state: MutableStateFlow<QueryState>, reason: String): Boolean {
        val key = query.key
        val request = query.requestOrNull() ?: return true
        val urgency = entry.urgency.value
        log.add(key, urgency, QueryLog.Event.Relocated, reason)
        val search = Query(query.sourceId, QueryWhat.Search(request), synchronized(lock) { entry.fetchedAfter }, urgency)
        log.add(key, urgency, QueryLog.Event.Merged, "searching ${search.key} instead")
        val settled = answer(search)
        state.value = when (settled) {
            is QueryState.Done -> {
                val found = settled.result as? QueryResult.Found
                if (found != null) {
                    val relocated = found.copy(relocated = true)
                    store.put(key, relocated, settled.fetchedAt, request)
                    QueryState.Done(relocated, settled.fetchedAt, settled.sent)
                } else {
                    settled
                }
            }

            else -> settled
        }
        return true
    }

    private fun finished(key: QueryKey, entry: Running) = synchronized(lock) {
        // 停下的那一次已经让出来了 (见 [detachLocked]), 现在的 [key] 不是它的
        if (running[key] !== entry) return@synchronized
        running.remove(key)
        trimStatesLocked()
        val next = followUps.remove(key) ?: return@synchronized
        startLocked(next.query, stateLocked(key), next.waiting)
    }

    private fun stateLocked(key: QueryKey): MutableStateFlow<QueryState> =
        states.remove(key)?.also { states[key] = it } ?: MutableStateFlow<QueryState>(QueryState.Idle).also {
            states[key] = it
            trimStatesLocked()
        }

    /** 状态只留最近 [MAX_STATES] 个键 (在查的不丢) */
    private fun trimStatesLocked() {
        val iterator = states.keys.iterator()
        while (states.size > MAX_STATES && iterator.hasNext()) {
            if (iterator.next() !in running) iterator.remove()
        }
    }

    private companion object {
        const val MAX_STATES = 1000

        /** 连不上的站多久以内不是用户按的不再发: 打开版本列表、换偏好重挑、后台查询挨着来时不一次次撞同一个挂了的站 */
        val UNREACHABLE_FOR = 5.minutes

        /** 排队按站; 没有站的 (账号查的源、本地缓存) 一个源排一队 */
        fun queueKeyOf(instance: MediaSourceInstance): String = siteOf(instance) ?: "source:${instance.mediaSourceId}"

        fun Query.requestOrNull(): MediaFetchRequest? = when (val what = what) {
            is QueryWhat.Search -> what.request
            is QueryWhat.Location -> what.request
            QueryWhat.Latest -> null
        }

        /** 并进来的后一次: 档取急的, 时刻取晚的 */
        fun Query.merged(other: Query): Query = copy(
            urgency = if (other.urgency < urgency) other.urgency else urgency,
            fetchedAfter = maxOf(fetchedAfter, other.fetchedAfter),
        )

        fun episodesOf(media: List<Media>): Int = media.flatMap { it.episodeRange?.knownSorts.orEmpty() }.toSet().size
    }
}
