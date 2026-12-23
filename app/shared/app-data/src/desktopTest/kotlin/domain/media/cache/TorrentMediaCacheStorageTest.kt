/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.persistent.database.dao.TorrentCacheEpisodeEntity
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.app.domain.media.player.PlaybackActivity
import me.him188.ani.app.domain.media.player.ActivePlayback
import me.him188.ani.app.domain.media.download.handoverChoices
import me.him188.ani.app.domain.media.download.localCopyKeyOf
import me.him188.ani.app.domain.media.cache.engine.TorrentFileListing
import me.him188.ani.app.domain.media.cache.engine.TorrentFilesState
import me.him188.ani.datasources.api.Media
import me.him188.ani.app.domain.media.download.displacedCopyOf
import me.him188.ani.app.domain.media.download.changeEpisodeFiles
import me.him188.ani.app.domain.media.download.EpisodeFileChainOutcome
import me.him188.ani.app.domain.media.download.HandoverStart
import me.him188.ani.app.domain.media.download.EpisodeFileChain
import me.him188.ani.app.domain.media.download.DisplacedCopy
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.domain.media.cache.engine.TorrentMediaCacheEngine
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.cache.library.LibraryEngineKey
import me.him188.ani.app.domain.media.cache.library.MediaLibraryLayout
import me.him188.ani.app.domain.media.cache.library.createLibraryMediaCacheStorage
import me.him188.ani.app.domain.media.cache.library.writeLibrarySidecar
import me.him188.ani.app.domain.media.cache.location.InternalOnlyMediaCacheLocations
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.cache.storage.TorrentMediaCacheStorage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.torrent.TorrentEngine
import me.him188.ani.app.torrent.anitorrent.session.AnitorrentDownloadSession
import me.him188.ani.app.torrent.anitorrent.test.TestAnitorrentTorrentDownloader
import me.him188.ani.app.torrent.anitorrent.test.TestTorrentDescriptor
import me.him188.ani.app.torrent.anitorrent.test.TestTorrentFileInfo
import me.him188.ani.app.torrent.api.HttpFileDownloader
import me.him188.ani.app.torrent.api.TorrentDownloader
import me.him188.ani.app.torrent.api.TorrentDownloaderConfig
import me.him188.ani.app.torrent.api.TorrentDownloaderFactory
import me.him188.ani.app.torrent.api.TorrentHandleState
import me.him188.ani.app.torrent.api.TorrentLibraryLoader
import me.him188.ani.app.torrent.api.files.AbstractTorrentFileEntry
import me.him188.ani.app.torrent.api.files.EncodedTorrentInfo
import me.him188.ani.app.torrent.api.files.FilePriority
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.unwrapCached
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.absolutePath
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * @see TorrentMediaCacheStorage
 */
class TorrentMediaCacheStorageTest : AbstractTorrentMediaCacheEngineTest() {

    private val storages = mutableListOf<TorrentMediaCacheStorage>()

    private val metadataFlow = metadataStore.data
        .map { list ->
            list
                .filter { it.engine == CacheEngineKey }
                .sortedBy { it.origin.mediaId } // consistent stable order
        }


    private fun cleanup() {
        storages.forEach { it.close() }
        storages.clear()
    }

    private fun runTest(
        context: CoroutineContext = EmptyCoroutineContext,
        timeout: Duration = 5.seconds,
        testBody: suspend TestScope.() -> Unit
    ) = kotlinx.coroutines.test.runTest(context, timeout) {
        try {
            testBody()
        } finally {
            cleanup()
        }
    }

    @Test
    fun `persisted ownership is available before cache restoration`() = runTest {
        metadataStore.updateData {
            listOf(MediaCacheSave(testMedia, mediaCacheMetadata(), CacheEngineKey))
        }
        val disabled = UnsupportedTorrentEngine(createTestAnitorrentEngine(coroutineContext))
        val storage = createStorage(createEngine(engine = disabled))

        assertTrue(storage.listFlow.value.isEmpty())
        assertTrue(storage.hasRecordForMedia(testMedia.mediaId))
        assertFalse(storage.hasRecordForMedia("unrelated-media"))
    }

    @Test
    fun `resumeByUser turns an auto cache into an explicit one`() = runTest {
        val storage = createStorage(
            createEngine(onDownloadStarted = { it.onTorrentChecked() }),
        )

        val cache = storage.cache(testMedia, mediaCacheMetadata(autoCached = true), resume = true)

        cache.resumeByUser()
        advanceUntilIdle()
        assertEquals(false, cache.metadata.autoCached)
        assertEquals(FilePriority.NORMAL, cache.requestingPriority())

        assertEquals(
            false,
            metadataFlow.first().single { it.origin.mediaId == cache.origin.mediaId }.metadata.autoCached,
        )
    }

    @Test
    fun `downloading a season promotes the record left by playback instead of adding one`() = runTest {
        val storage = createStorage(
            createEngine(onDownloadStarted = { it.onTorrentChecked() }),
        )

        // 播放第 1 集时跟随播放建立的记录.
        val played = storage.cache(testMedia, mediaCacheMetadata(autoCached = true, episodeId = "1"), resume = true)

        // 批量下载整季: 每集一次请求, 共用同一个合集 media, autoCached 为 false.
        val ep1 = storage.cache(testMedia, mediaCacheMetadata(autoCached = false, episodeId = "1"), resume = true)
        val ep2 = storage.cache(testMedia, mediaCacheMetadata(autoCached = false, episodeId = "2"), resume = true)
        advanceUntilIdle()

        assertSame(played, ep1)
        assertEquals(listOf(ep1, ep2), storage.listFlow.first())

        val saves = metadataFlow.first()
        assertEquals(listOf("1", "2"), saves.map { it.metadata.episodeId }.sorted())
        assertEquals(false, saves.single { it.metadata.episodeId == "1" }.metadata.autoCached)
        assertEquals(false, ep1.metadata.autoCached)
        assertEquals(FilePriority.NORMAL, ep1.requestingPriority())
    }

    @Test
    fun `deleting one record of a pack keeps the row for the others`() = runTest {
        val storage = createStorage(
            createEngine(onDownloadStarted = { it.onTorrentChecked() }),
        )

        val ep1 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "1"), resume = false)
        val ep2 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "2"), resume = false)
        assertEquals(2, storage.listFlow.first().size)

        assertEquals(true, storage.delete(ep1))
        assertEquals(listOf(ep2), storage.listFlow.first())
        assertNotNull(torrentInfoDatabase.get(testMedia.mediaId))

        assertEquals(true, storage.delete(ep2))
        assertNull(torrentInfoDatabase.get(testMedia.mediaId))
    }

    @Test
    fun `deleting one episode of a pack discards its data while another episode still downloads`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = {
            TestTorrentDescriptor("pack", numPieces = 1000, lastPieceSize = 1024, pieceLength = 1024).apply {
                files.add(TestTorrentFileInfo("[Test] Pack - 01 [1080P].mkv", "[Test] Pack - 01 [1080P].mkv", 512_000))
                files.add(TestTorrentFileInfo("[Test] Pack - 02 [1080P].mkv", "[Test] Pack - 02 [1080P].mkv", 512_000))
            }
        }
        fun metadata(episode: Int) = mediaCacheMetadata(episodeId = episode.toString()).copy(
            episodeSort = EpisodeSort(episode),
            episodeEp = EpisodeSort(episode),
        )

        val ep1 = storage.cache(testMedia, metadata(1), resume = true)
        val ep2 = storage.cache(testMedia, metadata(2), resume = true)
        advanceUntilIdle()
        recordPath("2", "[Test] Pack - 02 [1080P].mkv")
        val handle = downloader.native.handles.single()

        assertEquals(true, storage.delete(ep1))
        awaitReal { handle.discardedFiles.isNotEmpty() }
        assertEquals(listOf(0), handle.discardedFiles, "only the deleted episode is discarded")
        assertEquals(FilePriority.NORMAL, (ep2 as TorrentMediaCacheEngine.TorrentMediaCache).requestingPriority())

        // the last one goes with the whole torrent
        assertEquals(true, storage.delete(ep2))
        awaitReal(300.milliseconds) { false }
        assertEquals(listOf(0), handle.discardedFiles)
    }

    @Test
    fun `deleting an episode keeps the file that another record still uses`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        // 单文件的种子: 两集选中的是同一个文件, 像合集里特别篇选中了同号正片那样
        val ep1 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "1"), resume = true)
        val ep2 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "2"), resume = true)
        advanceUntilIdle()
        recordPath("2", "test.mkv")
        val handle = downloader.native.handles.single()

        assertEquals(true, storage.delete(ep1))
        awaitReal(300.milliseconds) { false }
        assertEquals(emptyList(), handle.discardedFiles)
        assertEquals(FilePriority.NORMAL, (ep2 as TorrentMediaCacheEngine.TorrentMediaCache).requestingPriority())
    }

    @Test
    fun `startup discards the data of pack files that lost their record`() = runTest {
        val packDescriptor = {
            TestTorrentDescriptor("pack", numPieces = 1000, lastPieceSize = 1024, pieceLength = 1024).apply {
                files.add(TestTorrentFileInfo("[Test] Pack - 01 [1080P].mkv", "[Test] Pack - 01 [1080P].mkv", 512_000))
                files.add(TestTorrentFileInfo("[Test] Pack - 02 [1080P].mkv", "[Test] Pack - 02 [1080P].mkv", 512_000))
            }
        }
        fun metadata(episode: Int) = mediaCacheMetadata(episodeId = episode.toString()).copy(
            episodeSort = EpisodeSort(episode),
            episodeEp = EpisodeSort(episode),
        )
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        (torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader).native.descriptor = packDescriptor
        storage.cache(testMedia, metadata(1), resume = true)
        storage.cache(testMedia, metadata(2), resume = true)
        advanceUntilIdle()
        recordPath("1", "[Test] Pack - 01 [1080P].mkv")
        // 旧版本删掉第二集: 记录没了, 数据还在种子里
        metadataStore.updateData { saves -> saves.filterNot { it.metadata.episodeId == "2" } }
        torrentInfoDatabase.deleteEpisode(testMedia.mediaId, "2")
        storage.close()

        val restarted = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = packDescriptor
        restarted.restorePersistedCaches()
        restarted.listFlow.first { it.size == 1 }
        val handle = downloader.native.handles.single()
        awaitReal { handle.discardedFiles.isNotEmpty() }
        assertEquals(listOf(1), handle.discardedFiles)
    }

    @Test
    fun `a paused download does not move its download window when pieces finish`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        // 分块够大, 文件头尾之外还有普通分块, 才有下载窗口
        downloader.native.descriptor = {
            TestTorrentDescriptor("big", numPieces = 100, lastPieceSize = 1L shl 20, pieceLength = 1L shl 20).apply {
                files.add(TestTorrentFileInfo("big.mkv", "big.mkv", 100L shl 20))
            }
        }
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = true)
        advanceUntilIdle()
        val handle = downloader.native.handles.single()
        // 窗口里的普通分块: 截止时间排在文件头尾的分块之后
        val window = handle.pieceDeadlines.indices.filter { (handle.pieceDeadlines[it] ?: Int.MIN_VALUE) > -5000 }
        assertTrue(window.size >= 2, "no download window: ${handle.pieceDeadlines}")

        cache.pause()
        advanceUntilIdle()
        handle.clearPieceDeadlines()
        downloader.dispatchToFirstSession { it.onPieceFinished(window[0]) }
        advanceUntilIdle()
        assertTrue(handle.pieceDeadlines.all { it == null }, "the paused download asked for more pieces")

        cache.resume()
        advanceUntilIdle()
        handle.clearPieceDeadlines()
        downloader.dispatchToFirstSession { it.onPieceFinished(window[1]) }
        advanceUntilIdle()
        assertTrue(handle.pieceDeadlines.any { it != null }, "a running download moves its window")
    }

    @Test
    fun `an episode cached again after its data was discarded moves its download window`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = {
            TestTorrentDescriptor("pack", numPieces = 60, lastPieceSize = 1L shl 20, pieceLength = 1L shl 20).apply {
                files.add(TestTorrentFileInfo("[Test] Pack - 01 [1080P].mkv", "[Test] Pack - 01 [1080P].mkv", 30L shl 20))
                files.add(TestTorrentFileInfo("[Test] Pack - 02 [1080P].mkv", "[Test] Pack - 02 [1080P].mkv", 30L shl 20))
            }
        }
        fun metadata(episode: Int) = mediaCacheMetadata(episodeId = episode.toString()).copy(
            episodeSort = EpisodeSort(episode),
            episodeEp = EpisodeSort(episode),
        )
        val ep1 = storage.cache(testMedia, metadata(1), resume = true)
        storage.cache(testMedia, metadata(2), resume = true)
        advanceUntilIdle()
        recordPath("2", "[Test] Pack - 02 [1080P].mkv")
        val handle = downloader.native.handles.single()
        // 第一集在这次会话里下完: 它的下载窗口走到头
        for (piece in 0 until 30) downloader.dispatchToFirstSession { it.onPieceFinished(piece) }
        advanceUntilIdle()

        assertEquals(true, storage.delete(ep1))
        awaitReal { handle.discardedFiles.isNotEmpty() }
        assertEquals(listOf(0), handle.discardedFiles)

        storage.cache(testMedia, metadata(1), resume = true)
        advanceUntilIdle()
        val window = (0 until 30).filter { (handle.pieceDeadlines[it] ?: Int.MIN_VALUE) > -5000 }
        assertTrue(window.size >= 2, "no download window: ${handle.pieceDeadlines}")
        handle.clearPieceDeadlines()
        downloader.dispatchToFirstSession { it.onPieceFinished(window[0]) }
        advanceUntilIdle()
        assertTrue((0 until 30).any { handle.pieceDeadlines[it] != null }, "the window stays where the old download ended")
    }

    @Test
    fun `episodes of a pack cached together download one at a time in episode order`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        // 种子里的文件顺序与集数不同: 分块 0-29 是第二集, 30-59 第一集, 60-89 第三集
        downloader.native.descriptor = {
            TestTorrentDescriptor("pack", numPieces = 90, lastPieceSize = 1L shl 20, pieceLength = 1L shl 20).apply {
                for (episode in listOf("02", "01", "03")) {
                    files.add(TestTorrentFileInfo("[Test] Pack - $episode [1080P].mkv", "[Test] Pack - $episode [1080P].mkv", 30L shl 20))
                }
            }
        }
        fun metadata(episode: Int) = mediaCacheMetadata(episodeId = episode.toString()).copy(
            episodeSort = EpisodeSort(episode),
            episodeEp = EpisodeSort(episode),
        )
        val ep2 = storage.cache(testMedia, metadata(2), resume = true)
        storage.cache(testMedia, metadata(3), resume = true)
        storage.cache(testMedia, metadata(1), resume = true)
        advanceUntilIdle()
        val handle = downloader.native.handles.single()
        val ep2Pieces = 0 until 30
        val ep1Pieces = 30 until 60
        val ep3Pieces = 60 until 90

        assertEquals(mapOf(0 to FilePriority.LOW, 1 to FilePriority.NORMAL, 2 to FilePriority.LOW), handle.filePriorities)
        assertTrue(ep3Pieces.all { handle.pieceDeadlines[it] == null }, "a waiting episode asked for pieces")
        handle.clearPieceDeadlines()
        downloader.dispatchToFirstSession { it.onPieceFinished(5) }
        advanceUntilIdle()
        assertTrue(ep2Pieces.all { handle.pieceDeadlines[it] == null }, "a waiting episode moved its window")

        // 第一集下完, 第二集接上并从头排下载窗口
        for (piece in ep1Pieces) downloader.dispatchToFirstSession { it.onPieceFinished(piece) }
        advanceUntilIdle()
        assertEquals(FilePriority.NORMAL, handle.filePriorities[0])
        assertEquals(FilePriority.LOW, handle.filePriorities[2])
        assertTrue(ep2Pieces.any { handle.pieceDeadlines[it] != null }, "the next episode did not start its window")

        // 暂停的不占位置
        ep2.pause()
        advanceUntilIdle()
        assertEquals(FilePriority.IGNORE, handle.filePriorities[0])
        assertEquals(FilePriority.NORMAL, handle.filePriorities[2])
        assertTrue(ep3Pieces.any { handle.pieceDeadlines[it] != null }, "the last episode did not start its window")
    }

    @Test
    fun `trackers added to the config also reach downloads in progress`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        storage.cache(testMedia, mediaCacheMetadata(), resume = true)
        advanceUntilIdle()
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        val handle = downloader.native.handles.single()
        val added = handle.trackers.toList()
        val subscribed = "udp://subscribed.example:6969/announce"

        downloader.applyConfig(TorrentDownloaderConfig(extraTrackers = listOf(subscribed)))
        assertEquals(added + subscribed, handle.trackers)

        // 没变的配置 (比如只改了限速) 不再重复加
        downloader.applyConfig(TorrentDownloaderConfig(extraTrackers = listOf(subscribed)))
        assertEquals(added + subscribed, handle.trackers)
    }

    @Test
    fun `a paused download stays paused after a restart`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = true)
        advanceUntilIdle()
        cache.pause()
        advanceUntilIdle()
        assertEquals(true, metadataStore.data.first().single().metadata.paused)
        storage.close()

        val restarted = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        // 先收下服务的连接状态: 启动恢复之后才收到的话算作重连, 会再刷新一遍、换掉这里拿到的缓存对象
        advanceUntilIdle()
        restarted.restorePersistedCaches()
        val restored = restarted.listFlow.first { it.size == 1 }.single() as TorrentMediaCacheEngine.TorrentMediaCache
        advanceUntilIdle()
        assertEquals(MediaCacheState.PAUSED, restored.state.first())
        assertEquals(FilePriority.IGNORE, restored.requestingPriority())

        restored.resume()
        advanceUntilIdle()
        assertEquals(false, metadataStore.data.first().single().metadata.paused)
        assertEquals(FilePriority.NORMAL, restored.requestingPriority())
    }

    /**
     * 恢复时种子停在「校验盘上的数据」, 放行之前认不出文件: 真机上没有新的续传数据时 (被系统杀掉、覆盖安装) 要校验好几分钟.
     * [holding] 时开始的会话按到达顺序排在 [waiting] 里, 之后开始的当场认完.
     */
    private class HeldChecks {
        @Volatile
        var holding = true
        val waiting = CopyOnWriteArrayList<CompletableDeferred<Unit>>()

        suspend fun onStarted(session: AnitorrentDownloadSession) {
            if (holding) CompletableDeferred<Unit>().also { waiting += it }.await()
            session.onTorrentChecked()
        }
    }

    private val testMedia2 = createTestDefaultMedia(
        mediaId = "dmhy.3",
        mediaSourceId = "dmhy",
        originalTitle = "夜晚的水母不会游泳 02 测试剧集2",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:2"),
        originalUrl = "https://example.com/2",
        publishedTime = 1724493292759,
        episodeRange = EpisodeRange.single(EpisodeSort(2)),
        properties = createTestMediaProperties(),
        kind = MediaSourceKind.BitTorrent,
        location = MediaSourceLocation.Online,
    )

    /**
     * 存好 [media] 的下载再关掉存储, 之后新建的存储带着 [checks] 启动恢复, 等到每条下载都停在校验上
     * (恢复不等种子信息: 条数比恢复同时做的多也一样)
     */
    private suspend fun TestScope.restartWithHeldChecks(
        checks: HeldChecks,
        vararg media: Pair<DefaultMedia, String>,
    ): TorrentMediaCacheStorage {
        val first = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        for ((m, episodeId) in media) first.cache(m, mediaCacheMetadata(episodeId = episodeId), resume = true)
        advanceUntilIdle()
        first.close()

        val restarted = createStorage(createEngine(onDownloadStarted = checks::onStarted))
        // 先收下服务的连接状态: 启动恢复之后才收到的话算作重连, 会再刷新一遍
        advanceUntilIdle()
        restarted.restorePersistedCaches()
        awaitReal { checks.waiting.size == media.size }
        assertEquals(media.size, checks.waiting.size, "the restored downloads are checking their files")
        checks.holding = false
        return restarted
    }

    /** 种子的文件认出来了 (校验放行之后) */
    private suspend fun MediaCache.awaitFileKnown() {
        (this as TorrentMediaCacheEngine.TorrentMediaCache).fileHandle.entry.first { it != null }
    }

    private fun mediaOfTorrent(n: Int) = createTestDefaultMedia(
        mediaId = "dmhy.${100 + n}",
        mediaSourceId = "dmhy",
        originalTitle = "夜晚的水母不会游泳 02 测试剧集$n",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:${100 + n}"),
        originalUrl = "https://example.com/${100 + n}",
        publishedTime = 1724493292760 + n,
        episodeRange = EpisodeRange.single(EpisodeSort(2)),
        properties = createTestMediaProperties(),
        kind = MediaSourceKind.BitTorrent,
        location = MediaSourceLocation.Online,
    )

    @Test
    fun `restored downloads are listed while their files are still being checked`() = runTest(timeout = 30.seconds) {
        val checks = HeldChecks()
        // 比恢复同时做的条数 (8) 多: 恢复不等种子信息, 不排队
        val media = (1..9).map { mediaOfTorrent(it) to it.toString() }
        val restarted = restartWithHeldChecks(checks, *media.toTypedArray())
        val listed = restarted.listFlow.first { it.size == media.size }
        for (cache in listed) {
            assertNull((cache as TorrentMediaCacheEngine.TorrentMediaCache).fileHandle.entry.first(), "the file of $cache is known before the check")
        }
        // 没认完文件的取播放地址不等: 选源时列缓存要取它
        val (m, episodeId) = media.last()
        val restored = listed.single { it.origin.mediaId == m.mediaId }
        assertEquals(m.download, restored.getCachedMedia().download)

        // 同一集再建一次: 直接复用列出来的那份, 不另开下载
        assertSame(restored, restarted.cache(m, mediaCacheMetadata(episodeId = episodeId), resume = true))

        checks.waiting.forEach { it.complete(Unit) }
        for (cache in listed) {
            cache.awaitFileKnown()
            assertEquals(FilePriority.NORMAL, (cache as TorrentMediaCacheEngine.TorrentMediaCache).requestingPriority())
        }
        assertEquals(media.size, restarted.listFlow.value.size)
        assertEquals(media.size, metadataStore.data.first().size)
    }

    @Test
    fun `a restored download the user resumes as soon as it is listed keeps downloading`() = runTest {
        val first = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val cache = first.cache(testMedia, mediaCacheMetadata(), resume = true)
        advanceUntilIdle()
        cache.pause()
        advanceUntilIdle()
        first.close()

        val restarted = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        advanceUntilIdle()
        // 列出来的那一刻用户就点了继续 (同一集的新建这时也直接复用它): 恢复要在列出来之前把暂停办完, 之后再办会盖掉用户的继续
        backgroundScope.launch(Dispatchers.Unconfined) {
            restarted.listFlow.first { it.isNotEmpty() }.single().resume()
        }
        restarted.restorePersistedCaches()
        val restored = restarted.listFlow.first { it.isNotEmpty() }.single()
        restored.awaitFileKnown()
        awaitReal { !restored.metadata.paused }
        advanceUntilIdle()
        assertEquals(FilePriority.NORMAL, (restored as TorrentMediaCacheEngine.TorrentMediaCache).requestingPriority())
        assertEquals(false, metadataStore.data.first().single().metadata.paused)
    }

    @Test
    fun `a new download does not wait for restored downloads that are still checking their files`() = runTest {
        val checks = HeldChecks()
        val restarted = restartWithHeldChecks(checks, testMedia to "1")

        val created = async { restarted.cache(testMedia2, mediaCacheMetadata(episodeId = "2"), resume = true) }
        awaitReal { created.isCompleted }
        assertTrue(created.isCompleted, "creating a download waited for the restore")
        val both = restarted.listFlow.first { it.size == 2 }
        assertEquals(setOf(testMedia.mediaId, testMedia2.mediaId), both.mapTo(HashSet()) { it.origin.mediaId })

        val shown = CopyOnWriteArrayList<List<String>>()
        backgroundScope.launch { restarted.listFlow.collect { list -> shown += list.map { it.origin.mediaId } } }
        checks.waiting.forEach { it.complete(Unit) }
        both.forEach { it.awaitFileKnown() }
        assertEquals(2, metadataStore.data.first().size)
        // 刷新要等启动恢复做完 (含清扫) 才开始: 恢复完合并列表时没把恢复期间新建的那份去掉
        restarted.refreshCache()
        assertTrue(shown.all { it.size == 2 }, "the list after the restore: $shown")
    }

    @Test
    fun `a download deleted while its files are still being checked is not put back`() = runTest {
        val checks = HeldChecks()
        val restarted = restartWithHeldChecks(checks, testMedia to "1", testMedia2 to "2")
        val listed = restarted.listFlow.first { it.size == 2 }
        val deleted = listed.single { it.origin.mediaId == testMedia.mediaId }
        val left = listed.single { it.origin.mediaId == testMedia2.mediaId }

        // 删除不等认文件
        assertTrue(restarted.delete(deleted))
        val lists = CopyOnWriteArrayList<List<String>>()
        backgroundScope.launch { restarted.listFlow.collect { list -> lists += list.map { it.origin.mediaId } } }
        checks.waiting.forEach { it.complete(Unit) }
        left.awaitFileKnown()
        // 刷新照记录恢复: 删掉的那份不放回去
        restarted.refreshCache()
        assertTrue(lists.none { testMedia.mediaId in it }, "the list after the delete: $lists")
        assertEquals(listOf(testMedia2.mediaId), metadataStore.data.first().map { it.origin.mediaId })
    }

    @Test
    fun `a download deleted while the startup cleanup waits for the torrent service is deleted at once`() = runTest {
        val original = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        original.cache(testMedia, mediaCacheMetadata(), resume = false)
        original.close()

        // 应用在后台被拉起、电视睡着: BT 服务一直连不上, 拿下载引擎的都在等 (恢复出来的这份在后台等, 启动清扫也等)
        val serviceConnected = CompletableDeferred<Unit>()
        val downloaderRequests = AtomicInteger()
        val delegate = createTestAnitorrentEngine(coroutineContext)
        val awaitingService = object : TorrentEngine by delegate {
            override suspend fun getDownloader(): TorrentDownloader {
                downloaderRequests.incrementAndGet()
                serviceConnected.await()
                return delegate.getDownloader()
            }
        }
        val restarted = createStorage(createEngine(engine = awaitingService, onDownloadStarted = { it.onTorrentChecked() }))
        restarted.restorePersistedCaches()
        val listed = restarted.listFlow.first { it.isNotEmpty() }.single()
        awaitReal { downloaderRequests.get() >= 2 }
        assertEquals(2, downloaderRequests.get(), "the restored download and the startup cleanup both wait for the service")

        // 删除不等服务: 逻辑删除马上做完, 列表与记录里都没了
        val deletion = async { restarted.delete(listed) }
        awaitReal { deletion.isCompleted }
        assertTrue(deletion.isCompleted, "the delete waits for the torrent service")
        assertTrue(deletion.await())
        assertTrue(restarted.listFlow.value.isEmpty())
        assertTrue(metadataStore.data.first().isEmpty())

        // 服务连上以后清扫照常做完, 删掉的那份不回来
        serviceConnected.complete(Unit)
        advanceUntilIdle()
        restarted.refreshCache()
        assertTrue(restarted.listFlow.value.isEmpty(), "the deleted download is back: ${restarted.listFlow.value}")
        assertNull(torrentInfoDatabase.getEpisode(testMedia.mediaId, "1"))
    }

    @Test
    fun `a download deleted before its torrent info arrives leaves no files`() = runTest {
        val never = CompletableDeferred<Unit>()
        val storage = createStorage(createEngine(onDownloadStarted = { never.await(); it.onTorrentChecked() }))
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = true)
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        awaitReal { downloader.openSessions.value.isNotEmpty() }
        assertNull(cache.fileHandle.entry.first(), "the torrent info has arrived")
        val torrentDir = File(dir, assertNotNull(torrentInfoDatabase.get(testMedia.mediaId)).relativeDir)

        assertTrue(storage.delete(cache))
        assertTrue(storage.listFlow.value.isEmpty())
        awaitReal { downloader.openSessions.value.isEmpty() }
        assertTrue(downloader.openSessions.value.isEmpty(), "the session of the deleted download is still open")
        assertNull(torrentInfoDatabase.get(testMedia.mediaId))
        assertTrue(metadataStore.data.first().isEmpty())
        storage.close()

        // 会话留在盘上的目录没有记录再用, 由启动时的清扫回收
        val restarted = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        advanceUntilIdle()
        restarted.restorePersistedCaches()
        awaitReal { !torrentDir.exists() }
        assertFalse(torrentDir.exists(), "the directory of the deleted download is left: $torrentDir")
    }

    @Test
    fun `episodes of one pack fetch the torrent once`() = runTest {
        val fetched = CopyOnWriteArrayList<String>()
        val storage = createStorage(
            createEngine(
                createTestAnitorrentEngine(coroutineContext, FetchRecordingFactory(fetched)),
                onDownloadStarted = { it.onTorrentChecked() },
            ),
        )
        val ep1 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "1"), resume = true)
        val ep2 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "2"), resume = true)
        advanceUntilIdle()

        assertEquals(listOf(testMedia.download.uri), fetched)
        assertNotSame(ep1, ep2)
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        assertEquals(1, downloader.openSessions.value.size)
    }

    /** 记下每次取种子数据的下载器 */
    private class FetchRecordingFactory(private val fetched: MutableList<String>) : TorrentDownloaderFactory {
        override val name: String get() = "Test"
        override val libraryLoader: TorrentLibraryLoader get() = TorrentLibraryLoader.Noop

        override fun createDownloader(
            rootDataDirectory: SystemPath,
            httpFileDownloader: HttpFileDownloader,
            torrentDownloaderConfig: TorrentDownloaderConfig,
            parentCoroutineContext: CoroutineContext,
        ): TorrentDownloader = object : TestAnitorrentTorrentDownloader(rootDataDirectory, httpFileDownloader, parentCoroutineContext) {
            override suspend fun fetchTorrent(uri: String, timeoutSeconds: Int): EncodedTorrentInfo {
                fetched += uri
                return super.fetchTorrent(uri, timeoutSeconds)
            }
        }
    }

    @Test
    fun `a completed record does not make its pack siblings completed`() = runTest {
        val storage = createStorage(
            createEngine(onDownloadStarted = { it.onTorrentChecked() }),
        )
        val ep1 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "1"), resume = false)
        storage.cache(testMedia, mediaCacheMetadata(episodeId = "2"), resume = false)

        val path = assertNotNull(ep1.fileHandle.entry.first()).pathInTorrent
        val row = assertNotNull(torrentInfoDatabase.get(testMedia.mediaId))

        File(dir, row.relativeDir).resolve(path).apply {
            parentFile.mkdirs()
            writeText("x")
        }

        torrentInfoDatabase.upsertEpisode(
            TorrentCacheEpisodeEntity(testMedia.mediaId, episodeId = "1", completed = true, pathInTorrent = path),
        )
        storage.close()

        val restored = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        restored.restorePersistedCaches()

        val byEpisode = restored.listFlow.first { it.size == 2 }.associateBy { it.metadata.episodeId }
        assertIs<LocalFileMediaCache>(byEpisode.getValue("1"))
        assertIs<TorrentMediaCacheEngine.TorrentMediaCache>(byEpisode.getValue("2"))
    }

    @Test
    fun `a record from before the upgrade takes completion from the torrent row`() = runTest {
        val storage = createStorage(
            createEngine(onDownloadStarted = { it.onTorrentChecked() }),
        )
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)
        val path = assertNotNull(cache.fileHandle.entry.first()).pathInTorrent
        val row = assertNotNull(torrentInfoDatabase.get(testMedia.mediaId))

        // Before this version only the torrent row knew, and there was no episode record at all.
        torrentInfoDatabase.upsert(row.copy(completed = true, pathInTorrent = path))
        torrentInfoDatabase.deleteEpisode(testMedia.mediaId, "1")
        File(dir, row.relativeDir).resolve(path).apply {
            parentFile.mkdirs()
            writeText("x")
        }
        storage.close()

        val restored = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        restored.restorePersistedCaches()

        assertIs<LocalFileMediaCache>(restored.listFlow.first { it.isNotEmpty() }.single())

        val record = assertNotNull(torrentInfoDatabase.getEpisode(testMedia.mediaId, "1"))
        assertEquals(true, record.completed)
        assertEquals(path, record.pathInTorrent)
    }

    @Test
    fun `a completed record restores while the engine is disabled`() = runTest {
        val storage = createStorage(
            createEngine(onDownloadStarted = { it.onTorrentChecked() }),
        )
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)
        val path = assertNotNull(cache.fileHandle.entry.first()).pathInTorrent
        val row = assertNotNull(torrentInfoDatabase.get(testMedia.mediaId))
        File(dir, row.relativeDir).resolve(path).apply {
            parentFile.mkdirs()
            writeText("x")
        }
        torrentInfoDatabase.upsertEpisode(
            TorrentCacheEpisodeEntity(testMedia.mediaId, episodeId = "1", completed = true, pathInTorrent = path),
        )
        storage.close()

        val disabled = UnsupportedTorrentEngine(createTestAnitorrentEngine(coroutineContext))
        val restored = createStorage(createEngine(engine = disabled))
        restored.restorePersistedCaches()

        assertIs<LocalFileMediaCache>(restored.listFlow.first { it.isNotEmpty() }.single())
    }

    private class UnsupportedTorrentEngine(
        private val delegate: TorrentEngine,
    ) : TorrentEngine by delegate {
        override val isSupported: Boolean get() = false
    }

    @Test
    fun `enabling an engine restores missing downloads and retains live handles`() = runTest {
        val original = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        original.cache(testMedia, mediaCacheMetadata(), resume = false)
        original.close()

        val available = MutableStateFlow(false)
        val delegate = createTestAnitorrentEngine(coroutineContext)
        val switchable = object : TorrentEngine by delegate {
            override val isSupported: Boolean get() = available.value
        }
        val restored = createStorage(
            createEngine(engine = switchable, onDownloadStarted = { it.onTorrentChecked() }),
            engineAvailability = available,
        )
        restored.restorePersistedCaches()
        advanceUntilIdle()
        assertTrue(restored.listFlow.value.isEmpty())
        assertTrue(restored.hasRecordForMedia(testMedia.mediaId))

        available.value = true
        val cache = restored.listFlow.first { it.isNotEmpty() }.single()
        assertEquals(testMedia.mediaId, cache.origin.mediaId)
        available.value = false
        runCurrent()
        available.value = true
        runCurrent()
        assertSame(cache, restored.listFlow.value.single())
    }

    @Test
    fun `a refresh closes the downloads it replaces so pausing the listed one stops the file`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val before = storage.cache(testMedia, mediaCacheMetadata(), resume = true)
        advanceUntilIdle()
        assertEquals(FilePriority.NORMAL, before.requestingPriority())

        storage.refreshCache()
        advanceUntilIdle()
        val after = storage.listFlow.value.single() as TorrentMediaCacheEngine.TorrentMediaCache
        assertNotSame(before, after)

        after.pause()
        advanceUntilIdle()
        assertEquals(FilePriority.IGNORE, after.requestingPriority(), "the replaced record still requests the file")
    }

    @Test
    fun `a refresh keeps a paused download paused`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val before = storage.cache(testMedia, mediaCacheMetadata(), resume = true)
        advanceUntilIdle()
        before.pause()
        advanceUntilIdle()

        storage.refreshCache()
        advanceUntilIdle()
        val after = storage.listFlow.value.single() as TorrentMediaCacheEngine.TorrentMediaCache
        assertNotSame(before, after)
        assertEquals(MediaCacheState.PAUSED, after.state.first())
        assertEquals(FilePriority.IGNORE, after.requestingPriority(), "the restored record downloads again")
    }

    /**
     * 等 [condition] 成立, 最多 [timeout] 真实时间: 丢数据在真实的 IO 线程上做, 前后还要回到测试调度器上,
     * 所以在 IO 线程上等, 测试调度器照常跑.
     */
    private suspend fun awaitReal(timeout: Duration = 3.seconds, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeout.inWholeNanoseconds
        while (!condition() && System.nanoTime() < deadline) withContext(Dispatchers.IO) { Thread.sleep(10) }
    }

    /** 统计订阅要等真实时间里的统计才把选中的文件写进记录, 测试里直接写上 */
    private suspend fun recordPath(episodeId: String, pathInTorrent: String) {
        val row = assertNotNull(torrentInfoDatabase.getEpisode(testMedia.mediaId, episodeId))
        torrentInfoDatabase.upsertEpisode(row.copy(pathInTorrent = pathInTorrent))
    }

    private suspend fun TorrentMediaCacheEngine.TorrentMediaCache.requestingPriority(): FilePriority {
        val entry = assertNotNull(fileHandle.entry.first())
        return (entry as AbstractTorrentFileEntry).requestingPriority
    }

    private fun TestScope.createStorage(
        engine: TorrentMediaCacheEngine = createEngine(),
        engineAvailability: Flow<Boolean> = flowOf(true),
    ): TorrentMediaCacheStorage {
        return TorrentMediaCacheStorage(
            CACHE_MEDIA_SOURCE_ID,
            metadataStore,
            engine.also { cacheEngine = it },
            MutableStateFlow(1.2f),
            "本地",
            this.coroutineContext,
            engineAvailability,
        ).also {
            storages.add(it)
        }
    }

    private fun mediaCacheMetadata(autoCached: Boolean = false, episodeId: String = "1") = MediaCacheMetadata(
        subjectId = "1",
        episodeId = episodeId,
        subjectNameCN = "1",
        subjectNames = emptyList(),
        episodeSort = EpisodeSort("02"),
        episodeEp = EpisodeSort("02"),
        episodeName = "测试剧集",
        autoCached = autoCached,
    )

    ///////////////////////////////////////////////////////////////////////////
    // downloader status
    ///////////////////////////////////////////////////////////////////////////

    // 验收 A208: 标题没写集数的包里只有一个视频 (演唱会): 第 2 集报下载失败, 原因是种子里没有这一集
    @Test
    fun `a cache of a whole season pack without the episode fails`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = {
            TestTorrentDescriptor("live", numPieces = 90, lastPieceSize = 1L shl 20, pieceLength = 1L shl 20).apply {
                files.add(TestTorrentFileInfo("Show Band LIVE.mkv", "Show Band LIVE.mkv", 40L shl 20))
            }
        }
        val pack = testMedia.copy(episodeRange = EpisodeRange.unknownSeason())
        val cache = storage.cache(pack, mediaCacheMetadata().copy(mainEpisodeCount = 12), resume = true)
        advanceUntilIdle()
        assertNull(cache.chosenFile())
        assertEquals(MediaCacheState.FAILED, cache.state.first())
        assertTrue(cache.isEpisodeMissing.first())
    }

    @Test
    fun `downloader status reports the engine state and connected peers`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)
        assertEquals(
            DownloaderStatus.Torrent(
                serviceConnected = true,
                startup = DownloaderStatus.TorrentStartup.STARTED,
                state = TorrentHandleState.DOWNLOADING,
                connectedPeers = 0,
                seeds = 0,
            ),
            cache.downloaderStatus.first(),
        )
    }

    /** 这一份缓存挑中的种子里的文件 (还没挑出为 null) */
    private fun MediaCache.chosenFile(): String? =
        (this as TorrentMediaCacheEngine.TorrentMediaCache).fileHandle.startup.started?.handle?.entry?.pathInTorrent

    // 验收 A172: 指定了种子里的哪个文件 (边播边缓存是播放器正在放的那个, 用户在资源的文件列表里换的是他挑的那个) 照它取; 不在这个种子里的照平常的挑法
    @Test
    fun `a cache takes the file designated for it`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = {
            TestTorrentDescriptor("folders", numPieces = 90, lastPieceSize = 1L shl 20, pieceLength = 1L shl 20).apply {
                files.add(TestTorrentFileInfo("Show - 02.mkv", "Show/Extras/Show - 02.mkv", 40L shl 20))
                files.add(TestTorrentFileInfo("Show - 02.mkv", "Show/Season 1/Show - 02.mkv", 30L shl 20))
                files.add(TestTorrentFileInfo("Show - 02.mkv", "Show/Show - 02.mkv", 20L shl 20))
            }
        }
        val designated = EpisodeMetadata("Test", EpisodeSort(2), EpisodeSort(2), fileInTorrent = "Show/Show - 02.mkv")
        val cache = storage.cache(testMedia, mediaCacheMetadata(), designated, resume = true)
        advanceUntilIdle()
        assertEquals("Show/Show - 02.mkv", cache.chosenFile())
    }

    // 验收 A172 成对: 指定的文件不在这个种子里, 照平常的挑法 (只看文件名与大小, 同播放)
    @Test
    fun `a cache whose designated file is not in the torrent picks as usual`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = {
            TestTorrentDescriptor("folders", numPieces = 90, lastPieceSize = 1L shl 20, pieceLength = 1L shl 20).apply {
                files.add(TestTorrentFileInfo("Show - 02.mkv", "Show/Extras/Show - 02.mkv", 40L shl 20))
                files.add(TestTorrentFileInfo("Show - 02.mkv", "Show/Show - 02.mkv", 20L shl 20))
            }
        }
        val designated = EpisodeMetadata("Test", EpisodeSort(2), EpisodeSort(2), fileInTorrent = "Other/Show - 02.mkv")
        val cache = storage.cache(testMedia, mediaCacheMetadata(), designated, resume = true)
        advanceUntilIdle()
        assertEquals("Show/Extras/Show - 02.mkv", cache.chosenFile())
    }

    /** 三个文件的合集: 第 1 集、第 2 集、特别篇 */
    private val packWithSpecial = {
        TestTorrentDescriptor("pack", numPieces = 1500, lastPieceSize = 1024, pieceLength = 1024).apply {
            files.add(TestTorrentFileInfo("[Test] Pack - 01 [1080P].mkv", "[Test] Pack - 01 [1080P].mkv", 512_000))
            files.add(TestTorrentFileInfo("[Test] Pack - 02 [1080P].mkv", "[Test] Pack - 02 [1080P].mkv", 512_000))
            files.add(TestTorrentFileInfo("[Test] Pack - SP [1080P].mkv", "[Test] Pack - SP [1080P].mkv", 512_000))
        }
    }

    private fun packEpisode(episode: Int) = mediaCacheMetadata(episodeId = episode.toString()).copy(
        episodeSort = EpisodeSort(episode),
        episodeEp = EpisodeSort(episode),
    )

    // 验收 A172: 换文件 = 这一集改指种子里的另一个文件, 身份不变, 别的集不受影响; 原来那个文件没有别的集取着, 当场丢数据
    @Test
    fun `changing the file of an episode discards its old file that no episode takes and leaves the other episodes alone`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = packWithSpecial
        storage.cache(testMedia, packEpisode(1), resume = true)
        val ep2 = storage.cache(testMedia, packEpisode(2), resume = true)
        advanceUntilIdle()
        assertEquals("[Test] Pack - 02 [1080P].mkv", ep2.chosenFile())

        val key = MediaCacheKey(testMedia.mediaId, packEpisode(2))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        assertNull(manager.displacedCopyOf(key, "[Test] Pack - SP [1080P].mkv"), "没下完的不问")
        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(EpisodeFileChain(key, "[Test] Pack - SP [1080P].mkv", emptyList(), deleteLast = false)).outcome)
        advanceUntilIdle()
        val changed = storage.listFlow.value.single { it.mediaCacheKey == key }
        assertTrue(changed !== ep2, "照新记录恢复的一份")
        assertEquals(ep2.metadata, changed.metadata, "身份不变")
        assertEquals("[Test] Pack - SP [1080P].mkv", changed.chosenFile())
        assertEquals("[Test] Pack - SP [1080P].mkv", torrentInfoDatabase.getEpisode(testMedia.mediaId, "2")?.pathInTorrent)
        assertEquals(false, torrentInfoDatabase.getEpisode(testMedia.mediaId, "2")?.completed)
        assertEquals("[Test] Pack - 01 [1080P].mkv", torrentInfoDatabase.getEpisode(testMedia.mediaId, "1")?.pathInTorrent, "别的集的记录不动")
        awaitReal { downloader.native.handles.any { 1 in it.discardedFiles } }
        assertTrue(downloader.native.handles.none { 0 in it.discardedFiles || 2 in it.discardedFiles }, "别的集取着的、新取的不丢")
    }

    // 验收 A172 成对: 原来那个文件还有别的集取着, 不丢
    @Test
    fun `changing the file of an episode keeps its old file that another episode takes`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = packWithSpecial
        storage.cache(testMedia, packEpisode(1), EpisodeMetadata("Ep 1", EpisodeSort(1), EpisodeSort(1), fileInTorrent = "[Test] Pack - 02 [1080P].mkv"), resume = true)
        storage.cache(testMedia, packEpisode(2), resume = true)
        advanceUntilIdle()

        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val chain = EpisodeFileChain(MediaCacheKey(testMedia.mediaId, packEpisode(2)), "[Test] Pack - SP [1080P].mkv", emptyList(), deleteLast = false)
        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(chain).outcome)
        advanceUntilIdle()
        awaitReal(300.milliseconds) { false }
        assertTrue(downloader.native.handles.none { 1 in it.discardedFiles }, "第 1 集还取着它")
    }

    // 本机没有这条资源这一集的一份: 换文件什么都不动 (照新文件下由调用方另建)
    @Test
    fun `an episode not cached here has nothing to change`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val chain = EpisodeFileChain(MediaCacheKey(testMedia.mediaId, packEpisode(2)), "[Test] Pack - SP [1080P].mkv", emptyList(), deleteLast = false)
        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(chain).outcome)
        assertTrue(storage.listFlow.value.isEmpty())
        assertNull(torrentInfoDatabase.getEpisode(testMedia.mediaId, "2"))
    }

    // region 认集 (订阅设计 O10b): 换文件时被换下来的下好的那一份认给别的集, 一环接一环

    /** 四个文件的合集: 第 1~4 集 */
    private val pack4 = {
        TestTorrentDescriptor("pack4", numPieces = 2000, lastPieceSize = 1024, pieceLength = 1024).apply {
            for (n in 1..4) files.add(TestTorrentFileInfo(packFile(n), packFile(n), 512_000))
        }
    }

    private fun packFile(n: Int) = "[Test] Pack - 0$n [1080P].mkv"

    private fun packKey(n: Int) = MediaCacheKey(testMedia.mediaId, packEpisode(n))

    private fun episodeInfo(n: Int) = EpisodeInfo(n, EpisodeType.MainStory, name = "", sort = EpisodeSort(n), ep = EpisodeSort(n))

    private suspend fun recordOf(n: Int, media: String = testMedia.mediaId) = torrentInfoDatabase.getEpisode(media, n.toString())

    /** 一个合集种子 ([descriptor]) 里缓存第 [cached] 这几集 (指定了文件的照 [files]), 其中 [finished] 这几集下好了 (文件放到盘上、记录标完成, 刷新成本地文件那一份) */
    private suspend fun TestScope.packStorage(
        cached: List<Int>,
        finished: List<Int>,
        files: Map<Int, String> = emptyMap(),
        descriptor: () -> TestTorrentDescriptor = pack4,
        engine: TorrentEngine = createTestAnitorrentEngine(coroutineContext),
    ): Pair<TorrentMediaCacheStorage, TestAnitorrentTorrentDownloader> {
        val storage = createStorage(createEngine(engine, onDownloadStarted = { it.onTorrentChecked() }))
        val downloader = torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader
        downloader.native.descriptor = descriptor
        for (n in cached) {
            val designated = files[n]?.let { EpisodeMetadata("Ep $n", EpisodeSort(n), EpisodeSort(n), fileInTorrent = it) }
            if (designated == null) storage.cache(testMedia, packEpisode(n), resume = true) else storage.cache(testMedia, packEpisode(n), designated, resume = true)
        }
        advanceUntilIdle()
        for (n in finished) finishCopy(testMedia, n)
        storage.refreshCache()
        advanceUntilIdle()
        return storage to downloader
    }

    private fun TestAnitorrentTorrentDownloader.discarded(): Set<Int> = native.handles.flatMapTo(HashSet()) { it.discardedFiles }

    /** [media] 第 [n] 集下好了: 它取的文件放到它的种子文件夹里、记录标完成 (刷新后恢复成本地文件那一份) */
    private suspend fun finishCopy(media: Media, n: Int) {
        val torrent = torrentInfoDatabase.get(media.mediaId)!!
        val record = recordOf(n, media.mediaId)!!
        File(testRootDir.absolutePath + torrent.relativeDir, record.pathInTorrent).apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(16))
        }
        torrentInfoDatabase.upsertEpisode(record.copy(completed = true, downloadSize = 16))
    }

    /** 同一个种子从两个站列出的两条: 编号不同, 磁力链接写法不同 (本机是两个种子文件夹) */
    private fun siteMedia(id: String, extra: String) =
        testMedia.copy(mediaId = id, download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&$extra"))

    private val dmhy by lazy { siteMedia("dmhy.7", "dn=a") }
    private val nyaa by lazy { siteMedia("nyaa.7", "tr=b") }

    // 验收 O10b 按种子认: 本机那一份是一个站列出的, 长按另一个站列出的同一个种子, 照样认出本机那份取的文件
    @Test
    fun `the file of the local copy is recognized from another site listing the same torrent`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        (torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader).native.descriptor = pack4
        storage.cache(dmhy, packEpisode(2), resume = true)
        // 另一个站那条的种子本机也开着 (第 3 集), 列文件不用等种子信息
        storage.cache(nyaa, packEpisode(3), resume = true)
        advanceUntilIdle()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        val listed = assertIs<TorrentFilesState.Listed>(TorrentFileListing.of(backgroundScope) { manager }.files(nyaa, null, 2).toList().last())
        assertEquals(packFile(2), listed.cachedPath)
        assertEquals(packFile(2), listed.defaultPath)
    }

    // 验收 A187 (O10b 按种子认): 合并成另一个站那一行 (它的种子地址此刻取不到), 本机种子目录里有这个种子的一份: 照本机存着的种子信息列, 不到那个站取;
    // 本机那一份的资源编号不变
    @Test
    fun `files of another site listing a torrent held here are listed from the local torrent info`() = runTest {
        val fetched = CopyOnWriteArrayList<String>()
        val storage = createStorage(
            createEngine(createTestAnitorrentEngine(coroutineContext, FetchRecordingFactory(fetched)), onDownloadStarted = { it.onTorrentChecked() }),
        )
        (torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader).native.descriptor = pack4
        storage.cache(dmhy, packEpisode(2), resume = true)
        advanceUntilIdle()
        fetched.clear()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val siteFile = testMedia.copy(
            mediaId = "mikan.7",
            download = ResourceLocation.HttpTorrentFile("https://example.invalid/Download/0123456789abcdef0123456789abcdef01234567.torrent"),
        )

        val listed = assertIs<TorrentFilesState.Listed>(TorrentFileListing.of(backgroundScope) { manager }.files(siteFile, null, 2).toList().last())
        assertEquals(emptyList(), fetched, "不到那个站取种子")
        assertEquals((1..4).map { packFile(it) }.toSet(), listed.files.mapTo(HashSet()) { it.path })
        assertEquals(packFile(2), listed.cachedPath)
        assertEquals(listOf(dmhy.mediaId), storage.listFlow.value.map { it.origin.mediaId })
    }

    // 验收 O10b 按种子认: 在另一个站那一行上挑本机那份取的文件不用换; 挑别的文件改的是本机那一份, 不另建一份
    @Test
    fun `changing the file on the listing of another site for the same torrent changes the local copy`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        (torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader).native.descriptor = pack4
        storage.cache(dmhy, packEpisode(2), resume = true)
        advanceUntilIdle()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val key = manager.localCopyKeyOf(nyaa, "1", "2")
        assertEquals(MediaCacheKey(dmhy.mediaId, "1", "2"), key)

        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(EpisodeFileChain(key, packFile(2), emptyList(), deleteLast = false)).outcome)
        assertEquals(packFile(2), recordOf(2, dmhy.mediaId)?.pathInTorrent, "取的就是它, 不用换")
        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(EpisodeFileChain(key, packFile(3), emptyList(), deleteLast = false)).outcome)
        advanceUntilIdle()
        assertEquals(packFile(3), recordOf(2, dmhy.mediaId)?.pathInTorrent)
        assertNull(recordOf(2, nyaa.mediaId), "不另建另一个站的那一份")
        assertEquals(listOf(dmhy.mediaId), storage.listFlow.value.map { it.origin.mediaId })
    }

    // 验收 O10b 按种子认: 链里某一集有另一个站列出的同一个种子下好的一份 (另一个种子文件夹): 照问它; 认给它的那份记在原来那个文件夹下, 它那份记录去掉
    @Test
    fun `a chain asks about a finished copy another site listed for the same torrent`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        (torrentEngine.getDownloader() as TestAnitorrentTorrentDownloader).native.descriptor = pack4
        storage.cache(dmhy, packEpisode(1), resume = true)
        storage.cache(nyaa, packEpisode(2), resume = true)
        advanceUntilIdle()
        finishCopy(dmhy, 1)
        finishCopy(nyaa, 2)
        storage.refreshCache()
        advanceUntilIdle()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val start = MediaCacheKey(dmhy.mediaId, "1", "1")

        assertEquals(DisplacedCopy.InTorrent(packFile(2)), manager.displacedCopyOf(MediaCacheKey(dmhy.mediaId, "1", "2"), packFile(1), claimed = setOf(packFile(3), packFile(1))))
        val result = manager.changeEpisodeFiles(EpisodeFileChain(start, packFile(3), listOf(episodeInfo(2)), deleteLast = true))
        advanceUntilIdle()
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(listOf(MediaCacheKey(dmhy.mediaId, "1", "2")), result.assigned)
        assertEquals(packFile(1), recordOf(2, dmhy.mediaId)?.pathInTorrent)
        assertEquals(true, recordOf(2, dmhy.mediaId)?.completed)
        assertNull(recordOf(2, nyaa.mediaId), "另一个文件夹里那一份去掉")
        assertEquals(packFile(3), recordOf(1, dmhy.mediaId)?.pathInTorrent)
        assertEquals(setOf(dmhy.mediaId), storage.listFlow.value.mapTo(HashSet()) { it.origin.mediaId })
    }

    // 验收 O10b 认集一环: 下好的那一份认给本机没有它的一集, 那一集当场是下好的, 数据不丢; 一开始那一集改取新文件
    @Test
    fun `a finished file handed over to an episode without a copy is finished there at once`() = runTest {
        val (storage, downloader) = packStorage(cached = listOf(2), finished = listOf(2))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        assertEquals(DisplacedCopy.InTorrent(packFile(2)), manager.displacedCopyOf(packKey(2), packFile(3)))
        val created = storage.listFlow.value.single().metadata.creationTime

        val result = manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(3), listOf(episodeInfo(4)), deleteLast = false))
        advanceUntilIdle()
        assertEquals(created, storage.listFlow.value.single { it.mediaCacheKey == packKey(4) }.metadata.creationTime, "同一份数据只是换了集, 建立时刻照原来的")
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(listOf(packKey(4)), result.assigned)
        assertEquals(emptyList(), result.dropped)
        assertEquals(packFile(3), recordOf(2)?.pathInTorrent)
        assertEquals(false, recordOf(2)?.completed, "一开始那一集改取新文件, 回到没下完")
        assertEquals(packFile(2), recordOf(4)?.pathInTorrent)
        assertEquals(true, recordOf(4)?.completed)
        val assigned = assertIs<LocalFileMediaCache>(storage.listFlow.value.single { it.mediaCacheKey == packKey(4) }, "当场就是下好的")
        assertEquals(EpisodeSort(4), assigned.metadata.episodeSort)
        assertEquals(setOf(packKey(2), packKey(4)), storage.listFlow.value.mapTo(HashSet()) { it.mediaCacheKey })
        assertEquals(2, metadataStore.data.first().size)
        awaitReal(300.milliseconds) { false }
        assertEquals(emptySet(), downloader.discarded(), "被认上的数据不丢")
    }

    // 验收 O10b 认集三环: 每一集原来下好的那一份认给下一集, 最后落到本机没有它的一集
    @Test
    fun `three handovers in a row move each finished file one episode on`() = runTest {
        val (storage, downloader) = packStorage(cached = listOf(1, 2, 3), finished = listOf(1, 2, 3))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val chain = EpisodeFileChain(packKey(1), packFile(4), listOf(episodeInfo(2), episodeInfo(3), episodeInfo(4)), deleteLast = false)

        val result = manager.changeEpisodeFiles(chain)
        advanceUntilIdle()
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(listOf(packKey(2), packKey(3), packKey(4)), result.assigned)
        assertEquals(listOf(packFile(4), packFile(1), packFile(2), packFile(3)), (1..4).map { recordOf(it)?.pathInTorrent })
        assertEquals(listOf(false, true, true, true), (1..4).map { recordOf(it)?.completed })
        assertEquals(4, storage.listFlow.value.size)
        awaitReal(300.milliseconds) { false }
        assertEquals(emptySet(), downloader.discarded())
    }

    // 验收 O10b: 最后一环选「不属于任何一集」, 换下来的那一份当场丢数据; 不认就删同样
    @Test
    fun `the last file handed over to no episode is discarded`() = runTest {
        val (storage, downloader) = packStorage(cached = listOf(2, 3), finished = listOf(2, 3))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        val result = manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), listOf(episodeInfo(3)), deleteLast = true))
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(packFile(2), recordOf(3)?.pathInTorrent)
        assertEquals(true, recordOf(3)?.completed)
        awaitReal { 2 in downloader.discarded() }
        assertTrue(1 !in downloader.discarded(), "被认上的不丢")
    }

    @Test
    fun `a finished file belonging to no episode is discarded when the episode takes another file`() = runTest {
        val (storage, downloader) = packStorage(cached = listOf(2), finished = listOf(2))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), emptyList(), deleteLast = true)).outcome)
        assertEquals(packFile(1), recordOf(2)?.pathInTorrent)
        awaitReal { 1 in downloader.discarded() }
        assertEquals(1, storage.listFlow.value.size)
    }

    // 验收 A185 (O10b): 文件下完了、还在做种 (分享率没到, 记录还没标完成) 同下好的一份: 换文件时照问它是哪一集, 没交代去处不办, 认给别的集数据不丢
    @Test
    fun `a downloaded file still seeding is asked about and kept like a finished one`() = runTest {
        val (storage, downloader) = packStorage(cached = listOf(2), finished = emptyList())
        // 第 2 集取的文件 (分块 500 到 999) 下完; 还没上传, 分享率没到, 记录不标完成
        for (piece in 500 until 1000) downloader.dispatchToFirstSession { it.onPieceFinished(piece) }
        advanceUntilIdle()
        assertEquals(false, recordOf(2)?.completed, "还在做种")
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        assertEquals(DisplacedCopy.InTorrent(packFile(2)), manager.displacedCopyOf(packKey(2), packFile(3)))
        assertEquals(
            EpisodeFileChainOutcome.STALE,
            manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(3), emptyList(), deleteLast = false)).outcome,
            "下好的那份没交代去处",
        )
        assertEquals(packFile(2), recordOf(2)?.pathInTorrent)

        val result = manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(3), listOf(episodeInfo(4)), deleteLast = false))
        advanceUntilIdle()
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(listOf(packKey(4)), result.assigned)
        assertEquals(emptyList(), result.dropped)
        assertEquals(packFile(2), recordOf(4)?.pathInTorrent)
        awaitReal(300.milliseconds) { false }
        assertEquals(emptySet(), downloader.discarded(), "认上的数据不丢")
    }

    // 验收 O10b 规则 1: 那一集有这条资源没下完的一份: 不往下问, 那份的数据丢掉, 改用认给它的
    @Test
    fun `an episode with an unfinished copy takes the handed over file and its own data is dropped`() = runTest {
        val (storage, downloader) = packStorage(cached = listOf(2, 3), finished = listOf(2))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        assertNull(manager.displacedCopyOf(packKey(3), packFile(2)), "没下完的不问")

        val result = manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), listOf(episodeInfo(3)), deleteLast = false))
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(listOf(packKey(3)), result.dropped)
        assertEquals(packFile(2), recordOf(3)?.pathInTorrent)
        assertEquals(true, recordOf(3)?.completed)
        assertIs<LocalFileMediaCache>(storage.listFlow.value.single { it.mediaCacheKey == packKey(3) })
        awaitReal { 2 in downloader.discarded() }
        assertTrue(1 !in downloader.discarded())
    }

    // 验收 O10b 规则 1: 那一集只有别的资源的一份: 不冲突, 两份并存
    @Test
    fun `an episode with a copy of another resource keeps it next to the handed over one`() = runTest {
        val (storage, _) = packStorage(cached = listOf(2), finished = listOf(2))
        val other = testMedia.copy(mediaId = "dmhy.9", download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:9"))
        storage.cache(other, packEpisode(3), resume = true)
        advanceUntilIdle()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        val result = manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), listOf(episodeInfo(3)), deleteLast = false))
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(emptyList(), result.dropped)
        assertEquals(setOf("dmhy.9", testMedia.mediaId), storage.listFlow.value.filter { it.metadata.episodeId == "3" }.mapTo(HashSet()) { it.origin.mediaId })
        assertNotNull(recordOf(3, "dmhy.9"), "别的资源那份不动")
    }

    // 验收 O10b: 链里有一集正在播放就不办; 问完以后变了 (这里: 换下来要问的那一份没交代去处) 也不办; 都什么都不动
    @Test
    fun `a chain with an episode playing or not matching the copies changes nothing`() = runTest {
        val (storage, _) = packStorage(cached = listOf(2, 3), finished = listOf(2, 3))
        val playback = PlaybackActivity()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope, playback)
        playback.update(this, ActivePlayback(subjectId = 1, episodeId = 3, bufferedAheadMillis = null, stalled = false))

        assertEquals(EpisodeFileChainOutcome.PLAYING, manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), listOf(episodeInfo(3)), deleteLast = true)).outcome)
        playback.update(this, null)
        assertEquals(EpisodeFileChainOutcome.STALE, manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), listOf(episodeInfo(3)), deleteLast = false)).outcome, "第 3 集下好的那份没交代去处")
        assertEquals(EpisodeFileChainOutcome.STALE, manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), emptyList(), deleteLast = false)).outcome, "第 2 集下好的那份没交代去处")
        assertEquals(listOf(packFile(2), packFile(3)), listOf(recordOf(2)?.pathInTorrent, recordOf(3)?.pathInTorrent))
        assertEquals(listOf(true, true), listOf(recordOf(2)?.completed, recordOf(3)?.completed))
    }

    @Test
    fun `a library episode takes the chosen torrent file while its old copy goes to that files episode`() = runTest {
        val (storage, downloader) = packStorage(cached = listOf(1, 3), finished = listOf(1))
        val created = storage.listFlow.value.single { it.mediaCacheKey == packKey(1) }.metadata.creationTime
        val library = createLibraryMediaCacheStorage(
            mediaSourceId = CACHE_MEDIA_SOURCE_ID,
            datastore = metadataStore,
            indexFile = null,
            locations = InternalOnlyMediaCacheLocations(dir.toKtPath().inSystem),
            access = null,
            enabled = { false },
            parentCoroutineContext = backgroundScope.coroutineContext,
        )
        try {
            val second = packEpisode(2)
            val folder = File(library.privateRoots().values.single().absolutePath, MediaLibraryLayout.subjectDirName(second))
            folder.mkdirs()
            val video = File(folder, MediaLibraryLayout.episodeBaseName(second) + ".mkv")
            video.writeBytes(ByteArray(10))
            writeLibrarySidecar(video.toKtPath().inSystem, MediaCacheSave(testMedia, second, LibraryEngineKey), packFile(2))
            library.restorePersistedCaches()
            val manager = MediaDownloadManager(listOf(storage, library), backgroundScope)
            assertIs<DisplacedCopy.InLibrary>(manager.displacedCopyOf(packKey(2), packFile(1)))
            val result = manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), listOf(episodeInfo(1)), deleteLast = false))
            advanceUntilIdle()

            assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
            assertEquals(listOf(packKey(1), packKey(2)), result.assigned)
            assertEquals(packKey(1), library.listFlow.value.single().mediaCacheKey)
            assertNull(recordOf(1))
            assertEquals(packFile(1), recordOf(2)?.pathInTorrent)
            assertEquals(true, recordOf(2)?.completed)
            val taken = assertIs<LocalFileMediaCache>(storage.listFlow.value.single { it.mediaCacheKey == packKey(2) })
            assertEquals(created, taken.metadata.creationTime)
            assertEquals(packFile(3), recordOf(3)?.pathInTorrent)
            assertTrue(downloader.discarded().isEmpty())
        } finally {
            library.close()
        }
    }

    // 验收 O10b: 一开始那一集挑的文件正是后面一集原来那份: 那个文件归一开始那一集, 不再问它是哪一集; 一开始那一集当场是下好的
    @Test
    fun `a file the chain already gives to an episode is not asked about again`() = runTest {
        val (storage, downloader) = packStorage(cached = listOf(1, 2), finished = listOf(1, 2))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val displaced = assertIs<DisplacedCopy.InTorrent>(manager.displacedCopyOf(packKey(1), packFile(2), claimed = setOf(packFile(2))))
        val choices = manager.handoverChoices(
            testMedia.mediaId, 1, displaced, (1..4).map { episodeInfo(it) }, chain = setOf(1), listing = null,
            claimed = setOf(packFile(2)), start = HandoverStart(episodeInfo(1), packFile(2)),
        )
        assertFalse(choices.single { it.episode.episodeId == 2 }.asksNext, "第 2 集原来那份归第 1 集, 不再问")
        assertTrue(choices.none { it.backToStart }, "种子目录里的不出认回给第 1 集那一项")
        assertNull(manager.displacedCopyOf(packKey(2), packFile(1), claimed = setOf(packFile(2), packFile(1))))

        val result = manager.changeEpisodeFiles(EpisodeFileChain(packKey(1), packFile(2), listOf(episodeInfo(2)), deleteLast = false))
        advanceUntilIdle()
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome, "第 2 集原来那份就是第 1 集挑的, 不用问")
        assertEquals(listOf(packFile(2), packFile(1)), listOf(recordOf(1)?.pathInTorrent, recordOf(2)?.pathInTorrent))
        assertEquals(listOf(true, true), listOf(recordOf(1)?.completed, recordOf(2)?.completed))
        assertIs<LocalFileMediaCache>(storage.listFlow.value.single { it.mediaCacheKey == packKey(1) })
        awaitReal(300.milliseconds) { false }
        assertEquals(emptySet(), downloader.discarded())
    }

    // 验收 O10b: 改到一个这条资源里已经下好的文件 (别的集取着), 当场就是下好的, 不用等核一遍
    @Test
    fun `an episode changed to a file another episode finished is finished at once`() = runTest {
        val (storage, _) = packStorage(cached = listOf(1, 3), finished = listOf(1))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(EpisodeFileChain(packKey(3), packFile(1), emptyList(), deleteLast = false)).outcome)
        assertEquals(packFile(1), recordOf(3)?.pathInTorrent)
        assertEquals(true, recordOf(3)?.completed)
        assertIs<LocalFileMediaCache>(storage.listFlow.value.single { it.mediaCacheKey == packKey(3) })
        assertEquals(true, recordOf(1)?.completed, "第 1 集不动")
    }

    /** 能中途关掉的 BT 引擎: 关掉后没下完的那几份恢复不出来 (认集整串还原用) */
    private class SwitchableTorrentEngine(private val inner: TorrentEngine) : TorrentEngine by inner {
        var supported = true
        override val isSupported: Boolean get() = supported && inner.isSupported
    }

    // 验收 O10b 规则 3: 改记录以后有一份恢复不出来, 整串还原: 记录、列表、元数据照旧, 什么都不丢
    @Test
    fun `a chain whose new copy cannot be restored is undone completely`() = runTest {
        val engine = SwitchableTorrentEngine(createTestAnitorrentEngine(coroutineContext))
        val (storage, downloader) = packStorage(cached = listOf(2), finished = listOf(2), engine = engine)
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val listed = storage.listFlow.value
        val saves = metadataStore.data.first()
        val records = (1..4).map { recordOf(it) }
        engine.supported = false

        val result = manager.changeEpisodeFiles(EpisodeFileChain(packKey(2), packFile(1), listOf(episodeInfo(4)), deleteLast = false))
        advanceUntilIdle()
        assertEquals(EpisodeFileChainOutcome.FAILED, result.outcome)
        assertEquals(records, (1..4).map { recordOf(it) }, "记录还原, 被认上的那一集的记录去掉")
        assertEquals(listed.size, storage.listFlow.value.size)
        listed.zip(storage.listFlow.value).forEach { (before, after) -> assertSame(before, after, "列表里还是原来那几份") }
        assertEquals(saves, metadataStore.data.first())
        awaitReal(300.milliseconds) { false }
        assertEquals(emptySet(), downloader.discarded())
    }

    // 验收 O10b: 候选去掉链里的集, 文件名像的排前面, 有这条资源下好那一份的选了接着问
    @Test
    fun `the choices skip the chain and put the episode the file is named after first and mark those that ask next`() = runTest {
        val (storage, _) = packStorage(cached = listOf(2, 4), finished = listOf(2, 4), files = mapOf(2 to packFile(3)))
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val displaced = assertIs<DisplacedCopy.InTorrent>(manager.displacedCopyOf(packKey(2), packFile(2)))
        assertEquals(packFile(3), displaced.path)

        val choices = manager.handoverChoices(testMedia.mediaId, 1, displaced, (1..4).map { episodeInfo(it) }, chain = setOf(2), listing = null)
        assertEquals(listOf(3, 1, 4), choices.map { it.episode.episodeId })
        assertEquals(listOf(true, false, false), choices.map { it.namedLikeIt })
        assertEquals(listOf(false, false, true), choices.map { it.asksNext })
    }

    // endregion

    @Test
    fun `a download whose torrent info has not arrived is waiting for it, not failed`() = runTest {
        // 引擎一直不报告种子信息: 建缓存等一阵 (虚拟时间) 先返回, 记录照样算在下
        val storage = createStorage(createEngine())
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)
        assertEquals(
            DownloaderStatus.Torrent(
                serviceConnected = true,
                startup = DownloaderStatus.TorrentStartup.AWAITING_METADATA,
                state = null,
                connectedPeers = 0,
                seeds = 0,
            ),
            cache.downloaderStatus.first(),
        )
        assertEquals(MediaCacheState.IN_PROGRESS, cache.state.first())
    }

    @Test
    fun `torrent info that arrives late starts the download`() = runTest {
        val sessions = CopyOnWriteArrayList<AnitorrentDownloadSession>()
        val storage = createStorage(createEngine(onDownloadStarted = { sessions += it }))
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = true)
        assertNull(cache.fileHandle.entry.first(), "the torrent info has not arrived yet")

        sessions.single().onTorrentChecked()
        advanceUntilIdle()
        assertEquals(FilePriority.NORMAL, cache.requestingPriority(), "the resume asked before the torrent info arrived")
        assertEquals(DownloaderStatus.TorrentStartup.STARTED, (cache.downloaderStatus.first() as DownloaderStatus.Torrent).startup)
        assertEquals(MediaCacheState.IN_PROGRESS, cache.state.first())
    }

    @Test
    fun `a download paused while waiting for torrent info stays paused when it arrives`() = runTest {
        val sessions = CopyOnWriteArrayList<AnitorrentDownloadSession>()
        val storage = createStorage(createEngine(onDownloadStarted = { sessions += it }))
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = true)
        cache.pause()
        assertEquals(MediaCacheState.PAUSED, cache.state.first())

        sessions.single().onTorrentChecked()
        advanceUntilIdle()
        assertEquals(FilePriority.IGNORE, cache.requestingPriority(), "the paused download started when the torrent info arrived")
        assertEquals(MediaCacheState.PAUSED, cache.state.first())
    }

    @Test
    fun `a download deleted while waiting for torrent info does not open the file when it arrives`() = runTest {
        val sessions = CopyOnWriteArrayList<AnitorrentDownloadSession>()
        val storage = createStorage(createEngine(onDownloadStarted = { sessions += it }))
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = true) as TorrentMediaCacheEngine.TorrentMediaCache
        // 存储的删除把这一步放在后台做; 这里等它做完再让种子信息到
        cache.closeAndDeleteFiles()
        advanceUntilIdle()

        val session = sessions.single()
        session.onTorrentChecked()
        advanceUntilIdle()
        assertNull(cache.fileHandle.entry.first())
        val files = session.getFiles()
        assertTrue(files.isNotEmpty())
        assertTrue(
            files.all { (it as AbstractTorrentFileEntry).requestingPriority == FilePriority.IGNORE },
            "the deleted download requested its file",
        )
    }

    @Test
    fun `a download deleted while waiting for torrent info closes its session`() = runTest {
        val sessions = CopyOnWriteArrayList<AnitorrentDownloadSession>()
        val storage = createStorage(createEngine(onDownloadStarted = { sessions += it }))
        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = true)

        assertEquals(true, storage.delete(cache))
        advanceUntilIdle()
        // 不关的话它一直挂在 BT 服务里找节点, 直到应用重启
        assertTrue(sessions.single().isClosing, "the session nobody waits for is still open")
    }

    @Test
    fun `a pack session stays open while another episode still waits for its torrent info`() = runTest {
        val sessions = CopyOnWriteArrayList<AnitorrentDownloadSession>()
        val storage = createStorage(createEngine(onDownloadStarted = { sessions += it }))
        val ep1 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "1"), resume = true)
        val ep2 = storage.cache(testMedia, mediaCacheMetadata(episodeId = "2"), resume = true)
        val session = sessions.distinct().single()

        assertEquals(true, storage.delete(ep1))
        advanceUntilIdle()
        assertFalse(session.isClosing, "the other episode still waits for this torrent")

        assertEquals(true, storage.delete(ep2))
        advanceUntilIdle()
        assertTrue(session.isClosing)
    }

    ///////////////////////////////////////////////////////////////////////////
    // simple create, restore, find
    ///////////////////////////////////////////////////////////////////////////

    @Test
    fun `create cache then get from listFlow`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)
        assertSame(cache, storage.listFlow.first().single())
        assertNotNull(torrentInfoDatabase.get("dmhy.2"))
    }

    private suspend fun TorrentMediaCacheStorage.cache(
        media: DefaultMedia,
        metadata: MediaCacheMetadata,
        resume: Boolean
    ) = cache(
        media,
        metadata,
        EpisodeMetadata("Test", null, EpisodeSort(1)), // doesn't matter, as we only test BT engine.
        resume,
    )

    @Test
    fun `create cache saves metadata`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)

        metadataFlow.first().filter { it.origin.mediaId == cache.origin.mediaId }.run {
            assertEquals(1, size)
            assertEquals(cache.origin.mediaId, first().origin.mediaId)
        }

        assertSame(cache, storage.listFlow.first().single())
        assertNotNull(torrentInfoDatabase.get(testMedia.mediaId))
    }

    @Test
    fun `create same cache twice`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)
        assertSame(cache, storage.listFlow.first().single())
        assertNotNull(torrentInfoDatabase.get(testMedia.mediaId))
        assertSame(cache, storage.cache(testMedia, mediaCacheMetadata(), resume = false))
        assertSame(cache, storage.listFlow.first().single())
        assertEquals(1, torrentInfoDatabase.getAll().first().size)
    }

    @Test
    fun `concurrent cache calls reuse one persisted record`() = runTest {
        val storage = createStorage(createEngine(onDownloadStarted = { it.onTorrentChecked() }))
        val caches = List(6) {
            async { storage.cache(testMedia, mediaCacheMetadata(), resume = false) }
        }.awaitAll()
        caches.forEach { assertSame(caches.first(), it) }
        assertSame(caches.first(), storage.listFlow.first().single())
        assertEquals(1, metadataFlow.first().size)
        assertEquals(1, torrentInfoDatabase.getAll().first().size)
    }

    @Test
    fun `create and delete`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)

        metadataFlow.first().filter { it.origin.mediaId == cache.origin.mediaId }.run {
            assertEquals(1, size)
            assertEquals(cache.origin.mediaId, first().origin.mediaId)
        }
        assertNotNull(torrentInfoDatabase.get(testMedia.mediaId))

        assertNotNull(cache.fileHandle.state.first()).run {
            assertNotNull(handle)
            assertNotNull(entry)
        }

        assertEquals(cache, storage.listFlow.first().single())
        assertEquals(true, storage.delete(cache))

        metadataFlow.first().filter { it.origin.mediaId == cache.origin.mediaId }.run {
            assertEquals(0, size)
        }
        assertEquals(null, storage.listFlow.first().firstOrNull())
        assertNull(torrentInfoDatabase.get(testMedia.mediaId))
    }

    ///////////////////////////////////////////////////////////////////////////
    // restore
    ///////////////////////////////////////////////////////////////////////////

    @Test
    fun `restorePersistedCaches - nothing`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )
        storage.restorePersistedCaches()
        assertEquals(0, storage.listFlow.first().size)
    }

    @Test
    fun `restorePersistedCaches restores cache when requested immediately after construction`() = runTest {
        val originalStorage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )
        val metadata = mediaCacheMetadata()
        val originalCache = originalStorage.cache(testMedia, metadata, resume = false)
        originalStorage.close()

        val restoredStorage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        restoredStorage.restorePersistedCaches()

        val restoredCache = restoredStorage.listFlow.first { it.isNotEmpty() }.single()
        assertEquals(originalCache.origin.mediaId, restoredCache.origin.mediaId)
        assertEquals(metadata, restoredCache.metadata)
    }

    ///////////////////////////////////////////////////////////////////////////
    // cacheMediaSource
    ///////////////////////////////////////////////////////////////////////////

    @Test
    fun `query cacheMediaSource`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        val metadata = mediaCacheMetadata()
        val cache = storage.cache(testMedia, metadata, resume = false)

        assertEquals(
            cache.getCachedMedia().unwrapCached(),
            storage.cacheMediaSource.fetch(
                MediaFetchRequest(
                    subjectId = "1",
                    episodeId = "1",
                    subjectNames = metadata.subjectNames,
                    episodeSort = metadata.episodeSort,
                    episodeName = metadata.episodeName,
                ),
            ).results.toList().single().media.unwrapCached(),
        )
        assertNotNull(torrentInfoDatabase.get(cache.origin.mediaId))
    }

    /**
     * 合集资源里每一集的 [CachedMedia] 共用同一个 `origin.mediaId`, 只有 [CachedMedia.cacheEpisodeId]
     * 能把它们分开 —— `MediaSelectorFilterSortAlgorithm` 正是靠它判断"这条缓存属不属于当前这一集",
     * 为空时那道过滤会被整个跳过, 于是播任意一集都可能被交出另一集的文件; 碰上残缺的那一份就是
     * `IO_READ_POSITION_OUT_OF_RANGE`, 表现为"缓存显示已完成却播不了", 然后自动切到在线源。
     *
     * 2026-09-20 的上游 rebase 正好把 `.forRecord(cache.metadata)` 这个调用吃掉过 (上游在这一行加它,
     * fork 在同一行包了 try/catch, 合并取了 fork 侧), 所以专门钉在这里。
     * 注意不能用 `unwrapCached()` 比较 —— 那会退回 origin, 两边都一样, 正好漏掉这个回归。
     */
    @Test
    fun `cacheMediaSource narrows each record to its own episode`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        val metadata = mediaCacheMetadata()
        storage.cache(testMedia, metadata, resume = false)

        val media = storage.cacheMediaSource.fetch(
            MediaFetchRequest(
                subjectId = "1",
                episodeId = "1",
                subjectNames = metadata.subjectNames,
                episodeSort = metadata.episodeSort,
                episodeName = metadata.episodeName,
            ),
        ).results.toList().single().media

        val cached = assertIs<CachedMedia>(media)
        assertEquals(metadata.episodeId, cached.cacheEpisodeId)
        assertEquals(EpisodeRange.single(metadata.episodeSort), cached.episodeRange)
    }

    ///////////////////////////////////////////////////////////////////////////
    // metadata
    ///////////////////////////////////////////////////////////////////////////

    @Test
    fun `cached media id`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        val cache = storage.cache(testMedia, mediaCacheMetadata(), resume = false)

        assertNotNull(cache.fileHandle.state.first()).run {
            assertNotNull(handle)
        }

        val cachedMedia = cache.getCachedMedia()
        assertEquals("$CACHE_MEDIA_SOURCE_ID:${testMedia.mediaId}", cachedMedia.mediaId)
        assertEquals(CACHE_MEDIA_SOURCE_ID, cachedMedia.mediaSourceId)
        assertEquals(testMedia, cachedMedia.origin)
    }

    @Test
    fun `create two caches with same episode id`() = runTest {
        val storage = createStorage(
            createEngine(
                onDownloadStarted = {
                    it.onTorrentChecked()
                },
            ),
        )

        val metadata = mediaCacheMetadata()
        val testMedia2 = createTestDefaultMedia(
            mediaId = "dmhy.3",
            mediaSourceId = "dmhy",
            originalTitle = "夜晚的水母不会游泳 02 测试剧集2",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:2"),
            originalUrl = "https://example.com/2",
            publishedTime = 1724493292759,
            episodeRange = EpisodeRange.single(EpisodeSort(2)),
            properties = createTestMediaProperties(),
            kind = MediaSourceKind.BitTorrent,
            location = MediaSourceLocation.Online,
        )

        storage.cache(testMedia, metadata, resume = false)
        storage.cache(testMedia2, metadata, resume = false)

        assertEquals(2, storage.listFlow.first().size)
        assertEquals(2, torrentInfoDatabase.getAll().first().size)
    }
}
