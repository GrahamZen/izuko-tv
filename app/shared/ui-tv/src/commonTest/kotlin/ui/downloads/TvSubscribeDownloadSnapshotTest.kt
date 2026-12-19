/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.download.DownloadSnapshot
import me.him188.ani.app.tools.toProgress
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes

/**
 * 下载快照换成订阅界面读的一份 ([toSubscribeDownload]): 下好了只认缓存层说下好了.
 */
class TvSubscribeDownloadSnapshotTest {
    private fun snapshot(status: MediaCacheState, progress: Float, merging: Boolean = false, episodeId: String = "108") = DownloadSnapshot(
        id = "c1",
        metadata = MediaCacheMetadata(
            subjectId = "1",
            episodeId = episodeId,
            subjectNames = listOf("Show"),
            episodeSort = EpisodeSort(8),
            episodeName = "Episode 8",
        ),
        status = status,
        progress = progress.toProgress(),
        totalSize = 400.bytes,
        downloadSpeed = 0.bytes,
        canPlay = false,
        mediaSourceId = "web",
        engineKey = MediaCacheEngineKey.WebM3u,
        operation = null,
        mergeProgress = if (merging) 0.5f.toProgress() else null,
    )

    private val media = testMedia("m8")

    @Test
    fun `bytes all in while still merging is not downloaded yet`() {
        val merging = snapshot(MediaCacheState.IN_PROGRESS, 1f, merging = true).toSubscribeDownload("c1", media)!!
        assertFalse(merging.completed, "缓存层还没说下好了")
        assertEquals(1f, merging.progress)
        // 卡上、订阅详情照它: 这一集在下, 不算已下载
        val local = tvSubscribeLocalOf(listOf(merging))
        assertEquals(emptySet(), local.completed)
        assertEquals(setOf(108), local.downloading)
        assertEquals(mapOf(108 to TvSubscribeShownProgress(1f)), tvSubscribeProgressOf(listOf(merging)))
        // 字节满了而没在合并的 (缓存层还没报完成) 也一样
        assertFalse(snapshot(MediaCacheState.IN_PROGRESS, 1f).toSubscribeDownload("c1", media)!!.completed)
    }

    @Test
    fun `only the cache saying completed counts as downloaded`() {
        val done = snapshot(MediaCacheState.COMPLETED, 1f).toSubscribeDownload("c1", media)!!
        assertTrue(done.completed)
        assertEquals(TvSubscribeDownload(108, "c1", "m8", completed = true, totalBytes = 400, progress = 1f, speedBytes = 0, title = media.originalTitle, media = media, key = MediaCacheKey("m8", "1", "108")), done)
        assertEquals(setOf(108), tvSubscribeLocalOf(listOf(done)).completed)
    }

    @Test
    fun `the percent of an unfinished copy rounds down and never reaches 100`() {
        assertEquals(72, tvSubscribeDownloadPercent(0.726f))
        assertEquals(64, tvSubscribeDownloadPercent(0.649f))
        assertEquals(99, tvSubscribeDownloadPercent(0.996f))
        // 字节满了还在合并分段
        assertEquals(99, tvSubscribeDownloadPercent(1f))
        assertEquals(0, tvSubscribeDownloadPercent(0f))
        // 卡上同一个数
        val progress = tvSubscribeProgressOf(listOf(snapshot(MediaCacheState.IN_PROGRESS, 0.996f).toSubscribeDownload("c1", media)!!))
        assertEquals(99, progress[108]?.fraction?.let(::tvSubscribeDownloadPercent))
    }

    @Test
    fun `the summary the cards are placed by does not change while a download only makes progress`() {
        fun copy(progress: Float, status: MediaCacheState = MediaCacheState.IN_PROGRESS) = snapshot(status, progress).toSubscribeDownload("c1", media)!!
        // 只是下到多少变了: 汇总一样 (distinctUntilChanged 以后不出新值, 卡片不重算), 下到多少另读
        assertEquals(tvSubscribeLocalOf(listOf(copy(0.3f))), tvSubscribeLocalOf(listOf(copy(0.6f))))
        assertEquals(mapOf(108 to TvSubscribeShownProgress(0.6f)), tvSubscribeProgressOf(listOf(copy(0.6f))))
        // 下好了: 汇总变了, 进度里不再列
        val done = tvSubscribeLocalOf(listOf(copy(1f, MediaCacheState.COMPLETED)))
        assertEquals(TvSubscribeLocal(completed = setOf(108)), done)
        assertEquals(emptyMap(), tvSubscribeProgressOf(listOf(copy(1f, MediaCacheState.COMPLETED))))
        // 多一份: 汇总也变
        assertEquals(TvSubscribeLocal(downloading = setOf(108), started = setOf(108)), tvSubscribeLocalOf(listOf(copy(0.3f))))
        // 停着的带上停着 (卡上、订阅详情写已暂停)
        assertTrue(copy(0.3f, MediaCacheState.PAUSED).paused)
        assertFalse(copy(0.3f).paused)
        assertEquals(TvSubscribeLocal(), tvSubscribeLocalOf(emptyList()))
    }

    @Test
    fun `a snapshot without a readable episode is left out`() {
        assertNull(snapshot(MediaCacheState.COMPLETED, 1f, episodeId = "x").toSubscribeDownload("c1", media))
    }
}
