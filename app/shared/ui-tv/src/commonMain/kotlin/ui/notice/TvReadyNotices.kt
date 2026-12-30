/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.notice.Notice
import me.him188.ani.app.domain.subscription.schedule.BasicReminderPlan
import me.him188.ani.app.domain.subscription.schedule.basicReminderKey
import me.him188.ani.app.domain.tvremote.KnownTv
import me.him188.ani.app.domain.tvremote.TvReadyEpisodes
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNotice
import me.him188.ani.app.domain.tvremote.TvRemoteNotices
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.platform.BackgroundRefresh
import me.him188.ani.app.platform.SystemNotification
import me.him188.ani.app.platform.SystemNotificationSchedule
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.ui.downloads.tvSubscribeSortsText
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.touch_phone_tv_title
import me.him188.ani.app.ui.lang.touch_tv_ready_body
import me.him188.ani.app.ui.lang.touch_tv_ready_title
import me.him188.ani.app.ui.main.awaitTouchMain
import me.him188.ani.app.ui.subscription.touch.TouchReminderKeys
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.writeText
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 连着的电视把新剧集下好了, 手机与平板上发一条系统通知「第 N 集可以在电视上播放」, 点了直接在那台电视上播
 * (见 docs/contributing/code/notices.md 6A.4). 电视的别的通知不发系统通知.
 *
 * - 同一集只留一条: 占这部作品在系统通知里的那一格 ([TouchReminderKeys.slotOf]), 换掉这台设备自己的「已播出」; 还没到点的撤掉, 之后也不再排 ([withoutTold]).
 *   安卓平板自己的那一条由通知中心发, 说过的不再发 ([covers]); 平板自己也下好了的照发自己的, 不发电视的.
 * - 什么时候发: 应用不在前台、设置「系统通知」开着时新下好的. 在前台时弹应用里的横幅 (见 TouchTvNotices), 不发系统通知;
 *   在前台时已经列着的只记下, 不补发.
 * - 怎么知道: 有界面在看时跟着电视通知的轮询 ([TvRemoteNotices]); 不在前台时进程活着的每 [EVERY] 问一次,
 *   另外系统叫醒后台刷新时问一次 ([BackgroundRefresh]).
 * - 看完了 (电视上那一条没了) 或在哪看过那一条了, 从系统通知里拿掉.
 */
internal object TvReadyNotices {
    private const val MAX_RECORDS = 300

    /** 不在前台时隔多久问一次电视; 连不上电视 (不在家里) 时隔 [EVERY_UNREACHABLE] */
    private val EVERY = 5.minutes
    private val EVERY_UNREACHABLE = 30.minutes

    /** 刚起来的进程里, 连着哪台电视是从文件里读的 */
    private val LOAD_TIMEOUT = 5.seconds

    private val logger = logger<TvReadyNotices>()
    private val lock = Mutex()

    @Volatile
    private var file: SystemPath? = null

    /** 文件里本来有记录: 没有时 (头一回) 看到的都当作处理过 */
    @Volatile
    private var primed = false

    private val records = MutableStateFlow<List<TvReadyRecord>>(emptyList())

    /** 已经告诉过用户在电视上能播的那几集 (键见 [TvReadyRecord.key]) */
    val told: Flow<Set<String>> = records.map { list -> toldOf(list) }.distinctUntilChanged()

    private fun toldOf(list: List<TvReadyRecord>) = list.filter { it.told }.mapTo(HashSet()) { it.key }

    /** 开始: 记录存在 [recordFile]. 由 [TvSystemNotices.start] 调, 一个进程一次. */
    fun start(notifier: SystemNotifier, recordFile: SystemPath, enabled: Flow<Boolean>, scope: CoroutineScope) {
        val notices = GlobalKoin.getOrNull<TvRemoteNotices>() ?: return
        val link = GlobalKoin.getOrNull<TvRemoteLink>() ?: return
        val schedule = GlobalKoin.getOrNull<SystemNotificationSchedule>() ?: return
        file = recordFile
        primed = recordFile.exists()
        records.value = runCatching { recordFile.readText() }.getOrNull()?.let(::decodeTvReadyRecords).orEmpty()

        // 问一次电视, 有新下好的就发; 回问到了没有与给记录看的一句
        suspend fun check(): Pair<Boolean, String> {
            withTimeoutOrNull(LOAD_TIMEOUT) { link.loaded.first { it } }
            if (link.target.value == null) return false to "no tv"
            val ready = notices.refresh() ?: return false to "tv not read"
            val posted = sync(ready, post = enabled.first() && !notifier.appActive.value, schedule, link)
            return true to "ready ${ready.size}, posted $posted"
        }
        BackgroundRefresh.register(BackgroundRefresh.Job("tv-ready", BackgroundRefresh.Stage.Fetch) { check().second })
        scope.launch {
            combine(notices.ready.filterNotNull(), enabled, notifier.appActive) { ready, on, active -> ready to (on && !active) }
                .collect { (ready, post) -> sync(ready, post, schedule, link) }
        }
        scope.launch {
            // 在前台新来的弹了横幅 (见 TouchTvNotices): 也算告诉过了
            combine(notices.arrivals, TvNotices.bubbleEnabled) { arrivals, on -> if (on) arrivals.mapNotNull { it.ready } else emptyList() }
                .collect { shown -> if (shown.isNotEmpty()) tellHere(shown, schedule) }
        }
        scope.launch {
            notifier.appActive.collectLatest { active ->
                var reached = true
                while (!active) {
                    delay(if (reached) EVERY else EVERY_UNREACHABLE)
                    reached = check().first
                }
            }
        }
    }

    /** 照电视上此刻下好了的 ([ready]) 发 ([post] 时)、撤系统通知; 回发了几条. */
    private suspend fun sync(ready: List<TvRemoteNotice>, post: Boolean, schedule: SystemNotificationSchedule, link: TvRemoteLink): Int = lock.withLock {
        val inTray = schedule.shown(TvReadyKeys.PREFIX)
        val plan = planTvReady(ready, records.value, inTray.mapTo(HashSet()) { it.id }, downloadedHere(), post = post && primed)
        schedule.removeShown(inTray.filter { it.id in plan.remove })
        for (notice in plan.post) post(notice, schedule, link)
        update(plan.records)
        plan.post.size
    }

    private suspend fun tellHere(shown: List<TvReadyEpisodes>, schedule: SystemNotificationSchedule) = lock.withLock {
        for (ready in shown) schedule.cancel(ready.keys())
        update(records.value.telling(shown))
    }

    private suspend fun post(notice: TvRemoteNotice, schedule: SystemNotificationSchedule, link: TvRemoteLink) {
        val ready = notice.ready ?: return
        val tv = link.target.value?.root?.let { root -> link.known.value.firstOrNull { it.root == root } ?: KnownTv(root) } ?: return
        val slot = TouchReminderKeys.slotOf(ready.subjectId)
        // 换掉这部作品留着的那条; 安卓上同一格后发的会替换, iOS 上是同一组里的几条, 要拿掉
        schedule.cancel(ready.keys())
        schedule.removeShown((schedule.shown(TouchReminderKeys.PREFIX) + schedule.shown(TvReadyKeys.PREFIX)).filter { it.slot == slot })
        val id = TvReadyKeys.idOf(ready, currentTimeMillis())
        val sorts = tvSubscribeSortsText(ready.sorts, getStringOffMain(Lang.list_separator))
        val name = tv.name.ifBlank { getStringOffMain(Lang.touch_phone_tv_title) }
        schedule.post(
            SystemNotification(
                id = id,
                title = getStringOffMain(Lang.touch_tv_ready_title, notice.subject.orEmpty(), sorts),
                body = getStringOffMain(Lang.touch_tv_ready_body, name),
                group = slot,
                payload = TvReadyKeys.payloadOf(id, tv),
            ),
            slot,
        )
        logger.info { "Posted system notification $id: ready on the TV" }
    }

    /** 这台设备 (安卓平板) 自己也下好了的作品 */
    private fun downloadedHere(): Set<Int> = TvNotices.shown.value.orEmpty()
        .filter { it.kind === TvSubscribeNewEpisodeNotice }
        .mapNotNullTo(HashSet()) { TvSubscribeNewEpisodeNotice.readyOf(it.notice)?.subjectId }

    private fun update(new: List<TvReadyRecord>) {
        if (primed && new == records.value) return
        primed = true
        records.value = new.takeLast(MAX_RECORDS)
        file?.let { f -> runCatching { f.writeText(encodeTvReadyRecords(records.value)) } }
    }

    /** 播出提醒的计划 [plan] 去掉已经告诉过用户在电视上能播的 */
    fun withoutTold(plan: BasicReminderPlan): BasicReminderPlan {
        val told = toldOf(records.value)
        return plan.copy(upcoming = plan.upcoming.filterNot { reminder -> reminder.episodeIds.all { basicReminderKey(reminder.subjectId, it) in told } })
    }

    /** 这台设备自己的新剧集通知 [notice] 说的几集都已经告诉过用户在电视上能播 (自己也下好了的除外): 不再发、已经发的撤掉 */
    fun covers(notice: Notice, told: Set<String>): Boolean {
        if (told.isEmpty() || TvSubscribeNewEpisodeNotice.readyOf(notice) != null) return false
        val (subjectId, episodeIds) = TvSubscribeNewEpisodeNotice.episodesOf(notice) ?: return false
        return episodeIds.all { basicReminderKey(subjectId, it) in told }
    }

    /**
     * 点开的系统通知里 ([opened], 冷启动时点开的那条也在里面) 这一种的: 等主页起好了 (见 [awaitTouchMain]), 连上发通知的那台电视、打开「播放到电视」, 再打开那一集的播放页.
     * 那台电视已经从「电视」面板里删掉的只进详情页.
     */
    suspend fun openOnTv(opened: Flow<String>, navigator: AniNavigator, phone: Boolean) = opened.collectLatest { payload ->
        val target = TvReadyKeys.parse(payload) ?: return@collectLatest
        // 点开的那条会重放给后来的收集者 (见 SystemNotifier.opened): 一条只开一次
        if (payload == lastOpened) return@collectLatest
        navigator.awaitTouchMain(phone)
        lastOpened = payload
        val link = GlobalKoin.getOrNull<TvRemoteLink>()
        link?.loaded?.first { it }
        val tv = link?.known?.value?.firstOrNull { TvReadyKeys.isTv(it, target.tv) }
        logger.info { "Opened $payload, tv known: ${tv != null}" }
        if (link == null || tv == null) return@collectLatest navigator.navigateSubjectDetails(target.subjectId, placeholder = null)
        if (link.target.value?.root != tv.root) link.switchTo(tv.root)
        link.setEnabled(true)
        navigator.navigateEpisodeDetails(target.subjectId, target.episodeId)
    }

    @Volatile
    private var lastOpened: String? = null
}

/**
 * 记过的一集: [key] 同播出提醒的编号 ([basicReminderKey]); [told] = 告诉过用户在电视上能播 (发过系统通知、弹过横幅), false = 打开应用时已经下好的, 只记下.
 */
internal data class TvReadyRecord(val key: String, val told: Boolean)

internal class TvReadyPlan(val post: List<TvRemoteNotice>, val remove: Set<String>, val records: List<TvReadyRecord>)

/**
 * 电视上此刻下好了的 [ready] 里要发哪几条、留在系统通知里的 [inTray] (编号见 [TvReadyKeys.idOf]) 要撤哪几条.
 * 发 ([post] 时): 没看过、有一集没记过、不在这台设备自己下好了的作品 ([downloadedHere]) 里的. 撤: 那一集看完了、或那一条在哪看过了的.
 */
internal fun planTvReady(
    ready: List<TvRemoteNotice>,
    records: List<TvReadyRecord>,
    inTray: Set<String>,
    downloadedHere: Set<Int>,
    post: Boolean,
): TvReadyPlan {
    val known = records.mapTo(HashSet()) { it.key }
    val waiting = ready.filter { !it.seen && it.ready != null }
    val posting = if (!post) emptyList() else waiting.filter { notice ->
        val episodes = notice.ready!!
        episodes.subjectId !in downloadedHere && episodes.keys().any { it !in known }
    }
    val waitingKeys = waiting.flatMapTo(HashSet()) { it.ready!!.keys() }
    val remove = inTray.filterTo(HashSet()) { id -> TvReadyKeys.episodeOf(id)?.let { basicReminderKey(it.first, it.second) !in waitingKeys } != false }
    val seenNow = ready.flatMap { it.ready?.keys().orEmpty() }.filter { it !in known }.distinct().map { TvReadyRecord(it, told = false) }
    return TvReadyPlan(posting, remove, (records + seenNow).telling(posting.mapNotNull { it.ready }))
}

/** 记上 [shown] 这几集都告诉过用户了 */
internal fun List<TvReadyRecord>.telling(shown: List<TvReadyEpisodes>): List<TvReadyRecord> {
    val keys = shown.flatMapTo(LinkedHashSet()) { it.keys() }
    val known = mapTo(HashSet()) { it.key }
    return map { if (it.key in keys) it.copy(told = true) else it } + keys.filter { it !in known }.map { TvReadyRecord(it, told = true) }
}

internal fun TvReadyEpisodes.keys(): List<String> = episodeIds.map { basicReminderKey(subjectId, it) }

internal fun encodeTvReadyRecords(records: List<TvReadyRecord>): String = records.joinToString("\n") { (if (it.told) "1\t" else "0\t") + it.key }

internal fun decodeTvReadyRecords(text: String): List<TvReadyRecord> = text.lineSequence().mapNotNull { line ->
    val (told, key) = line.split('\t').takeIf { it.size == 2 } ?: return@mapNotNull null
    TvReadyRecord(key, told == "1")
}.toList()

/**
 * 这一种系统通知的编号 `tv-ready-<作品>-<这一批最早的一集>-<发的时刻>`, 与点开时交回来的 payload: 编号后面接 `@` 与是哪台电视 ([tvOf]).
 * 每发一次编号都不同: 点开过的编号不再打开第二次 (见 AndroidSystemNotifier.handleIntent).
 */
internal object TvReadyKeys {
    const val PREFIX = "tv-ready-"

    class Target(val subjectId: Int, val episodeId: Int, val tv: String)

    fun idOf(ready: TvReadyEpisodes, atMillis: Long): String = "$PREFIX${ready.subjectId}-${ready.episodeIds.first()}-$atMillis"

    fun payloadOf(id: String, tv: KnownTv): String = "$id@${tvOf(tv)}"

    /** 认一台电视: 它的设备编号 (换了 IP 照旧), 还没问到时是地址 */
    fun tvOf(tv: KnownTv): String = tv.tvId.ifEmpty { tv.host }

    /** [tv] 是不是 [tvOf] 说的那一台: 发的时候还没问到编号、写的是地址的也认 */
    fun isTv(tv: KnownTv, id: String): Boolean = tv.tvId == id || tv.host == id

    fun isPayload(payload: String): Boolean = payload.startsWith(PREFIX)

    fun parse(payload: String): Target? {
        val (subjectId, episodeId) = episodeOf(payload.substringBefore('@')) ?: return null
        return Target(subjectId, episodeId, payload.substringAfter('@', ""))
    }

    /** 从编号拆回作品与集; 不是这一种的为 null */
    fun episodeOf(id: String): Pair<Int, Int>? {
        if (!id.startsWith(PREFIX)) return null
        val parts = id.removePrefix(PREFIX).split('-')
        return Pair(parts.getOrNull(0)?.toIntOrNull() ?: return null, parts.getOrNull(1)?.toIntOrNull() ?: return null)
    }
}
