/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EngineSnapshotsTest {
    @Test
    fun `only the snapshots of the engine are subscribed and none while it has no download`() = runTest {
        val local = DownloadTestStorage(testDownloadEngine(MediaCacheEngineKey.Anitorrent), mediaSourceId = "local")
        val cloud = DownloadTestStorage(testDownloadEngine(MediaCacheEngineKey.PikPak), mediaSourceId = "cloud")
        val localCache = testDownload(1)
        local.listFlow.value = listOf(localCache)
        val manager = MediaDownloadManager(listOf(local, cloud), backgroundScope)
        val seen = mutableListOf<List<DownloadSnapshot>>()
        backgroundScope.launch { manager.snapshotsOfEngine(MediaCacheEngineKey.PikPak).collect { seen += it } }
        runCurrent()
        // 这一类一份都没有: 一份快照都不订 (别的那一份的计时器不起)
        assertEquals(emptyList(), seen.last())
        assertEquals(0, localCache.fileStats.subscriptionCount.value)

        // 有了一份: 只订它
        val cloudCache = testDownload(2)
        cloud.listFlow.value = listOf(cloudCache)
        runCurrent()
        assertEquals(listOf(cloudCache.cacheId), seen.last().map { it.id })
        assertTrue(cloudCache.fileStats.subscriptionCount.value > 0)
        assertEquals(0, localCache.fileStats.subscriptionCount.value)
    }
}
