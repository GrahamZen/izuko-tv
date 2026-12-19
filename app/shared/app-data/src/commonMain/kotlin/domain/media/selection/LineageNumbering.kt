/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaFetchRequest

/**
 * 一条线索写集号的方式: 有的发布写这部作品的集号 (第三季第 9 集写 57), 有的写季内集号 (写 09, 或「09(57)」认成 09).
 * 几条线索比「出到第几集」([Version.latestEpisode]) 前, 都换成这部作品的集号.
 */
internal object LineageNumbering {
    /**
     * 这条线索比这部作品的集号少写多少: 它这一集的资源 [episode] 写的是 [request] 的季内集号 (`episodeEp`) 而不是集号 (`episodeSort`) 时
     * 为两者之差, 别的 (写集号的、两种一样的、认不出的) 为 0.
     */
    fun offsetOf(episode: List<Media>, request: MediaFetchRequest): Float {
        val sort = request.episodeSort.number ?: return 0f
        val ep = request.episodeEp?.number ?: return 0f
        if (sort == ep) return 0f
        val numbers = episode.flatMap { media -> media.episodeRange?.knownSorts.orEmpty().mapNotNull { it.number } }
        return if (sort !in numbers && ep in numbers) sort - ep else 0f
    }

    /** [sort] 加上 [offset], 换成这部作品的集号; 不是正片序号的原样 */
    fun shifted(sort: EpisodeSort, offset: Float): EpisodeSort {
        if (offset == 0f) return sort
        val number = sort.number ?: return sort
        val value = number + offset
        return if (value == value.toInt().toFloat()) EpisodeSort(value.toInt()) else EpisodeSort(value.toString())
    }
}
