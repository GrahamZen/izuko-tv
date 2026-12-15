/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.exploration.search

import me.him188.ani.app.domain.search.SearchSort
import me.him188.ani.app.domain.search.SubjectSearchQuery

/** 标签可以来自条目详情，文字可以与年份、评分或排序相同。每个条件按种类和实际值识别。 */
internal class TvSearchActiveFilter(val key: String, val label: String, val removedQuery: SubjectSearchQuery)

internal fun tvSearchActiveFilters(query: SubjectSearchQuery, sortLabel: String): List<TvSearchActiveFilter> = buildList {
    query.year?.let { year ->
        val label = query.season?.let { "$year Q${it.quarterNumber}" } ?: year.toString()
        add(TvSearchActiveFilter("year", label, query.copy(year = null, season = null)))
    }
    val tags = query.tags.orEmpty().distinct()
    for (tag in tags) {
        add(TvSearchActiveFilter("tag:$tag", tag, query.copy(tags = (tags - tag).ifEmpty { null })))
    }
    query.rating?.min?.let { min ->
        add(TvSearchActiveFilter("rating", "≥$min", query.copy(rating = null)))
    }
    if (query.sort != SearchSort.MATCH) {
        add(TvSearchActiveFilter("sort", sortLabel, query.copy(sort = SearchSort.MATCH)))
    }
}
