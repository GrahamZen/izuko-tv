/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.domain.subscription.rules.scheduledEpisodesOf
import me.him188.ani.app.domain.subscription.rules.startOfDayMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** 一批: 从最早没看的那一集算起, 播出时刻在它之后这么久以内的算一起出的 (产品设计「概念」的一批; 每周一集的作品一批就是一集) */
val NEW_EPISODE_BATCH_WINDOW: Duration = 6.days

/**
 * 在盯新剧集的那一批 (界面判「能看」「第 N 集等待更新」、新剧集通知的范围): 照当前用户档的进度, 最早没看的那一批里订上那天 ([subscribedAtMillis],
 * 设备时区 [timeZone] 的 0 点) 起播出、已播出或到了开始看的时候的正片; 没追平 (这一批之后还有已播出的) 时为空. 同 [EpisodeStatus.tracked].
 * [everyEpisode] = 每集播出就提醒 (「播出后」通知, 产品设计 11.1a): 换成最近播出的那一批与下一批 (见 [latestAndNextBatches]), 不论追没追平.
 */
fun trackedEpisodeIdsOf(
    info: SubjectCollectionInfo,
    subscribedAtMillis: Long,
    now: Instant,
    timeZone: TimeZone,
    streamLead: Duration = Duration.ZERO,
    everyEpisode: Boolean = false,
): Set<Int> = scheduledEpisodesOf(info, sinceMillis = startOfDayMillis(subscribedAtMillis, timeZone), now = now, streamLead = streamLead, everyEpisode = everyEpisode)
    .filter { it.tracked && it.inRange }
    .mapTo(LinkedHashSet()) { it.episodeId }

/**
 * 最早没看的那一批正片在 [AiringProgress.mains] 里的下标 (产品设计「概念」的一批): 从看到的后面那一集起, 播出时刻在它之后
 * [NEW_EPISODE_BATCH_WINDOW] 以内的. 都看过了、那一集没写播出日期时为空.
 */
fun AiringProgress.firstUnwatchedBatch(): IntRange = batchFrom(watchedIndex + 1)

/**
 * 每集播出就提醒 (「播出后」通知, 产品设计 11.1a) 盯的几集在 [mains][AiringProgress.mains] 里的下标: 最近播出的那一批 (第 [airedIndex] 集 —— 最晚播出的那一集 ——
 * 与它之前 [NEW_EPISODE_BATCH_WINDOW] 以内播出的) 与下一批 (它后面那一集起的一批), 不论追没追平. 一集都没播出 ([airedIndex] < 0) 时只有第一集起的一批.
 */
fun AiringProgress.latestAndNextBatches(airedIndex: Int): IntRange {
    val next = batchFrom(airedIndex + 1)
    if (airedIndex < 0) return next
    val latest = airTimes.getOrNull(airedIndex)?.instant ?: return next
    var first = airedIndex
    while (airTimes.getOrNull(first - 1)?.let { latest - it.instant < NEW_EPISODE_BATCH_WINDOW } == true) first--
    return first..(if (next.isEmpty()) airedIndex else next.last)
}

/** 从 [first] 那一集起的一批 ([mains][AiringProgress.mains] 里的下标); 那一集没有或没写播出日期时为空 */
fun AiringProgress.batchFrom(first: Int): IntRange {
    val start = airTimes.getOrNull(first)?.instant ?: return IntRange.EMPTY
    var last = first
    while (airTimes.getOrNull(last + 1)?.let { it.instant - start < NEW_EPISODE_BATCH_WINDOW } == true) last++
    return first..last
}

