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
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.rules.DevicePause
import me.him188.ani.app.domain.subscription.rules.devicePauseOf
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LateSource
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.ui.subject.collection.isHiddenNsfw
import me.him188.ani.datasources.api.EpisodeSort

/*
 * 订阅的状态与提醒都在这里判 (见 docs/contributing/code/media/media-source-prep.md「状态与提醒」). 卡上那一行、订阅详情每集一行、列表最上面的提醒行、
 * 通知 (一部一条) 只从这里读, 不各看各的字段:
 * - 一集到了哪一步: 照领域层现算的阶段 [EpisodeStage] (产品设计 §10 J7) 写 (订阅详情每集一行再照它分种类, 见 [TvEpisodeRowKind]).
 * - 出了问题的集 (产品设计 §8: 断更 J4、下不成 J6, 按集; [tvSubscribeAttention]): 一部一条通知告诉用户 (N3);
 *   应用在同一路上换资源的不算 (领域层不给阶段出了问题). 整部的「暂无符合版本偏好的版本」是版本行的事, 不算要处理的.
 * - 自动下载整个暂停着是这台设备或网络的事, 不属于哪一部 ([tvSubscribePause]).
 */

/** 这一集要下、被整机的事挡着还没交给下载那边 (J7.4) */
internal fun tvSubscribeAwaitsDownload(stage: EpisodeStage?): Boolean = stage == EpisodeStage.HELD

/** 一集为什么出了问题 (产品设计 §8); 通知的标题、卡上那一行照最早那一集的 */
internal enum class TvSubscribePendingReason {
    /** 断更 (J4): 用的那一路上过了预计更新的时刻还没有这一集 */
    LATE,

    /** 下不成 (J6): 这一集订阅的那一份确定下不成了 */
    FAILED,
}

/**
 * 出了问题的一集 (通知右栏按集写的一段): 分集 [episodeId]、集号 [sort]、为什么 [reason]; 下不成的怎么下不成 [why]、资源是不是用户在资源列表里挑的 [picked];
 * 应用为这一集另找到哪一步 [search] (J5.1 / J6.2; 不另找为 [SearchState.NOT_SEARCHED]: 断更只通知的作品、你挑的资源、你要的集下不成);
 * 断更只通知而这一集要下 [downloadsAfter] (自动下载的作品, 「当前版本断更时」选了「只通知」: 这一路出了就下);
 * 断更的这一路的来源怎么了 [lateSource] (J4.2 暂时打不开、J4.4 停用了或删掉了, 照此刻的样子); 断更只通知的作品存着的版本列表看得出别的版本已经有这一集 [otherVersion] (J5.2:
 * 只显示, 「播放第 N 集」从那一路播); BT 没有进度判下载失败时用的门槛 [stalledAfterHours] (小时, 照「BT 下载停滞时限」判的那一刻的; 别的为 null);
 * 本机原来交付过的那一份还在 [kept] (J6.4: 你换资源挑的那条下不成); 判下不成的那一份 (没进度、拿不到种子信息) 此刻还在接着下 [downloading]
 * (你挑的留着等 J6.4; 应用挑的找到替换以前接着下 J6.2). [holding] 表示有资源可换, 也包括本机其他来源的文件。
 */
@Immutable
internal data class TvSubscribeStuckEpisode(
    val episodeId: Int,
    val sort: String,
    val reason: TvSubscribePendingReason,
    val why: FailWhy? = null,
    val picked: Boolean = false,
    val search: SearchState = SearchState.NOT_SEARCHED,
    val downloadsAfter: Boolean = false,
    val lateSource: LateSource? = null,
    val otherVersion: OtherVersion? = null,
    val stalledAfterHours: Int? = null,
    val kept: Boolean = false,
    val downloading: Boolean = false,
    val holding: Boolean = kept || downloading || hasFailedResource(reason, why),
)

/** 已经有过下载目标的失败仍可换资源。A220 只有偏好外的版本时，可能还没有下载目标。 */
private fun hasFailedResource(reason: TvSubscribePendingReason, why: FailWhy?): Boolean =
    reason == TvSubscribePendingReason.FAILED && why != FailWhy.NOT_ON_VERSION

/**
 * 一部作品要用户知道的事 (产品设计 §11 N3: 断更、下不成合成一种, 一部一条): 出了问题的几集 [episodes] (早的在前, 至少一集);
 * [sinceMillis] = 这几集里最晚出问题的时刻 (0 = 不知道): 多了一集时通知算新的.
 */
@Immutable
internal data class TvSubscribeAttention(
    val episodes: List<TvSubscribeStuckEpisode>,
    val sinceMillis: Long = 0,
) {
    /** 照最早那一集的原因 (通知标题、卡上那一行) */
    val reason: TvSubscribePendingReason get() = episodes.first().reason

    /** 最早那一集: 通知的按钮照它 */
    val first: TvSubscribeStuckEpisode get() = episodes.first()
}

/**
 * 一部作品 ([subscribed]) 出了问题的几集, 没有为 null (产品设计 §8). 订着这一部的都算 (不下载的也要知道等不到新的一集); 卡上那一行、订阅详情最上面那一行、
 * 通知 (一部一条) 都照它. 一集算出了问题 ([tvSubscribeStuckOf]): 领域层算成阶段出了问题 ([EpisodeStage.PROBLEM], J7.2) 的; 一集能看了、照另找的那份下好了、
 * 下载那边确定地说那一份没问题了时领域层不再给它 (那一集从通知里去掉).
 */
internal fun tvSubscribeAttention(subscribed: TvSubscribed): TvSubscribeAttention? {
    if (!subscribed.follow) return null
    val all = (subscribed.tracked + subscribed.download.episodes).values
    val stuck = all.mapNotNull { episode -> tvSubscribeStuckOf(episode)?.let { episode to it } }.sortedBy { EpisodeSort(it.second.sort) }
    if (stuck.isEmpty()) return null
    val since = stuck.maxOf { (episode, _) -> episode.problem?.sinceMillis ?: 0L }
    return TvSubscribeAttention(stuck.map { it.second }, sinceMillis = since)
}

/** [episode] 出了问题的话是怎样的 (判法见 [tvSubscribeAttention]); 没有为 null */
internal fun tvSubscribeStuckOf(episode: EpisodeStatus): TvSubscribeStuckEpisode? {
    if (episode.stage != EpisodeStage.PROBLEM) return null
    val problem = episode.problem ?: return null
    val reason = if (problem.kind == TroubleKind.LATE) TvSubscribePendingReason.LATE else TvSubscribePendingReason.FAILED
    return TvSubscribeStuckEpisode(
        episode.episodeId, episode.sort, reason,
        why = problem.failWhy.takeIf { reason == TvSubscribePendingReason.FAILED },
        picked = problem.userPicked,
        search = problem.search,
        downloadsAfter = reason == TvSubscribePendingReason.LATE && problem.search == SearchState.NOT_SEARCHED && episode.wanted,
        lateSource = problem.lateSource.takeIf { reason == TvSubscribePendingReason.LATE },
        otherVersion = problem.elsewhere,
        stalledAfterHours = problem.stalledAfterHours.takeIf { reason == TvSubscribePendingReason.FAILED },
        kept = problem.keptCopy && reason == TvSubscribePendingReason.FAILED,
        downloading = problem.leftDownloading && reason == TvSubscribePendingReason.FAILED,
        holding = episode.copies.isNotEmpty() || !episode.download?.mediaId.isNullOrEmpty() ||
                problem.keptCopy || problem.leftDownloading || hasFailedResource(reason, problem.failWhy),
    )
}

/**
 * 下载现在是不是被设备、账号或网络的事挡着, 为什么; 没有为 null. 是「下」的那一份 (挂载位置 8). 判法在规则层 ([devicePauseOf]: 盘、下载监督的设备挡、
 * 数据源连着查不成), 这里交进去「有没有订阅真的被它挡着」([tvSubscribeHeldBy]: 有集等着下、在下的停着, 或有集还在找). 别的几样没有自动下载的不算被挡着.
 */
internal fun tvSubscribePause(snapshot: TvSubscribeSnapshot, location: SelectedCacheLocationState, nowMillis: Long): DevicePause? {
    val status = snapshot.status ?: return null
    return devicePauseOf(location, status.deviceHold, status.deviceHoldSinceMillis, status.unreachableSinceMillis, nowMillis) { pause ->
        snapshot.all.any { tvSubscribeHeldBy(pause, it) }
    }
}

/**
 * 这部作品 ([subscribed]) 是不是被 [pause] 挡着 (订阅详情列表最上面那行写给这样的作品): 数据源查不成挡的是还在看用的那一路、在找的集
 * ([TV_SUBSCRIBE_LOOKING_STAGES]; 不下载的订阅盯着的新剧集也算: 查不成就等不到新剧集通知); 别的几样只算有自动下载的, 挡的是等着下的集
 * ([tvSubscribeAwaitsDownload]), 与在下而停着的 (空间不足自动暂停的、BT 读不到的). 要删的那几份由下载那边办 (办不成自己再办), 不算在这里.
 */
internal fun tvSubscribeHeldBy(pause: DevicePause?, subscribed: TvSubscribed): Boolean = tvSubscribeHeldEpisodes(pause, subscribed) > 0

/** [subscribed] 里被 [pause] 挡着的集数 (判定见 [tvSubscribeHeldBy]) */
internal fun tvSubscribeHeldEpisodes(pause: DevicePause?, subscribed: TvSubscribed): Int {
    pause ?: return 0
    if (pause == DevicePause.UNREACHABLE) {
        if (!subscribed.follow) return 0
        val looking = subscribed.tracked.values + subscribed.download.episodes.values
        return looking.count { it.stage in TV_SUBSCRIBE_LOOKING_STAGES }
    }
    if (!subscribed.autoDownload) return 0
    val stages = subscribed.download.episodes.values
    fun awaits(e: EpisodeStatus) = tvSubscribeAwaitsDownload(e.stage)
    return when (pause) {
        DevicePause.LOW_SPACE -> stages.count { awaits(it) || it.download?.pausedForSpace == true }
        DevicePause.BT_SERVICE -> stages.count { awaits(it) || it.download?.let { d -> d.bt && d.awaitingInfo } == true }
        else -> stages.count { awaits(it) }
    }
}

/** 还在看用的那一路、在找的集 (数据源都查不成时挡着的): 等待更新、还没有版本 */
private val TV_SUBSCRIBE_LOOKING_STAGES = setOf(EpisodeStage.WAITING, EpisodeStage.NO_VERSION)

/** 下载被挡着的有几部作品 [works]、几集 [episodes] (这个用户档订阅着的; 通知下面那一行写它) */
@Immutable
internal data class TvSubscribeHeld(val works: Int = 0, val episodes: Int = 0)

/** [snapshot] 里被 [pause] 挡着的作品与集 */
internal fun tvSubscribeHeld(pause: DevicePause?, snapshot: TvSubscribeSnapshot): TvSubscribeHeld {
    val counts = snapshot.all.map { tvSubscribeHeldEpisodes(pause, it) }.filter { it > 0 }
    return TvSubscribeHeld(counts.size, counts.sum())
}

/**
 * 要用户处理的作品 (番 → 为什么, 每部照 [tvSubscribeAttention] 判; 控制台的订阅状态用). NSFW 设为隐藏的番不算: 订阅页里没有它的卡.
 */
internal fun tvSubscribePending(snapshot: TvSubscribeSnapshot): Map<Int, TvSubscribePendingReason> =
    snapshot.all.mapNotNull { subscribed ->
        if (subscribed.info?.isHiddenNsfw() == true) return@mapNotNull null
        tvSubscribeAttention(subscribed)?.let { subscribed.subjectId to it.reason }
    }.toMap()
