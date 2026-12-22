/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.episode.ReleaseLag
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 一部作品各集的资源大概什么时候出: 首发又过了这部平常晚的那么久 ([ReleaseLag]). 「播出后」通知 ([RuleInput.airedDueAt])
 * 与手机上提前排好的定时提醒 (BasicReminders) 都照它.
 *
 * @param feedSeen 记着的各集在全站最新列表里最早那一条的发布时刻 ([SubjectMemory.feedSeen])
 */
internal class ResourceTimes(episodes: List<ScheduledEpisode>, feedSeen: Map<Int, Long>) {
    /** 记着的各集首发的时刻与比首发晚多久, 照集的先后 */
    private val lags: List<Pair<Long, Duration>> = episodes.filter { it.released && it.releaseMillis != 0L }
        .mapNotNull { episode -> feedSeen[episode.episodeId]?.let { episode.releaseMillis to (it - episode.releaseMillis).milliseconds } }

    /** 第 [episode] 集的资源大概出来的时刻, 只照比它先首发的各集估 (它自己在列表里看到了不改这个); 没写日期的当早就出了, 为 0 */
    fun dueAt(episode: ScheduledEpisode): Long {
        val release = episode.releaseMillis
        if (release == 0L) return 0
        val before = lags.filter { (at, _) -> at < release }.map { (_, lag) -> lag }
        return release + ReleaseLag.of(before, episode.siteLag, episode.streamLead).inWholeMilliseconds
    }
}
