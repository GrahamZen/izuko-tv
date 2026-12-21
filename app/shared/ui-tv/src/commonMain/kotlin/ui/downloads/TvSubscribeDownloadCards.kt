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
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.schedule.EpisodeDownload
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.ui.subject.collection.compact

/*
 * 订阅页卡上「下」的那一份 (挂载位置 7, 见 docs/contributing/code/tv/tv-subscribe-ui.md「下载挂在哪」): 本机的下载 (已完结的「已下载 N 集」、
 * 能看的集照下好的算) 与「第 N 集下载中 72%」那一行. 卡片照不带进度的汇总 ([TvSubscribeLocal]) 排; 百分比另读 ([tvSubscribeProgressOf]),
 * 进度一变只换那几张卡上的字. 一集写哪一份的进度, 卡上与订阅详情这一集那一行照同一个规则 ([tvSubscribeShownProgressOf]).
 */

/**
 * 连载中有集在下 ([local] 里在下的, 照正片 [mains] 的先后): 卡上写最新那一集在下 (「第 6 集下载中」, 百分比另填); 没有在下的为 null.
 * 订阅这一集没有任务的 ([states] 里这一集, 见 [tvSubscribeHasTask]) 要有一份已经下到字节 ([TvSubscribeLocal.started]) 才算: 播放器刚建、退出时删掉的那份不写.
 */
internal fun tvSubscribeDownloadingLine(
    mains: List<EpisodeCollectionInfo>,
    local: TvSubscribeLocal?,
    states: Map<Int, EpisodeStatus> = emptyMap(),
): TvSubscribeCardLine.Downloading? {
    local ?: return null
    val index = mains.indexOfLast { main ->
        val id = main.episodeInfo.episodeId
        id in local.downloading && (id in local.started || tvSubscribeHasTask(states[id]))
    }.takeIf { it >= 0 } ?: return null
    val episode = mains[index].episodeInfo
    return TvSubscribeCardLine.Downloading(episode.sort.compact(), episode.episodeId)
}

/**
 * 这部作品本机在下的那几集写什么进度 (集 → [TvSubscribeShownProgress]; 订阅这一集的状态在 [states], 见 [tvSubscribeShownProgressOf]; 有下好的一份的、
 * 没有可写的不列): 卡上「下载中 X%」「已暂停 X%」读它
 */
internal fun tvSubscribeProgressOf(downloads: List<TvSubscribeDownload>, states: Map<Int, EpisodeStatus> = emptyMap()): Map<Int, TvSubscribeShownProgress> {
    val completed = downloads.filter { it.completed }.mapTo(HashSet()) { it.episodeId }
    return downloads.filter { it.episodeId !in completed }.groupBy { it.episodeId }
        .mapNotNull { (id, copies) -> tvSubscribeShownProgressOf(copies, states[id])?.let { id to it } }.toMap()
}

/**
 * 一集写的进度: 下到 [fraction] (0..1), 停着的 ([paused]) 写「已暂停」, BT 还在获取种子信息的 ([awaitingInfo]) 写「正在获取种子信息」
 * (不知道多大、还没开始下: 不写百分比、速度、进度条, 也不标提醒色), 别的写「下载中」
 */
@Immutable
internal data class TvSubscribeShownProgress(val fraction: Float, val paused: Boolean = false, val awaitingInfo: Boolean = false)

/**
 * 订阅这一集有任务 (产品设计 §12): 在下、排队、被挡着、下不成的请求 (阶段下载中、等待下载、出了问题里的下不成), 或已经下好 (已下载).
 * 没有任务的是能看、等待更新、断更、不下载、已删除、还没播出、等待版本, 与调度没列的集 ([state] 为 null).
 */
internal fun tvSubscribeHasTask(state: EpisodeStatus?): Boolean = when (state?.stage) {
    EpisodeStage.DOWNLOADING, EpisodeStage.HELD, EpisodeStage.DOWNLOADED -> true
    EpisodeStage.PROBLEM -> state.problem?.kind == TroubleKind.FAILED
    else -> false
}

/** 本机一集几份 [copies] 里没下好、已经下到字节的 (进度大于 0) 中下得最多的那份; 没有为 null */
internal fun tvSubscribeFurthestCopy(copies: List<TvSubscribeDownload>): TvSubscribeDownload? =
    copies.filter { !it.completed && (it.progress ?: 0f) > 0f }.maxByOrNull { it.progress ?: 0f }

/**
 * 一集写的进度 (卡上「第 N 集 · 下载中 56%」与订阅详情这一集那一行读同一份; 本机这一集的各份 [copies], 订阅这一集的状态 [state]):
 * - 订阅有任务 ([tvSubscribeHasTask]): 照订阅那一份 (照请求的资源认; 还没列出来的照领域层这一轮读到的进度), 因空间停着、用户停了的
 *   ([EpisodeDownload.pausedForSpace] / [EpisodeDownload.pausedByUser]) 写已暂停; 在下 ([EpisodeStage.DOWNLOADING]) 而 BT 还在获取种子信息的
 *   ([EpisodeDownload.awaitingInfo], 下载那边推来的, 不轮询) 写正在获取种子信息; 都读不到为 null. 判过拿不到种子信息的 (出了问题) 行上照旧写原因,
 *   排着队还没建的 (等待下载) 照旧.
 * - 没有任务: 照本机下得最多的那份 ([tvSubscribeFurthestCopy], 谁建的都算; 同行上那一份 [tvSubscribeRowCopyOf]), 那份停着的写已暂停;
 *   还没下到字节的不写 (播放器刚建、退出时删掉的那份不闪一下「下载中 0%」), 有下好的一份的不写 (同卡上算下好了), 为 null.
 */
internal fun tvSubscribeShownProgressOf(copies: List<TvSubscribeDownload>, state: EpisodeStatus?): TvSubscribeShownProgress? {
    if (tvSubscribeHasTask(state)) {
        val requested = state?.download ?: return null
        val fraction = copies.firstOrNull { it.mediaId == requested.mediaId }?.progress ?: requested.progress
        val paused = requested.pausedForSpace || requested.pausedByUser
        val awaitingInfo = !paused && requested.awaitingInfo && state?.stage == EpisodeStage.DOWNLOADING
        return TvSubscribeShownProgress(fraction, paused = paused, awaitingInfo = awaitingInfo)
    }
    if (copies.any { it.completed }) return null
    val copy = tvSubscribeFurthestCopy(copies) ?: return null
    return TvSubscribeShownProgress(copy.progress ?: return null, paused = copy.paused)
}

/**
 * 没下好的一份下到百分之几 (卡上、订阅详情每集一行、播放键底下那行小字都照它): 向下取整, 至多 99 —— 没下好不写 100%
 * (字节满了、还在合并分段的也是 99%; 下好了只认缓存层报了完成, 见 [toSubscribeDownload]).
 */
internal fun tvSubscribeDownloadPercent(fraction: Float): Int = (fraction * 100).toInt().coerceIn(0, 99)
