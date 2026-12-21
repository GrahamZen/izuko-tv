/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.recommendation

import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.datasources.api.PackedDate

/**
 * [subjectId] 往后的下一季: 续集里能当一季的 ([isSeasonFormat])、不是 nsfw 的, 开播最早的那部 (日期未定的排最后).
 * 直接续集里没有 (只有剧场版、OVA) 就穿过它们接着往后找, 最多 [maxDepth] 层. 没有为 null.
 *
 * @param sequelsOf 一部的直接续集 (系列关系图)
 */
internal fun nextSeasonOf(subjectId: Int, maxDepth: Int = NEXT_SEASON_MAX_DEPTH, sequelsOf: (Int) -> List<SeriesNode>): SeriesNode? {
    val seen = hashSetOf(subjectId)
    var frontier = listOf(subjectId)
    repeat(maxDepth) {
        val nodes = frontier.flatMap(sequelsOf).filter { !it.nsfw && seen.add(it.id) }
        nodes.filter(::isSeasonFormat)
            .minWithOrNull(compareBy(nullsLast(naturalOrder<PackedDate>())) { it.airDate.takeIf { date -> date.isValid } })
            ?.let { return it }
        if (nodes.isEmpty()) return null
        frontier = nodes.map { it.id }
    }
    return null
}

/** [subjectId] 往后的下一季 (见 [nextSeasonOf]), 查本地的系列关系表; 表还没有、或表答不了这部 (比表新) 为 null. */
suspend fun SeriesGraphTableRepository.nextSeasonId(subjectId: Int): Int? {
    val table = current() ?: return null
    return nextSeasonOf(subjectId) { id -> table.edgesOf(id)?.sequels.orEmpty() }?.id
}

/** 往后找下一季最多穿过几层剧场版 / OVA */
private const val NEXT_SEASON_MAX_DEPTH = 4
