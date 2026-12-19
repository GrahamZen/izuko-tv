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
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.filter.episodeExclusionOf
import me.him188.ani.app.domain.media.selector.filter.isPublishedLongBeforeAiring
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.toLocalDateOrNull
import me.him188.ani.datasources.api.topic.EpisodeRange

/**
 * 完结作品整部选 ([SelectionScope.wholeFinished]) 时每条资源先核对的: 不按集裁 (不要求含最后一集), 但要是这一季的正片 ——
 * - 开播 ([airStart], 这部最早一集正片的播出日) 前很早就发的 ([isPublishedLongBeforeAiring]) 不算, 原因写开播前发布;
 * - 标题写的是集数未知的整季包 ([EpisodeRange.Season]) 算;
 * - 写了集号的, 正片集号里至少有一集是这部的 ([mainEpisodes], 系列集号或季内集号; 这部的分集还不知道时有正片集号就算);
 * - 其余 (只有特典 / OVA、BD 分卷与只写「[特典]」的看不出几集、认不出集号) 不算, 原因同按集核对 ([episodeExclusionOf]).
 *
 * 不算的照原因列成已排除 (先于偏好里的排除: 偏好排除的能指定, 这些不能当正片取; 见 [SeasonMatch.checkedWhole]).
 */
internal class WholeSubjectCoverage(private val mainEpisodes: List<EpisodeInfo>, private val airStart: PackedDate?) {
    private val sorts: Set<EpisodeSort> = mainEpisodes.flatMapTo(HashSet()) { listOfNotNull(it.sort, it.ep) }

    /** [media] 比这部开播早很久就发了 (同名的前几季、老番): 不是这一季的 ([SeasonMatch] 照它) */
    fun isPublishedBeforeAiring(media: Media): Boolean = isPublishedLongBeforeAiring(media.publishedTime, airStart)

    /** [media] 不算这一季的正片的原因; 算为 null */
    fun reasonOf(media: Media): MediaExclusionReason? {
        if (isPublishedBeforeAiring(media)) return MediaExclusionReason.PublishedBeforeAiring
        val range = media.episodeRange
        if (range is EpisodeRange.Season) return null
        val main = range?.knownSorts?.filter { it is EpisodeSort.Normal }.orEmpty().toList()
        if (main.isNotEmpty() && (sorts.isEmpty() || main.any { it in sorts })) return null
        return episodeExclusionOf(media)
    }

    companion object {
        /** [episodes] 里的正片与其中最早一集的播出日 */
        fun of(episodes: List<EpisodeInfo>): WholeSubjectCoverage {
            val main = episodes.filter { it.type == EpisodeType.MainStory }
            val airStart = main.mapNotNull { info -> info.airDate.toLocalDateOrNull()?.let { info.airDate to it } }.minByOrNull { it.second }?.first
            return WholeSubjectCoverage(main, airStart)
        }
    }
}
