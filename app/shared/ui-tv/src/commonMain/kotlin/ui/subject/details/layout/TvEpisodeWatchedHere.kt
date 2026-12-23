/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import me.him188.ani.app.data.models.preference.TvEpisodeSpecialsPlacement
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.subject.episode.list.EpisodeListItem
import me.him188.ani.app.ui.subject.episode.list.EpisodeListUiState
import me.him188.ani.app.ui.subject.episode.list.arrangeSpecials
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/*
 * 详情页的选集 (卡片一行、全部选集、长按那一集的「看过 / 取消看过」) 认的看过: 收藏里的并上当前用户档本机记的
 * (Bangumi 上没收藏的作品看过的集记在本机, 见 SubscriptionReads.watchedHereFlow), 同订阅详情、新剧集通知.
 * 本机记了的那一集菜单给「取消看过」. 写的时候照常发 (看过 = DONE, 取消 = NOT_COLLECTED), 仓库照这部原来有没有收藏定写 Bangumi 还是本机.
 */

/** 当前用户档本机记的 [subjectId] 看过的集; 读出来之前、没有订阅模块时为空 */
@Composable
internal fun rememberTvWatchedHere(subjectId: Int): Set<Int> {
    val reads = remember { GlobalKoin.getOrNull<SubscriptionReads>() } ?: return emptySet()
    val flow = remember(reads, subjectId) { reads.watchedHereFlow.map { it[subjectId].orEmpty() }.distinctUntilChanged() }
    return flow.collectAsState(emptySet()).value
}

/** 长按那一集的「看过 / 取消看过」按下去改成什么: 看过的 (并好本机记的之后) 取消, 没看过的标看过 */
internal fun EpisodeListItem.toggledCollectionType(): UnifiedCollectionType =
    if (isDoneOrDropped) UnifiedCollectionType.NOT_COLLECTED else UnifiedCollectionType.DONE

/** 本机记了看过的 ([watched]) 这一集当看过; 已经看过 / 抛弃的照收藏 */
internal fun EpisodeListItem.withWatchedHere(watched: Set<Int>): EpisodeListItem =
    if (episodeId in watched && !isDoneOrDropped) copy(collectionType = UnifiedCollectionType.DONE) else this

/**
 * 播放器选集条列的卡: 全部分集并上本机记的看过 [watched] (同详情页), 特别篇照设置 [placement] 摆 (正在播的 [playingEpisodeId] 照常列,
 * 见 [arrangeSpecials]); 长按那一集的「看过 / 取消看过」照这一份
 */
internal fun tvPlayerStripEpisodes(
    list: EpisodeListUiState?,
    watched: Set<Int>,
    placement: TvEpisodeSpecialsPlacement,
    playingEpisodeId: Int?,
): List<EpisodeListItem> = list?.withWatchedHere(watched)?.allEpisodes.orEmpty().arrangeSpecials(placement, playingEpisodeId)

/** 选集列表 (正片、特别篇、全部) 都并上本机记的看过 [watched] */
internal fun EpisodeListUiState.withWatchedHere(watched: Set<Int>): EpisodeListUiState {
    if (watched.isEmpty()) return this
    return copy(
        mainEpisodes = mainEpisodes.map { it.withWatchedHere(watched) },
        otherEpisodes = otherEpisodes.map { it.withWatchedHere(watched) },
        allEpisodes = allEpisodes.map { it.withWatchedHere(watched) },
    )
}
