/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheEpisodeEntity
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.engine.listingEngineOf
import me.him188.ani.app.domain.media.cache.library.recordedPathInTorrent
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.cache.storage.TorrentMediaCacheStorage
import me.him188.ani.app.domain.torrent.TorrentEngine
import me.him188.ani.app.domain.media.download.CopyFileState
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.copyFileStateOf
import me.him188.ani.app.domain.media.download.testDownload
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TorrentCopyFileStateTest : AbstractTorrentMediaCacheEngineTest() {
    @Test
    fun `file listing reads the engine owning the persisted torrent even before restoration`() = runTest {
        val local = createEngine()
        val cloudEngine = object : TorrentEngine by createTestAnitorrentEngine(coroutineContext) {
            override var isSupported = true
            var available = true
            override suspend fun canServe(uri: String): Boolean = available
        }
        val cloud = createEngine(engine = cloudEngine, engineKey = MediaCacheEngineKey.PikPak)
        val stores = listOf(local, cloud).map { engine ->
            TorrentMediaCacheStorage(CACHE_MEDIA_SOURCE_ID, metadataStore, engine, flowOf(0f), "test", backgroundScope.coroutineContext)
        }
        try {
            val manager = MediaDownloadManager(stores, backgroundScope)
            // 没缓存过的: 列文件与建下载是同一个引擎
            assertEquals(cloud, manager.listingEngineOf(testMedia))
            assertEquals(cloud, manager.defaultStorageFor(testMedia).engine)
            cloudEngine.available = false
            assertEquals(local, manager.listingEngineOf(testMedia))
            assertEquals(local, manager.defaultStorageFor(testMedia).engine)
            val save = MediaCacheSave(testMedia, testDownload(2).metadata, MediaCacheEngineKey.PikPak)
            metadataStore.updateData { listOf(save) }
            assertEquals(cloud, manager.listingEngineOf(testMedia))
            cloudEngine.isSupported = false
            assertNull(manager.listingEngineOf(testMedia))
            metadataStore.updateData { listOf(save.copy(engine = local.engineKey)) }
            assertEquals(local, manager.listingEngineOf(testMedia))
        } finally {
            stores.forEach { it.close() }
        }
    }

    @Test
    fun `A186 a file downloaded by PikPak is identified by its torrent path`() = runTest {
        val storage = TorrentMediaCacheStorage(
            CACHE_MEDIA_SOURCE_ID, metadataStore, createEngine(engineKey = MediaCacheEngineKey.PikPak),
            flowOf(0f), "PikPak", backgroundScope.coroutineContext,
        )
        try {
            val cache = testDownload(2)
            storage.listFlow.value = listOf(cache)
            val manager = MediaDownloadManager(listOf(storage), backgroundScope)
            val key = cache.mediaCacheKey
            assertNull(manager.copyFileStateOf(key))

            val file = TorrentCacheEpisodeEntity(key.mediaId, key.episodeId, pathInTorrent = "Pack/02.mkv")
            torrentInfoDatabase.upsertEpisode(file)
            assertEquals(CopyFileState("Pack/02.mkv", downloaded = false), manager.copyFileStateOf(key))
            torrentInfoDatabase.upsertEpisode(file.copy(completed = true))
            assertEquals(CopyFileState("Pack/02.mkv", downloaded = true), manager.copyFileStateOf(key))
            assertEquals("Pack/02.mkv", recordedPathInTorrent(storage, cache), "发布到片库的说明文件要保留种子内路径")
        } finally {
            storage.close()
        }
    }
}
