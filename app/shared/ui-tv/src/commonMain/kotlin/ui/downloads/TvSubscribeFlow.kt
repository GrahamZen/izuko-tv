/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.navigation.NavEntriesOnScreen
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenuItem
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.foundation.widgets.checkedSemantics
import me.him188.ani.app.ui.subscription.touch.rememberSubscribeToggle
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_subscribe
import me.him188.ani.app.ui.lang.tv_subscribe_toast_new_works_turned_off
import me.him188.ani.app.ui.lang.tv_subscribe_toast_onboarding_later
import me.him188.ani.app.ui.subscription.touch.rememberTouchSubscriptionsRailCount
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import me.him188.ani.app.domain.subscription.SubscriptionSettings

/**
 * 正在取消订阅的一部作品 (弹了确认的, 见 [TvSubscribeFlow.unsubscribe]):
 * [before] 在取消之前 (订阅页: 卡要离开海报墙, 焦点先躲开), [after] 在取消之后 (订阅详情: 离开这一页).
 * 订阅弹窗里去掉了订阅着的同系列的勾 (见 [TvSubscribeFlow.submit]) 时 [batch] 是去掉勾的那几部 (连 [subjectId] 在内, 名字 [titles]; 同系列已在弹窗里选过,
 * 确认上不出「同系列」那个勾选), 按「取消订阅」交给 [onConfirm] (连同弹窗上别的改动一起办); 平板「全部订阅」里多选了几部的也是 [batch];
 * 别的照 [TvSubscribeFlow.unsubscribeNow] 办. [followsSeries] = 订阅连同系列一起跟 (见 [TvSubscribeModel.followsSeries]): 新作通知自己跟着关, 确认上不问.
 */
internal data class TvUnsubscribeRequest(
    val subjectId: Int,
    val title: String,
    val before: () -> Unit,
    val after: () -> Unit,
    val batch: List<Int> = emptyList(),
    val titles: List<String> = emptyList(),
    val followsSeries: Boolean = false,
    val onConfirm: ((TvUnsubscribePlan) -> Unit)? = null,
)

/**
 * 点了「订阅」(或订阅详情的「订阅设置」、新作通知详情里的「编辑」; 读完开哪种见 [use]), 还在读播到哪、同系列的那一部 ([TvSubscribeFlow.loading]):
 * 名字 [title], 读的那一次 [job] (按返回时取消)
 */
@Immutable
internal data class TvSubscribeLoading(
    val subjectId: Int,
    val title: String,
    val job: Job?,
    val use: TvSubscribeDialogUse = TvSubscribeDialogUse.SUBSCRIBE,
)

/** 订阅的引导从哪进来的 (点「订阅」不进引导, 直接开订阅弹窗) */
internal enum class TvSubscribeOnboardingEntry {
    /** 首次引导走完时 (登录那一步改成本地用户要重启应用的, 重启以后) */
    FIRST_RUN,

    /** 更新后「本版新功能」关掉时 (每个档一次) */
    WHATS_NEW,

    /** 第一次打开订阅页 (这个档没看过引导第一页): 引导自己出现一次 */
    VISIT,

    /** 订阅页空页的「开始使用」 */
    PAGE,

    /** 设置「订阅方式」从「播出提醒」改成「跟踪版本」(没走完过跟踪版本的引导; 第 1 页选着跟踪版本的一张卡) */
    ADVANCED,
}

/**
 * 跳过 (第一页上的「跳过」、按返回, 什么都没设) 后要不要提示之后去哪设置: 引导自己出现的那几次 ([TvSubscribeOnboardingEntry.FIRST_RUN]、
 * [TvSubscribeOnboardingEntry.WHATS_NEW]、[TvSubscribeOnboardingEntry.VISIT]、[TvSubscribeOnboardingEntry.ADVANCED]), 之后不会再自己来. 在订阅页上点「开始使用」进来的不提示: 那颗按钮还在原处, 再点就是这一页.
 */
internal val TvSubscribeOnboardingEntry.remindsLater: Boolean get() = this != TvSubscribeOnboardingEntry.PAGE

/** 订阅的引导开着 (从 [entry] 进来的) */
@Immutable
internal data class TvSubscribeOnboardingRequest(val entry: TvSubscribeOnboardingEntry)

/**
 * 收藏菜单里的「订阅」、订阅详情里的按钮接到这里, 弹窗 ([TvSubscribeDialogs]) 开在主界面这一层: 菜单收起后还在, 用应用的主题.
 * 模型 (读订阅、引擎状态、配置) 第一次用到时才建, 冷启动不多读文件 (主界面起来几秒后侧边栏的红点会用到它, 见 [TvSubscribeFlowEffects]).
 *
 * @param tablet 平板 (触屏): 选着「播出提醒」时订阅页是 iPad 那一套 (见 TabletSubscriptionsPage)
 */
@Stable
class TvSubscribeFlow internal constructor(internal val scope: CoroutineScope, internal val tablet: Boolean = false) {
    internal val model: TvSubscribeModel by lazy { TvSubscribeModel(scope) }

    /**
     * 侧边栏列不列「订阅」(产品设计 4a B0.10、15): 平板总列 (一部都没订时页面上写怎么订). 电视上高级订阅 (「跟踪版本」) 总列; 基础订阅 (「播出提醒」)
     * 订着作品或开着新作通知时才列, 一部都没有时同没有这一页; 设置与订阅读出来之前不列 (读出来再加上, 不先列再撤).
     */
    internal val shownInRail: StateFlow<Boolean> by lazy {
        if (tablet) MutableStateFlow(true) else combine(model.config, model.subscriptions, model.newWorks) { config, subscriptions, newWorks ->
            config != null && (config.advancedOn || !subscriptions.isNullOrEmpty() || !newWorks.isNullOrEmpty())
        }.stateIn(scope, SharingStarted.Eagerly, false)
    }

    /**
     * 侧边栏「订阅」上的数字 (订阅页「连载中」里各部作品能看而没看的集数加起来, 见 [tvSubscribeRailCount]); 0 = 不画. 每分钟按此刻重算一次
     * (到点播出了新的一集).
     */
    internal val railCount: StateFlow<Int> by lazy {
        val minutes = flow {
            while (true) {
                emit(Clock.System.now())
                delay(TV_SUBSCRIBE_BADGE_TICK)
            }
        }
        combine(model.snapshot, model.locals, minutes) { snapshot, locals, now ->
            if (snapshot == null || locals == null) 0 else tvSubscribeRailCount(tvSubscribeCards(snapshot, locals, now, TimeZone.currentSystemDefault()))
        }.stateIn(scope, SharingStarted.Eagerly, 0)
    }

    /**
     * 开着的订阅弹窗 ([TvSubscribeDialogContent]), 最后一个在最上面; 空 = 没在订.
     * 每一层改了的都在它的请求里: 简介盖上来时它不画, 关掉时照原样回来 (见 [TvSubscribeDialogs]).
     */
    internal var requests: List<TvSubscribeDialogRequest> by mutableStateOf(emptyList())

    private var nextRequestId = 0L

    /** 订阅弹窗上改了一样 (那一层还开着时) */
    internal fun updateRequest(id: Long, transform: (TvSubscribeDialogRequest) -> TvSubscribeDialogRequest) {
        requests = requests.map { if (it.id == id) transform(it) else it }
    }

    /** 关掉一层订阅弹窗 (按返回不改; 按主按钮办之前) */
    internal fun closeRequest(id: Long) {
        requests = requests.filter { it.id != id }
    }

    /**
     * 订阅弹窗「同系列作品」那一排里长按一部看的简介 ([TvSeriesWorkIntroDialog]); null = 没开. 开着时那一层订阅弹窗不画,
     * 关掉回来焦点落回看的那一部.
     */
    internal var seriesIntro: TvSeriesIntroRequest? by mutableStateOf(null)

    /** 简介里的剧情简介与评分, 按作品记着 (取到的一直留着, 再长按同一部当场就有; 取不到的下回再取). 没有 = 还在取 */
    internal val introContents = mutableStateMapOf<Int, TvWorkIntroContent>()
    private var introJob: Job? = null

    /**
     * 订阅弹窗「同系列作品」那一排 ([parent] 那一层) 里长按了一部 [entry]: 开它的简介 ([openIntro]), 上下键在那一排的几部 [works] 里换;
     * 回来时焦点落回看的那一颗
     */
    internal fun openSeriesIntro(parent: Long, entry: TvSeriesEntry, works: List<TvSeriesEntry>) =
        openIntro(TvSeriesIntroRequest(entry, works, parent))

    /**
     * 开 [request] 的简介: 先取剧情简介 (最多等 [TV_SERIES_INTRO_WAIT]), 取到了再弹 —— 弹出来就是最终的样子, 不先转圈再撑开;
     * 等不到也弹, 简介那一块转圈, 取到后填进去 (弹窗定高, 见 [TvSeriesWorkIntroDialog]). 等的时候下面那一层照常画;
     * 用户关掉了那一层 (或开了别的一层) 就不弹.
     */
    private fun openIntro(request: TvSeriesIntroRequest) {
        introJob?.cancel()
        val layersBefore = requests.map { it.id }
        introJob = scope.launch {
            fetchIntroContent(request.entry.subjectId)?.let { fetch -> withTimeoutOrNull(TV_SERIES_INTRO_WAIT) { fetch.join() } }
            if (requests.map { it.id } != layersBefore) return@launch
            landIntro(request)
            seriesIntro = request
            prefetchIntroNeighbors(request)
        }
    }

    /** 简介按了返回: 关掉, 下面那一层回来, 焦点落回看的那一部 */
    internal fun closeSeriesIntro() {
        seriesIntro = null
    }

    /**
     * 简介里换部 (上下键、点翻页圆点; [by] = 往后几部, 负数往前; [held] = 按住的连发): 照轮播的换法换成那一排里的那一部
     * ([TvSeriesIntroRequest.neighbor]: 首尾循环, 按住的到头停住), 回来时焦点落它; 它的剧情简介当场去取 (没取到时那一块转圈),
     * 再前后一部 (首尾相接) 也先取上, 连着换时下一部当场就有
     */
    internal fun stepSeriesIntro(by: Int, held: Boolean) {
        val intro = seriesIntro ?: return
        val next = intro.neighbor(by, held) ?: return
        val moved = intro.copy(entry = next)
        landIntro(moved)
        seriesIntro = moved
        fetchIntroContent(next.subjectId)
        prefetchIntroNeighbors(moved)
    }

    /** [request] 那一部前后两部的剧情简介先取上 */
    private fun prefetchIntroNeighbors(request: TvSeriesIntroRequest) {
        request.neighbor(-1)?.let { fetchIntroContent(it.subjectId) }
        request.neighbor(1)?.let { fetchIntroContent(it.subjectId) }
    }

    /** 回来时焦点落在简介看的那一部上: 订阅弹窗「同系列作品」那一排的那一颗 */
    private fun landIntro(request: TvSeriesIntroRequest) {
        val chip = tvSubscribePickWorkId(request.entry.subjectId)
        updateRequest(request.parent) { it.copy(landing = chip) }
    }

    /** 简介里按了「选择」/「取消选择」: 同在那一排里按这一部 (换它的选中, 按订阅弹窗的主按钮时才办), 简介开着 */
    internal fun toggleFromIntro() {
        val intro = seriesIntro?.copy(fromDetails = false) ?: return
        seriesIntro = intro
        val subjectId = intro.entry.subjectId
        val subscribed = model.subscriptions.value?.keys.orEmpty()
        updateRequest(intro.parent) { it.copy(picks = it.picks.toggle(subjectId, subscribed)) }
    }

    /** 正在取剧情简介的几部 (连着按上下键时同一部不重复取) */
    private val introFetching = mutableMapOf<Int, Job>()

    /** 取 [subjectId] 的剧情简介与评分记进 [introContents] (取到过的不再取); 不用取时为 null, 正在取的给那一次 */
    internal fun fetchIntroContent(subjectId: Int): Job? {
        if (introContents[subjectId] is TvWorkIntroContent.Loaded) return null
        introFetching[subjectId]?.takeIf { it.isActive }?.let { return it }
        introContents.remove(subjectId)
        return scope.launch {
            introContents[subjectId] = model.subjectIntroOf(subjectId)?.let { TvWorkIntroContent.Loaded(it.summary, it.ratingInfo) } ?: TvWorkIntroContent.Failed
        }.also { introFetching[subjectId] = it }
    }

    /**
     * 简介里按了「查看详情」时收起来的 (每进一层详情一份, 见 [openWorkDetails]): 那一刻开着的订阅弹窗与简介在详情页上不画 ([tvSubscribeLayerOf]),
     * 开着的、选着的、落点都留着; 退回进详情页之前那一页时照原样回来 (简介还开着). 详情页上新开的订阅弹窗、转圈、取消订阅的确认不在里面, 照常画.
     */
    internal var parks: List<TvSubscribePark> by mutableStateOf(emptyList())
        private set

    /** 有收起来的 ([parks]): 逐部查看 (两个入口的都收) 在详情页上撤掉窗口, 引导不画 */
    internal val away: Boolean get() = parks.isNotEmpty()

    /** 这一串关过几次 ([closeSeriesChain]: 从详情页去了别处): 开着的确认弹窗照它跟着关掉 */
    internal var chainCloses: Int by mutableIntStateOf(0)
        private set

    /**
     * 简介里的「查看详情」: 进 [subjectId] 的详情页, 此刻开着的订阅弹窗与简介收起来 ([parks], 简介先拿下来, 详情页上再开的简介不顶掉它).
     * 页面栈退回原来那么深时: 还是原来那一页就放回去 (简介还开着), 等详情页的退场转场画完再出来 ([NavEntriesOnScreen.leaving],
     * 不叠在正在淡出的详情页上); 是别的页了 (从详情页去了别处) 就把这一串关掉 ([closeSeriesChain]), 免得在别的页面上冒出来.
     */
    internal fun openWorkDetails(subjectId: Int) {
        val navigator = navigator ?: return
        val depth = navigator.backStack.size
        val origin = navigator.backStack.lastOrNull()
        val park = tvSubscribeParkOf(parks, requests.map { it.id }, seriesIntro)
        parks = parks + park
        seriesIntro = null
        navigator.navigateSubjectDetails(subjectId, null)
        scope.launch {
            snapshotFlow { navigator.backStack.size }.first { it <= depth }
            if (navigator.backStack.size == depth && navigator.backStack.lastOrNull() == origin) {
                withTimeoutOrNull(TV_SUBSCRIBE_DETAILS_EXIT_WAIT_MILLIS) { snapshotFlow { NavEntriesOnScreen.leaving }.first { !it } }
                parks = parks - park
                seriesIntro = park.intro
            } else {
                closeSeriesChain()
            }
        }
    }

    /** 简介里按了「查看详情」: 进那一部的详情页 ([openWorkDetails]), 退回来时焦点落回「查看详情」 */
    internal fun openIntroDetails() {
        val intro = seriesIntro ?: return
        seriesIntro = intro.copy(fromDetails = true)
        openWorkDetails(intro.entry.subjectId)
    }

    /** 关掉这一串订阅弹窗: 订阅弹窗与盖在上面的简介; 开着的确认弹窗照 [chainCloses] 跟着关 */
    private fun closeSeriesChain() {
        seriesIntro = null
        requests = emptyList()
        chainCloses++
        parks = emptyList()
    }

    /** 开着的取消订阅确认; null = 没在取消 */
    internal var unsubscribing: TvUnsubscribeRequest? by mutableStateOf(null)

    /** 开着的引导; null = 没在走 */
    internal var onboarding: TvSubscribeOnboardingRequest? by mutableStateOf(null)

    /** 冷启动过去了, 侧边栏可以读订阅了 (见 [TvSubscribeFlowEffects]) */
    internal var warmedUp: Boolean by mutableStateOf(false)

    internal companion object {
        /** 主界面挂着的那一份与它的提示 (控制台的调试入口直接打开流程用, 见 `RemoteDebugSubscribeFlow`); 没挂着为 null */
        @Volatile
        var active: Pair<TvSubscribeFlow, Toaster>? = null
    }

    /**
     * 点了「订阅」(或「订阅设置」、新作通知的「编辑」)、还在读这部作品播到哪与同系列的那一部 (见 [subscribe]): 读出来之前弹窗只转圈
     * ([TvSubscribeLoadingDialog]), 不能选; null = 没在读.
     */
    internal var loading: TvSubscribeLoading? by mutableStateOf(null)

    /** 读的时候按了返回: 不开了 */
    internal fun cancelLoading() {
        loading?.job?.cancel()
        loading = null
    }

    /**
     * 读 [read] 打开前要读的: 过了 [TV_SUBSCRIBE_SPINNER_DELAY] 还没读完才出转圈的那一个 ([loading]; 标题同读完要开的那一种 [use], 名字 [title]
     * 到那时才取), 读得快的不闪. 按返回取消这一次 ([cancelLoading]).
     */
    private suspend fun <T> CoroutineScope.reading(subjectId: Int, use: TvSubscribeDialogUse, title: suspend () -> String, read: suspend () -> T): T {
        val job = coroutineContext.job
        val spinner = launch {
            delay(TV_SUBSCRIBE_SPINNER_DELAY)
            loading = TvSubscribeLoading(subjectId, title(), job, use)
        }
        try {
            return read()
        } finally {
            spinner.cancel()
            if (loading?.job === job) loading = null
        }
    }

    /**
     * 新作通知详情里的「编辑」: 开 [watch] 那个系列的订阅弹窗 ([TvSubscribeDialogUse.SERIES]; 认系列的那一部自己也是一颗胶囊),
     * 一并取同系列作品 (至多多等 [TV_SUBSCRIBE_SERIES_WAIT], 「同系列作品」那一行一打开就是定好的样子). 按返回不开.
     */
    internal fun openNewWorksSeries(watch: NewWorksWatch): Job = scope.launch {
        reading(watch.seriesId, TvSubscribeDialogUse.SERIES, { watch.name }) { prefetchSeries(watch.seriesId) }
        requests = requests + TvSubscribeDialogRequest(nextRequestId++, TvSubscribeDialogUse.SERIES, watch.seriesId, watch.name)
    }

    /**
     * 关掉 [watch] 那一份新作通知 (它的详情里「关闭新作通知」): 不确认 (不丢东西), 订阅着的作品不受影响; 弹一条提示, 办完叫 [after].
     */
    internal fun turnOffNewWorks(watch: NewWorksWatch, toaster: Toaster, after: () -> Unit = {}) {
        scope.launch {
            if (model.turnOffNewWorks(watch.seriesId)) {
                toaster.toast(getStringOffMain(Lang.tv_subscribe_toast_new_works_turned_off, watch.name))
            }
            after()
        }
    }

    /**
     * 点了「订阅」(收藏菜单、通知; 产品设计「订阅弹窗」): 先读这部作品播到哪 ([readFacts]) 与同系列作品 (至多多等 [TV_SUBSCRIBE_SERIES_WAIT],
     * 弹窗一打开「同系列作品」那一行就是定好的样子), 读出来之前只转圈、不能选 ([reading]), 再弹订阅弹窗 ([TvSubscribeDialogUse.SUBSCRIBE]).
     * 读不出来的 (没网) 照样弹, 标题下那一行不写. 已经订阅着的不动.
     */
    internal fun subscribe(subjectId: Int, title: String, toaster: Toaster): Job = scope.launch {
        if (model.isSubscribed(subjectId) != false) return@launch
        // 基础订阅一按就订, 不弹订阅弹窗 (产品设计 4a)
        if (tvSubscribeBasicSubscribe(model, subjectId, title, toaster)) return@launch
        val (facts, downloads) = reading(subjectId, TvSubscribeDialogUse.SUBSCRIBE, { title.ifEmpty { model.titleOf(subjectId) } }) {
            val series = async { prefetchSeries(subjectId) }
            val facts = readFacts(subjectId)
            // 分集读出来以后: 订上的话自动下载几集 (弹窗底下写; 不联网, 读本地的分集与本机的各份)
            val downloads = withTimeoutOrNull(TV_SUBSCRIBE_READ_LIMIT) { model.subscribeDownloadPreview(subjectId) }
            series.join()
            facts to downloads
        }
        requests = requests + TvSubscribeDialogRequest(
            nextRequestId++, TvSubscribeDialogUse.SUBSCRIBE, subjectId, title.ifEmpty { facts.title }, facts.airing, facts.airDate,
            nothingToLookFor = facts.nothingToLookFor,
            downloadPreview = downloads,
        )
    }

    /** 取 [subjectId] 的同系列作品, 至多等 [TV_SUBSCRIBE_SERIES_WAIT] 读完 (记进 [TvSubscribeSeriesSeen.process], 弹窗里当场就有) */
    private suspend fun prefetchSeries(subjectId: Int) {
        withTimeoutOrNull(TV_SUBSCRIBE_SERIES_WAIT) {
            TvSubscribeSeriesSeen.process.flowOf(subjectId, delayMillis = 0) { id -> model.seriesWorksOf(id) }.first { it.complete }
        }
    }

    /** 订阅前要读的: 这部作品播到哪 ([subscribeFacts]; 本地没有分集的先取一次), 至多等 [TV_SUBSCRIBE_READ_LIMIT]; 读不出来的当未完结 */
    private suspend fun readFacts(subjectId: Int): TvSubscribeFacts =
        withTimeoutOrNull(TV_SUBSCRIBE_READ_LIMIT) { model.subscribeFacts(subjectId) } ?: TvSubscribeFacts(null, null, PackedDate.Invalid, "")

    /**
     * 订阅弹窗上按了主按钮: 去掉了订阅着的同系列的勾 (= 取消订阅它们) 而「操作前确认 · 取消订阅」开着时, 先弹取消订阅的确认 ([TvUnsubscribeConfirmDialog],
     * 盖在这一层上: 列要取消的几部、停下几集, 可勾删除下载), 确认了才办 ([apply]), 按「取消」回到订阅弹窗、改了的都在; 关着或没去掉勾的直接办.
     * 什么都没改的只关掉.
     */
    internal fun submit(request: TvSubscribeDialogRequest, outcome: TvSubscribeOutcome, newWorks: TvNewWorksSeries, toaster: Toaster) {
        if (outcome.unchanged) {
            closeRequest(request.id)
            return
        }
        if (outcome.removed.isEmpty()) {
            apply(request, outcome, newWorks, toaster, TvUnsubscribePlan(emptyList()))
            return
        }
        scope.launch {
            if (!model.confirms.filterNotNull().first().unsubscribe) {
                apply(request, outcome, newWorks, toaster, TvUnsubscribePlan(outcome.removed))
                return@launch
            }
            val titles = outcome.removed.map { model.titleOf(it) }
            unsubscribing = TvUnsubscribeRequest(
                outcome.removed.first(), titles.first(), before = {}, after = {}, batch = outcome.removed, titles = titles,
                onConfirm = { plan ->
                    unsubscribing = null
                    apply(request, outcome, newWorks, toaster, plan)
                },
            )
        }
    }

    /**
     * 照 [outcome] 办订阅弹窗上改了的, 关掉这一层 ([tvSubscribeSubmit]): 不用联网的先办 —— 去掉勾的照 [unsubscribe] 取消订阅
     * (没下完的停下; 下好的保留, 确认上勾了删除的删 [TvUnsubscribePlan.deleting]), 新作通知照勾的打开或关掉 ([newWorks] 认是哪个系列);
     * 再把这一部自己与选中的同系列整批交出去订上 ([TvSubscribeOutcome.subscribing]: 先都排进队, 关窗以后中途切档重启也接着办;
     * 后台查版本, 定下后进「已查到版本」). 都办完弹一条提示写办成了的 ([tvSubscribeSubmitToast]). 写不进的 (订阅文件写不进这类) 接住、接着办别的,
     * 提示末尾写其余的暂时无法保存; 别处已经先办了的 (先订上了、已经取消了) 不算办成也不算失败. 读写订阅都在这里, 弹窗只给 [outcome].
     */
    private fun apply(request: TvSubscribeDialogRequest, outcome: TvSubscribeOutcome, newWorks: TvNewWorksSeries, toaster: Toaster, unsubscribe: TvUnsubscribePlan) {
        closeRequest(request.id)
        scope.launch {
            val done = tvSubscribeSubmit(submitOps, request.subjectId, outcome, newWorks, unsubscribe) { tvSubscribeFlowLogger.info { it } }
            val subscribed = done.subscribed
            val self = outcome.subscribesSelf && request.subjectId in subscribed
            val added = outcome.added.count { it in subscribed }
            val name = if (self) request.title.ifEmpty { model.titleOf(request.subjectId) } else ""
            val text = tvSubscribeSubmitToast(
                self, name, added, done.removed.size, if (done.newWorksDone) outcome.newWorks else TvNewWorksChange.NONE, done.failed,
                behind = backgroundBehind(subscribed),
                nothingToLookFor = request.nothingToLookFor,
                others = model.nothingToLookForAmong(subscribed.keys - request.subjectId),
                deleted = done.deleted,
                notDeleted = done.notDeleted,
                // 照「播出后」通知: 这一部自己订上的照它自己 (提示里那一句说的是它), 只订了同系列的照都是不是
                aired = (if (self) listOf(request.subjectId) else subscribed.keys).let { ids -> ids.isNotEmpty() && model.airedOnlyCount(ids) == ids.size },
            )
            if (text != null) toaster.toast(text)
        }
    }

    /** 订阅弹窗办事 ([tvSubscribeSubmit]) 接到订阅模型上 */
    private val submitOps = object : TvSubscribeSubmitOps {
        override suspend fun subscribeAll(subjectIds: List<Int>) = model.subscribeAll(subjectIds)
        override suspend fun unsubscribe(subjectId: Int) = model.unsubscribe(subjectId)
        override suspend fun deleteCopies(keys: Collection<MediaCacheKey>) = model.deleteCopies(keys)
        override fun subscribedNow(subjectId: Int) = model.subscribedNow(subjectId)
        override suspend fun turnOnNewWorks(subjectId: Int, fallbackName: String): Any? = model.turnOnNewWorks(subjectId, fallbackName)
        override suspend fun turnOffNewWorks(seriesId: Int) = model.turnOffNewWorks(seriesId)
    }

    /**
     * 刚订上 [subscribed] (作品 → 属于已完结那一类) 时, 后台订上的还有几部在这一批里查着 ([tvSubscribeBackgroundBatch]): 它们查完之前
     * 「已查到版本」不弹横幅, 提示里写一句 ([tvSubscribeLaterText]). 读不出来的算 0.
     */
    private suspend fun backgroundBehind(subscribed: Map<Int, Boolean>): Int {
        if (subscribed.isEmpty()) return 0
        return tvSubscribeBackgroundBatch(model.pickingNow(), model.importsUnsettledNow(), except = subscribed.keys)
    }

    /**
     * 订阅详情的「订阅设置」: 同点「订阅」先读这部作品播到哪与同系列作品 ([reading]), 读出来开那一层 ([TvSubscribeDialogUse.SETTINGS]). 按返回不开.
     */
    internal fun openSettings(subjectId: Int, title: String): Job = scope.launch {
        val name = title.ifEmpty { model.titleOf(subjectId) }
        val facts = reading(subjectId, TvSubscribeDialogUse.SETTINGS, { name }) {
            val series = async { prefetchSeries(subjectId) }
            readFacts(subjectId).also { series.join() }
        }
        requests = requests + TvSubscribeDialogRequest(
            nextRequestId++, TvSubscribeDialogUse.SETTINGS, subjectId, name.ifEmpty { facts.title }, facts.airing, facts.airDate,
        )
    }

    /**
     * 取消订阅 [subjectId] (收藏菜单里打着勾的「订阅」、订阅详情里的按钮). 取消订阅的确认开着时
     * (设置「操作前确认」) 先弹确认 ([TvUnsubscribeConfirmDialog]; 先读同系列作品, 至多等 [TV_SUBSCRIBE_SERIES_WAIT]: 「同系列」那个勾选一打开就在),
     * 关着时直接取消这一部、保留下载 ([unsubscribeNow]); [alwaysConfirm] = 不论开没开都先弹确认 (这台设备上改收藏接上联动的, 按返回就当没发生).
     * 没订阅着的不动. [before] / [after] 见 [TvUnsubscribeRequest].
     */
    internal fun unsubscribe(
        subjectId: Int,
        title: String,
        toaster: Toaster,
        before: () -> Unit = {},
        after: () -> Unit = {},
        alwaysConfirm: Boolean = false,
    ): Job {
        return scope.launch {
            if (model.isSubscribed(subjectId) != true) return@launch
            if (alwaysConfirm || model.confirms.filterNotNull().first().unsubscribe) {
                val name = title.ifEmpty { model.titleOf(subjectId) }
                prefetchSeries(subjectId)
                unsubscribing = TvUnsubscribeRequest(subjectId, name, before, after, followsSeries = model.followsSeries())
            } else {
                unsubscribeNow(subjectId, toaster, before, after)
            }
        }
    }

    /**
     * 一次取消订阅 [works] (作品 → 名字; 平板「全部订阅」里多选的): 只有一部时同 [unsubscribe]; 几部时取消订阅的确认开着就先弹一次确认
     * (写是哪几部), 关着直接取消. 取消以后叫 [after].
     */
    internal fun unsubscribeAll(works: Map<Int, String>, toaster: Toaster, after: () -> Unit = {}): Job {
        val ids = works.keys.toList()
        if (ids.size == 1) return unsubscribe(ids.single(), works.getValue(ids.single()), toaster, after = after)
        return scope.launch {
            if (ids.isEmpty()) return@launch
            if (model.confirms.filterNotNull().first().unsubscribe) {
                val titles = works.map { (id, title) -> title.ifEmpty { model.titleOf(id) } }
                unsubscribing = TvUnsubscribeRequest(ids.first(), titles.first(), {}, after, batch = ids, titles = titles, followsSeries = model.followsSeries())
            } else {
                unsubscribeNow(ids.first(), toaster, {}, after, TvUnsubscribePlan(ids))
            }
        }
    }

    /**
     * 照 [plan] 取消订阅 (默认只取消 [subjectId]; [TvSubscribeModel.unsubscribe]: 没下完的停下, 下好的留在本机), 弹一条提示 ([tvUnsubscribeToast]).
     * 关掉取消订阅的确认. 确认上勾了的: 同系列那几部一起取消、这个系列的新作通知关掉 ([TvUnsubscribePlan.turnOffNewWorks]); 勾了删除时确认上数到的那几份
     * 交给下载那边删 (别的用户档也订阅着时对它们一样生效; 删不成下载那边自己再删). 提示照取消成了的部数说.
     */
    internal fun unsubscribeNow(
        subjectId: Int,
        toaster: Toaster,
        before: () -> Unit,
        after: () -> Unit,
        plan: TvUnsubscribePlan = TvUnsubscribePlan.only(subjectId),
    ) {
        unsubscribing = null
        before()
        scope.launch {
            val done = plan.subjects.filter { id -> model.unsubscribe(id) }
            // 取消成了的那几部勾了删除的: 当场删 (同缓存页), 没删成的提示里说
            val notDeleted = model.deleteCopies(done.flatMap { plan.deleting[it].orEmpty().values.flatten() })
            val deleted = tvUnsubscribeDeletedOf(plan.deleting, done, notDeleted)
            val newWorksOff = plan.turnOffNewWorks?.let { model.turnOffNewWorks(it) } == true
            toaster.toast(tvUnsubscribeToast(done.size, deleted.deleted.takeIf { it > 0 }, newWorksOff, deleted.notDeleted))
        }
        after()
    }

    /** 主界面的导航 (这一层在导航之外, 见 [TvSubscribeFlowEffects]); 还没挂上为 null */
    internal var navigator: AniNavigator? = null

    /** 进 [subjectId] 的订阅详情 (电视详情页圆钮行里的「订阅详情」, 见 [TvSubscribeDetailCapsule]; 单独一页, 见 `TvSubscriptionDetailPage`; 已在返回栈里的回到它, 见 [openSubscriptionDetail]) */
    internal fun openDetail(subjectId: Int) {
        navigator?.openSubscriptionDetail(subjectId)
    }

    /**
     * 要开下载弹窗的那一部 (控制台的 `what=downloads`): 订阅详情显示着它时开它的「下载」([TvSubscribeHeroDialog.Downloads]) 并清掉; null = 没有.
     */
    internal var downloadsRequested: Int? by mutableStateOf(null)

    /** 进 [subjectId] 的订阅详情并打开它的下载弹窗 (同按了「下载」) */
    internal fun openDownloads(subjectId: Int) {
        openDetail(subjectId)
        downloadsRequested = subjectId
    }

    /** 订阅页空页的「开始使用」 */
    internal fun startOnboarding() {
        onboarding = TvSubscribeOnboardingRequest(TvSubscribeOnboardingEntry.PAGE)
    }

    /**
     * 第一次打开订阅页 (这个档没看过引导第一页、也没走过引导): 引导自己出现一次 (产品设计「设置」末尾). 已经开着的不再开;
     * 看过第一页 (使用、跳过、按返回都算) 就记下, 之后不再自己出现.
     */
    internal fun introOnFirstVisit() {
        if (onboarding == null) onboarding = TvSubscribeOnboardingRequest(TvSubscribeOnboardingEntry.VISIT)
    }

    /** 设置「订阅方式」刚改成「跟踪版本」: 没走完过跟踪版本的引导 (走完播出提醒那条不算) 的接上引导 (产品设计 15); 已经开着的不再开 */
    internal fun introOnAdvanced() {
        scope.launch {
            if (model.onboarded.filterNotNull().first()) return@launch
            if (onboarding == null) onboarding = TvSubscribeOnboardingRequest(TvSubscribeOnboardingEntry.ADVANCED)
        }
    }

    /** 前一层 (「本版新功能」、首次引导) 接手时在等引导的窗口画出来 (见 [openCovering]) */
    private var onboardingCovered: CompletableDeferred<Unit>? = null

    /** 从首次引导接过来的那一次引导关掉时叫 (见 [introAfterFirstRun]) */
    private var firstRunSettled: (() -> Unit)? = null

    /** 这个档没看过引导第 1 页、也没走过引导 (引导该自己出现一次) */
    private suspend fun introDue(): Boolean = !model.introduced.filterNotNull().first() && !model.onboarded.filterNotNull().first()

    /**
     * 更新后「本版新功能」要关了: 这个档没看过引导第 1 页也没走过引导时接上它 (两种订阅方式都是), 等它的窗口画出来才返回
     * (「本版新功能」那一页一直盖着, 中间不露出主页; 见 [openCovering]).
     */
    suspend fun introAfterWhatsNew() {
        // 已经开着 (首次引导刚接上的) 不再开一次
        if (introDue() && onboarding == null) openCovering(TvSubscribeOnboardingEntry.WHATS_NEW)
    }

    /**
     * 首次引导走完了 (登录那一步改成本地用户、重启过来的, 在重启以后): 这个档没看过引导第 1 页也没走过引导时接上它 (两种订阅方式都是),
     * 等它的窗口画出来才返回 (首次引导那一层一直盖着, 中间不露出主页; 见 [openCovering]). 接上的引导关掉、或用不着接时叫 [settled]
     * (记下接过了, 之后不再接). [hasGuide] = 这里画得出引导; 手机没有这套界面, 开了也画不出来, 等它关掉的 ([awaitOnboardingClosed]) 会一直等,
     * 所以直接算接过了.
     */
    suspend fun introAfterFirstRun(hasGuide: Boolean, settled: () -> Unit) {
        if (!hasGuide || !introDue() || onboarding != null) {
            settled()
            return
        }
        firstRunSettled = settled
        openCovering(TvSubscribeOnboardingEntry.FIRST_RUN)
    }

    /** 等开着的引导关掉 (没开着的直接返回): 进应用时排在它后面的几层 (控制台二维码弹窗、通知横幅) 等它 */
    suspend fun awaitOnboardingClosed() {
        snapshotFlow { onboarding }.first { it == null }
    }

    /** 开引导 (从 [entry] 进来), 等它的窗口画出来才返回 (前一层一直盖着, 中间不露出主页; 至多等 [TV_SUBSCRIBE_INTRO_COVER_WAIT]) */
    private suspend fun openCovering(entry: TvSubscribeOnboardingEntry) {
        val covered = CompletableDeferred<Unit>()
        onboardingCovered = covered
        onboarding = TvSubscribeOnboardingRequest(entry)
        withTimeoutOrNull(TV_SUBSCRIBE_INTRO_COVER_WAIT) { covered.await() }
        onboardingCovered = null
    }

    /** 引导的窗口画出来了 (进场动画也放完了) */
    internal fun onboardingShown() {
        onboardingCovered?.complete(Unit)
    }

    /**
     * 引导的结果 (存下的已在引导里存好), 关掉引导. 「本版新功能」之后那一次在第一页按返回的 (什么都没设) 提示一句之后去哪设置
     * ([remindsLater]: 订阅页空着时的「开始使用」, 已有收藏在设置里导入).
     */
    internal fun onboardingDone(request: TvSubscribeOnboardingRequest, outcome: TvSubscribeOnboardingOutcome, toaster: Toaster) {
        onboarding = null
        if (request.entry == TvSubscribeOnboardingEntry.FIRST_RUN) {
            firstRunSettled?.invoke()
            firstRunSettled = null
        }
        scope.launch {
            when (outcome) {
                TvSubscribeOnboardingOutcome.FINISHED -> Unit
                TvSubscribeOnboardingOutcome.LATER -> if (request.entry.remindsLater) toaster.toast(getStringOffMain(Lang.tv_subscribe_toast_onboarding_later))
            }
        }
    }
}

val LocalTvSubscribeFlow: ProvidableCompositionLocal<TvSubscribeFlow?> = staticCompositionLocalOf { null }

/** [tablet] = 平板 (触屏), 见 [TvSubscribeFlow] */
@Composable
fun rememberTvSubscribeFlow(tablet: Boolean): TvSubscribeFlow {
    val scope = rememberCoroutineScope()
    return remember { TvSubscribeFlow(scope, tablet) }
}

/**
 * 订阅的弹窗、引导与开机后的准备: 挂在主界面这一层 (同页面里调整入口的编辑窗口). [navigator] 是主界面的导航 (这一层在导航之外, 读不到
 * LocalNavigator), 详情页收藏钮菜单里的「订阅详情」用它进订阅详情 ([TvSubscribeFlow.navigator]).
 */
@Composable
fun TvSubscribeFlowEffects(flow: TvSubscribeFlow, navigator: AniNavigator? = null) {
    SideEffect { flow.navigator = navigator }
    // 冷启动过了再读订阅与引擎状态 (侧边栏的点、长按菜单要用)
    LaunchedEffect(flow) {
        delay(TV_SUBSCRIBE_FLOW_WARMUP)
        flow.warmedUp = true
        // 弹窗里「说明」开没开先读好: 第一个弹窗打开的第一帧就照它画
        TvOptionHelpStore.warmUp()
        // 订着的作品哪一集的看过状态一变 (详情页、继续观看上手动标的, 别的设备同步来的): 当场重读, 侧边栏「订阅」上的数字跟上
        launch { tvSubscribeWatchedChanges(flow.model, GlobalKoin.get<SubjectCollectionRepository>()).collect { flow.model.reloadSubjects() } }
        // 看了一集 (播放记录一变) 重读订了的番的本地条目: 侧边栏「下好了没看」的点当场跟上, 不等引擎下一轮
        GlobalKoin.get<EpisodePlayHistoryRepository>().allHistoriesFlow.drop(1).collectLatest {
            delay(TV_SUBSCRIBE_WATCHED_RELOAD_DELAY)
            flow.model.reloadSubjects()
        }
    }
    val toaster = LocalToaster.current
    DisposableEffect(flow, toaster) {
        TvSubscribeFlow.active = flow to toaster
        onDispose { if (TvSubscribeFlow.active?.first === flow) TvSubscribeFlow.active = null }
    }
    TvSubscribeDialogs(flow)
}

/**
 * 收藏菜单 (长按海报、电视详情页与播放器的收藏钮) 最前面的「订阅」(产品设计「入口」), 这部作品订阅着时后面打勾 (菜单画选中的那个勾, 同收藏状态):
 * 没订阅时点了开订阅弹窗 (见 [TvSubscribeFlow.subscribe]); 订阅着时点了取消订阅 ([TvSubscribeFlow.unsubscribe], 确认照设置) —— 按错了再点一下就回去了.
 * 没有订阅弹窗的地方 (手机、iPad) 点了直接订上或取消 (见 [rememberSubscribeToggle]). 触屏的详情页与播放页不用它: 「订阅」是收藏旁边单独的一颗.
 * 进订阅详情不在菜单里: 电视详情页圆钮行里的「订阅详情」([TvSubscribeDetailCapsule]), 海报墙上订阅页的卡就是它.
 * 订阅还没读出来时不出 (免得把订阅着的当成没订的再订一次). 选了先动作再收起菜单 ([onDismissRequest]).
 */
@Composable
internal fun TvSubscribeMenuItem(subjectId: Int, title: String?, onDismissRequest: () -> Unit) {
    val subscribe = rememberSubscribeToggle(subjectId, title) ?: return
    AniDropdownMenuItem(
        text = { Text(stringResource(Lang.tv_subscribe_subscribe)) },
        leadingIcon = { Icon(subscribe.icon, null) },
        selected = subscribe.subscribed,
        onClick = {
            subscribe.toggle()
            onDismissRequest()
        },
        modifier = Modifier.checkedSemantics(subscribe.subscribed),
    )
}

/**
 * 侧边栏「订阅」图标右上角的数字 (见 [tvSubscribeRailCount]): 订阅页「连载中」里各部作品能看而没看的集数加起来, 0 = 不画.
 * 要处理的事、自动下载暂停不在这里: 它们是通知 (侧边栏「通知」上的数字). 订阅页是 iPad 那一套的地方 (iPad、选着「播出提醒」的平板)
 * 是动态里的条数, 见 [rememberTouchSubscriptionsRailCount].
 */
@Composable
fun rememberTvSubscribeRailCount(): Int {
    val flow = LocalTvSubscribeFlow.current ?: return rememberTouchSubscriptionsRailCount()
    return when {
        !flow.warmedUp -> 0
        flow.tablet && flow.model.rememberBasicSubscription() -> rememberTouchSubscriptionsRailCount()
        else -> flow.railCount.collectAsState().value
    }
}

private val tvSubscribeFlowLogger = logger<TvSubscribeFlow>()

/** 前一层 (「本版新功能」、首次引导) 等引导的窗口画出来至多这么久 (画不出来也不能一直盖着) */
private val TV_SUBSCRIBE_INTRO_COVER_WAIT = 3.seconds

/**
 * 点「订阅」后读这部播到哪过了这么久还没读出来才出转圈 (见 [TvSubscribeFlow.subscribe]; 别的弹窗读数据同样, 见 [TvSubscribeWaiting]):
 * 本地有条目时一两百毫秒就读完, 不闪一下转圈
 */
internal val TV_SUBSCRIBE_SPINNER_DELAY = 300.milliseconds

/**
 * 点「订阅」后同系列作品至多多等这么久 (与播到哪一起读, 见 [TvSubscribeFlow.subscribe]): 读出来了弹窗「同系列」那一行一打开就是定好的样子;
 * 再读不出来那一行先写在读 (见 [TvSubscribeDialogContent])
 */
private val TV_SUBSCRIBE_SERIES_WAIT = 1.seconds

/**
 * 点「订阅」后读这部播到哪至多等这么久 (要现取条目的没收藏过的番一般几秒): 再读不出来照未完结弹 (见 [TvSubscribeFlow.readFacts])
 */
private val TV_SUBSCRIBE_READ_LIMIT = 15.seconds

/** 主界面起来后过这么久才读订阅 (冷启动最忙) */
private val TV_SUBSCRIBE_FLOW_WARMUP = 3.seconds

/** 播放记录变了 (看着一集每分钟记一次) 等这么久再重读本地条目: 连着几次只读一次 */
private val TV_SUBSCRIBE_WATCHED_RELOAD_DELAY = 2.seconds

/** 侧边栏「订阅」的数字隔这么久按此刻重算一次 */
private val TV_SUBSCRIBE_BADGE_TICK = 1.minutes

/** 从详情页回来时等它退场画完最多等多久 (转场不到一秒; 过了就照常出来) */
private const val TV_SUBSCRIBE_DETAILS_EXIT_WAIT_MILLIS = 3000L
