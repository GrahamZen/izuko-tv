/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import androidx.compose.runtime.Immutable
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.resolveEpisodeAirTime
import me.him188.ani.app.domain.episode.airingProgress
import me.him188.ani.datasources.api.EpisodeSort
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/*
 * 一部在播的番的放送进度档 (纯函数, 页面与测试共用): 继续观看的卡片 (探索页那一行、系统主屏, 见 tvProgressCardLine) 按它写番名下面那一行
 * 与没看几集的角标, 订阅页按同一套档 ([TvProgressEntry]) 写卡下小字 (见 TvSubscribeCards).
 */

/** 放送进度的档. */
enum class TvProgressGroup {
    /** 已播的集里看到的那一集之后还有没看的. */
    NewEpisodes,

    /** 追平了, 下一集今天播. */
    Today,

    /** 追平了, 下一集 7 天内播. */
    ThisWeek,

    /** 追平了, 下一集更远或日期未定. */
    CaughtUp,

    /** 还没开播, 30 天内开播. */
    Upcoming,
}

/**
 * 一部番此刻的放送进度.
 *
 * @property unwatched 从看到的最后一集往后数到已播最新一集, 还有几集没看 (跳着看漏标的中间集不算)
 * @property airedCount 已播的正片集数
 * @property latestSort 已播最新一集的序号 (没播过为 null)
 * @property latestAirTime 已播最新一集的播出时刻
 * @property nextSort 下一集 (还没播的第一集) 的序号; 未开播时是第一集
 * @property nextAirTime 下一集的播出时刻 ([EpisodeAirTime.exact] = 知道几点); 未开播时是首播
 * @property nextIsFinal 下一集是最后一集 (再播一集就完结)
 */
@Immutable
data class TvProgressEntry(
    val info: SubjectCollectionInfo,
    val group: TvProgressGroup,
    val unwatched: Int,
    val airedCount: Int,
    val latestSort: EpisodeSort?,
    val latestAirTime: EpisodeAirTime?,
    val nextSort: EpisodeSort?,
    val nextAirTime: EpisodeAirTime?,
    val nextIsFinal: Boolean = false,
) {
    val subjectId: Int get() = info.subjectId
}

/** NSFW 设为隐藏时这部不该出现 (收藏页各标签的分页在库里就去掉了这类条目, 见 `filterByCollectionTypePaging`). */
internal fun SubjectCollectionInfo.isHiddenNsfw(): Boolean = subjectInfo.nsfw && nsfwMode == NsfwMode.HIDE

/**
 * 一部在看的番算进哪一档 ([timeZone] 决定「今天」是哪一天); 不在播 (早已完结 / 开播还远 / 日期未知) 时 null.
 * 在播含刚播完、还有没看的 (最后一集播完两周内, 见 AIRING_JUST_COMPLETED_WINDOW).
 */
internal fun tvProgressEntryOf(
    info: SubjectCollectionInfo,
    now: Instant,
    timeZone: TimeZone,
): TvProgressEntry? {
    val progress = info.airingProgress(now) ?: return tvProgressEntryWithoutEpisodes(info, now)
    val mains = progress.mains
    val airTimes = progress.airTimes
    val airedIndex = progress.airedIndex
    val next = mains.getOrNull(airedIndex + 1)
    val nextAir = airTimes.getOrNull(airedIndex + 1)

    if (airedIndex < 0) {
        // 还没开播: 首播 30 天内的才放进来
        val premiere = nextAir ?: return null
        if (premiere.instant - now > TV_PROGRESS_UPCOMING_WINDOW) return null
        return TvProgressEntry(
            info, TvProgressGroup.Upcoming,
            unwatched = 0, airedCount = 0, latestSort = null, latestAirTime = null,
            nextSort = next?.episodeInfo?.sort, nextAirTime = premiere,
        )
    }

    val latestAir = airTimes[airedIndex]!!
    val unwatched = progress.unwatched
    if (!progress.isAiring) return null

    val group = when {
        unwatched > 0 -> TvProgressGroup.NewEpisodes
        nextAir != null && nextAir.date(timeZone) == now.toLocalDateTime(timeZone).date -> TvProgressGroup.Today
        nextAir != null && nextAir.instant - now <= TV_PROGRESS_THIS_WEEK_WINDOW -> TvProgressGroup.ThisWeek
        else -> TvProgressGroup.CaughtUp
    }
    return TvProgressEntry(
        info, group,
        unwatched = unwatched,
        airedCount = airedIndex + 1,
        latestSort = mains[airedIndex].episodeInfo.sort,
        latestAirTime = latestAir,
        nextSort = next?.episodeInfo?.sort,
        nextAirTime = nextAir,
        nextIsFinal = next != null && airedIndex + 1 == mains.lastIndex,
    )
}

/**
 * 分集还没取到 (收藏列表只给条目): 按条目的开播日期估, 30 天内开播的算即将开播; 已经开播的等分集补齐再分档, 先不算.
 */
private fun tvProgressEntryWithoutEpisodes(info: SubjectCollectionInfo, now: Instant): TvProgressEntry? {
    val premiere = resolveEpisodeAirTime(info.subjectInfo.airDate, info.recurrence) ?: return null
    val untilPremiere = premiere.instant - now
    if (untilPremiere <= Duration.ZERO || untilPremiere > TV_PROGRESS_UPCOMING_WINDOW) return null
    return TvProgressEntry(info, TvProgressGroup.Upcoming, 0, 0, null, null, null, premiere)
}

/**
 * 这一集播出的那一天: 知道几点的按 [timeZone] 换算; 只知道日期的就是它自己的日期 (那时刻是东京当天 0 点, 换算到西边的时区会落到前一天).
 */
internal fun EpisodeAirTime.date(timeZone: TimeZone): LocalDate =
    instant.toLocalDateTime(if (exact) timeZone else TV_PROGRESS_AIR_DATE_ZONE).date

/** 分集日期的时区 (bangumi 记的是条目所在地区的日期, 通常是日本). */
private val TV_PROGRESS_AIR_DATE_ZONE: TimeZone = UtcOffset(hours = 9).asTimeZone()

/** 「即将开播」收多远以内的. */
internal val TV_PROGRESS_UPCOMING_WINDOW: Duration = 30.days

/** 「本周更新」: 下一集多久以内播. */
internal val TV_PROGRESS_THIS_WEEK_WINDOW: Duration = 7.days
