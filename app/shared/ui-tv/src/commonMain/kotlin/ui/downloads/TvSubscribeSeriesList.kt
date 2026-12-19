/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.NewWorksWatch
import me.him188.ani.app.domain.subscription.NewWorksOff
import me.him188.ani.app.domain.subscription.offSeriesOf
import me.him188.ani.app.domain.subscription.SeriesWorkFormat
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.app.domain.subscription.SeriesWorks
import me.him188.ani.app.domain.subscription.seriesOf
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_format_movie
import me.him188.ani.app.ui.lang.tv_subscribe_format_other
import me.him188.ani.app.ui.lang.tv_subscribe_format_ova
import me.him188.ani.app.ui.lang.tv_subscribe_format_tv
import me.him188.ani.app.ui.lang.tv_subscribe_series_episodes
import me.him188.ani.app.ui.lang.tv_subscribe_state_airing
import me.him188.ani.app.ui.lang.tv_subscribe_state_finished
import me.him188.ani.app.ui.lang.tv_subscribe_state_not_aired
import org.jetbrains.compose.resources.stringResource

/*
 * 同系列作品 (产品设计「同系列」) 在订阅界面上共用的: 读到哪了 ([tvSeriesPresenceOf])、新作通知认哪个系列 ([tvNewWorksSeriesSubject] 等)、
 * 一部作品的一行小字 ([tvSeriesEntryFacts]) 与类型的名字 ([tvWorkFormatLabels]). 订阅弹窗「同系列作品」那一排见 TvSubscribeDialogPicks.kt.
 */

/**
 * 一部作品的同系列作品读到哪了 ([tvSeriesPresenceOf]): 还在读 ([LOADING]), 读完了一部都没有 ([NONE]: 只有一季, 订阅弹窗「同系列作品」那一行写
 * 「暂无其他作品」), 有 ([SOME]). 读完了 (两种) 订阅弹窗的「新作通知」那一行才能选 (认得是哪个系列).
 */
internal enum class TvSeriesPresence { LOADING, NONE, SOME }

/** [series] (同系列作品, 还没读到为 null) 是哪一种 ([TvSeriesPresence]); 相同世界观的不算 (订阅弹窗不列它们) */
internal fun tvSeriesPresenceOf(series: SeriesWorks?): TvSeriesPresence = when {
    series?.works?.any { it.kind != SeriesWorkKind.SAME_SETTING } == true -> TvSeriesPresence.SOME
    series?.complete == true -> TvSeriesPresence.NONE
    else -> TvSeriesPresence.LOADING
}

/**
 * 开新作通知时认系列用的那一部 ([NewWorksWatch.seriesId]): 同系列里主线上的作品中首播最早的那一部 ([series] 按首播先后排), 没有主线作品时
 * 是这一部 [subjectId] (只有一季的作品).
 */
internal fun tvNewWorksSeriesSubject(subjectId: Int, series: SeriesWorks?): Int =
    series?.works?.firstOrNull { it.kind == SeriesWorkKind.MAIN }?.node?.id ?: subjectId

/** 认系列用的那一部 ([tvNewWorksSeriesSubject]) 的名字 (同开了以后存的系列名): 主线上首播最早那一部的, 没有主线作品时是这一部 [title] */
internal fun tvNewWorksSeriesName(title: String, series: SeriesWorks?): String =
    series?.works?.firstOrNull { it.kind == SeriesWorkKind.MAIN }?.node?.let { it.nameCn.ifBlank { it.name } } ?: title

/**
 * [subjectId] 所在系列开着的那一份新作通知 ([watches] 里认得这个系列的: 这一部或主线上的哪一部); 没开为 null.
 */
internal fun tvNewWorksOfSeries(subjectId: Int, series: SeriesWorks?, watches: List<NewWorksWatch>?): NewWorksWatch? {
    val main = series?.works.orEmpty().filter { it.kind == SeriesWorkKind.MAIN }.map { it.node.id }
    return watches.orEmpty().seriesOf(main + subjectId)
}

/**
 * [subjectId] 所在系列你关掉的那一份新作通知 ([offs] 里认得这个系列的, 认法同 [tvNewWorksOfSeries]); 没关过为 null.
 * 开着的与你关的里都没有的是没定过, 订阅时只给这种预勾.
 */
internal fun tvNewWorksOffOfSeries(subjectId: Int, series: SeriesWorks?, offs: List<NewWorksOff>?): NewWorksOff? {
    val main = series?.works.orEmpty().filter { it.kind == SeriesWorkKind.MAIN }.map { it.node.id }
    return offs.orEmpty().offSeriesOf(main + subjectId)
}

/**
 * 一部同系列作品的一行小字 (「TV · 2022 · 12 集 · 已完结」): 类型 [format]、首播年份 (知道时)、正片集数 (知道、多于一集、不是剧场版时;
 * [episodes] 把集数写成字)、播到哪 [state] (为 null 时不写).
 */
internal fun tvSeriesEntryFactsOf(entry: TvSeriesEntry, format: String?, episodes: (Int) -> String, state: String?): String =
    listOfNotNull(
        format,
        entry.airDate.takeIf { it.isValid }?.year?.toString(),
        entry.episodes?.takeIf { it > 1 && entry.format != SeriesWorkFormat.MOVIE }?.let(episodes),
        state,
    ).joinToString(" · ")

/**
 * 订阅弹窗「同系列作品」那一排下面的小字、长按开的简介写的一行小字 ([tvSeriesEntryFactsOf]): 类型、年份、集数、播到哪.
 */
@Composable
internal fun tvSeriesEntryFacts(): (TvSeriesEntry) -> String {
    val formats = tvWorkFormatLabels()
    val states = mapOf(
        AiringState.NOT_AIRED to stringResource(Lang.tv_subscribe_state_not_aired),
        AiringState.AIRING to stringResource(Lang.tv_subscribe_state_airing),
        AiringState.FINISHED to stringResource(Lang.tv_subscribe_state_finished),
    )
    val episodes = stringResource(Lang.tv_subscribe_series_episodes)
    return { entry -> tvSeriesEntryFactsOf(entry, formats[entry.format], { tvFill(episodes, it) }, states[entry.airing]) }
}

/** 类型的名字 (TV / 剧场版 / OVA / 其他) */
@Composable
internal fun tvWorkFormatLabels(): Map<SeriesWorkFormat, String> = mapOf(
    SeriesWorkFormat.TV to stringResource(Lang.tv_subscribe_format_tv),
    SeriesWorkFormat.MOVIE to stringResource(Lang.tv_subscribe_format_movie),
    SeriesWorkFormat.OVA to stringResource(Lang.tv_subscribe_format_ova),
    SeriesWorkFormat.OTHER to stringResource(Lang.tv_subscribe_format_other),
)
