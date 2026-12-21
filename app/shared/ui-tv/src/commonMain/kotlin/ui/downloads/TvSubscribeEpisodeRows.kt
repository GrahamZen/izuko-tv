/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.subscription.airedAt
import me.him188.ani.app.domain.subscription.subscriptionProgress
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.time.Instant

/*
 * 订阅详情里的剧集列表 (纯函数, 字从 [TvSubscribeHeroTexts] 取). 三步:
 * 1. 列哪些集、每一集读到了什么 ([tvSubscribeEpisodes]);
 * 2. 这一集此刻是哪一种 ([tvSubscribeEpisodeKind]): 照领域层算好的阶段 (产品设计 §10 J7, [EpisodeStatus.stage]), 图标、深浅只看这一种, 照 [TvEpisodeRowKind] 这张表;
 * 3. 填上字 ([tvSubscribeEpisodeStatus], 在 TvSubscribeDownloadEpisodeRows.kt).
 * 列表的每一行 ([tvSubscribeEpisodeRows]) 与长按出来的详情读同一个 [TvEpisodeStatus].
 */

/**
 * 一集在剧集列表里是哪一种 (一种对一个 J7 阶段 [stage]; 出了问题的照问题分断更与下不成, 能看的照看没看分图标). [icon] 打头的图标;
 * [tone] 「到了哪一步」那一格的深浅 (提醒色、第三级时图标跟着). 按确定做什么见 [tvSubscribeEpisodePlays].
 */
internal enum class TvEpisodeRowKind(
    val icon: TvPanelIcon,
    val stage: EpisodeStage,
    val tone: TvPanelTone = TvPanelTone.Normal,
) {
    /** J7.1 还没播出 */
    UPCOMING(TvPanelIcon.WAITING, EpisodeStage.NOT_AIRED),

    /** J7.2 出了问题: 断更 (J4) */
    LATE(TvPanelIcon.LATE, EpisodeStage.PROBLEM, TvPanelTone.Warn),

    /** J7.2 出了问题: 这一集订阅的请求下不成 (J6) */
    FAILED(TvPanelIcon.PROBLEM, EpisodeStage.PROBLEM, TvPanelTone.Warn),

    /** J7.3 这一集订阅的请求在下或在排队 (换资源时旧份还在也是它) */
    DOWNLOADING(TvPanelIcon.DOWNLOADING, EpisodeStage.DOWNLOADING),

    /** J7.4 要下、被整机的事挡着: 「等待下载 · 原因」 */
    HELD(TvPanelIcon.QUEUED, EpisodeStage.HELD),

    /** J7.5 本机有下好的一份 */
    DONE(TvPanelIcon.DONE, EpisodeStage.DOWNLOADED),

    /** J7.6 交付过, 本机现在没有 (不再自动下) */
    DELETED(TvPanelIcon.REMOVED, EpisodeStage.DELETED, TvPanelTone.Faint),

    /** J7.7 跳过: 写「不下载」 */
    SKIPPED(TvPanelIcon.REMOVED, EpisodeStage.SKIPPED, TvPanelTone.Faint),

    /** J7.8 不下的集, 用的那一路上有了; 当前用户档看过了 */
    WATCHED(TvPanelIcon.WATCHED, EpisodeStage.AVAILABLE, TvPanelTone.Muted),

    /** J7.8 不下的集, 用的那一路上有了; 还没看 */
    UNWATCHED(TvPanelIcon.UNWATCHED, EpisodeStage.AVAILABLE),

    /** J7.9 有版本, 用的那一路上还没有 */
    WAITING(TvPanelIcon.WAITING, EpisodeStage.WAITING),

    /** J7.10 这部还没有版本 */
    NO_VERSION(TvPanelIcon.WAITING, EpisodeStage.NO_VERSION),
}

/**
 * 剧集列表里的一集: 集号 [sort]、集标题 [name]、放送时刻 [air] (条目里没写的为 null)、播出了没有 [aired]、看过没有 [watched],
 * 调度算的这一集的状态 [state] (调度没列这一集时为 null), 本机这一集的各份 [copies] (谁建的都在; 用户要停、要删的不在).
 * [copy] 是行上那一份 (见 [tvSubscribeRowCopyOf]): 行上写它、取消下载停它、更换资源换掉它; 删除删这一集本机的各份.
 */
internal class TvSubscribeEpisode(
    val id: Int,
    val sort: String,
    val name: String,
    val air: EpisodeAirTime?,
    val aired: Boolean,
    val watched: Boolean,
    val state: EpisodeStatus?,
    val copies: List<TvSubscribeDownload>,
) {
    val copy: TvSubscribeDownload? = tvSubscribeRowCopyOf(copies, state)
}

/**
 * 一集行上那一份: 这一集请求的那份 (订阅下的, 照调度记的资源认), 没有时取下好的, 再没有取下得最多的 ([tvSubscribeFurthestCopy], 同卡上与行上写的进度,
 * 见 [tvSubscribeShownProgressOf]), 再没有取第一份
 */
internal fun tvSubscribeRowCopyOf(copies: List<TvSubscribeDownload>, state: EpisodeStatus?): TvSubscribeDownload? =
    copies.firstOrNull { it.mediaId == state?.download?.mediaId } ?: copies.firstOrNull { it.completed }
        ?: tvSubscribeFurthestCopy(copies) ?: copies.firstOrNull()

/**
 * 一集的行上写什么: 哪一种 [kind]; 到了哪一步 [text]; 下好了的那条资源叫什么 [resource] (别的为空; 列表里有它就写它, 不写 [text]);
 * 靠右那句 [fact] (没有为空); 在下的进度 [progress] (0..1); 详情里多写的一句 [note] (行上放不下的整句, 没有为空).
 */
internal class TvEpisodeStatus(
    val kind: TvEpisodeRowKind,
    val text: String,
    val resource: String = "",
    val fact: String = "",
    val progress: Float? = null,
    val note: String = "",
)

/**
 * 订阅详情里列的集, 最新的在前: 这部番已播出的正片 (自动下载的起点以前播出的也在); 开着自动下载的加上调度列的 (快播出的;
 * 分集表里还没读出来的照调度列的先后排在后面), 只关注的加上下一集.
 */
internal fun tvSubscribeEpisodes(input: TvSubscribeHeroInput): List<TvSubscribeEpisode> {
    val now = input.nowMillis
    val progress = input.info?.subscriptionProgress(Instant.fromEpochMilliseconds(now))
    // 调度算的各集 (下的、不下而盯着新剧集的、播出了不管的)
    val states = input.subscribed.tracked + input.subscribed.download.episodes
    val names = input.info?.episodes.orEmpty().associate { it.episodeInfo.episodeId to it.episodeInfo.displayName }
    val copies = input.downloads.groupBy { it.episodeId }

    // 播出了没有照这一集自己的放送时刻; 没有时刻的 (没写日期、分集表里没有) 看它后面有没有播出了的集 [laterAired], 再看调度算的阶段
    fun episode(id: Int, sort: String, air: EpisodeAirTime?, laterAired: Boolean, watched: Boolean): TvSubscribeEpisode {
        val state = states[id]
        return TvSubscribeEpisode(
            id, sort, names[id].orEmpty(), air,
            aired = air?.let { now >= it.airedAt().toEpochMilliseconds() } ?: (laterAired || (state != null && state.stage != EpisodeStage.NOT_AIRED)),
            watched = watched,
            state = state,
            copies = copies[id].orEmpty(),
        )
    }

    val airedIndex = progress?.airedIndex ?: -1
    val upTo = if (input.autoDownload) airedIndex else airedIndex + 1
    val listed = progress?.mains.orEmpty().withIndex()
        .filter { (index, main) -> index <= upTo || main.episodeInfo.episodeId in states }
        .map { (index, main) ->
            episode(
                main.episodeInfo.episodeId, main.episodeInfo.sort.toString(), progress?.airTimes?.get(index),
                laterAired = index <= airedIndex, watched = main.collectionType == UnifiedCollectionType.DONE,
            )
        }.reversed()
    val known = listed.mapTo(HashSet()) { it.id }
    val unlisted = states.entries.filter { it.key !in known }.reversed()
        .map { (id, state) -> episode(id, state.sort, air = null, laterAired = false, watched = false) }
    return listed + unlisted
}

/**
 * [episode] 此刻是哪一种: 照领域层算好的阶段 ([EpisodeStatus.stage], J7 从上往下第一条成立的; 下载列表还没读出来时交付过的领域层照已下载给, 界面不再自己判).
 * 出了问题的照问题分断更 / 下不成, 能看的照当前用户档看没看分图标. 领域层没列这一集的 (分集表里有、调度还没算到) 照播没播出: 没播出的等待播出,
 * 播出了的照能看写 (只写已播出).
 */
internal fun tvSubscribeEpisodeKind(episode: TvSubscribeEpisode): TvEpisodeRowKind {
    val state = episode.state
    val stage = state?.stage ?: if (episode.aired) EpisodeStage.AVAILABLE else EpisodeStage.NOT_AIRED
    return when (stage) {
        EpisodeStage.NOT_AIRED -> TvEpisodeRowKind.UPCOMING
        EpisodeStage.PROBLEM -> if (state?.problem?.kind == TroubleKind.LATE) TvEpisodeRowKind.LATE else TvEpisodeRowKind.FAILED
        EpisodeStage.DOWNLOADING -> TvEpisodeRowKind.DOWNLOADING
        EpisodeStage.HELD -> TvEpisodeRowKind.HELD
        EpisodeStage.DOWNLOADED -> TvEpisodeRowKind.DONE
        EpisodeStage.DELETED -> TvEpisodeRowKind.DELETED
        EpisodeStage.SKIPPED -> TvEpisodeRowKind.SKIPPED
        EpisodeStage.AVAILABLE -> if (episode.watched) TvEpisodeRowKind.WATCHED else TvEpisodeRowKind.UNWATCHED
        EpisodeStage.WAITING -> TvEpisodeRowKind.WAITING
        EpisodeStage.NO_VERSION -> TvEpisodeRowKind.NO_VERSION
    }
}

/**
 * 每集一行, 先后见 [tvSubscribeEpisodes]: 状态图标 · 第几集 · 集标题 · 到了哪一步 ([tvSubscribeEpisodeStatus]) · 靠右一句; 聚焦时靠右换成按确定会做什么.
 * 按确定: 能看的播放 ([tvSubscribeEpisodePlays]: 本机有、已播出、资源早出而订阅说能看了), 别的打开这一集的介绍 (剧照、简介; 产品设计「订阅详情」);
 * 长按开这一集的详情 (下载、更换资源、删除、取消下载在那里).
 * 要处理的、不下载的不整行压淡, 只把「到了哪一步」那一格换成提醒色 / 第三级. 不下载的作品列表图标都用次要色.
 */
internal fun tvSubscribeEpisodeRows(input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): List<TvSubscribePanelRow.Line> {
    val early = tvSubscribeEarlyIds(input)
    return tvSubscribeEpisodes(input).map { episode ->
        val status = tvSubscribeEpisodeStatus(input, episode, texts)
        val kind = status.kind
        val marked = kind.tone == TvPanelTone.Warn || kind.tone == TvPanelTone.Faint
        val plays = tvSubscribeEpisodePlays(kind, episode, early)
        TvSubscribePanelRow.Line(
            key = tvSubscribeEpisodeRowKey(episode.id),
            cells = listOf(
                TvPanelCell(tvFill(texts.episode, episode.sort), widthDp = TV_SUBSCRIBE_EPISODE_CELL_DP, strong = true, tone = TvPanelTone.Normal),
                TvPanelCell(episode.name, widthDp = TV_SUBSCRIBE_EPISODE_NAME_CELL_DP),
                TvPanelCell(status.text, tone = kind.tone),
            ),
            action = if (plays) TvSubscribePanelAction.Play(episode.id) else TvSubscribePanelAction.ShowIntro(episode.id),
            tag = status.fact.takeIf { it.isNotEmpty() }?.let { TvPanelCell(it) },
            focusHint = if (plays) texts.hintPlay else texts.hintDetails.ifEmpty { null },
            progress = status.progress,
            icon = kind.icon,
            iconTone = if (marked) kind.tone else if (input.autoDownload) TvPanelTone.Normal else TvPanelTone.Muted,
            longAction = TvSubscribePanelAction.ShowDetails(episode.id),
        )
    }
}

/**
 * 订阅详情里这一集已经能看 (行上按确定播放、「播放」能指到它; 别的开介绍): 放送表上播出了的 ([aired]; 本机没有的播放时在线找)、
 * 本机有一份的 ([local]: 下好了、在下), 与放送表上还没播出而资源早出、订阅说能看了的 ([early], 见 [tvSubscribeEarlyIds]).
 */
internal fun tvSubscribeCanPlay(episodeId: Int, aired: Boolean, local: Boolean, early: Set<Int>): Boolean = aired || local || episodeId in early

/** 这部作品放送表上还没播出而资源早出、订阅说能看了的集 ([tvSubscribeEarlyWatchables], 同卡上的数字); 本地条目还没读出来为空 */
internal fun tvSubscribeEarlyIds(input: TvSubscribeHeroInput): Set<Int> {
    val progress = input.info?.subscriptionProgress(Instant.fromEpochMilliseconds(input.nowMillis)) ?: return emptySet()
    return tvSubscribeEarlyWatchables(input.subscribed, progress).mapTo(HashSet()) { it.episodeId }
}

/** 这一集一行上按确定是不是播放 ([tvSubscribeCanPlay]): 本机有的 (下好了、在下)、已经播出的、早出而能看了的 ([early]); 别的开介绍 */
internal fun tvSubscribeEpisodePlays(kind: TvEpisodeRowKind, episode: TvSubscribeEpisode, early: Set<Int>): Boolean =
    tvSubscribeCanPlay(
        episode.id,
        aired = episode.aired,
        local = kind == TvEpisodeRowKind.DONE || kind == TvEpisodeRowKind.DOWNLOADING || episode.copy != null,
        early = early,
    )

/**
 * 没开自动下载时「剧集」右边那句: 已播几集 · 未看几集. 未看的同封面角上的数字 ([tvSubscribeWatchables]: 能看而没看的, 看到第几集前面的都算看过).
 */
internal fun tvSubscribeFollowStats(input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): String {
    val now = Instant.fromEpochMilliseconds(input.nowMillis)
    val progress = input.info?.subscriptionProgress(now) ?: return ""
    val unwatched = tvSubscribeWatchables(input.subscribed, tvSubscribeLocalOf(input.downloads), now).orEmpty().count { !it.watched }
    return tvFill(texts.followStats, progress.airedIndex + 1, unwatched)
}

/**
 * 等更新的那一集靠右的一句: 还没播出的写哪天几点播, 播出了的写播出多久了 (满 24 小时写天, 见 [tvSubscribeSpanOf]); 不知道放送时刻的不写.
 * 播出从哪一刻算同订阅别处 ([airedAt]: 只知道日期的那天 (日本时间) 结束才算).
 */
internal fun tvSubscribeAirFact(air: EpisodeAirTime?, input: TvSubscribeHeroInput, texts: TvSubscribeHeroTexts): String {
    air ?: return ""
    val since = input.nowMillis - air.airedAt().toEpochMilliseconds()
    if (since < 0) return tvFill(texts.airsAt, tvSubscribeDate(air, input.zone, texts))
    val span = tvSubscribeSpanOf(since)
    return if (span.days) tvFill(texts.airedDays.of(span.amount), span.amount) else tvFill(texts.airedHours, span.amount)
}

/** 集号、集标题那两格的宽 */
private const val TV_SUBSCRIBE_EPISODE_CELL_DP = 120
private const val TV_SUBSCRIBE_EPISODE_NAME_CELL_DP = 240
