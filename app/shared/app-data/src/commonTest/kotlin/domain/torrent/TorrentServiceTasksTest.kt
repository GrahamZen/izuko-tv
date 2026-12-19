/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheEpisodeEntity
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheInfoEntity
import me.him188.ani.app.domain.torrent.service.TorrentSaveState
import me.him188.ani.app.domain.torrent.service.TorrentTasks
import me.him188.ani.app.domain.torrent.service.torrentTasksFlow
import kotlin.test.Test
import kotlin.test.assertEquals

class TorrentServiceTasksTest {
    private fun torrent(mediaId: String) = TorrentCacheInfoEntity(mediaId, ByteArray(0), relativeDir = mediaId)
    private fun episode(mediaId: String, episodeId: String, completed: Boolean = false) =
        TorrentCacheEpisodeEntity(mediaId, episodeId, completed = completed, pathInTorrent = "$episodeId.mkv")

    /** 只看记的完成 (连接管理还要看盘上的文件, 这里不管) */
    private fun allCompleted(torrents: List<TorrentCacheInfoEntity>, episodes: List<TorrentCacheEpisodeEntity>): Boolean =
        torrents.all { t -> episodes.filter { it.mediaId == t.mediaId }.let { records -> if (records.isEmpty()) t.completed else records.all { it.completed } } }

    private suspend fun tasksOf(
        torrents: List<TorrentCacheInfoEntity>,
        episodes: List<TorrentCacheEpisodeEntity>,
        saves: List<TorrentSaveState>,
    ): TorrentTasks = torrentTasksFlow(
        MutableStateFlow<Flow<List<TorrentCacheInfoEntity>>?>(flowOf(torrents)),
        MutableStateFlow<Flow<List<TorrentCacheEpisodeEntity>>?>(flowOf(episodes)),
        MutableStateFlow<Flow<List<TorrentSaveState>>?>(flowOf(saves)),
        ::allCompleted,
    ).first()

    @Test
    fun `a paused episode counts as unfinished but not as downloading`() = runTest {
        assertEquals(
            TorrentTasks(unfinished = true, downloading = false),
            tasksOf(listOf(torrent("a")), listOf(episode("a", "1")), listOf(TorrentSaveState("a", "1", paused = true))),
        )
        assertEquals(
            TorrentTasks(unfinished = true, downloading = true),
            tasksOf(listOf(torrent("a")), listOf(episode("a", "1")), listOf(TorrentSaveState("a", "1", paused = false))),
        )
    }

    @Test
    fun `one episode of a pack still downloading keeps the pack downloading`() = runTest {
        val episodes = listOf(episode("pack", "1"), episode("pack", "2"))
        assertEquals(
            TorrentTasks(unfinished = true, downloading = true),
            tasksOf(listOf(torrent("pack")), episodes, listOf(TorrentSaveState("pack", "1", true), TorrentSaveState("pack", "2", false))),
        )
        // 暂停的那一集之外都下完了
        assertEquals(
            TorrentTasks(unfinished = true, downloading = false),
            tasksOf(
                listOf(torrent("pack")),
                listOf(episode("pack", "1"), episode("pack", "2", completed = true)),
                listOf(TorrentSaveState("pack", "1", true), TorrentSaveState("pack", "2", false)),
            ),
        )
    }

    @Test
    fun `a torrent without episode records follows its saves`() = runTest {
        assertEquals(
            TorrentTasks(unfinished = true, downloading = false),
            tasksOf(listOf(torrent("old")), emptyList(), listOf(TorrentSaveState("old", "1", paused = true))),
        )
        assertEquals(
            TorrentTasks(unfinished = true, downloading = true),
            tasksOf(listOf(torrent("old")), emptyList(), listOf(TorrentSaveState("old", "1", paused = false))),
        )
    }

    @Test
    fun `nothing is emitted until all inputs are ready`() = runTest {
        val flow = torrentTasksFlow(
            MutableStateFlow<Flow<List<TorrentCacheInfoEntity>>?>(flowOf(emptyList())),
            MutableStateFlow<Flow<List<TorrentCacheEpisodeEntity>>?>(flowOf(emptyList())),
            MutableStateFlow<Flow<List<TorrentSaveState>>?>(null),
            ::allCompleted,
        )
        assertEquals(null, withTimeoutOrNull(100) { flow.first() })
    }
}
