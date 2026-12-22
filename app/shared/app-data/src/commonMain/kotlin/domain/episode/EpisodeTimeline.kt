/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.episode

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.toLocalDateOrNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/*
 * 一集什么时候播、什么时候算播出了、什么时候首发、大概什么时候能看: 全应用只在这里算.
 *
 * 存着的只有原始的几样 (Bangumi 的分集日期、每周的播出时刻、[SubjectTimeHints]、全站列表里看到的发布时刻), 时刻都现算: 原始的那几样改了, 各处跟着变.
 */

/**
 * 算一部作品各集的时刻要的、不在条目里的几样 (各处从 [EpisodeTimeHints] 取).
 *
 * @property streamLead 有平台比电视早多久上线 (bangumi-data 写明的); 没有、不知道为 0
 * @property doublePremiere 首周连播了第 1、2 集 (首周连播表里有, 见 DoublePremiereTableRepository)
 * @property siteOffset 资源跟着发的站点里最早的那个比电视晚多久, 早的是负数 (bangumi-data 写明的); 没有、不知道为 null
 */
data class SubjectTimeHints(
    val streamLead: Duration = Duration.ZERO,
    val doublePremiere: Boolean = false,
    val siteOffset: Duration? = null,
) {
    companion object {
        val None = SubjectTimeHints()
    }
}

/**
 * 一集的几个时刻.
 *
 * @property tvAir 电视播出 (首周连播的改正过, 见 [EpisodeTimeline]): 写钟点、按日分组用它
 * @property streamLead 有平台比电视早多久上线 ([SubjectTimeHints.streamLead])
 * @property siteOffset 资源跟着发的站点比电视晚多久 ([SubjectTimeHints.siteOffset])
 */
data class EpisodeTimes(val tvAir: EpisodeAirTime, val streamLead: Duration = Duration.ZERO, val siteOffset: Duration? = null) {
    /** 从哪一刻起算电视播出了 (见 [airedAt]) */
    val airedAtMillis: Long get() = tvAir.airedAt().toEpochMilliseconds()

    /** 首发: 有平台比电视早上线的是电视播出那一刻 (只知道日期的从那天 0 点) 往前那么久, 否则同 [airedAtMillis]. 不晚于 [airedAtMillis] */
    val releaseMillis: Long get() = if (streamLead > Duration.ZERO) (tvAir.instant - streamLead).toEpochMilliseconds() else airedAtMillis

    /**
     * 照各站点的开播时刻估, 资源大概比首发晚多久 (记着的发布时刻不够时用, 见 [ReleaseLag]): 电视播出那一刻 (只知道日期的从那天 0 点) 加上 [siteOffset];
     * 没有这样的站点而有平台先上线的, 当资源照电视出; 都没有为 0
     */
    val siteLag: Duration
        get() {
            val offset = siteOffset ?: if (streamLead > Duration.ZERO) Duration.ZERO else return Duration.ZERO
            return ReleaseLag.within(tvAir.instant + offset - Instant.fromEpochMilliseconds(releaseMillis), streamLead)
        }

    /** [now] 时首发了没有: 界面写「已播出」「未播出」都照它 */
    fun isReleased(now: Instant): Boolean = now.toEpochMilliseconds() >= releaseMillis
}

/** 这一集从哪一刻起算播出了: 有播出时刻的就是那一刻; 只知道日期的是日本时间那天结束 (当天的深夜档多半还没播) */
fun EpisodeAirTime.airedAt(): Instant = if (exact) instant else instant + 1.days

/**
 * 一部作品各集的时刻 ([EpisodeTimes]), 照分集编号取. 没写播出日期的集没有: 不知道播没播, 不能当播了, 也不能当没播.
 *
 * 首周连播两集的作品 ([SubjectTimeHints.doublePremiere]), Bangumi 常把第 2 集记在一周后, 之后每集都跟着晚记一周: 记的第 2 集正好比第 1 集晚 7 天时,
 * 第 2 集起的正片都提前一周. Bangumi 上改对了 (两集同一天) 就照它写的.
 */
class EpisodeTimeline private constructor(
    private val times: Map<Int, EpisodeTimes>,
    /** 提前了一周的那些集改正后的日期 */
    private val correctedDates: Map<Int, PackedDate>,
) {
    operator fun get(episodeId: Int): EpisodeTimes? = times[episodeId]

    /** 一定首发了 (不知道播没播的不算). 它的否定不是「还没播」, 那个用 [isUpcoming] */
    fun isReleased(episodeId: Int, now: Instant = Clock.System.now()): Boolean = times[episodeId]?.isReleased(now) == true

    /** 一定还没首发 (不知道播没播的不算: 特别篇常常没写日期, 不能当还没播) */
    fun isUpcoming(episodeId: Int, now: Instant = Clock.System.now()): Boolean = times[episodeId]?.isReleased(now) == false

    /** 这一集播出的日期, 给界面写: Bangumi 记的那天, 首周连播晚记了一周的是改正后的 */
    fun airDateOf(episode: EpisodeInfo): PackedDate = correctedDates[episode.episodeId] ?: episode.airDate

    companion object {
        fun of(episodes: List<EpisodeInfo>, recurrence: SubjectRecurrence?, hints: SubjectTimeHints): EpisodeTimeline {
            val corrected = if (hints.doublePremiere) correctedDates(episodes) else emptyMap()
            val times = HashMap<Int, EpisodeTimes>(episodes.size)
            for (episode in episodes) {
                val date = corrected[episode.episodeId] ?: episode.airDate
                val tvAir = EpisodeCompletionContext.resolveEpisodeAirTime(date, recurrence) ?: continue
                times[episode.episodeId] = EpisodeTimes(tvAir, hints.streamLead, hints.siteOffset)
            }
            return EpisodeTimeline(times, corrected)
        }

        /** 首周连播两集的作品里晚记了一周的那些集 (第 2 集正好比第 1 集晚 7 天时, 第 2 集起的正片) 提前一周的日期 */
        private fun correctedDates(episodes: List<EpisodeInfo>): Map<Int, PackedDate> {
            val mains = episodes.filter { it.isMainStory() }.sortedBy { it.sort }
            if (!isRecordedAWeekLate(mains.getOrNull(0)?.airDate?.toLocalDateOrNull(), mains.getOrNull(1)?.airDate?.toLocalDateOrNull())) return emptyMap()
            return mains.drop(1).mapNotNull { episode -> episode.airDate.toLocalDateOrNull()?.let { episode.episodeId to it.aWeekEarlier() } }.toMap()
        }
    }
}

/** 首周连播两集的作品, 第 1、2 集记的日期 [first]、[second] 正好差 7 天: 第 2 集起都记晚了一周 */
internal fun isRecordedAWeekLate(first: LocalDate?, second: LocalDate?): Boolean =
    first != null && second != null && second == first.plus(DatePeriod(days = 7))

internal fun LocalDate.aWeekEarlier(): PackedDate = minus(DatePeriod(days = 7)).let { PackedDate(it.year, it.month.number, it.day) }

/** 这部作品各集的时刻 */
fun SubjectCollectionInfo.episodeTimeline(hints: SubjectTimeHints = timeHints): EpisodeTimeline =
    EpisodeTimeline.of(episodes.map { it.episodeInfo }, recurrence, hints)

/** 整部的首播照一集算 (分集还没取到、分集没写日期时用): 条目的首播日期; 没写为 null */
fun SubjectCollectionInfo.premiereTimes(hints: SubjectTimeHints = timeHints): EpisodeTimes? =
    EpisodeCompletionContext.resolveEpisodeAirTime(subjectInfo.airDate, recurrence)?.let { EpisodeTimes(it, hints.streamLead, hints.siteOffset) }

/** 正片: 类型是本篇 (或没标类型) 且集号是普通的数字 */
fun EpisodeInfo.isMainStory(): Boolean {
    val type = type
    return (type == null || type == EpisodeType.MainStory) && sort is EpisodeSort.Normal
}

/**
 * 资源大概比首发晚多久出: 照同一部最近几集「全站列表里那一条的发布时刻 − 首发」([EpisodeTimes.releaseMillis]) 里最小的那个, 不够 [AT_LEAST] 集的照
 * [EpisodeTimes.siteLag]. 取最小: 提前排好的提醒到点改不了, 一直开着的设备看到了当场就提醒, 早一点都补得回来, 晚了补不回来;
 * 要两集: 第 1 集常常跟后面的不一样. 全平台同一个算法: 应用到点时在不在跑, 事先说不准.
 */
object ReleaseLag {
    /** 照最近几集算 */
    const val RECENT = 4

    /** 至少记着这么多集才照它算 */
    const val AT_LEAST = 2

    /** 电视播出以后至多再等这么久 */
    val CAP: Duration = 24.hours

    /** [lags] 是记着的各集比首发晚多久, 照集的先后; [siteLag]、[streamLead] 见 [EpisodeTimes] */
    fun of(lags: List<Duration>, siteLag: Duration, streamLead: Duration): Duration {
        val recent = lags.takeLast(RECENT)
        return within(if (recent.size < AT_LEAST) siteLag else recent.min(), streamLead)
    }

    /**
     * 限在 0 到「平台比电视早的那一截 [streamLead] + [CAP]」: 资源比首发早的由提前在列表里看到来接; 平台早好几天上线的作品, 资源有跟着平台出的,
     * 也有等电视播出才出的
     */
    internal fun within(lag: Duration, streamLead: Duration): Duration = lag.coerceIn(Duration.ZERO, streamLead + CAP)
}
