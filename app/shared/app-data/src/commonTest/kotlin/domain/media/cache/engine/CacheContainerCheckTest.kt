/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import me.him188.ani.app.data.persistent.database.dao.HttpCacheDownloadStateDao
import me.him188.ani.app.domain.media.DisguisedContainers
import me.him188.ani.app.domain.media.TestMediaList
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.player.data.MediaDataProvider
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.media.resolver.TestUniversalMediaResolver
import me.him188.ani.app.domain.media.resolver.UnsupportedMediaException
import me.him188.ani.app.platform.PlaybackRequestHints
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.httpdownloader.DownloadId
import me.him188.ani.utils.httpdownloader.DownloadOptions
import me.him188.ani.utils.httpdownloader.DownloadProgress
import me.him188.ani.utils.httpdownloader.DownloadSourceRefresher
import me.him188.ani.utils.httpdownloader.DownloadState
import me.him188.ani.utils.httpdownloader.DownloadStatus
import me.him188.ani.utils.httpdownloader.HttpDownloader
import me.him188.ani.utils.httpdownloader.MediaType
import me.him188.ani.utils.httpdownloader.RefreshableHttpDownloader
import org.openani.mediamp.source.MediaExtraFiles
import org.openani.mediamp.source.UriMediaData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 缓存网盘视频时认出写着 `.mp4` 的 MKV ([CacheContainerCheck]). */
class CacheContainerCheckTest {
    private val mkv = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(12)
    private val mp4 = ByteArray(4) + "ftypisom".encodeToByteArray() + ByteArray(4)

    /** 同网盘的解析器: 记下的取转码流 ([transcoded] 为空时网盘没有), 别的取原文件 */
    private inner class DriveResolver(private val transcoded: String? = TRANSCODED, private val hint: String = "4") : MediaResolver by TestUniversalMediaResolver {
        val resolved = mutableListOf<String>()

        override suspend fun resolve(media: Media, episode: EpisodeMetadata): MediaDataProvider<*> {
            val url = transcoded?.takeIf { media.mediaId in DisguisedContainers } ?: ORIGINAL
            resolved += url
            val header = if (url == ORIGINAL) PlaybackRequestHints.PARALLEL_RANGE_HEADER else PlaybackRequestHints.PARALLEL_DOWNLOAD_HEADER
            return object : MediaDataProvider<UriMediaData> {
                override val extraFiles = MediaExtraFiles.EMPTY
                override suspend fun open(scopeForCleanup: CoroutineScope) = UriMediaData(url, mapOf(header to hint))
            }
        }
    }

    private fun media(id: String) = TestMediaList.first().copy(
        mediaId = id,
        kind = MediaSourceKind.WEB,
        download = ResourceLocation.HttpStreamingFile("https://placeholder.drive.test/$id"),
    )

    @Test
    fun `a disguised file is cached as its transcoded stream`() = runTest {
        val resolver = DriveResolver()
        val downloader = HeadCheckingDownloader(mapOf(ORIGINAL to mkv, TRANSCODED to mp4))
        create(engine(downloader, resolver), media("cache.disguised"))
        assertEquals(listOf(ORIGINAL, TRANSCODED), resolver.resolved)
        assertEquals(TRANSCODED, downloader.states.values.single().url)
        assertTrue("cache.disguised" in DisguisedContainers)
    }

    @Test
    fun `a disguised file without a transcoded stream is unsupported and leaves nothing behind`() = runTest {
        val resolver = DriveResolver(transcoded = null)
        val downloader = HeadCheckingDownloader(mapOf(ORIGINAL to mkv))
        val e = assertFailsWith<UnsupportedMediaException> { create(engine(downloader, resolver), media("cache.no-transcoded")) }
        assertTrue(isUnsupportedMedia(IllegalStateException("wrapped", e)))
        assertEquals(2, resolver.resolved.size)
        assertTrue(downloader.states.isEmpty())

        // 已经认出来过的不再试第二遍
        assertFailsWith<UnsupportedMediaException> { create(engine(downloader, resolver), media("cache.no-transcoded")) }
        assertEquals(3, resolver.resolved.size)
    }

    @Test
    fun `a real mp4 is cached as it is`() = runTest {
        val resolver = DriveResolver()
        val downloader = HeadCheckingDownloader(mapOf(ORIGINAL to mp4))
        create(engine(downloader, resolver), media("cache.real"))
        assertEquals(listOf(ORIGINAL), resolver.resolved)
        assertEquals(1, downloader.headsAsked)
        assertFalse("cache.real" in DisguisedContainers)
    }

    @Test
    fun `other platforms and files without the hint are not checked`() = runTest {
        val downloader = HeadCheckingDownloader(mapOf(ORIGINAL to mkv))
        create(engine(downloader, DriveResolver(), checksContainer = false), media("cache.other-platform"))
        create(engine(downloader, DriveResolver(hint = "1")), media("cache.no-hint"))
        assertEquals(2, downloader.states.size)
        assertEquals(0, downloader.headsAsked)
        assertFalse("cache.other-platform" in DisguisedContainers)
    }

    @Test
    fun `an expired transcoded link is replaced by a transcoded one after a restart`() = runTest {
        val resolver = DriveResolver()
        val media = media("cache.restarted")
        val downloader = HeadCheckingDownloader(emptyMap())
        // 重启前认出来过、在下转码流; 重启后只剩落库的记录
        val id = DownloadId("transcoded")
        val refresher = HttpCacheSourceRefresher(resolver, CacheContainerCheck(enabled = true))
        refresher.register(id, media, metadata)
        val state = downloader.stateOf(id, TRANSCODED, mapOf(PlaybackRequestHints.PARALLEL_DOWNLOAD_HEADER to "4"))
        assertEquals(TRANSCODED, assertNotNull(refresher.refresh(state)).url)
        assertEquals(listOf(ORIGINAL, TRANSCODED), resolver.resolved)

        // 下的是原文件的照旧换原文件的地址
        val original = media("cache.restarted-original")
        refresher.register(id, original, metadata)
        val originalState = downloader.stateOf(id, ORIGINAL, mapOf(PlaybackRequestHints.PARALLEL_RANGE_HEADER to "4"))
        assertEquals(ORIGINAL, assertNotNull(refresher.refresh(originalState)).url)
        assertFalse(original.mediaId in DisguisedContainers)
    }

    private val metadata = MediaCacheMetadata(
        subjectId = "1",
        episodeId = "1",
        subjectNames = listOf("Subject"),
        episodeSort = EpisodeSort(1),
        episodeEp = EpisodeSort(1),
        episodeName = "Episode 1",
    )

    private suspend fun TestScope.create(engine: HttpMediaCacheEngine, media: Media): MediaCache =
        engine.createCache(media, metadata, EpisodeMetadata("Episode 1", EpisodeSort(1), EpisodeSort(1)), backgroundScope.coroutineContext)

    private fun engine(downloader: HeadCheckingDownloader, resolver: MediaResolver, checksContainer: Boolean = true) = HttpMediaCacheEngine(
        downloader,
        Path("/unused-test-downloads"),
        resolver,
        "test-storage",
        object : HttpCacheDownloadStateDao {
            override fun getAll() = flowOf(downloader.states.values.toList())
            override suspend fun listAll() = downloader.states.values.toList()
            override suspend fun upsert(state: DownloadState) = Unit
            override suspend fun updateStatus(id: DownloadId, status: DownloadStatus) = Unit
            override suspend fun deleteAll() = Unit
            override suspend fun deleteById(id: DownloadId) = Unit
            override suspend fun getById(id: DownloadId) = downloader.states[id]
        },
        checksContainer = checksContainer,
    )

    private companion object {
        const val ORIGINAL = "https://dl.drive.test/episode.mp4"
        const val TRANSCODED = "https://transcoded.drive.test/episode.mp4"
    }
}

/** 照 [DownloadOptions.acceptHead] 决定建不建任务的假下载器; [heads] 是各地址的文件开头. 不要的同真实实现: 留下一条 FAILED 并返回 null. */
private class HeadCheckingDownloader(private val heads: Map<String, ByteArray>) : HttpDownloader, RefreshableHttpDownloader {
    override var sourceRefresher: DownloadSourceRefresher? = null
    val states = mutableMapOf<DownloadId, DownloadState>()
    var headsAsked = 0

    fun stateOf(id: DownloadId, url: String, headers: Map<String, String>, status: DownloadStatus = DownloadStatus.DOWNLOADING) = DownloadState(
        id, url, "${id.value}.mp4", emptyList(), 0, 0, 0, status,
        relativeSegmentCacheDir = "segments_${id.value}", requestHeaders = headers, mediaType = MediaType.MP4,
    )

    override val progressFlow: Flow<DownloadProgress> = flowOf()
    override val downloadStatesFlow: Flow<List<DownloadState>> = flowOf(emptyList())
    override fun getProgressFlow(downloadId: DownloadId): Flow<DownloadProgress> = flowOf()
    override suspend fun init() = Unit
    override suspend fun download(url: String, options: DownloadOptions): DownloadId = error("unused")
    override suspend fun downloadWithId(downloadId: DownloadId, url: String, options: DownloadOptions): DownloadState? {
        val accepted = options.acceptHead?.let { accept ->
            headsAsked++
            accept(heads.getValue(url))
        } ?: true
        val state = stateOf(downloadId, url, options.headers, if (accepted) DownloadStatus.DOWNLOADING else DownloadStatus.FAILED)
        states[downloadId] = state
        return state.takeIf { accepted }
    }

    override suspend fun resume(downloadId: DownloadId) = true
    override suspend fun getActiveDownloadIds() = states.keys.toList()
    override suspend fun pause(downloadId: DownloadId) = true
    override suspend fun pauseAll() = states.keys.toList()
    override suspend fun cancel(downloadId: DownloadId) = true
    override suspend fun cancelAll() = Unit
    override suspend fun remove(downloadId: DownloadId) = states.remove(downloadId) != null
    override suspend fun getState(downloadId: DownloadId) = states[downloadId]
    override suspend fun getAllStates() = states.values.toList()
    override fun close() = Unit
}
