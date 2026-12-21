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
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.subscription.CollectionAsk
import me.him188.ani.app.domain.subscription.NewEpisodeMark
import me.him188.ani.app.domain.subscription.SubjectSelection
import me.him188.ani.app.domain.subscription.SubscribeDefaults
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.withWatchedHere
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.view.SubjectPicking
/**
 * 订阅着的作品的名字、封面与本地条目 [info] (卡排在哪、订阅详情里的放送、播哪一集都从它算; 看过哪几集照 [TvSubscribeSnapshot.of] 并上本机记的那一份).
 * 本地条目还没读到时没有这一份.
 */
@Immutable
internal data class TvSubscribeSubject(
    val title: String,
    val imageUrl: String?,
    val info: SubjectCollectionInfo? = null,
)

/**
 * 订阅着的一部作品此刻的全貌, 判它的状态与提醒只看这一个值 (见 TvSubscribeStatus.kt). 订阅整机一份: 订阅记录的读法 [subscription] (版本、下载计划)、
 * 本地条目 [info] (没读到为 null)、调度只盯着出没出的集 [tracked]、留着的新剧集通知 (当前用户档的); 「下」的一份 [download] (见 TvSubscribeDownloadPart.kt).
 *
 * @property follow 订阅着 (单独一页的订阅详情补上的没订阅的一部为 false)
 * @property tracked 调度只盯着不下的集 ([EpisodeStatus.wanted] 为 false: 不下载的订阅盯着的新剧集, 订阅的版本上有没有); 集 → 状态
 * @property newEpisodeMark 当前用户档对它留着的新剧集通知 (见 [NewEpisodeMark]); 没有为 null
 * @property download 「下」的那一份
 * @property selection 在选版本里的样子 (读模型的, 见 [SubjectPicking]); 不在查、不排着为 null
 * @property progressSynced 这个进程里从 Bangumi 对过这一部的看过进度 (见 [me.him188.ani.app.domain.subscription.schedule.SubjectStatus.progressSynced])
 * @property airedOnly 照「播出后」通知、不在后台为它选版本 (见 [me.him188.ani.app.domain.subscription.schedule.SubjectStatus.airedOnly])
 */
@Immutable
internal data class TvSubscribed(
    val subjectId: Int,
    val subscription: SubscribedSubject,
    val info: SubjectCollectionInfo? = null,
    val follow: Boolean = true,
    val tracked: Map<Int, EpisodeStatus> = emptyMap(),
    val newEpisodeMark: NewEpisodeMark? = null,
    val download: TvSubscribedDownload = TvSubscribedDownload(on = subscription.autoDownload),
    val selection: SubjectPicking? = null,
    val progressSynced: Boolean = false,
    val airedOnly: Boolean = false,
) {
    /** 订上它的时刻 */
    val subscribedAtMillis: Long get() = subscription.subscribedAtMillis
    val actedAt: Long get() = subscription.actedAt

    /** 开着自动下载 */
    val autoDownload: Boolean get() = download.on

    /**
     * [episodeId] 这一集本机确实下好了: 此刻已下载, 或本机有一份下完了 (别处下的、片库里的、还没播出就下好的都算; 不看下载开关).
     * 一批都是的, 新剧集通知写「已下载」. 下好的一集记成交付、不再算要下, 在 [tracked] 里, 不在 [TvSubscribedDownload.episodes] 里, 两处都看.
     */
    fun downloaded(episodeId: Int): Boolean =
        (download.episodes[episodeId] ?: tracked[episodeId])?.let { state ->
            state.stage == EpisodeStage.DOWNLOADED || state.copies.any { it.finished }
        } == true

    /**
     * [episodeId] 这一集订阅的那一份正在下载: 在下 ([EpisodeStage.DOWNLOADING])、已经下到数据, 没在等种子信息、没停着; 排着队、刚建还没数据的不算.
     * 「新集通知时间」选「开始下载时」时照它算能看 (见 [tvSubscribeWatchables]), 新剧集通知的说明照它写「正在下载」.
     */
    fun downloadStarted(episodeId: Int): Boolean =
        (download.episodes[episodeId] ?: tracked[episodeId])?.takeIf { it.stage == EpisodeStage.DOWNLOADING }?.download?.let {
            !it.finished && !it.awaitingInfo && !it.pausedForSpace && !it.pausedByUser && it.progress > 0f
        } == true

    /**
     * [episodeId] 这一集能看是照「播出后」通知算的 ([EpisodeStatus.byAiring]: 到了首发时刻或在全站列表里出现了, 没查过用的那一路上有没有).
     * 一批都是的, 新剧集通知标题写「已播出」、说明写可能还没有能播的资源.
     */
    fun byAiring(episodeId: Int): Boolean = tracked[episodeId]?.byAiring == true
}

/**
 * 订阅此刻的样子, 合好的一份 (模型里只出这一份, 见 [TvSubscribeModel.snapshot]): 订阅着的作品 [subscriptions] (整机一份)、
 * 调度现算的状态 [status]、名字封面与条目 [subjects]、订阅着的 [followed]、当前档留着的新剧集通知 [newEpisodeMarks]、「已查到版本」里的 [news]
 * (作品 → 有了版本的时刻, 还没看过的)、当前档的收藏通知 [asks] (两侧)、默认设置 [defaults]、各部在查版本的队里的位置
 * [selection] (读模型的选版本进度, 见 [SubjectPicking])、当前档本机记的看过 [watchedHere] (作品 → 集; Bangumi 上没收藏的作品看过哪几集记在本机,
 * 见 `SubscriptionReads.watchedHereFlow`). 订阅页的卡、侧边栏的点、自动下载暂停、订阅详情、通知都从它读, 一部的全貌取 [of].
 */
@Immutable
internal class TvSubscribeSnapshot(
    val subscriptions: Map<Int, SubscribedSubject>,
    val status: SubscriptionStatus?,
    val subjects: Map<Int, TvSubscribeSubject> = emptyMap(),
    val followed: Set<Int> = subscriptions.keys,
    val newEpisodeMarks: Map<Int, NewEpisodeMark> = emptyMap(),
    val news: Map<Int, Long> = emptyMap(),
    val asks: Map<Int, CollectionAsk> = emptyMap(),
    val defaults: SubscribeDefaults = SubscribeDefaults(),
    val selection: Map<Int, SubjectPicking> = emptyMap(),
    val watchedHere: Map<Int, Set<Int>> = emptyMap(),
) {
    /**
     * [subjectId] 的条目 [info] 并上本机记的看过 ([watchedHere]): 订阅里看「看过」的地方 (卡片、订阅详情各集、播放键、新剧集通知、选集弹窗的默认勾)
     * 都读并好的这一份, 不各自读收藏. 没有条目为 null.
     */
    fun watchedInfo(subjectId: Int, info: SubjectCollectionInfo?): SubjectCollectionInfo? = info?.withWatchedHere(watchedHere[subjectId])

    /** [subjectId] 这一部的全貌 (条目并上本机记的看过, 见 [watchedInfo]); 没订阅它为 null */
    fun of(subjectId: Int): TvSubscribed? = subscriptions[subjectId]?.let { subscription ->
        val state = status?.subjects?.get(subjectId)
        val episodes = state?.episodes.orEmpty().associateBy { it.episodeId }
        TvSubscribed(
            subjectId, subscription, watchedInfo(subjectId, subjects[subjectId]?.info),
            follow = subjectId in followed,
            tracked = episodes.filterValues { !it.wanted },
            newEpisodeMark = newEpisodeMarks[subjectId],
            download = TvSubscribedDownload(episodes.filterValues { it.wanted }, on = subscription.autoDownload),
            selection = selection[subjectId],
            progressSynced = state?.progressSynced == true,
            airedOnly = state?.airedOnly == true,
        )
    }

    /**
     * 补上 [subjectId] 的一份 (单独一页的订阅详情: 打开时还没读出它, 或刚取消了订阅): 没有自动下载、不算订阅着, 条目照 [info].
     * 已经记着的不动, 只在它还没有条目时补上 [info].
     */
    fun with(subjectId: Int, info: SubjectCollectionInfo?): TvSubscribeSnapshot {
        val subject = subjects[subjectId]
        if (subjectId in subscriptions && (subject?.info != null || info == null)) return this
        val added = TvSubscribeSubject(
            subject?.title?.ifBlank { null } ?: info?.subjectInfo?.displayName.orEmpty(),
            subject?.imageUrl ?: info?.subjectInfo?.imageLarge?.ifBlank { null },
            info,
        )
        val known = subjectId in subscriptions
        return TvSubscribeSnapshot(
            if (known) subscriptions else subscriptions + (subjectId to tvSubscribeUnsubscribed(subjectId)),
            status, subjects + (subjectId to added),
            if (known) followed else followed - subjectId, newEpisodeMarks,
            news, asks, defaults, selection, watchedHere,
        )
    }

    /** 订阅着的每一部 (按 [subscriptions] 的先后) */
    val all: List<TvSubscribed> by lazy(LazyThreadSafetyMode.PUBLICATION) { subscriptions.keys.mapNotNull(::of) }
}

/** 单独一页的订阅详情补上的、没订阅的一部 (见 [TvSubscribeSnapshot.with]): 没有下载、版本还没定 */
internal fun tvSubscribeUnsubscribed(subjectId: Int): SubscribedSubject =
    SubscribedSubject(subjectId, Subscription(subscribedAtMillis = 0), SubjectSelection(SubscribedVersion()))
