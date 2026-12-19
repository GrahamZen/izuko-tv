/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.data.models.subject.CanonicalTagKind
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.data.recommendation.MIN_SEASON_EPISODES

/**
 * 作品的类型 (产品设计「概念」的类型, T1a). 凡是要分类型的地方 (同系列列表、播到哪的推算) 都照 [workFormatOf] 这一种分法.
 */
enum class SeriesWorkFormat {
    /** TV、WEB; 没写类型而集数不知道或够一季的也算 */
    TV,

    /** 剧场版 */
    MOVIE,

    /** OVA (随碟、单独发行的番外篇) */
    OVA,

    /** 短片、CM、PV、MV、动态漫画等; 没写类型而不够一季的也算 */
    OTHER,
}

/**
 * 类型标签 [category] (Bangumi 标签里的类型标签, 没写为 null) 与集数 [episodes] (不知道为 null) 定的类型: TV、WEB 算 TV, 剧场版算剧场版,
 * OVA 算 OVA, 别的类型标签 (短片、CM、PV…) 算其他; 没写类型的, 集数不知道或至少 [MIN_SEASON_EPISODES] 集算 TV, 不到算其他.
 */
fun workFormatOf(category: String?, episodes: Int?): SeriesWorkFormat = when (category) {
    "TV", "WEB" -> SeriesWorkFormat.TV
    "剧场版" -> SeriesWorkFormat.MOVIE
    "OVA" -> SeriesWorkFormat.OVA
    null -> if (episodes == null || episodes >= MIN_SEASON_EPISODES) SeriesWorkFormat.TV else SeriesWorkFormat.OTHER
    else -> SeriesWorkFormat.OTHER
}

/** 系列关系图里一部作品的类型: 官方标签里第一个类型标签 */
val SeriesNode.workFormat: SeriesWorkFormat
    get() = workFormatOf(metaTags.firstOrNull { it in CanonicalTagKind.Category.values }, episodes)

/**
 * 本地条目的类型: 只在影院放映的 ([SubjectInfo.theatrical]) 算剧场版; 别的照标得最多的那个类型标签 (条目上没有官方标签的先后), 集数 0 当不知道.
 */
val SubjectInfo.workFormat: SeriesWorkFormat
    get() {
        if (theatrical) return SeriesWorkFormat.MOVIE
        val category = tags.filter { it.name in CanonicalTagKind.Category.values }.maxByOrNull { it.count }?.name
        @Suppress("DEPRECATION")
        return workFormatOf(category, totalEpisodes.takeIf { it > 0 })
    }
