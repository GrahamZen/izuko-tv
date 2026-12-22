/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheEpisodeEntity
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheInfoEntity

/**
 * 一份 BT 缓存的记录 (`MediaCacheSave`) 里连不连服务要看的: 是哪个种子的哪一集, 暂停着没有
 * (用户暂停的、空间不够停下的都记成暂停, 重启后照旧暂停, 见 `MediaCacheMetadata.paused`).
 */
data class TorrentSaveState(val mediaId: String, val episodeId: String, val paused: Boolean)

/**
 * BT 任务的两种「没完」([TorrentServiceKeepAlive] 照它们定连不连):
 * @property unfinished 有没下完的 (含暂停的): 应用在前台时保持服务
 * @property downloading 有没下完、也没暂停的: 应用不在前台时只为它们连服务
 */
data class TorrentTasks(val unfinished: Boolean, val downloading: Boolean)

/**
 * 从库里的 BT 任务 ([torrents], [episodes]) 与缓存记录 ([saves]) 算 [TorrentTasks]; 三样有一样还没就绪时不出值.
 * [allCompleted] 判一批任务是不是都下完了 (`TorrentServiceConnectionManager` 的判法: 记的完成与盘上的文件都要对上).
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun torrentTasksFlow(
    torrents: StateFlow<Flow<List<TorrentCacheInfoEntity>>?>,
    episodes: StateFlow<Flow<List<TorrentCacheEpisodeEntity>>?>,
    saves: StateFlow<Flow<List<TorrentSaveState>>?>,
    allCompleted: (List<TorrentCacheInfoEntity>, List<TorrentCacheEpisodeEntity>) -> Boolean,
): Flow<TorrentTasks> = combine(torrents, episodes, saves, ::Triple).flatMapLatest { (torrents, episodes, saves) ->
    if (torrents == null || episodes == null || saves == null) emptyFlow()
    else combine(torrents, episodes, saves) { t, e, s ->
        val (activeTorrents, activeEpisodes) = withoutPaused(t, e, s)
        TorrentTasks(unfinished = !allCompleted(t, e), downloading = !allCompleted(activeTorrents, activeEpisodes))
    }
}.distinctUntilChanged()

/**
 * 去掉暂停着的: 暂停的那几集的任务不算; 一个种子的集都暂停了 (或它没有分集记录、记录都暂停了) 时整个种子不算.
 * 没有缓存记录的种子行也不算 (记录删了, 任务是要清掉的).
 */
internal fun withoutPaused(
    torrents: List<TorrentCacheInfoEntity>,
    episodes: List<TorrentCacheEpisodeEntity>,
    saves: List<TorrentSaveState>,
): Pair<List<TorrentCacheInfoEntity>, List<TorrentCacheEpisodeEntity>> {
    val paused = saves.filter { it.paused }.mapTo(HashSet()) { it.mediaId to it.episodeId }
    val activeMediaIds = saves.filter { !it.paused }.mapTo(HashSet()) { it.mediaId }
    return torrents.filter { it.mediaId in activeMediaIds } to episodes.filter { (it.mediaId to it.episodeId) !in paused }
}
