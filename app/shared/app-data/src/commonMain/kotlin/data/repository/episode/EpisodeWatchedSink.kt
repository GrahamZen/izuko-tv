/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.episode

import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/**
 * 单集看过状态改了 ([EpisodeCollectionRepository] 的单集标记与「全部看过」): [subjectId] 的 [episodeIds] 标成 [type];
 * [collected] = 本地缓存里这一部不是明确没收藏 (照常写 Bangumi). 订阅照它在本机按用户档记没收藏作品的看过 (见 SubscriptionWatchedHere).
 */
fun interface EpisodeWatchedSink {
    suspend fun edited(subjectId: Int, episodeIds: Collection<Int>, type: UnifiedCollectionType, collected: Boolean)
}
