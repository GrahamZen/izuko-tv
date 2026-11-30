/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selector.filter

import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.isLocalCache
import me.him188.ani.datasources.api.topic.titles.isVolumeTitle

/**
 * 第 0 条规则 (按集) 没对上的资源排除的原因. BD 分卷 ([isVolumeTitle]) 看不出含哪几集 —— 集数没认出来, 或认出的只有
 * OAD / OVA / SP 这类、一集正片都没有 (「VOL.01-06+OAD」) —— 时可能就有这一集, 是 [MediaExclusionReason.UnknownVolumeEpisodes];
 * 其余是 [MediaExclusionReason.EpisodeMismatch] (属于别的集). 本地缓存照它记的那一集认, 不算分卷.
 */
internal fun episodeExclusionOf(media: Media): MediaExclusionReason {
    val range = media.episodeRange
    val episodesUnknown = range == null || range.knownSorts.none { it is EpisodeSort.Normal }
    return if (episodesUnknown && !media.isLocalCache() && isVolumeTitle(media.originalTitle)) {
        MediaExclusionReason.UnknownVolumeEpisodes
    } else {
        MediaExclusionReason.EpisodeMismatch(range)
    }
}
