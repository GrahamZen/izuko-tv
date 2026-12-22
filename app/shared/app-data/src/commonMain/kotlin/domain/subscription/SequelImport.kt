/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/**
 * 导入收藏里的一部续作 (产品设计 §15「导入收藏」): 收藏了的作品所在的系列主线上, 首播晚于收藏的那几部、还没收藏也没订阅的作品.
 * [seriesName] 是它所在系列的名字 (主线上首播最早那一部的), [format] 类型, [airDate] 首播日期 (没写的是 [PackedDate.Invalid]);
 * [source] 是它接着的那一部的收藏状态 (导入收藏里列在这个状态下面, 见 [importableSequels]).
 */
data class SequelCandidate(
    val subjectId: Int,
    val title: String,
    val seriesName: String,
    val format: SeriesWorkFormat,
    val airDate: PackedDate,
    val source: UnifiedCollectionType = UnifiedCollectionType.DOING,
)

/** 从哪几种收藏状态的作品找续作: 收藏了的都算 (导入收藏里每个收藏状态下面各有自己的续作) */
val SEQUEL_SOURCE_TYPES: Set<UnifiedCollectionType> = setOf(
    UnifiedCollectionType.WISH, UnifiedCollectionType.DOING, UnifiedCollectionType.DONE, UnifiedCollectionType.ON_HOLD, UnifiedCollectionType.DROPPED,
)

/**
 * 导入收藏的续作: [collections] 里收藏了的作品 ([SEQUEL_SOURCE_TYPES]) 所在的系列主线 ([mainLineOf]: 照本地系列关系图走, 不发请求;
 * 关系图答不了的那部不算) 上, 首播晚于这个系列里收藏的最早那一部、还没收藏也没订阅 ([subscribed]) 的作品
 * (首播没定日期的算还没开播, 列; 收藏的那几部在主线上都没写日期时整条主线都列); [hideNsfw] 时不列 NSFW 的. 一部只列一次,
 * 同一个系列只走一遍. 只看主线 (同新作通知): 只挂在某一部上的番外篇关系图里没有.
 * 每部续作归到它接着的那一部的收藏状态 ([SequelCandidate.source]): 这个系列里收藏的、首播不晚于它的最晚那一部 (首播没定日期的续作、
 * 收藏的那几部都没写日期时照收藏的最晚那一部; 一部都对不上照走这个系列时的那一部收藏).
 * 先列还没开播的 (首播早的在前, 日期没定的在最后), 再列开播了的 (首播晚的在前); [today] 当天首播的算开播了.
 */
fun importableSequels(
    collections: List<CollectedSubject>,
    subscribed: Set<Int>,
    hideNsfw: Boolean,
    today: PackedDate,
    mainLineOf: (Int) -> List<SeriesNode>,
): List<SequelCandidate> {
    val collected = collections.filter { it.type != UnifiedCollectionType.NOT_COLLECTED }.mapTo(HashSet()) { it.subjectId }
    val followedTypes = collections.filter { it.type in SEQUEL_SOURCE_TYPES }.associate { it.subjectId to it.type }
    val followed = followedTypes.keys
    val walked = HashSet<Int>()
    val found = LinkedHashMap<Int, SequelCandidate>()
    for (source in collections) {
        if (source.type !in SEQUEL_SOURCE_TYPES || source.subjectId in walked) continue
        val mainLine = mainLineOf(source.subjectId)
        walked += source.subjectId
        mainLine.mapTo(walked) { it.id }
        if (mainLine.isEmpty()) continue
        val series = mainLine.minWithOrNull(compareBy { it.airDate })?.let { it.nameCn.ifBlank { it.name } } ?: source.title
        val since = mainLine.filter { it.id in followed && !it.airDate.isInvalid }.minOfOrNull { it.airDate }
        // 收藏的几部, 首播早的在前 (没写日期的在最前: 只在别的都对不上时用)
        val followedNodes = mainLine.filter { it.id in followed }.sortedWith(compareBy { if (it.airDate.isInvalid) PackedDate.Invalid else it.airDate })
        for (node in mainLine) {
            if (node.id in collected || node.id in subscribed || node.id in found) continue
            if (since != null && !node.airDate.isInvalid && node.airDate <= since) continue
            if (hideNsfw && node.nsfw) continue
            val before = if (node.airDate.isInvalid) followedNodes.lastOrNull() else followedNodes.lastOrNull { !it.airDate.isInvalid && it.airDate <= node.airDate }
            val from = (before ?: followedNodes.lastOrNull())?.let { followedTypes[it.id] } ?: source.type
            found[node.id] = SequelCandidate(node.id, node.nameCn.ifBlank { node.name }, series, node.workFormat, node.airDate, from)
        }
    }
    val (upcoming, aired) = found.values.partition { it.airDate.isInvalid || it.airDate > today }
    return upcoming.sortedBy { it.airDate } + aired.sortedByDescending { it.airDate }
}
