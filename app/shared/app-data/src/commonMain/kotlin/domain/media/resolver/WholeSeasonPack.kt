/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.resolver

import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.contains
import me.him188.ani.datasources.api.topic.hasSeason

/**
 * 标题没写集数的 BT 整包 (「[组] 作品名 [BDRip 1080p]」) 选源时当作每一集都有, 真有几集要看种子里的文件: 装的可能是同一部作品的演唱会、总集篇.
 * 种子里的文件照分集名、集号都对不上要的那一集, 正片视频又比这部的正片集数少的, 就是没有这一集 ([lacksEpisode]):
 * [TorrentMediaResolver.selectVideoFileEntry] 既不照文件名里的数字猜, 也不退到第一个视频 (不然每一集都是同一个文件).
 */
internal object WholeSeasonPack {
    /**
     * 这条资源的种子里至少该有几个正片视频, [TorrentMediaResolver.selectVideoFileEntry] 的 `expectedVideos`: 标题 ([range]) 没写明有第 [sort] 集
     * (季内第 [ep] 集)、只是当作整季的, 照这部的正片集数 [mainEpisodeCount]. 标题写明了集数的、单集的、不知道正片集数的 (0) 为 0, 不核对.
     */
    fun expectedVideos(range: EpisodeRange?, sort: EpisodeSort, ep: EpisodeSort?, mainEpisodeCount: Int): Int = when {
        range == null || !range.hasSeason() -> 0
        range.contains(sort, allowSeason = false) || ep != null && range.contains(ep, allowSeason = false) -> 0
        else -> mainEpisodeCount
    }

    /** 种子里的视频 [paths] (名字带 [extras] 里的词的是 OP、ED、预告、特典, 不算正片) 装不下 [expectedVideos] 集; 0 = 不核对 */
    fun lacksEpisode(paths: List<String>, expectedVideos: Int, extras: Collection<Regex>): Boolean =
        expectedVideos > 0 && paths.count { path -> extras.none { path.contains(it) } } < expectedVideos
}
