/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.episode.EpisodeTimeHints
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeRequest
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeUseCase
import me.him188.ani.app.domain.subscription.SubscriptionAutomation
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionFollowSeries
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.schedule.BasicReminders
import me.him188.ani.app.domain.subscription.withWatchedHere
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.DevSwitches
import me.him188.ani.app.platform.SystemNotification
import me.him188.ani.app.platform.SystemNotificationAuthorization
import me.him188.ani.app.platform.SystemNotificationSchedule
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.platform.isFoldableDevice
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_failed
import me.him188.ani.app.ui.lang.touch_subscribe_feed_refresh_failed
import me.him188.ani.app.ui.lang.touch_subscribe_reminder_title
import me.him188.ani.app.ui.lang.touch_subscribe_reminder_title_finale
import me.him188.ani.app.ui.notice.TvReadyNotices
import me.him188.ani.app.ui.lang.touch_subscribe_subscribed
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_failed
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribed
import me.him188.ani.app.ui.lang.tv_notice_subscribe_new_episode_aired
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 订阅着的作品 ([subscribed], 后订的在前) 与其中读出来了的那几部此刻的样子 ([lines], 同样的先后);
 * [feed] 订阅页的动态 (见 [touchFeedItems]), [subjects] 动态顶上那一排头像 (见 [touchFeedSubjects]);
 * [infos] 读出来了的那几部的条目与分集 (点简介开单集介绍时用).
 */
internal data class TouchSubscriptionsState(
    val subscribed: List<Int>,
    val lines: List<TouchSubscriptionLine>,
    val feed: List<TouchFeedItem>,
    val subjects: List<TouchFeedSubject>,
    val infos: Map<Int, SubjectCollectionInfo>,
)

/**
 * 手机与 iPad 的基础订阅 (没有电视那套订阅界面的地方, 见 TouchSubscriptionReminderHost; 设计文档 4a「手机与 iPad」): 订与取消、订阅页的数据、
 * 到点的系统通知. 整个进程一份. 选着「播出提醒」的安卓平板用同样的订阅页 (见 TabletSubscriptionsPage), 只用这里的数据、刷新与「看过」:
 * 订与取消走 TvSubscribeFlow, 提醒由通知中心发.
 *
 * - 订: [SubscriptionFollowSeries.subscribe] (基础订阅: 不下载、播出后通知; 连同所在系列的新作通知一起开, 取消时系列一部不剩就一起关),
 *   第一次订上、系统还没问过通知权限时请宿主出说明框 ([permissionAsk]);
 *   这台设备的数据照高级订阅时 (从电视迁来的) 宿主一起来就切回基础 ([ensureBasic]);
 * - 数据: 订着的作品各自的条目与分集 (本地有就是本地的), 每分钟按此刻重算, 各站点开播时刻读出来了 ([EpisodeTimeHints]) 当场重算;
 * - 通知: 宿主在应用回到前台、订阅或看过的集变了时 [reconcile]: 照 [BasicReminders.plan] 排接下来几集的到点系统通知,
 *   撤掉不再要的, 清掉看过的、不订了的 (见 [touchReminderActions]).
 */
internal object TouchSubscriptions {
    private val logger = logger<TouchSubscriptions>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 宿主在: 订阅的新集由这边排成系统通知, 通知中心转系统通知的那一路不再转订阅的那两种 (见 TvSystemNotices) */
    val active = MutableStateFlow(false)

    /** 请宿主出通知权限的说明框 (第一次订上、系统还没问过时) */
    val permissionAsk = MutableStateFlow(false)

    /** 请宿主问一句再取消: 单独取消的那一部在电视上开着自动下载 (见 [TouchSubscriptionTvCancelDialog]) */
    val tvCancelAsk = MutableStateFlow<TouchTvCancelAsk?>(null)

    /** 系统里这个应用的通知关着 (问过被拒, 或在系统设置里关了); 宿主回到前台时重读 ([refreshAuthorization]) */
    val notificationsOff = MutableStateFlow(false)

    /** 动态刷新的转圈 ([refresh]): 至多转一秒, 停了以后没取完的还在后台取 */
    val refreshing = MutableStateFlow(false)

    /** 动态刷新完了几轮 ([refresh]): 宿主借它照新的分集再对一遍提醒, 订阅页借它把上次没取到剧照的那几部再取一次 */
    val refreshed = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<TouchSubscriptionsState?> by lazy {
        val reads = GlobalKoin.getOrNull<SubscriptionReads>()
        val repository = GlobalKoin.getOrNull<SubjectCollectionRepository>()
        val source: Flow<TouchSubscriptionsState> = if (reads == null || repository == null) {
            flowOf(TouchSubscriptionsState(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap()))
        } else {
            reads.subscriptionsFlow
                // 订着的作品, 后订的在前
                .map { subjects -> subjects.values.sortedByDescending { it.actedAt }.map { it.subjectId } }
                .distinctUntilChanged()
                .flatMapLatest { subscribed ->
                    // 没收藏的作品看过的集记在本机 (见 SubscriptionReads.watchedHereFlow): 并上它, 看过的从动态里拿掉、算进没看几集
                    infosOf(subscribed, repository).combine(reads.watchedHereFlow) { infos, watched ->
                        subscribed to infos.map { it?.withWatchedHere(watched[it.subjectId]) }
                    }
                }
                .combine(combine(minuteTicks(), EpisodeTimeHints.hints) { now, _ -> now }) { (subscribed, infos), now ->
                    val read = infos.filterNotNull()
                    val feed = touchFeedItems(read, subscribed.toSet(), now)
                    TouchSubscriptionsState(
                        subscribed = subscribed,
                        lines = read.map { touchSubscriptionLine(it, now) },
                        feed = feed,
                        subjects = touchFeedSubjects(read, subscribed, feed, now),
                        infos = read.associateBy { it.subjectId },
                    )
                }
        }
        source.stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)
    }

    private fun infosOf(ids: List<Int>, repository: SubjectCollectionRepository): Flow<List<SubjectCollectionInfo?>> {
        if (ids.isEmpty()) return flowOf(emptyList())
        // 读不出来的那一部 (断网、条目没了) 先空着, 别的照出
        return combine(
            ids.map { id ->
                repository.subjectCollectionFlow(id).keepReading(refreshed) { e ->
                    logger.warn(e) { "Basic subscription: failed to read subject $id" }
                }
            },
        ) { it.toList() }
    }

    private fun minuteTicks(): Flow<Long> = flow {
        while (true) {
            emit(Clock.System.now().toEpochMilliseconds())
            delay(1.minutes)
        }
    }

    /**
     * 一次取消订阅 [subjectIds] 这几部 (「全部订阅」页多选后, 或 [tvCancelAsk] 确定后: 都问过了), 同 [setSubscribed] 的取消 (系列一部都不订着了新作通知一起关):
     * 跑在这一份自己的线上, 一部一部取消, 全做完提示一句; 有没取消成的就提示没取消成.
     */
    fun unsubscribeAll(subjectIds: Collection<Int>, toaster: Toaster) {
        if (subjectIds.isEmpty()) return
        scope.launch {
            val follow = GlobalKoin.getOrNull<SubscriptionFollowSeries>() ?: return@launch
            var failed = 0
            for (subjectId in subjectIds) {
                try {
                    follow.unsubscribe(subjectId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                    logger.warn(e) { "Basic subscription: failed to unsubscribe $subjectId" }
                }
            }
            logger.info { "Basic subscription: unsubscribed ${subjectIds.size - failed}/${subjectIds.size} (${subjectIds.joinToString()})" }
            toast(toaster, getStringOffMain(if (failed == 0) Lang.touch_subscribe_unsubscribed else Lang.touch_subscribe_unsubscribe_failed))
        }
    }

    /**
     * 订上 ([subscribe] = true) 或取消 [subjectId], 连同它所在系列的新作通知一起 (见 [SubscriptionFollowSeries]: 订上就开, 这个系列一部都不订着了就关);
     * [name] 是作品名 (系列关系表还认不出时当系列名), 空着时从本机库里读。跑在这一份自己的线上 (菜单收起了照样做完), 做完提示一句.
     * 取消的那部在电视上开着自动下载时先请宿主问一句 ([tvCancelAsk]), 确定了才取消.
     */
    fun setSubscribed(subjectId: Int, subscribe: Boolean, toaster: Toaster, name: String? = null) {
        scope.launch {
            val follow = GlobalKoin.getOrNull<SubscriptionFollowSeries>() ?: return@launch
            try {
                if (subscribe) {
                    val result = follow.subscribe(subjectId, name?.takeIf { it.isNotBlank() } ?: localNameOf(subjectId))
                    logger.info { "Basic subscription: subscribe $subjectId -> $result" }
                    if (!result.subscribed) return@launch toast(toaster, getStringOffMain(Lang.touch_subscribe_failed))
                    toast(toaster, getStringOffMain(Lang.touch_subscribe_subscribed))
                    askPermissionIfNeeded()
                } else {
                    if (subjectId in subscriptionsDownloadingOnTv()) {
                        tvCancelAsk.value = TouchTvCancelAsk(subjectId, name?.takeIf { it.isNotBlank() } ?: localNameOf(subjectId), toaster)
                        return@launch
                    }
                    follow.unsubscribe(subjectId)
                    logger.info { "Basic subscription: unsubscribed $subjectId" }
                    toast(toaster, getStringOffMain(Lang.touch_subscribe_unsubscribed))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Basic subscription: failed to change $subjectId (subscribe=$subscribe)" }
                toast(toaster, getStringOffMain(if (subscribe) Lang.touch_subscribe_failed else Lang.touch_subscribe_unsubscribe_failed))
            }
        }
    }

    /**
     * 动态里点「看过」: 把 [episodeId] 标成看过 (同详情页选集里的看过, 有账号的写进收藏); 写成了这一张就从动态里拿掉 (见 [touchFeedItems]).
     * 跑在这一份自己的线上, 没写成提示一句.
     */
    fun markWatched(subjectId: Int, episodeId: Int, toaster: Toaster) {
        scope.launch {
            val setCollectionType = GlobalKoin.getOrNull<SetEpisodeCollectionTypeUseCase>() ?: return@launch
            val error = setCollectionType.invokeSafe(SetEpisodeCollectionTypeRequest(subjectId, episodeId, UnifiedCollectionType.DONE))
            logger.info { "Basic subscription feed: marked $subjectId/$episodeId watched (error=$error)" }
            if (error != null) withContext(Dispatchers.Main) { toaster.showLoadError(error) }
        }
    }

    /**
     * 刷新动态 (下拉, 或动态已在顶上时再点一下底栏的「订阅」): 订着的每一部重取一次分集与自己的看过状态
     * ([SubjectCollectionRepository.refreshEpisodeProgress], 每部至多一次请求, 见 [TouchFeedRefresh]), 改了的播出日期、新加的集、在别处看过的集都对上;
     * 页面跟着本地库的变化更新. 转圈 ([refreshing]) 等到没播完的都取过了就停, 至多一秒 (见 [awaitFeedRefreshSpin]), 其余的在后台取完.
     * 全部取完 [refreshed] 加一; 一部都没取成 (多半没网) 时提示一句. 还在转圈时不另起一轮; 上一轮在后台没取完时又刷新的, 在取的接着等, 不重发.
     */
    fun refresh(toaster: Toaster) {
        if (!refreshing.compareAndSet(expect = false, update = true)) return
        val airingDone = CompletableDeferred<Unit>()
        scope.launch {
            try {
                refreshAll(airingDone, toaster)
            } finally {
                airingDone.complete(Unit)
                refreshed.update { it + 1 }
            }
        }
        scope.launch {
            try {
                awaitFeedRefreshSpin(airingDone)
            } finally {
                refreshing.value = false
            }
        }
    }

    private suspend fun refreshAll(airingDone: CompletableDeferred<Unit>, toaster: Toaster) {
        val reads = GlobalKoin.getOrNull<SubscriptionReads>() ?: return
        val repository = GlobalKoin.getOrNull<SubjectCollectionRepository>() ?: return
        refreshAuthorization()
        val ids = reads.subscriptionsFlow.first().values.map { it.subjectId }
        if (ids.isEmpty()) return
        val finished = state.value?.lines.orEmpty().filter { it.finished }.mapTo(HashSet()) { it.subjectId }
        val refresh = TouchFeedRefresh(
            fetchedAt = { repository.collectionFetchedAtOffline(it)?.episodesMillis },
            fetch = { refreshOne(repository, it) },
            now = { Clock.System.now().toEpochMilliseconds() },
        )
        val done = refresh.run(ids, finished, airingDone)
        logger.info { "Basic subscription feed: refreshed $done/${ids.size}" }
        checkSeries()
        if (done == 0) toast(toaster, getStringOffMain(Lang.touch_subscribe_feed_refresh_failed))
    }

    /**
     * 对一次订着的作品所在的系列有没有新作 ([SubscriptionAutomation.checkSeries]: 只读本机的系列关系表, 不发请求): 下拉刷新、回到前台时调,
     * 不等它每天那一轮 (手机上打开往往不到它起来后的第一轮)。
     */
    suspend fun checkSeries() {
        val automation = GlobalKoin.getOrNull<SubscriptionAutomation>() ?: return
        try {
            val found = automation.checkSeries()
            if (found.isNotEmpty()) logger.info { "Basic subscription: series check found ${found.size}" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Basic subscription: series check failed" }
        }
    }

    /** 本机库里 [subjectId] 的作品名 (订阅时没给名字的那几处用; 读不到为空) */
    private suspend fun localNameOf(subjectId: Int): String {
        val repository = GlobalKoin.getOrNull<SubjectCollectionRepository>() ?: return ""
        return try {
            withTimeoutOrNull(LOCAL_NAME_TIMEOUT) { repository.subjectCollectionFlow(subjectId).first().subjectInfo.displayName }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Basic subscription: failed to read the name of $subjectId" }
            ""
        }
    }

    /** 刷新 ([refresh]) 的转圈该停时在主线程调 [done] (原生画的页面收起它自己的转圈); 没在转时当场调 */
    fun refreshDone(done: () -> Unit) {
        scope.launch {
            refreshing.first { !it }
            withContext(Dispatchers.Main) { done() }
        }
    }

    private suspend fun refreshOne(repository: SubjectCollectionRepository, subjectId: Int): Boolean = try {
        repository.refreshEpisodeProgress(subjectId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.warn(e) { "Basic subscription feed: failed to refresh $subjectId" }
        false
    }

    /** 提示在主线程上弹 (安卓的 Toast 只能在主线程建) */
    private suspend fun toast(toaster: Toaster, text: String) = withContext(Dispatchers.Main) { toaster.toast(text) }

    private suspend fun askPermissionIfNeeded() {
        val notifier = GlobalKoin.getOrNull<SystemNotifier>() ?: return
        if (notifier.authorization() == SystemNotificationAuthorization.NotDetermined) permissionAsk.value = true
    }

    /** 说明框上点了「继续」: 向系统要权限 (系统弹框问用户) */
    suspend fun requestPermission() {
        permissionAsk.value = false
        val notifier = GlobalKoin.getOrNull<SystemNotifier>() ?: return
        val granted = notifier.requestAuthorization()
        logger.info { "Basic subscription: notification permission granted=$granted" }
        refreshAuthorization()
    }

    suspend fun refreshAuthorization() {
        val notifier = GlobalKoin.getOrNull<SystemNotifier>() ?: return
        notificationsOff.value = notifier.authorization() == SystemNotificationAuthorization.Denied
    }

    /**
     * 手机与 iPad 只有基础订阅: 这台设备的数据照高级订阅时 (从电视迁来的) 切回基础. 切的时候开着自动下载的那几部照 O4 关掉下载
     * (这里本来也不下载). 宿主起来时调一次. 折叠屏不切: 展开时是平板, 高级订阅是在那边选的, 合上时不能替用户关掉下载.
     */
    suspend fun ensureBasic() {
        if (isFoldableDevice()) return
        val reads = GlobalKoin.getOrNull<SubscriptionReads>() ?: return
        val commands = GlobalKoin.getOrNull<SubscriptionCommands>() ?: return
        if (!reads.settings().advanced) return
        val changed = commands.setAdvanced(false)
        logger.info { "Basic subscription: this device was on advanced subscription, switched to basic (changed=$changed)" }
    }

    private val reconciling = Mutex()

    /**
     * 照 [BasicReminders.plan] 跟系统里排着的、留着的对一遍 (见 [touchReminderActions]); [subscribed] 此刻订着的作品, [titles] 各部的名字
     * (通知标题写它). 同时只有一次; 算不出计划 (读不了订阅) 时什么都不动.
     */
    suspend fun reconcile(subscribed: Set<Int>, titles: Map<Int, String>) = reconciling.withLock {
        val schedule = GlobalKoin.getOrNull<SystemNotificationSchedule>() ?: return@withLock
        val reminders = GlobalKoin.getOrNull<BasicReminders>() ?: return@withLock
        val plan = try {
            TvReadyNotices.withoutTold(reminders.plan()) // 已经告诉过在电视上能播的不再说「已播出」
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withLock logger.warn(e) { "Basic subscription: failed to plan reminders" }
        }
        val pending = schedule.pending(TouchReminderKeys.PREFIX)
        val shown = schedule.shown(TouchReminderKeys.PREFIX)
        val actions = touchReminderActions(plan, subscribed, pending, shown)
        schedule.cancel(actions.cancel)
        schedule.removeShown(actions.removeShown)
        val body = getStringOffMain(Lang.tv_notice_subscribe_new_episode_aired)
        val testSeconds = DevSwitches.touchReminderTestSeconds.value
        val now = Clock.System.now().toEpochMilliseconds()
        val times = mutableListOf<String>()
        for ((index, reminder) in actions.schedule.withIndex()) {
            val title = getStringOffMain(
                if (reminder.final) Lang.touch_subscribe_reminder_title_finale else Lang.touch_subscribe_reminder_title,
                titles[reminder.subjectId].orEmpty(), reminderSorts(reminder),
            )
            val slot = TouchReminderKeys.slotOf(reminder.subjectId)
            val at = if (testSeconds > 0f) now + (testSeconds * 1000).toLong() + index * 2_000L else reminder.atMillis
            schedule.schedule(SystemNotification(reminder.key, title, body, group = slot, payload = reminder.key), at, slot)
            times += "${reminder.subjectId}#${reminderSorts(reminder)} ${reminderClock(at)}"
        }
        logger.info {
            "Basic subscription reminders: ${actions.schedule.size} scheduled, ${actions.cancel.size} cancelled, " +
                "${actions.removeShown.size} cleared (${subscribed.size} subscribed)"
        }
        if (times.isNotEmpty()) logger.info { "Basic subscription reminder times: ${times.joinToString()}" }
    }
}

/** 订阅时从本机库读作品名最多等这么久 */
private val LOCAL_NAME_TIMEOUT = 3.seconds
