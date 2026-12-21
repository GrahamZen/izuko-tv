/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.hasSeason

/**
 * 资源标题里认出的集数 ([Media.episodeRange], 标题解析出的): 「更换资源」列表、版本列表里资源名下面那一行小字照它写.
 * 列表那一刻只有标题, 不取种子信息; 种子里实际有哪些文件要长按另取 (见 [TorrentFileListing]).
 */
sealed interface TitleEpisodes {
    /**
     * 单集: 标题写的集号 [number]. [episode] 是它对上的这部的那一集 (正片): 先照系列集号认, 对不上再照本季集号认 (那时 [bySeasonNumber] 为 true);
     * 对不上这部任何一集、不知道这部的分集为 null
     */
    data class Single(val number: EpisodeSort, val episode: EpisodeInfo?, val bySeasonNumber: Boolean) : TitleEpisodes

    /** 合集: 标题写的正片集号从 [first] 到 [last], 共 [count] 集; [hasSpecials] 还捎带特典 (「+SP」「+OVA」) */
    data class Pack(val first: EpisodeSort, val last: EpisodeSort, val count: Int, val hasSpecials: Boolean) : TitleEpisodes

    /** 整季包: 标题说是整季、没写几集; [season] 写了第几季 (「S2」), 没写为 null */
    data class WholeSeason(val season: Int?) : TitleEpisodes

    /** 只有特典 (「SP01」「OVA」): 写的那几个 [sorts] */
    data class Specials(val sorts: List<EpisodeSort>) : TitleEpisodes

    /** 标题看不出集数 */
    data object Unknown : TitleEpisodes
}

/** [media] 的标题里认出的集数; 单集的照 [subject] 的分集认它是这部的哪一集 (见 [TitleEpisodes.Single]) */
fun titleEpisodesOf(media: Media, subject: SubjectCollectionInfo?): TitleEpisodes =
    titleEpisodesOf(media.episodeRange, subject?.episodes?.map { it.episodeInfo }.orEmpty())

internal fun titleEpisodesOf(range: EpisodeRange?, episodes: List<EpisodeInfo>): TitleEpisodes {
    if (range == null || range.isEmpty()) return TitleEpisodes.Unknown
    if (range is EpisodeRange.Season) return TitleEpisodes.WholeSeason(range.numberOrNull)
    val sorts = range.knownSorts.distinct().toList()
    val main = sorts.filterIsInstance<EpisodeSort.Normal>().sortedBy { it.number }
    val specials = sorts.filter { it !is EpisodeSort.Normal }
    if (main.isEmpty()) {
        return when {
            specials.isNotEmpty() -> TitleEpisodes.Specials(specials)
            range.hasSeason() -> TitleEpisodes.WholeSeason(null)
            else -> TitleEpisodes.Unknown
        }
    }
    if (main.size == 1 && specials.isEmpty()) {
        val number = main.single()
        val mains = episodes.filter { it.type == null || it.type == EpisodeType.MainStory }
        mains.firstOrNull { it.sort == number }?.let { return TitleEpisodes.Single(number, it, bySeasonNumber = false) }
        mains.firstOrNull { it.ep == number }?.let { return TitleEpisodes.Single(number, it, bySeasonNumber = true) }
        return TitleEpisodes.Single(number, null, bySeasonNumber = false)
    }
    return TitleEpisodes.Pack(main.first(), main.last(), main.size, hasSpecials = specials.isNotEmpty())
}
