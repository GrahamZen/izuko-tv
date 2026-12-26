/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import me.him188.ani.app.ui.settings.tv.formatTvTemplate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.tools.WeekTexts
import me.him188.ani.app.tools.loadWeekTexts
import me.him188.ani.app.tools.rememberWeekTexts
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.collection_tv_progress_completed
import me.him188.ani.app.ui.lang.collection_tv_progress_finale_at
import me.him188.ani.app.ui.lang.collection_tv_progress_finale_day
import me.him188.ani.app.ui.lang.collection_tv_progress_next
import me.him188.ani.app.ui.lang.collection_tv_progress_next_unknown
import me.him188.ani.app.ui.lang.collection_tv_progress_premiere
import me.him188.ani.app.ui.lang.collection_tv_progress_premiere_unknown
import me.him188.ani.app.ui.lang.collection_tv_progress_resume
import me.him188.ani.app.ui.lang.collection_tv_progress_updates_at
import me.him188.ani.app.ui.lang.collection_tv_progress_updates_day
import me.him188.ani.datasources.api.EpisodeSort
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/**
 * 放送进度那一行小字的文案 (格式串, 占位符照 strings_izuko.xml), 继续观看的卡片与订阅页的卡下小字共用. 没看几集画在封面右上角的数字角标上
 * (见 [TvProgressEntry.badgeCount]), 小字只出一行, 写下一集什么时候:
 * 有新集「周五 23:00 更新」, 下一集是最后一集写「周五 23:00 完结」, 已经播完写「全 12 话已完结」;
 * 今天「22:40 · 第 4 话」; 本周 / 已追平「周四 23:56 · 第 7 话」; 即将开播「10-24 21:00 开播」, 不知道哪天开播的「开播日期未定」. 没有日期写「下一集日期未定」, 只知道日期的不写时刻.
 * [resume] 是继续观看卡片上补番的那一行「第 8 / 24 话」(见 [tvProgressCardLine]).
 */
@Immutable
internal data class TvProgressStrings(
    val updatesDay: String,
    val updatesAt: String,
    val finaleDay: String,
    val finaleAt: String,
    val completed: String,
    val next: String,
    val nextUnknown: String,
    val premiere: String,
    val premiereUnknown: String,
    val resume: String,
    val week: WeekTexts = WeekTexts.SimplifiedChinese,
)

@Composable
internal fun rememberTvProgressStrings(): TvProgressStrings = tvProgressStringsOf(rememberWeekTexts()) { stringResource(it) }

/** 同 [rememberTvProgressStrings], 给不在 Compose 里的 (系统主屏频道) 用. */
internal suspend fun loadTvProgressStrings(): TvProgressStrings = tvProgressStringsOf(loadWeekTexts()) { getStringOffMain(it) }

private inline fun tvProgressStringsOf(week: WeekTexts, get: (StringResource) -> String): TvProgressStrings = TvProgressStrings(
    updatesDay = get(Lang.collection_tv_progress_updates_day),
    updatesAt = get(Lang.collection_tv_progress_updates_at),
    finaleDay = get(Lang.collection_tv_progress_finale_day),
    finaleAt = get(Lang.collection_tv_progress_finale_at),
    completed = get(Lang.collection_tv_progress_completed),
    next = get(Lang.collection_tv_progress_next),
    nextUnknown = get(Lang.collection_tv_progress_next_unknown),
    premiere = get(Lang.collection_tv_progress_premiere),
    premiereUnknown = get(Lang.collection_tv_progress_premiere_unknown),
    resume = get(Lang.collection_tv_progress_resume),
    week = week,
)

/**
 * 卡片番名下面那一行小字. [dayLabel] 把日期写成「今天 / 明天 / 周四 / 下周一 / 10-24」(见 [WeekTexts]), [now] 与 [timeZone] 定「今天」.
 */
internal fun TvProgressEntry.cardSubtitle(
    strings: TvProgressStrings,
    now: Instant,
    timeZone: TimeZone,
    dayLabel: (LocalDate) -> String,
): String {
    val today = now.toLocalDateTime(timeZone).date
    val next = nextAirTime
    return when (group) {
        TvProgressGroup.NewEpisodes -> when {
            // 播完了: 写正片一共几集 (集号接着上一季排的, 最后一集的序号不是集数)
            nextSort == null -> strings.completed.fill(airedCount.toString())
            next == null -> strings.nextUnknown
            else -> {
                val day = dayLabel(next.date(timeZone))
                when {
                    nextIsFinal && next.exact -> strings.finaleAt.fill(day, next.clock(timeZone))
                    nextIsFinal -> strings.finaleDay.fill(day)
                    next.exact -> strings.updatesAt.fill(day, next.clock(timeZone))
                    else -> strings.updatesDay.fill(day)
                }
            }
        }

        TvProgressGroup.Today -> if (next == null) {
            strings.nextUnknown
        } else {
            val time = if (next.exact) next.clock(timeZone) else dayLabel(today)
            strings.next.fill(time, nextSort?.compact().orEmpty()).replaceFirstChar { it.uppercase() }
        }

        TvProgressGroup.ThisWeek, TvProgressGroup.CaughtUp -> if (next == null) {
            strings.nextUnknown
        } else {
            strings.next.fill(next.dayAndClock(timeZone, dayLabel), nextSort?.compact().orEmpty()).replaceFirstChar { it.uppercase() }
        }

        TvProgressGroup.Upcoming -> if (next == null) {
            strings.premiereUnknown
        } else {
            strings.premiere.fill(next.dayAndClock(timeZone, dayLabel))
        }
    }
}

/** 封面右上角数字角标上的数: 没看几集; 没有没看的不画. */
internal val TvProgressEntry.badgeCount: Int? get() = unwatched.takeIf { it > 0 }

/** 「周四 23:56」; 不知道几点的只写「周四」. */
internal fun EpisodeAirTime.dayAndClock(timeZone: TimeZone, dayLabel: (LocalDate) -> String): String {
    val day = dayLabel(date(timeZone))
    return if (exact) "$day ${clock(timeZone)}" else day
}

/** 「23:56」. */
private fun EpisodeAirTime.clock(timeZone: TimeZone): String {
    val time = instant.toLocalDateTime(timeZone)
    return "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
}

/** 集号不补零 (「8」「12.5」); 小字一行放不下几个字, 不用「08」. */
internal fun EpisodeSort.compact(): String {
    val n = number ?: return toString()
    return if (n == n.toInt().toFloat()) n.toInt().toString() else n.toString()
}

/** 按位置填参数 (`%1$s` / `%2$d`), 同 Compose 资源的格式. */
internal fun String.fill(vararg args: Any): String = formatTvTemplate(this, args.map { it.toString() })
