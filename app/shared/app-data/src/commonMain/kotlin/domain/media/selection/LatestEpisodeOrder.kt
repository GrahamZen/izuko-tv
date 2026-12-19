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

/**
 * 「出到第几集」([Version.latestEpisode]) 比大小: 正片集号比 SP / OVA 这类大 —— 合集捎带的特典 (「01-24完+EX01」「01-24END+OVA」)
 * 与这一路单独发的特典不算出到更后面, 有正片的照正片最大的一集. 都是正片或都不是时照集号.
 * ([EpisodeSort] 自己的先后把特典排在正片后面, 直接取最大会把出到第 24 集的合集写成出到 SP.)
 */
internal val LatestEpisodeOrder: Comparator<EpisodeSort> =
    compareBy<EpisodeSort> { it is EpisodeSort.Normal }.then(naturalOrder())
