/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlin.time.Duration.Companion.days
import me.him188.ani.app.data.repository.subject.CollectionFetchedAt
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.rules.ScheduledEpisode
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.app.domain.subscription.rules.RuleInput
import me.him188.ani.app.domain.subscription.rules.episodeViews
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * 订阅着的条目与分集多久重读一次: 同「继续观看」刷新在看的那一份 (进应用一次、之后每小时一次). 订阅的分集请求只有这一种频率
 * (还有新订上的第一次补取与进应用对一次进度), 不另按天、按首播日期发.
 */
internal val EPISODE_REFRESH_EVERY: Duration = 1.hours

/** 播完不久的 ([finishedLately]) 多久重读一次 */
internal val FINISHED_REFRESH_EVERY: Duration = 1.days

/** 最后一集播出后这么久以内算播完不久 */
internal val FINISHED_REFRESH_FOR: Duration = 14.days

/**
 * 播完不久的多集作品: Bangumi 有时在列着的最后一集播完以后才加集 (多一集、分两段播的后半段), 加的那一集要重读才知道. 只有一集的 (剧场版、单集) 不算
 */
internal fun finishedLately(episodes: List<ScheduledEpisode>, now: Long): Boolean {
    if (episodes.size < 2) return false
    val last = episodes.maxOf { it.airMillis }
    return last != 0L && now - last <= FINISHED_REFRESH_FOR.inWholeMilliseconds
}

/**
 * 这几部 ([live]: 在播的、首播过了还没有能查的集的) 此刻该重读的: 这个进程里还没读过的 (进应用一次), 或上次读 ([refreshedAt]: 作品 → 时刻)
 * 过了 [every]. 真发不发再照本地够不够新 ([episodeRefreshOf]). 播完不久的另用 [FINISHED_REFRESH_EVERY] 算; 还没首播的、早已完结的不读.
 */
internal fun episodeRefreshesDue(live: Set<Int>, refreshedAt: Map<Int, Long>, now: Long, every: Duration = EPISODE_REFRESH_EVERY): List<Int> =
    live.filter { id -> refreshedAt[id]?.let { now - it >= every.inWholeMilliseconds } ?: true }.sorted()

/** 这几部 ([live]) 下一次该重读的时刻 (见 [episodeRefreshesDue]); 没有为 null */
internal fun nextEpisodeRefreshAt(live: Set<Int>, refreshedAt: Map<Int, Long>, now: Long, every: Duration = EPISODE_REFRESH_EVERY): Long? =
    live.minOfOrNull { id -> refreshedAt[id]?.let { it + every.inWholeMilliseconds } ?: now }

/**
 * 这一部此刻可能发新剧集通知: 在盯新剧集的那一批里有能看 (用的那一路上查到了、记了资源 (R6.4)、本机有下好的一份;
 * 「播出后」通知的不下的集到了首发时刻或在全站列表里出现了, 见 [RuleInput.airedAt]) 而当前用户档没看过的集.
 * 这个进程里还没从 bgm 对过进度的, 只有这几部要先对一次 (在别的设备上看过了的不发通知).
 */
internal fun mayNotifyNewEpisodes(input: RuleInput, now: Long): Boolean = input.episodeViews(now).any { view ->
    val episode = view.episode
    val onRoute = episode.inRange && (view.found != null || view.userPicked != null || view.appPicked != null || view.finishedCopy != null)
    val byAiring = input.airedOnly && !view.wanted && input.airedAt(episode) != null
    episode.tracked && !episode.watched && (onRoute || byAiring)
}

/**
 * 这一部此刻可能发已完结通知 (产品设计 11.2): 播完不久 ([finishedLately])、完结前订上的、还有当前用户档没看过的集. 没追平的这种作品不在盯新剧集
 * ([mayNotifyNewEpisodes] 不认), 也要在这个进程里从 bgm 对一次进度, 不然通知那边照「这个进程里还没对过」一直不判, 完结了也不发.
 */
internal fun mayNotifyFinished(input: RuleInput, now: Long): Boolean {
    val episodes = input.episodes
    if (input.airing != AiringState.FINISHED || !finishedLately(episodes, now)) return false
    return input.subject.subscribedAtMillis < episodes.maxOf { it.airMillis } && episodes.any { !it.watched }
}

/**
 * 还没首播的订阅里首播日期变了的 (作品 → 系列关系表上的首播日期): 系列关系表 (每周更新、每天对一次) 上的首播日期 [listed] 跟本地条目上的 [local]
 * 对不上的, 重读一次条目. 发现一次变化读一次: 这个值读过了 ([checked]) 的不再读 (读了本地还是旧的也不再读, 等表上再变).
 */
internal fun premiereChangesOf(local: Map<Int, PackedDate>, listed: Map<Int, PackedDate>, checked: Map<Int, PackedDate>): Map<Int, PackedDate> =
    local.mapNotNull { (id, date) -> listed[id]?.takeIf { it != date && checked[id] != it }?.let { id to it } }.toMap()

/** 重读时这一部要刷什么 (见 [episodeRefreshOf]) */
internal enum class EpisodeRefresh {
    /** 不刷 */
    NONE,

    /** 只刷条目 */
    SUBJECT,

    /** 条目与分集一起刷 */
    ALL,
}

/**
 * 重读时这一部要刷什么 (本地够新的不发请求): 条目与分集不到 [every] 前都取过的 (继续观看的刷新、详情页、播放、对进度) 不刷;
 * 只有分集够新的只刷条目; 分集旧了 (正好一小时前取的也算, 不然到点的那一次刚好跳过、实际变成两小时一次)、没取过的连分集一起刷.
 * 本地没有这一部 ([fetchedAt] 为 null)、本地没有分集的照刷 (条目取过不代表分集取过: 收藏列表只给条目).
 */
internal fun episodeRefreshOf(fetchedAt: CollectionFetchedAt?, now: Long, every: Duration = EPISODE_REFRESH_EVERY): EpisodeRefresh {
    val since = now - every.inWholeMilliseconds
    val episodes = fetchedAt?.episodesMillis ?: return EpisodeRefresh.ALL
    return when {
        episodes <= since -> EpisodeRefresh.ALL
        fetchedAt.subjectMillis <= since -> EpisodeRefresh.SUBJECT
        else -> EpisodeRefresh.NONE
    }
}

/**
 * 这一遍 ([refresh]) 之后这一部的分集算哪一刻读的, 下一次重读从它加上间隔: 分集真重读了是 [now]; 本地分集够新、这次没重读的是本地分集取的那一刻
 * ([fetchedAt]), 本地没有分集的是 [now].
 */
internal fun episodesReadAtOf(refresh: EpisodeRefresh, fetchedAt: CollectionFetchedAt?, now: Long): Long =
    if (refresh == EpisodeRefresh.ALL) now else fetchedAt?.episodesMillis ?: now

/**
 * 本地这一部的分集与看过状态在这个进程里 ([startedAt] 起) 取过 (谁取的都算: 继续观看的刷新、详情页、播放、订阅自己): 算对过进度, 不再为它发请求.
 */
internal fun progressFetchedSince(fetchedAt: CollectionFetchedAt?, startedAt: Long): Boolean =
    fetchedAt?.episodesMillis?.let { it >= startedAt } == true
