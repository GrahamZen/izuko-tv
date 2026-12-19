/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.episode.isMainStory
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMode

/*
 * 订阅详情写字时要的几样小判断 (只读订阅记录、条目与调度给的每集状态).
 */

/** 此刻是哪一种版本: 指定了的为那一路 (版本列表打开时标「当前版本」、再选它不用改), 别的为自动 */
internal fun SubscribedVersion.tvSubscribeChoice(): VersionChoice {
    val picked = pinned?.takeIf { mode == VersionMode.PINNED } ?: return VersionChoice.Auto
    return VersionChoice.Pinned(picked.lineage, picked.label, picked.lagMillis)
}

/**
 * 正片里有写了播出日期的 (订了能不能自动下到正片: 只下知道播出日期的正片); 本地还没有分集时为 null, 还不知道.
 * 没有的比如全是特别篇的 OVA、本篇没写日期的.
 */
internal fun SubjectCollectionInfo.tvSubscribeHasDatedMainEpisodes(): Boolean? {
    if (episodes.isEmpty()) return null
    return episodes.any { it.isMainStory() && it.episodeInfo.airDate.isValid }
}
