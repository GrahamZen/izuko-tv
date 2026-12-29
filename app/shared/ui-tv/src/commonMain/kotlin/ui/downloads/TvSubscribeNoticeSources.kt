/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Immutable
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.media.player.PlaybackActivity
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.view.SubscriptionLiveView
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.subject.collection.isHiddenNsfw
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.domain.subscription.airing
import me.him188.ani.app.domain.subscription.NewEpisodeNoticeTiming
import me.him188.ani.app.domain.subscription.NoDownloadNotice
import me.him188.ani.datasources.api.PackedDate

/** 一部卡住了集的订阅作品: 名字 [title] 与卡住的那几集 [attention] (见 [tvSubscribeAttention]) */
@Immutable
internal data class TvSubscribePendingWork(val subjectId: Int, val title: String, val attention: TvSubscribeAttention)

/**
 * 通知要的订阅此刻的样子: 「已查到版本」里的各部 [reviews] ([tvSubscribeReviewItems])、收藏通知的各部 [asks] ([tvSubscribeCollectionAskItems], 两侧)、
 * 要处理的作品 [pending] (照订阅着的先后, 一部作品一种原因一项) 与下载被设备、账号或网络的事挡着的原因 [pause] (整机的事; 没有为 null)
 * 及它挡着这个档的几部几集 [held], 再加追平的作品新出的剧集 [newEpisodes] (一部作品至多一条, 见 [tvSubscribeNewEpisodes]);
 * 一次订上的这一批还有没查完的 [reviewHeld] (「已查到版本」都有了首轮结论再算新的, 见 [tvSubscribeReviewHeld])、查完了也没有满足版本偏好的各部 [missing].
 * 基础订阅只有 [newEpisodes] 与 [asks] (产品设计 4a B0.6).
 */
@Immutable
internal data class TvSubscribeNoticeState(
    val reviews: List<TvSubscribeReviewItem> = emptyList(),
    val asks: List<TvSubscribeCollectionAskItem> = emptyList(),
    val pending: List<TvSubscribePendingWork> = emptyList(),
    val pause: DevicePause? = null,
    val held: TvSubscribeHeld = TvSubscribeHeld(),
    val newEpisodes: List<TvSubscribeNewEpisodes> = emptyList(),
    val reviewHeld: Boolean = false,
    val missing: List<TvSubscribeMissingItem> = emptyList(),
)

/** 一部订阅着的作品通知里写的名字: 本地条目的; 没读到为 null (先不列, 读出来就有) */
internal fun TvSubscribeSnapshot.titleOf(subjectId: Int): String? = subjects[subjectId]?.title?.ifBlank { null }

/**
 * 「已查到版本」里的各部 (有了用的那一路、还没看过, [TvSubscribeSnapshot.news]), 写成通知右栏一部一行要的 ([TvSubscribeReviewItem]):
 * 版本照订阅的版本行, 本机有这部下好的正片 ([downloaded]: 本机那一路里有的作品, 见 [TvSubscribeModel.localRoutes]) 时标「已有下载」, 下不下照这部的下载开关,
 * 自动下载的写已播出要下而还没下好的几集 (领域层算的 SubjectStatus.toDownload; 还没算出来的不写集数).
 * 不再订阅的、NSFW 设为隐藏的、名字还没读出来的不列.
 */
internal fun tvSubscribeReviewItems(snapshot: TvSubscribeSnapshot, downloaded: Map<Int, Int> = emptyMap()): List<TvSubscribeReviewItem> =
    snapshot.news.mapNotNull { (subjectId, foundAt) ->
        val subscribed = snapshot.of(subjectId)?.takeIf { it.follow } ?: return@mapNotNull null
        val subscription = subscribed.subscription
        val version = subscription.version.inUse ?: return@mapNotNull null
        if (subscribed.info?.isHiddenNsfw() == true) return@mapNotNull null
        val title = snapshot.titleOf(subjectId) ?: return@mapNotNull null
        TvSubscribeReviewItem(
            subjectId = subjectId,
            title = title,
            finished = subscription.subscription.finished,
            foundAtMillis = foundAt,
            mode = subscription.version.mode,
            version = version,
            download = subscription.autoDownload,
            episodes = snapshot.status?.subjects?.get(subjectId)?.toDownload?.takeIf { subscription.autoDownload },
            downloadedEpisodes = downloaded[subjectId] ?: 0,
        )
    }

/**
 * 卡住了集的订阅作品, 一部一项 (同订阅页卡上那一行的判定 [tvSubscribeAttention]; NSFW 设为隐藏的不算).
 * 名字照卡上的: 本地条目的, 没读到的先不列 (读出来就有).
 */
internal fun tvSubscribePendingWorks(snapshot: TvSubscribeSnapshot): List<TvSubscribePendingWork> =
    snapshot.all.mapNotNull { subscribed ->
        if (subscribed.info?.isHiddenNsfw() == true) return@mapNotNull null
        val attention = tvSubscribeAttention(subscribed) ?: return@mapNotNull null
        val subjectId = subscribed.subjectId
        val title = snapshot.titleOf(subjectId) ?: return@mapNotNull null
        TvSubscribePendingWork(subjectId, title, attention)
    }

/**
 * 自动下载整个暂停着 (整机的事): 同订阅页那一行的判定 ([tvSubscribePause]), 看订阅 [subscriptions] (整机一份) 有没有被挡着 —— 通知里每个用户档都列.
 * [debug] = 控制台摆的假原因 ([TvSubscribeDebugStage.pause]), 给了就是它.
 */
internal fun tvSubscribeDevicePause(
    subscriptions: Map<Int, SubscribedSubject>,
    status: SubscriptionStatus,
    location: SelectedCacheLocationState,
    nowMillis: Long,
    debug: DevicePause? = null,
): DevicePause? {
    debug?.let { return it }
    return tvSubscribePause(TvSubscribeSnapshot(subscriptions, status), location, nowMillis)
}

/**
 * 订阅交给通知的几样跟着状态的事 (产品设计「通知」): 已查到版本、收藏通知、要处理的作品、自动下载整个暂停与追平的作品新出的剧集 ([state]). 整个进程一份, 通知的来源进程起来接一次
 * (见 `TvNotices.install`), 不跟着哪个页面: 自己建一个订阅的模型, 跑在后台的一条线上 (同控制台调试区那一个).
 *
 * 第一次有人收时等 [TV_SUBSCRIBE_NOTICE_WARMUP] 再建模型 (冷启动最忙), 读出来才给第一份: 通知列表要等每个来源都给过才出.
 * 至多等 [TV_SUBSCRIBE_NOTICE_FIRST_WAIT], 还读不出来先给空的 (别的通知不跟着等). 不等回前台那一次查做完:
 * 它哪个站看完就记进每集状态, 这边照着当场重算, 看到的新剧集当场成一条通知 (横幅在场时换成新的这一批), 不等最慢的那个站.
 */
internal object TvSubscribeNoticeSources {
    private val logger = logger<TvSubscribeNoticeSources>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))

    /** 后台这一份订阅模型; 通知右栏里当场做完的操作 (重新搜索、不下载这几集) 也用它 */
    internal val model: TvSubscribeModel by lazy { TvSubscribeModel(scope, watchesDownloads = false) }

    /** 订阅此刻的样子; 还没读出来为 null */
    val state: StateFlow<TvSubscribeNoticeState?> = channelFlow {
        val fallback = launch {
            delay(TV_SUBSCRIBE_NOTICE_FIRST_WAIT)
            send(TvSubscribeNoticeState())
        }
        delay(TV_SUBSCRIBE_NOTICE_WARMUP)
        states().collect {
            fallback.cancel()
            send(it)
        }
    }.stateIn(scope, SharingStarted.Lazily, null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun states(): Flow<TvSubscribeNoticeState> {
        val reads = GlobalKoin.getOrNull<SubscriptionReads>() ?: return flowOf(TvSubscribeNoticeState())
        val commands = GlobalKoin.getOrNull<SubscriptionCommands>() ?: return flowOf(TvSubscribeNoticeState())
        val liveView = GlobalKoin.getOrNull<SubscriptionLiveView>() ?: return flowOf(TvSubscribeNoticeState())
        val model = model
        // 到点播出、BT 服务连着一阵连不上这类按此刻算的, 隔一阵重算
        // 看到哪一集照本地此刻的: 模型自己只在订阅变时读条目 (见 TvSubscribeModel.reloadSubjects), 这里每一拍重读一次
        val minutes = flow {
            while (true) {
                model.reloadSubjects()
                emit(currentTimeMillis())
                delay(TV_SUBSCRIBE_NOTICE_TICK)
            }
        }.shareIn(scope, SharingStarted.WhileSubscribed(), replay = 1)
        // 播放页一离开当场再读一次: 刚看完的那一集的新剧集通知跟着消失, 不等下一拍
        GlobalKoin.getOrNull<PlaybackActivity>()?.let { playback ->
            scope.launch {
                playback.onScreen.drop(1).filter { !it }.collect {
                    delay(TV_SUBSCRIBE_NOTICE_AFTER_PLAYBACK)
                    model.reloadSubjects()
                }
            }
        }
        // 看到哪一集一变 (在哪里标的都算) 当场重读: 标了看过的那一批的新剧集通知跟着消失, 不等下一拍
        GlobalKoin.getOrNull<SubjectCollectionRepository>()?.let { collections ->
            scope.launch { tvSubscribeWatchedChanges(model, collections).collect { model.reloadSubjects() } }
        }
        val pending = model.snapshot.filterNotNull().map { tvSubscribePendingWorks(it) }
        // 「已查到版本」与收藏通知跟着订阅变
        val decided = combine(model.snapshot.filterNotNull(), model.localRoutes) { snapshot, localRoutes ->
            tvSubscribeReviewItems(snapshot, localRoutes.mapValues { it.value.downloadedEpisodes }) to tvSubscribeCollectionAskItems(snapshot)
        }.distinctUntilChanged()
        // 同订阅页标签行下面那一行 (整机的判定, 见 TvSubscribeModel.pause); 挡着这个档的几部几集
        val pause = combine(model.pause, model.snapshot.filterNotNull()) { paused, snapshot -> paused to tvSubscribeHeld(paused, snapshot) }
        // 新剧集通知照此刻算; 新发的记进这个档的订阅 (留着的那一批看完才清, 留着时这部作品不发新的), 记下后快照再来一份, 算出来的还是它.
        // 设置「新集通知时间」选「开始下载时」时, 自动下载的作品下到数据就算能看
        val downloadStart = model.config.map { it?.newEpisodeNoticeTiming == NewEpisodeNoticeTiming.DOWNLOAD_STARTED }.distinctUntilChanged()
        // 每部为什么出 / 不出新剧集通知, 变了记一行, 这一次里原因一样的几部合成一行 (排查「该出没出」用; 出了、清掉的那一刻记录那边也记)
        val whys = HashMap<Int, String>()
        val whysLock = SynchronizedObject()
        val newEpisodes = combine(model.snapshot.filterNotNull(), minutes, downloadStart) { snapshot, now, early ->
            val decisions = tvSubscribeNewEpisodeDecisions(snapshot, Instant.fromEpochMilliseconds(now), TimeZone.currentSystemDefault(), downloadStart = early)
            synchronized(whysLock) {
                decisions.filter { (subjectId, decision) -> whys.put(subjectId, decision.why) != decision.why }.keys
                    .groupBy { decisions.getValue(it).why }
                    .forEach { (why, subjectIds) -> logger.info { "Subscription notices: subject ${subjectIds.joinToString()} new episodes $why" } }
                whys.keys.retainAll(decisions.keys)
            }
            val notices = decisions.values.mapNotNull { it.notice }
            val changes = tvSubscribeNewEpisodeMarkChanges(snapshot, notices)
            // 应用自己记下发过哪条通知 (命令里记成自动的, 不叫协调器选版本)
            if (changes.isNotEmpty()) scope.launch { commands.setNewEpisodeMarks(changes) }
            notices
        }
        // 一次订上的这一批还有没查完的 (连导入还没出首轮结论的; 「已查到版本」都有了结论再算新的、再弹横幅), 「暂时没有版本」那一条的各部
        // 「不下载作品的新集通知」选了「播出后」时不下载的作品不在后台选版本, 那一条不列它们
        val airedOnly = model.config.map { it?.noDownloadNotice == NoDownloadNotice.AIRED }.distinctUntilChanged()
        val extras = combine(
            model.snapshot.filterNotNull(), liveView.picking, reads.missingFlow, reads.importsUnsettledFlow, airedOnly,
        ) { snapshot, progress, missing, importsUnsettled, aired ->
            TvSubscribeNoticeExtras(
                reviewHeld = tvSubscribeReviewHeld(progress, importsUnsettled),
                missing = tvSubscribeMissingItems(snapshot, missing, aired),
            )
        }
        val base = combine(decided, pending, pause, newEpisodes) { (reviews, asks), works, (paused, held), fresh ->
            TvSubscribeNoticeState(reviews, asks, works, paused, held, fresh)
        }
        // 基础订阅 (产品设计 4a B0.6) 只列新剧集 (含已完结) 与收藏通知; 已查到版本、尚未选定版本、要处理的事、下载被挡着都不列
        val basic = model.config.map { it.basicSubscription() }.distinctUntilChanged()
        return combine(base, extras, basic) { state, more, basicNow ->
            if (basicNow) TvSubscribeNoticeState(asks = state.asks, newEpisodes = state.newEpisodes)
            else state.copy(reviewHeld = more.reviewHeld, missing = more.missing)
        }.distinctUntilChanged()
    }
}

/** 通知的来源第一次有人收时等这么久再读订阅 (冷启动最忙; 同主界面的订阅流程) */
private val TV_SUBSCRIBE_NOTICE_WARMUP = 3.seconds

/** 通知的来源至多等这么久给第一份 (读不出来先给空的) */
private val TV_SUBSCRIBE_NOTICE_FIRST_WAIT = 15.seconds

/** 按此刻重算要处理的事与暂停的间隔 */
private val TV_SUBSCRIBE_NOTICE_TICK = 1.minutes

/** 离开播放页后等这么久再重读看到哪一集 (标记看过是离开时才写的) */
private val TV_SUBSCRIBE_NOTICE_AFTER_PLAYBACK = 2.seconds
