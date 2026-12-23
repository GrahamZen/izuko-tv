/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.domain.episode.EpisodeTimes
import me.him188.ani.app.domain.episode.SubjectTimeHints
import me.him188.ani.app.domain.episode.timeHints
import me.him188.ani.app.domain.subscription.schedule.firstUnwatchedBatch
import me.him188.ani.app.domain.subscription.subscriptionAiredIndex
import me.him188.ani.app.domain.subscription.schedule.latestAndNextBatches
import me.him188.ani.app.domain.subscription.subscriptionProgress
import me.him188.ani.datasources.api.toLocalDateOrNull
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.time.Duration
import kotlin.time.Instant

/**
 * 一部订阅着的作品的一集正片, 调度照它排看与下.
 *
 * @property airMillis 从这一刻算放送: 有播出时刻的就是那一刻, 只知道日期的按日本时间那天结束 (当天的深夜档多半还没出); 没写日期的为 0 (当早就播出了)
 * @property lookFromMillis 从这一刻起顺着用的那一路看 (见 [lookFromOf]): 电视播出的那一刻 (只知道日期的从日本那天 0 点); 配信站点比电视早的
 *   ([EpisodeTimes.streamLead]) 提前那么久, 再早 [LookTimes.LEAD_MARGIN]
 * @property aired 播出了 (过了 [airMillis])
 * @property inRange 播出了, 或到了开始看的时候 ([lookFromMillis])
 * @property watched 当前用户档看过 (追平、新剧集、在盯的那一批照它; 不影响要下的)
 * @property tracked 在盯的那一批: 最早没看的那一批 (新剧集通知照它); 每集播出就提醒的作品是最近播出的那一批与下一批 (见 [scheduledEpisodesOf] 的 everyEpisode)
 * @property releaseMillis 实际首发 (J3.2, 见 [EpisodeTimes.releaseMillis]): 有平台比电视早上线的是平台上线的那一刻, 否则同 [airMillis]. 首次选版本、查完没有的补查、
 *   为一集在所有来源里找、唤醒都照它; 只有已经有版本时顺着这一路看 ([lookFromMillis]) 再多提前一点
 * @property released 首发了 (过了 [releaseMillis])
 * @property streamLead 有平台比电视早多久上线 ([EpisodeTimes.streamLead])
 * @property siteLag 照各站点的开播时刻估, 资源大概比首发晚多久 ([EpisodeTimes.siteLag]); 用在 [ResourceTimes]
 */
internal data class ScheduledEpisode(
    val episodeId: Int,
    val sort: String,
    val airMillis: Long,
    val lookFromMillis: Long,
    val aired: Boolean,
    val inRange: Boolean,
    val watched: Boolean,
    val tracked: Boolean,
    val releaseMillis: Long = airMillis,
    val released: Boolean = aired,
    val streamLead: Duration = Duration.ZERO,
    val siteLag: Duration = Duration.ZERO,
)

/**
 * 一部订阅着的作品的每一集正片 (T1b), 当前用户档的进度照 [info] 的收藏读; 要不要下照每集记录现算 (J2, 见 [wantOf]):
 * - 盯着 ([ScheduledEpisode.tracked]): 最早没看的那一批 (T14a) 里 [sinceMillis] (订阅那天 0 点) 起播出的 (T14b); 没追平 (T14; 这一批之后还有已播出的) 时不盯;
 *   [everyEpisode] (每集播出就提醒, 「播出后」通知的不下载作品, 产品设计 11.1a) 时换成最近播出的那一批与下一批里 [sinceMillis] 起播出的, 不论追没追平;
 * - 没写播出日期的正片当早就播出了: 只在已完结 ([finished]) 或后面已经有集播出了时算.
 * 本地还没有分集时为空. 各集的时刻照 [EpisodeTimes] ([hints] 见 [SubjectTimeHints]).
 */
internal fun scheduledEpisodesOf(
    info: SubjectCollectionInfo,
    sinceMillis: Long,
    now: Instant,
    hints: SubjectTimeHints = info.timeHints,
    finished: Boolean = false,
    everyEpisode: Boolean = false,
): List<ScheduledEpisode> {
    val progress = info.subscriptionProgress(now, hints) ?: return emptyList()
    val nowMillis = now.toEpochMilliseconds()
    val airedIndex = progress.subscriptionAiredIndex(now)
    val batch = when {
        everyEpisode -> progress.latestAndNextBatches(airedIndex)
        else -> progress.firstUnwatchedBatch().takeUnless { it.isEmpty() || it.last < airedIndex } ?: IntRange.EMPTY
    }
    return progress.mains.indices.mapNotNull { index ->
        val main = progress.mains[index]
        val episodeId = main.episodeInfo.episodeId
        val watched = main.collectionType == UnifiedCollectionType.DONE
        val times = progress.times.getOrNull(index)
        if (times == null) {
            if (!finished && index >= airedIndex) return@mapNotNull null
            return@mapNotNull ScheduledEpisode(episodeId, main.episodeInfo.sort.toString(), 0L, 0L, aired = true, inRange = true, watched = watched, tracked = false)
        }
        val airMillis = times.airedAtMillis
        val aired = nowMillis >= airMillis
        val lookFrom = lookFromOf(times)
        val release = times.releaseMillis
        ScheduledEpisode(
            episodeId = episodeId,
            sort = main.episodeInfo.sort.toString(),
            airMillis = airMillis,
            lookFromMillis = lookFrom,
            aired = aired,
            inRange = aired || nowMillis >= lookFrom,
            watched = watched,
            tracked = index in batch && airMillis >= sinceMillis,
            releaseMillis = release,
            released = nowMillis >= release,
            streamLead = times.streamLead,
            siteLag = times.siteLag,
        )
    }
}

/**
 * 此刻已播出的正片 (番外不算), 照集的先后, 带上当前用户档看过没有: 订上、打开下载时定已播出那一批 (O1、O3、E14)、选集弹窗都照它.
 * 读不出为 null (待补, R5a): 本地还没有分集; 或已经首播 (首播日期不知道的也算)、还没完结, 而分集只有占位、一集都没写播出日期 —— 这时不知道播到哪,
 * 不当成一集都没播 (日期补齐以后照 E14 补下开下载以前播出的).
 */
internal fun airedEpisodesOf(info: SubjectCollectionInfo, now: Instant, finished: Boolean): List<Pair<Int, Boolean>>? {
    val progress = info.subscriptionProgress(now) ?: return null
    if (!finished && progress.mains.isNotEmpty() && progress.times.all { it == null }) {
        @Suppress("DEPRECATION")
        val premiere = info.subjectInfo.airDate.toLocalDateOrNull()
        val today = now.toLocalDateTime(TimeZone.UTC).date
        if (premiere == null || premiere <= today) return null
    }
    val airedIndex = progress.subscriptionAiredIndex(now)
    return progress.mains.indices.filter { index ->
        progress.times.getOrNull(index)?.let { now.toEpochMilliseconds() >= it.airedAtMillis } ?: (finished || index < airedIndex)
    }.map { index ->
        val main = progress.mains[index]
        main.episodeInfo.episodeId to (main.collectionType == UnifiedCollectionType.DONE)
    }
}

/** 各正片的播出时刻 (同 [ScheduledEpisode.airMillis]; 没写播出日期的没有): O3 去掉勾时分开下载以后、以前播出的 */
internal fun airedAtOf(info: SubjectCollectionInfo, now: Instant): Map<Int, Long> {
    val progress = info.subscriptionProgress(now) ?: return emptyMap()
    return progress.mains.indices.mapNotNull { index ->
        progress.times.getOrNull(index)?.let { progress.mains[index].episodeInfo.episodeId to it.airedAtMillis }
    }.toMap()
}

/**
 * 一集从哪一刻起顺着用的那一路看: 首发那一刻 ([EpisodeTimes.releaseMillis]); 明确有平台比电视早上线的再早 [LookTimes.LEAD_MARGIN]
 * (站点上线的时刻常有出入).
 */
internal fun lookFromOf(times: EpisodeTimes): Long =
    if (times.streamLead > Duration.ZERO) times.releaseMillis - LookTimes.LEAD_MARGIN.inWholeMilliseconds else times.releaseMillis

/** [millis] 那天 (设备时区) 0 点 */
internal fun startOfDayMillis(millis: Long, timeZone: TimeZone): Long =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(timeZone).date.atStartOfDayIn(timeZone).toEpochMilliseconds()

/**
 * 每天刷新的那一批: 不多于 [limit] 部时都刷; 多的按天轮着取一段 (第 [day] 天从第 day × limit 部起, 到尾接回开头), 排在后面的不会每天都轮不到.
 */
internal fun dailyRefreshWindow(ids: List<Int>, day: Long, limit: Int): List<Int> {
    if (ids.size <= limit) return ids
    val start = (day * limit).mod(ids.size.toLong()).toInt()
    return List(limit) { ids[(start + it) % ids.size] }
}
