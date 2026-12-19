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
import me.him188.ani.app.domain.subscription.SeriesWork
import me.him188.ani.app.domain.subscription.SeriesWorkKind
import me.him188.ani.datasources.api.PackedDate

/*
 * 订阅弹窗「同系列作品」那一排胶囊上的短名 (产品设计「订阅弹窗」): 系列名 ([tvSeriesNameOf]: 主线上首播最早那一部的名字) 去掉后剩下的那段
 * ([tvSeriesShortName]), 全名写在那一排下面的小字里.
 */

/** 取系列名时的一部: 名字 [title] 与首播日期 [airDate] (未定的排在后面) */
@Immutable
internal data class TvSeriesNameCandidate(val title: String, val airDate: PackedDate)

/** 系列名: [mainline] 里首播最早那一部的名字 (日期未定的排在有日期的后面, 同样未定的取在前的); 一部有名字的都没有时为 null */
internal fun tvSeriesNameOf(mainline: List<TvSeriesNameCandidate>): String? =
    mainline.filter { it.title.isNotBlank() }
        .minWithOrNull(compareBy<TvSeriesNameCandidate> { !it.airDate.isValid }.thenBy { it.airDate })
        ?.title

/**
 * 系列名 ([tvSeriesNameOf]): 同系列作品 [works] 里主线上的各部 (中文名, 没有时原名) 加上弹窗这一部自己 ([selfTitle]、[selfAirDate]; 同系列作品里不列自己).
 * 自己总算在主线上: 从番外进来时它在正篇之后播出, 不影响取最早的那一部.
 */
internal fun tvSeriesNameOf(works: List<SeriesWork>, selfTitle: String, selfAirDate: PackedDate): String? =
    tvSeriesNameOf(
        works.filter { it.kind == SeriesWorkKind.MAIN }
            .map { TvSeriesNameCandidate(it.node.nameCn.ifBlank { it.node.name }, it.node.airDate) } +
            TvSeriesNameCandidate(selfTitle, selfAirDate),
    )

/**
 * 胶囊上写的短名: [title] 去掉开头与系列名 [seriesName] 相同的那段和跟着的分隔符 (空格、「·」「:」「-」「/」「|」这些; 「～」不算, 它常是副标题的一半),
 * 如系列「葬送的芙莉莲」里「葬送的芙莉莲 第2季」写「第2季」. 相同的那段没到系列名的末尾时只去到那段里最后一个分隔符为止
 * (「X 第一季」与「X 第二季」去掉「X 」, 写「第二季」; 一个分隔符都没有的不去, 免得去掉半个词). 剩不下字的、没有系列名的写全名.
 */
internal fun tvSeriesShortName(title: String, seriesName: String?): String {
    if (seriesName.isNullOrBlank()) return title
    var cut = title.commonPrefixWith(seriesName).length
    if (cut < seriesName.length) {
        cut = (cut - 1 downTo 0).firstOrNull { isTvSeriesNameSeparator(title[it]) }?.plus(1) ?: 0
    }
    return title.substring(cut).trimStart(::isTvSeriesNameSeparator).ifEmpty { title }
}

/** 名字里系列名与后面那段之间的分隔符 (见 [tvSeriesShortName]) */
private fun isTvSeriesNameSeparator(c: Char): Boolean = c.isWhitespace() || c in TV_SERIES_NAME_SEPARATORS

private const val TV_SERIES_NAME_SEPARATORS = "·・:：-－—–/／|｜"
