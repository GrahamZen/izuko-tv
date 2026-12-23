/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SplitSeason
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.domain.media.TestMediaList
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.CacheCreateRejectedException
import me.him188.ani.app.domain.media.cache.engine.DummyMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocation
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.media.cache.location.UnavailableMediaCache
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.download.AddDownloadUseCase
import me.him188.ani.app.domain.media.download.CopyFileState
import me.him188.ani.app.domain.media.download.DownloadTestCache
import me.him188.ani.app.domain.media.download.DownloadTestStorage
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.isSameResource
import me.him188.ani.app.domain.media.download.testMetadata
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.httpdownloader.DownloadRejection
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 内存里的下载请求记录 (测试用; 盘上的见 [DownloadRequests.inFile]) */
/** 存在内存里的「没进度累计了多久」 */
internal class MemoryStalls : DownloadStalls {
    var saved: Map<String, StallRecord> = emptyMap()
    override suspend fun read(): Map<String, StallRecord> = saved
    override suspend fun write(stalls: Map<String, StallRecord>): Boolean {
        saved = stalls
        return true
    }
}

internal class MemoryRequestStore : DownloadRequests.Store {
    var saved: DownloadRequestsState? = null

    /** 写不进 (盘满): 写返回 false, 存的不变 */
    var failing = false

    /** 读出了错 (不是没有文件): 读返回 null, [readFailed] */
    var unreadable = false
    override val readFailed: Boolean get() = unreadable
    override suspend fun read(): DownloadRequestsState? = if (unreadable) null else saved
    override suspend fun write(state: DownloadRequestsState): Boolean {
        if (failing) return false
        saved = state
        return true
    }
}

/** 下载那边 ([DownloadSupervisor]): 收请求、排队建、当场删、各份的归属与问题 */
class DownloadSupervisorTest {
    private val owner = DownloadOwner.Subscription(subjectId = 1, subscribedAtMillis = 100)
    private fun media(id: String, magnet: String? = null): DefaultMedia =
        TestMediaList.first().copy(mediaId = id, download = magnet?.let { ResourceLocation.MagnetLink(it) } ?: ResourceLocation.LocalFile("/$id"))

    private fun request(mediaId: String, episodeId: Int = 2, webView: Boolean = false, handsOver: Set<String> = emptySet(), fileInTorrent: String? = null) =
        DownloadRequest(owner, 1, episodeId, media(mediaId), handsOver = handsOver, webView = webView, fileInTorrent = fileInTorrent)

    private class Case(
        private val scope: TestScope,
        private val locations: MediaCacheLocations? = null,
        val store: MemoryRequestStore = MemoryRequestStore(),
        private val policy: DownloadRequestPolicy = DownloadRequestPolicy(),
        private val playing: () -> Boolean = { false },
        /** 存储的引擎 (BT 的照 [MediaCacheEngineKey.Anitorrent] 判) */
        engine: MediaCacheEngine = DummyMediaCacheEngine("test-storage"),
        val stalls: MemoryStalls = MemoryStalls(),
    ) {
        val storage = DownloadTestStorage(engine)
        val manager = MediaDownloadManager(listOf(storage), scope.backgroundScope)

        /** 这一个「进程」里的下载监督跑在这里 (挂在 backgroundScope 下, 测试完一起收掉); [restart] 时停掉 */
        private var process = newProcess()
        val records = MutableStateFlow<List<MediaCacheSave>>(emptyList())
        var creates = 0

        /** 建的时候出这个错 (不为 null 时) */
        var failure: (() -> Exception)? = null

        /** 建的时候加进下载列表以后停在这里, 完成了才返回 (不为 null 时) */
        var gate: CompletableDeferred<Unit>? = null

        /** 外面的数据源最近一次答上来的时刻; null = 一直有答上来的 */
        var answeredAt: Long? = null

        /** 整机没网 (E11) */
        val offline = MutableStateFlow(false)

        /** 这几集的分集资料本地还读不到 */
        var unreadEpisodes: Set<Int> = emptySet()

        /** 建下载时交来的指定文件 (资源编号 → 种子里的路径; 没指定的不记) */
        val filesInTorrent = HashMap<String, String>()

        /** 建的那一刻先办这个 (别处同时建了一份) */
        var beforeCreate: (suspend () -> Unit)? = null

        /** 建的时候这一集本机已有同一个种子的一份就给回它 (同建下载照种子认, 见 [isSameResource]) */
        var bySameTorrent = false

        /** 本机各份取的是种子里的哪个文件 (资源编号 → 种子里的路径; 没有的认不出) */
        var copyFiles: Map<String, String> = emptyMap()

        /** [copyFiles] 里已经下完的那几个文件 */
        var downloadedFiles: Set<String> = emptySet()

        var supervisor = newSupervisor()
            private set

        /** 应用被收掉 [gone] 这么久再起来: 停掉这个下载监督, 照存下的 (请求、没进度累计的) 起一个新的; 下载与持久记录还在 */
        fun restart(gone: Duration) {
            process.cancel()
            scope.advanceTimeBy(gone)
            process = newProcess()
            supervisor = newSupervisor()
        }

        private fun newProcess() = Job(scope.backgroundScope.coroutineContext[Job])

        private fun newSupervisor() = DownloadSupervisor(
            manager = manager,
            records = records,
            store = DownloadRequests(store),
            addDownload = object : AddDownloadUseCase {
                override suspend fun invoke(
                    subject: SubjectInfo,
                    episode: EpisodeInfo,
                    media: Media,
                    metadata: MediaCacheMetadata,
                    splitSeason: SplitSeason?,
                ): MediaCache {
                    creates++
                    failure?.let { throw it() }
                    beforeCreate?.invoke()
                    if (bySameTorrent) {
                        storage.listFlow.value.firstOrNull { it.metadata.episodeId == metadata.episodeId && isSameResource(it.origin, media) }?.let { return it }
                    }
                    val cache = add(media, metadata)
                    gate?.await()
                    return cache
                }

                override suspend fun invoke(
                    subject: SubjectInfo,
                    episode: EpisodeInfo,
                    media: Media,
                    metadata: MediaCacheMetadata,
                    fileInTorrent: String?,
                    splitSeason: SplitSeason?,
                ): MediaCache {
                    fileInTorrent?.let { filesInTorrent[media.mediaId] = it }
                    return invoke(subject, episode, media, metadata, splitSeason)
                }
            },
            subjectOf = { subjectId, episodeId ->
                if (episodeId in unreadEpisodes) null
                else SubjectInfo.Empty.copy(subjectId = subjectId) to EpisodeInfo(episodeId = episodeId, type = EpisodeType.MainStory, sort = EpisodeSort(episodeId))
            },
            torrent = null,
            locations = locations,
            pausedForSpace = flowOf(emptySet()),
            scope = CoroutineScope(scope.backgroundScope.coroutineContext + process),
            policy = policy,
            playing = playing,
            clock = { scope.testScheduler.currentTime },
            ioContext = EmptyCoroutineContext,
            stalls = stalls,
            offline = offline,
            answeredSince = { since -> answeredAt?.let { it >= since } ?: true },
            copyFileState = { key -> copyFiles[key.mediaId]?.let { CopyFileState(it, downloaded = it in downloadedFiles) } },
        )

        /** 一份缓存连同它的持久记录 */
        fun add(media: Media, metadata: MediaCacheMetadata): DownloadTestCache {
            val cache = DownloadTestCache(CachedMedia(media, storage.mediaSourceId, ResourceLocation.LocalFile("/cache/${media.mediaId}")), metadata)
            storage.listFlow.value += cache
            records.value += MediaCacheSave(media, metadata, MediaCacheEngineKey("test"))
            return cache
        }

        /** 存储里 [mediaId] 那一份 */
        fun cacheOf(mediaId: String): DownloadTestCache? = storage.listFlow.value.firstOrNull { it.origin.mediaId == mediaId } as DownloadTestCache?

        /** [cacheId] 那一份的完整身份 */
        fun keyOf(cacheId: String): MediaCacheKey = storage.listFlow.value.first { it.cacheId == cacheId }.mediaCacheKey

        /** [mediaId] 那一份所在的盘拔了: 存储里换成占位的那一份 (同一个 cacheId, 记录还在) */
        fun unplug(mediaId: String) {
            val cache = assertNotNull(cacheOf(mediaId))
            storage.listFlow.value = storage.listFlow.value.map { if (it === cache) unplugged(cache.origin, cache.metadata) else it }
        }

        /** 拔着盘启动时存储恢复出来的一份: 占位的, 连同它的持久记录 */
        fun addUnplugged(media: Media, metadata: MediaCacheMetadata) {
            storage.listFlow.value += unplugged(media, metadata)
            records.value += MediaCacheSave(media, metadata, MediaCacheEngineKey("test"))
        }

        private fun unplugged(media: Media, metadata: MediaCacheMetadata) = UnavailableMediaCache(media, metadata, location = "usb", deleteRows = {})

        fun finish(mediaId: String) {
            assertNotNull(cacheOf(mediaId)).state.value = MediaCacheState.COMPLETED
        }

        fun mediaIds(): Set<String> = storage.listFlow.value.mapTo(HashSet()) { it.origin.mediaId }

        suspend fun copies(): List<SupervisedDownload> = supervisor.downloads.filterNotNull().first()
        suspend fun status(episodeId: Int = 2): RequestStatus? = supervisor.requests.filterNotNull().first().firstOrNull { it.episodeId == episodeId }
    }

    @Test
    fun `a request is created once and its copy is listed as its own`() = runTest {
        val case = Case(this)
        assertTrue(case.supervisor.submit(request("m1")))
        runCurrent()
        val copy = case.copies().single()
        assertEquals(owner, copy.owner)
        val status = assertNotNull(case.status())
        assertEquals(copy.cacheId, status.cacheId)
        assertEquals(status.generation, copy.generation)
        // 同一条再交: 不多建
        case.supervisor.submit(request("m1"))
        runCurrent()
        assertEquals(1, case.creates)
        assertEquals(status.generation, case.status()?.generation)
    }

    @Test
    fun `a copy listed before its owner is recorded already counts as made by the request`() = runTest {
        val case = Case(this)
        case.gate = CompletableDeferred()
        case.supervisor.submit(request("m1"))
        runCurrent()
        // 还在建 (下载列表里先冒出来了, 归属还没记下): 照正在建的那一回认, 不会有一刻算成别人的
        val creating = case.copies().single()
        assertEquals(owner, creating.owner)
        assertEquals(case.status()?.generation, creating.generation)
        case.gate?.complete(Unit)
        runCurrent()
        assertEquals(owner, case.copies().single().owner)
        assertEquals(creating.cacheId, case.status()?.cacheId)
    }

    @Test
    fun `a copy someone else made of the same media is not made again`() = runTest {
        val case = Case(this)
        case.add(media("m1"), testMetadata(episodeId = 2, subjectId = 1))
        runCurrent()
        case.supervisor.submit(request("m1"))
        runCurrent()
        assertEquals(0, case.creates)
        assertEquals(DownloadOwner.Other, case.copies().single().owner)
    }

    // 验收 A179 (用户定「按种子认」): 这一集本机已有别的站列出的同一个种子的一份 (资源编号不同): 不另建
    @Test
    fun `A179 a copy of the same torrent listed by another site is not made again`() = runTest {
        val torrent = "d".repeat(40)
        val case = Case(this)
        case.add(media("d1", "magnet:?xt=urn:btih:$torrent"), testMetadata(episodeId = 2, subjectId = 1))
        runCurrent()
        case.supervisor.submit(DownloadRequest(owner, 1, 2, media("k1", "magnet:?xt=urn:btih:$torrent")))
        runCurrent()
        assertEquals(0, case.creates)
        assertEquals(setOf("d1"), case.mediaIds())
        assertEquals(torrent, case.copies().single().torrentHash)
        // 对照: 另一个种子照建
        val other = Case(this)
        other.add(media("d1", "magnet:?xt=urn:btih:$torrent"), testMetadata(episodeId = 2, subjectId = 1))
        runCurrent()
        other.supervisor.submit(DownloadRequest(owner, 1, 2, media("k1", "magnet:?xt=urn:btih:" + "e".repeat(40))))
        runCurrent()
        assertEquals(1, other.creates)
        assertEquals(setOf("d1", "k1"), other.mediaIds())
    }

    // 验收 A179: 建的那一刻本机刚有了同一个种子的一份, 建下载给回它: 照它自己的资源记归属 (完整身份对得上), 不当成请求那一条另建
    @Test
    fun `A179 a copy of the same torrent handed back when creating is recorded under its own media`() = runTest {
        val torrent = "d".repeat(40)
        val case = Case(this)
        case.bySameTorrent = true
        case.beforeCreate = { case.add(media("d1", "magnet:?xt=urn:btih:$torrent"), testMetadata(episodeId = 2, subjectId = 1)) }
        case.supervisor.submit(DownloadRequest(owner, 1, 2, media("k1", "magnet:?xt=urn:btih:$torrent")))
        runCurrent()
        assertEquals(setOf("d1"), case.mediaIds())
        val copy = case.copies().single()
        assertEquals(owner, copy.owner)
        assertEquals("d1", copy.mediaId)
        val status = assertNotNull(case.status())
        assertEquals(status.generation, copy.generation)
        assertEquals(copy.cacheId, status.cacheId)
        // 不再建
        advanceTimeBy(DownloadSupervisor.TICK + 1.minutes)
        runCurrent()
        assertEquals(1, case.creates)
    }

    // 验收 A180 (外部审查 #44): 钉了种子里的文件的请求, 这一集本机别的站列出的同一个种子的一份是同一个文件才算已有; 别的文件、认不出文件的照建
    @Test
    fun `A180 a copy of the same torrent holding another file does not stand for a request pinned to a file`() = runTest {
        val torrent = "d".repeat(40)
        val pinned = DownloadRequest(owner, 1, 2, media("k1", "magnet:?xt=urn:btih:$torrent"), fileInTorrent = "Show/Show - 02.mkv")
        suspend fun creates(file: String?, request: DownloadRequest = pinned): Int {
            val case = Case(this)
            file?.let { case.copyFiles = mapOf("d1" to it) }
            case.add(media("d1", "magnet:?xt=urn:btih:$torrent"), testMetadata(episodeId = 2, subjectId = 1))
            runCurrent()
            case.supervisor.submit(request)
            runCurrent()
            return case.creates
        }
        assertEquals(1, creates("Show/Show - 01.mkv"), "种子里别的文件: 照建钉的那个")
        assertEquals(1, creates(null), "认不出那份是哪个文件: 照建")
        // 对照: 就是钉的那个文件、请求没钉文件的, 不另建 (A179)
        assertEquals(0, creates("Show/Show - 02.mkv"))
        assertEquals(0, creates(null, pinned.copy(fileInTorrent = null)))
    }

    // 验收 A180: 订阅自己那份同一个种子、别的文件的 (别的站列的): 不认作钉了文件的这一回, 照建; 对照: 就是钉的文件时认作这一回, 不另建
    @Test
    fun `A180 an owned copy of the same torrent holding another file is not taken for the pinned file`() = runTest {
        val torrent = "d".repeat(40)
        suspend fun case(file: String): Case = Case(this).also { case ->
            case.copyFiles = mapOf("d1" to file)
            case.supervisor.submit(DownloadRequest(owner, 1, 2, media("d1", "magnet:?xt=urn:btih:$torrent"), requestId = 1))
            runCurrent()
            case.finish("d1")
            runCurrent()
            case.supervisor.submit(DownloadRequest(owner, 1, 2, media("k1", "magnet:?xt=urn:btih:$torrent"), fileInTorrent = "Show/Show - 02.mkv", requestId = 2))
            runCurrent()
        }
        val other = case("Show/Show - 01.mkv")
        assertEquals(2, other.creates)
        assertEquals("k1", other.copies().single { it.generation == other.status()?.generation }.mediaId)
        val same = case("Show/Show - 02.mkv")
        assertEquals(1, same.creates)
        assertEquals("d1", same.copies().single { it.generation == same.status()?.generation }.mediaId)
    }

    // 验收 A183 (外部审查 #50): 订阅那一份正在下 (没下完), 又点同一条、或别的站列出的同一个种子: 接到新请求接着下, 不先停下删掉再重建
    @Test
    fun `A183 picking the copy being downloaded again keeps it for the new request`() = runTest {
        val torrent = "d".repeat(40)
        suspend fun repick(again: DownloadRequest): Case = Case(this).also { case ->
            case.supervisor.submit(DownloadRequest(owner, 1, 2, media("d1", "magnet:?xt=urn:btih:$torrent"), requestId = 1))
            runCurrent()
            case.supervisor.submit(again)
            runCurrent()
        }
        for (again in listOf(
            DownloadRequest(owner, 1, 2, media("d1", "magnet:?xt=urn:btih:$torrent"), requestId = 2),
            DownloadRequest(owner, 1, 2, media("k1", "magnet:?xt=urn:btih:$torrent"), requestId = 2),
        )) {
            val case = repick(again)
            assertEquals(1, case.creates, "不重建: ${again.media.mediaId}")
            assertEquals(setOf("d1"), case.mediaIds())
            assertEquals(case.status()?.generation, case.copies().single().generation)
        }
        // 对照: 换成另一个种子 (另一条资源): 照 D1 顶替, 没下完的旧份停下删掉, 照新的建
        val other = repick(DownloadRequest(owner, 1, 2, media("o1", "magnet:?xt=urn:btih:" + "e".repeat(40)), requestId = 2))
        assertEquals(2, other.creates)
        assertEquals(setOf("o1"), other.mediaIds())
    }

    // 验收 A184 (外部审查 #44 路径 A): 原地换文件以后, 钉了新文件的请求只认此刻正取着那个文件的那一份: 还取着原来的文件时不认作这一回的、也不另建
    // (同一个身份只有一份), 换好了再认; 列表里那一份带着它此刻取的文件与下完没有 ([SupervisedDownload.file])
    @Test
    fun `A184 a copy still taking the old file is not taken for a request pinned to the new file until it switches`() = runTest {
        val case = Case(this)
        case.copyFiles = mapOf("d1" to "Show/Show - 01.mkv")
        case.downloadedFiles = setOf("Show/Show - 01.mkv")
        case.supervisor.submit(DownloadRequest(owner, 1, 2, media("d1"), requestId = 1))
        runCurrent()
        case.finish("d1")
        runCurrent()
        case.supervisor.submit(DownloadRequest(owner, 1, 2, media("d1"), fileInTorrent = "Show/Show - 02.mkv", requestId = 2))
        runCurrent()
        assertEquals(1, case.creates, "同一个身份不另建")
        assertNull(case.status()?.cacheId, "还取着原来的文件: 不认作这一回的")
        assertEquals(CopyFileState("Show/Show - 01.mkv", downloaded = true), case.copies().single().file)
        // 换好了: 取的是钉的那个文件, 还没下完
        case.copyFiles = mapOf("d1" to "Show/Show - 02.mkv")
        case.downloadedFiles = emptySet()
        advanceTimeBy(DownloadSupervisor.TICK + 1.minutes)
        runCurrent()
        val copy = case.copies().single()
        assertEquals(case.status()?.generation, copy.generation, "取的正是钉的文件: 认作这一回的")
        assertEquals(CopyFileState("Show/Show - 02.mkv", downloaded = false), copy.file)
        assertEquals(1, case.creates)
    }

    @Test
    fun `a download whose display id collides with a supervised copy is not taken as that copy`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("media-Aa"))
        runCurrent()
        val mine = assertNotNull(case.cacheOf("media-Aa"))
        // 别处建的一份: 资源不同, 展示用的 id 撞了
        case.add(media("media-BB"), mine.metadata)
        runCurrent()
        assertEquals(mine.cacheId, assertNotNull(case.cacheOf("media-BB")).cacheId)
        assertEquals(owner, case.copies().single { it.mediaId == "media-Aa" }.owner)
        assertEquals(DownloadOwner.Other, case.copies().single { it.mediaId == "media-BB" }.owner)
        // 别处那一份下完不算订阅那一份下完
        case.finish("media-BB")
        runCurrent()
        assertFalse(case.copies().single { it.mediaId == "media-Aa" }.finished)
        // 撤回: 只删订阅那一份
        case.supervisor.withdraw(owner)
        runCurrent()
        assertEquals(setOf("media-BB"), case.mediaIds())
    }

    @Test
    fun `a deletion that cannot tell two colliding downloads apart deletes neither unless the full identity is given`() = runTest {
        val case = Case(this)
        case.add(media("media-Aa"), testMetadata(episodeId = 2, subjectId = 1))
        case.add(media("media-BB"), testMetadata(episodeId = 2, subjectId = 1))
        runCurrent()
        val id = assertNotNull(case.cacheOf("media-Aa")).cacheId
        assertEquals(id, assertNotNull(case.cacheOf("media-BB")).cacheId)
        assertFalse(case.supervisor.deleteNow(id), "认不清是哪一份: 一份都不删, 当场说没删成")
        assertEquals(setOf("media-Aa", "media-BB"), case.mediaIds())
        // 给了完整身份的只删对得上的那一份
        assertTrue(case.supervisor.deleteNow(id, MediaCacheKey("media-BB", "1", "2")))
        assertEquals(setOf("media-Aa"), case.mediaIds())
    }

    // 第十五轮: 订阅的「删除下载」与缓存页一样当场删; 删不成当场说, 不记着再删
    @Test
    fun `a deletion is done at once and one that fails is reported and not retried`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        case.finish("m1")
        runCurrent()
        val cacheId = case.copies().single().cacheId
        case.storage.onDelete = { throw IllegalStateException("busy") }
        assertFalse(case.supervisor.deleteNow(cacheId))
        assertEquals(setOf("m1"), case.mediaIds())
        case.storage.onDelete = {}
        advanceTimeBy(10.minutes)
        runCurrent()
        assertEquals(setOf("m1"), case.mediaIds(), "删不成的不自己再删")
        assertTrue(case.supervisor.deleteNow(cacheId))
        assertTrue(case.mediaIds().isEmpty())
        // 已经不在的算删成
        assertTrue(case.supervisor.deleteNow(cacheId))
        assertTrue(case.supervisor.deleteNow("never-there"))
    }

    // 验收 A139 (第九轮上机: 各份下载的进度推得很密时, 下载监督照旧只在形状变了与自己那一拍重算)
    @Test
    fun `dense progress pushes from many copies rebuild the copies only at the tick`() = runTest {
        val case = Case(this)
        val ids = (1..5).map { "m$it" }
        ids.forEachIndexed { i, id -> case.supervisor.submit(request(id, episodeId = 2 + i)) }
        runCurrent()
        val caches = ids.mapNotNull { case.cacheOf(it) }
        assertTrue(caches.size >= 2, "made ${caches.size}")
        caches.forEach { it.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 0.bytes) }
        advanceTimeBy(DownloadSupervisor.TICK)
        runCurrent()
        val before = case.supervisor.counts.value.rebuilds
        repeat(200) { i ->
            caches.forEach { it.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = (i * 4 + 4).bytes) }
            runCurrent()
        }
        assertEquals(before, case.supervisor.counts.value.rebuilds, "只是进度变了: 不重建各份")
        advanceTimeBy(DownloadSupervisor.TICK)
        runCurrent()
        assertTrue(case.supervisor.counts.value.rebuilds - before <= 1, "一拍至多重算一次: ${case.supervisor.counts.value.rebuilds - before}")
        assertTrue(case.copies().filter { it.mediaId in ids }.all { it.progress > 0.79f })
        assertTrue(caches.all { it.downloaderStatusCollections == 0 })
    }

    @Test
    fun `failed creations are tried again later and stop after the limit`() = runTest {
        val case = Case(this)
        case.failure = { IllegalStateException("bad link") }
        case.supervisor.submit(request("m1"))
        runCurrent()
        // 一时建不成: 不当场连着试
        assertEquals(1, case.creates)
        assertEquals("bad link", case.status()?.lastFailure)
        repeat(DownloadProblems.CREATE_ATTEMPTS + 2) {
            advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
            runCurrent()
        }
        assertEquals(DownloadProblems.CREATE_ATTEMPTS, case.creates)
        assertTrue(assertNotNull(case.status()).createFailed)
        // 用户重挑同一条 (新的请求编号): 新的一回, 次数从头数
        case.failure = null
        case.supervisor.submit(request("m1").copy(requestId = 5))
        runCurrent()
        assertEquals(DownloadProblems.CREATE_ATTEMPTS + 1, case.creates)
        assertEquals(0, case.status()?.attempts)
    }

    @Test
    fun `requests are kept across a restart and created then`() = runTest {
        val store = MemoryRequestStore()
        val before = Case(this, store = store, policy = DownloadRequestPolicy(paused = flowOf(true)))
        before.supervisor.submit(request("m1"))
        runCurrent()
        assertEquals(0, before.creates)
        // 重启: 同一份记录, 照记着的建
        val after = Case(this, store = store)
        runCurrent()
        assertEquals(1, after.creates)
        assertEquals(owner, after.copies().single().owner)
    }

    @Test
    fun `a missing copy is pending then unreadable while its record is kept then gone`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        val created = case.copies().single()
        assertEquals(Presence.PRESENT, created.presence)

        // 下载列表里一时没有 (刚接回来的盘、BT 还没恢复): 刚建时是 PENDING, 过了 SETTLE 记录还在就是 UNREADABLE
        case.storage.listFlow.value = emptyList()
        runCurrent()
        assertEquals(Presence.PENDING, case.copies().single().presence)
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        runCurrent()
        assertEquals(Presence.UNREADABLE, case.copies().single().presence)

        // 记录也没了: 在下载管理里删的. 那一条请求记成那一份没了, 不再建; 那一份的归属不再记 (删了就不算谁的了)
        case.records.value = emptyList()
        advanceTimeBy(1.minutes)
        runCurrent()
        assertEquals(emptyList(), case.copies())
        assertEquals(true, case.status()?.copyGone)
        assertEquals(1, case.creates)
    }

    @Test
    fun `A64 a copy kept after unsubscribing and deleted elsewhere is not taken back when cached again by hand`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        case.finish("m1")
        runCurrent()
        // 取消订阅, 下好的留着
        case.supervisor.withdraw(owner)
        runCurrent()
        val kept = case.cacheOf("m1")!!
        // 过了一阵在缓存页 / 手机控制台删掉 (下载与持久记录都没了)
        advanceTimeBy(1.hours)
        case.storage.listFlow.value = emptyList()
        case.records.value = emptyList()
        advanceTimeBy(1.minutes)
        runCurrent()
        // 手动重新缓存同一集同一条 (同一个 cacheId), 还没下完
        case.add(kept.origin, kept.metadata)
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        runCurrent()
        assertEquals(setOf("m1"), case.mediaIds())
        assertEquals(DownloadOwner.Other, case.copies().single().owner)
    }

    @Test
    fun `A64 a finished copy deleted elsewhere while subscribed is not taken back when cached again by hand`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        case.finish("m1")
        runCurrent()
        val delivered = case.cacheOf("m1")!!
        // 还订着, 过了一阵下好的那一集在缓存页删掉
        advanceTimeBy(1.hours)
        case.storage.listFlow.value = emptyList()
        case.records.value = emptyList()
        advanceTimeBy(1.minutes)
        runCurrent()
        assertEquals(true, case.status()?.copyGone)
        // 手动重新缓存同一条: 是这一份自己的, 订阅不收回、不删
        case.add(delivered.origin, delivered.metadata)
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        runCurrent()
        assertEquals(setOf("m1"), case.mediaIds())
        assertEquals(DownloadOwner.Other, case.copies().single().owner)
        assertEquals(1, case.creates)
    }

    @Test
    fun `a request whose copy is gone is not built again until a new request`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        // 别处删了 (缓存页、看过后删): 那一份没了, 不自己重建
        case.storage.listFlow.value = emptyList()
        case.records.value = emptyList()
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        runCurrent()
        assertEquals(true, case.status()?.copyGone)
        // 同一条请求再交: 照旧不建
        case.supervisor.submit(request("m1"))
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
        runCurrent()
        assertEquals(1, case.creates)
        // 要的人开了新请求 (用户又要了这一集): 新的一回, 照建
        case.supervisor.submit(request("m1").copy(requestId = 5))
        runCurrent()
        assertEquals(2, case.creates)
        assertEquals(false, case.status()?.copyGone)
    }

    // 盘拔了 (持久记录还在) 不算没了: 不记 copyGone (订阅 E9 不判)
    @Test
    fun `a copy on an unplugged disk is not taken as gone`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        case.unplug("m1")
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        runCurrent()
        assertEquals(Presence.UNREADABLE, case.copies().single().presence)
        assertEquals(false, case.status()?.copyGone)
    }

    // 验收 A172: 指定的文件随请求交给建下载的那一头
    @Test
    fun `A172 the file picked in the torrent is passed when the download is created`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1", fileInTorrent = "Show/Show - 02.mkv"))
        case.supervisor.submit(request("m3", episodeId = 3))
        runCurrent()
        assertEquals(mapOf("m1" to "Show/Show - 02.mkv"), case.filesInTorrent)
    }

    @Test
    fun `a new media for the episode stops the unfinished copy and keeps a finished one`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        // 换了一条 (没下完的旧份停下删掉)
        case.supervisor.submit(request("m2"))
        runCurrent()
        assertEquals(setOf("m2"), case.mediaIds())
        // 下好的那一份留着
        case.finish("m2")
        runCurrent()
        case.supervisor.submit(request("m3"))
        runCurrent()
        assertEquals(setOf("m2", "m3"), case.mediaIds())
        // 换回原来那一条, 它还在: 认作这一回的, 不另建
        case.supervisor.submit(request("m2"))
        runCurrent()
        assertEquals(setOf("m2"), case.mediaIds())
        assertEquals(3, case.creates)
        val status = assertNotNull(case.status())
        assertEquals(case.copies().single { it.mediaId == "m2" }.cacheId, status.cacheId)
    }

    @Test
    fun `a copy recorded but not listed yet is unreadable whoever made it`() = runTest {
        val case = Case(this)
        runCurrent()
        // 别人建的一份: 持久记录在, 存储还没恢复出来 (片库还在扫、BT 还没恢复): 暂时读不到, 不算没了
        val metadata = MediaCacheMetadata(
            subjectId = "1", episodeId = "3", subjectNames = listOf("Subject"),
            episodeSort = EpisodeSort(3), episodeEp = EpisodeSort(3), episodeName = "Episode 3",
        )
        val media = media("u3")
        case.records.value += MediaCacheSave(media, metadata, MediaCacheEngineKey("test"))
        runCurrent()
        val pending = case.copies().single { it.episodeId == 3 }
        assertEquals(Presence.UNREADABLE, pending.presence)
        assertEquals(DownloadOwner.Other, pending.owner)
        assertEquals(MediaCache.calculateCacheId(media.mediaId, metadata), pending.cacheId)
        // 恢复出来了: 同一份 (同一个 id), 在
        case.storage.listFlow.value += DownloadTestCache(CachedMedia(media, case.storage.mediaSourceId, ResourceLocation.LocalFile("/cache/u3")), metadata)
        runCurrent()
        val listed = case.copies().filter { it.episodeId == 3 }
        assertEquals(1, listed.size)
        assertEquals(Presence.PRESENT, listed.single().presence)
        // 记录没了 (删掉了): 不再列
        case.storage.listFlow.value = case.storage.listFlow.value.filterNot { it.origin.mediaId == "u3" }
        case.records.value = case.records.value.filterNot { it.origin.mediaId == "u3" }
        runCurrent()
        assertTrue(case.copies().none { it.episodeId == 3 })
    }

    @Test
    fun `a copy its storage is still restoring after a restart is told apart from an unreadable one`() = runTest {
        val case = Case(this, engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey("test")))
        case.supervisor.submit(request("m1"))
        runCurrent()
        val cacheId = case.copies().single { it.mediaId == "m1" }.cacheId
        // 重启: 列表里还没有这一份 (记录在), 存储还在从记录里恢复 (BT 等服务连上)
        case.storage.listFlow.value = emptyList()
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        case.storage.restoringFlow.value = true
        runCurrent()
        val restoring = case.copies().single { it.cacheId == cacheId }
        assertEquals(Presence.UNREADABLE, restoring.presence)
        assertTrue(restoring.restoring, "还没恢复出来, 照旧占名额")
        // 恢复完了也没有: 读不到 (盘拔着), 不占名额
        case.storage.restoringFlow.value = false
        runCurrent()
        assertFalse(case.copies().single { it.cacheId == cacheId }.restoring)
    }

    /** 第 2 集的 m1 在下 (大小已知), 进度连着跳 10 次 (每次隔 1 秒多, 进度一秒至多变一次), 都在同一拍里: 返回那一份 */
    private suspend fun TestScope.progressWithinOneTick(case: Case): DownloadTestCache {
        case.supervisor.submit(request("m1"))
        runCurrent()
        val cache = assertNotNull(case.cacheOf("m1"))
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 0.bytes)
        advanceTimeBy(2.seconds)
        runCurrent()
        val before = case.supervisor.counts.value
        repeat(10) { i ->
            cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = ((i + 1) * 50).bytes)
            advanceTimeBy(1100)
        }
        assertEquals(before, case.supervisor.counts.value, "只是进度变了: 不重建各份、不排一轮")
        return cache
    }

    @Test
    fun `progress alone is picked up at the next tick and finishing at once`() = runTest {
        val case = Case(this)
        progressWithinOneTick(case)
        assertEquals(0f, case.copies().single().progress)
        // 下一拍给最新的进度 (判卡住照它看)
        advanceTimeBy(DownloadSupervisor.TICK)
        runCurrent()
        assertEquals(0.5f, case.copies().single().progress, 0.01f)
        // 下完当场
        val rebuilds = case.supervisor.counts.value.rebuilds
        case.finish("m1")
        runCurrent()
        assertTrue(case.copies().single().finished)
        assertTrue(case.supervisor.counts.value.rebuilds > rebuilds)
    }

    @Test
    fun `a failure shows at once while progress alone waits for the tick`() = runTest {
        val case = Case(this)
        val cache = progressWithinOneTick(case)
        cache.state.value = MediaCacheState.FAILED
        runCurrent()
        assertIs<DownloadProblem.Failed>(case.copies().single().problem)
    }

    @Test
    fun `a stalled download is still found with progress seen once a tick`() = runTest {
        val case = Case(this)
        val cache = progressWithinOneTick(case)
        // 之后进度不动: 网盘 / 在线的门槛过了 (至多晚一拍) 判卡住
        advanceTimeBy(DownloadProblems.STALLED_AFTER_OTHER + DownloadSupervisor.TICK * 2)
        runCurrent()
        assertIs<DownloadProblem.Stalled>(case.copies().single().problem)
        // 又动了: 下一拍去掉
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 900.bytes)
        advanceTimeBy(DownloadSupervisor.TICK + 2.seconds)
        runCurrent()
        assertNull(case.copies().single().problem)
    }

    // 验收 B26
    @Test
    fun `a torrent the subscription made follows the stall setting and a change applies at once`() = runTest {
        val setting = MutableStateFlow<Duration?>(6.hours)
        val case = Case(this, policy = DownloadRequestPolicy(btStalledAfter = setting), engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        case.supervisor.submit(request("m1"))
        // 手动下载的一份 (不是订阅建的): 照旧 2 小时
        case.add(media("u3"), testMetadata(3, 1))
        runCurrent()
        fun problemOf(mediaId: String) = case.supervisor.downloads.value.orEmpty().single { it.mediaId == mediaId }.problem
        advanceTimeBy(DownloadProblems.STALLED_AFTER_BT + DownloadSupervisor.TICK * 2)
        runCurrent()
        assertNull(problemOf("m1"), "设置是 6 小时")
        assertEquals(null, assertIs<DownloadProblem.Stalled>(problemOf("u3")).settingHours)
        // 改成 1 小时: 当场照新的算, 记下是照设置判的、门槛几小时
        setting.value = 1.hours
        runCurrent()
        assertEquals(1, assertIs<DownloadProblem.Stalled>(problemOf("m1")).settingHours)
        // 「不限」: 多久都不算; 手动下载的照旧
        setting.value = null
        advanceTimeBy(20.hours)
        runCurrent()
        assertNull(problemOf("m1"))
        assertIs<DownloadProblem.Stalled>(problemOf("u3"))
    }

    @Test
    fun `a torrent waiting for the torrent service is not stalled and goes on counting once connected`() = runTest {
        val case = Case(this, engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        case.supervisor.submit(request("m1"))
        runCurrent()
        val cache = assertNotNull(case.cacheOf("m1"))
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 100.bytes)
        fun download() = case.supervisor.downloads.value.orEmpty().single { it.mediaId == "m1" }
        fun problem() = download().problem
        // 开着 1 小时没进度
        advanceTimeBy(1.hours)
        runCurrent()
        assertFalse(download().uncertain)
        // BT 服务断开 (或用户在通知里停了) 3 小时: 设备那边的事, 不判、不计, 说不准有没有问题
        cache.isAwaitingTorrentService.value = true
        advanceTimeBy(3.hours)
        runCurrent()
        assertNull(problem())
        assertTrue(download().uncertain)
        // 连上了: 接着从 1 小时算, 再过 1 小时满 2 小时才判
        cache.isAwaitingTorrentService.value = false
        advanceTimeBy(50.minutes)
        runCurrent()
        assertNull(problem())
        assertFalse(download().uncertain)
        advanceTimeBy(DownloadProblems.STALLED_AFTER_BT - 50.minutes)
        runCurrent()
        assertIs<DownloadProblem.Stalled>(problem())
        assertFalse(download().uncertain)
    }

    @Test
    fun `E11 a download does not stall while the device is offline and goes on counting once back online`() = runTest {
        val case = Case(this, engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        case.supervisor.submit(request("m1"))
        runCurrent()
        val cache = assertNotNull(case.cacheOf("m1"))
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 770.bytes)
        fun download() = case.supervisor.downloads.value.orEmpty().single { it.mediaId == "m1" }
        // 开着 1 小时没进度
        advanceTimeBy(1.hours)
        runCurrent()
        assertNull(download().problem)
        // 整机断网 3 小时: 不计没进度、不判, 说不准
        case.offline.value = true
        advanceTimeBy(3.hours)
        runCurrent()
        assertNull(download().problem)
        assertTrue(download().uncertain)
        // 联网: 接着从 1 小时算, 原来那份还在、进度照旧
        case.offline.value = false
        advanceTimeBy(50.minutes)
        runCurrent()
        assertNull(download().problem)
        assertFalse(download().uncertain)
        assertEquals(0.77f, download().progress, 0.001f)
        advanceTimeBy(DownloadProblems.STALLED_AFTER_BT - 50.minutes)
        runCurrent()
        assertIs<DownloadProblem.Stalled>(download().problem)
    }

    @Test
    fun `E11 the wait for torrent info is frozen while the device is offline`() = runTest {
        val case = Case(this, engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        case.supervisor.submit(request("m1"))
        runCurrent()
        val cache = assertNotNull(case.cacheOf("m1"))
        cache.isAwaitingTorrentInfo.value = true
        fun download() = case.supervisor.downloads.value.orEmpty().single { it.mediaId == "m1" }
        advanceTimeBy(10.minutes)
        runCurrent()
        case.offline.value = true
        advanceTimeBy(1.hours)
        runCurrent()
        assertNull(download().problem, "断网的那段不计等种子信息")
        case.offline.value = false
        advanceTimeBy(15.minutes)
        runCurrent()
        assertNull(download().problem)
        advanceTimeBy(DownloadProblems.NO_TORRENT_INFO_AFTER)
        runCurrent()
        assertIs<DownloadProblem.NoTorrentInfo>(download().problem)
    }

    @Test
    fun `D6 a torrent yielding to playback does not count as stalled`() = runTest {
        val case = Case(this, engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        case.supervisor.submit(request("m1"))
        runCurrent()
        val cache = assertNotNull(case.cacheOf("m1"))
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 100.bytes)
        fun download() = case.supervisor.downloads.value.orEmpty().single { it.mediaId == "m1" }
        advanceTimeBy(1.hours)
        runCurrent()
        // 给播放让路 3 小时 (状态照「下载中」): 不计没进度
        cache.isYieldingForPlayback.value = true
        advanceTimeBy(3.hours)
        runCurrent()
        assertNull(download().problem)
        cache.isYieldingForPlayback.value = false
        advanceTimeBy(50.minutes)
        runCurrent()
        assertNull(download().problem)
        advanceTimeBy(DownloadProblems.STALLED_AFTER_BT - 50.minutes)
        runCurrent()
        assertIs<DownloadProblem.Stalled>(download().problem)
    }

    @Test
    fun `a request whose episode cannot be read yet keeps no slot and the next one is created`() = runTest {
        val case = Case(this, policy = DownloadRequestPolicy(maxActiveOthers = flowOf(1)))
        case.unreadEpisodes = setOf(2)
        case.supervisor.submit(request("m2", episodeId = 2))
        runCurrent()
        case.supervisor.submit(request("m3", episodeId = 3))
        advanceTimeBy(DownloadSupervisor.TICK * 2)
        runCurrent()
        // 第 2 集读不到分集资料: 不占那一个名额, 第 3 集照建
        assertEquals(setOf("m3"), case.mediaIds())
        assertNotNull(case.status(2), "第 2 集的请求留着")
        // 读到了再排 (名额满着, 等第 3 集下好)
        case.unreadEpisodes = emptySet()
        case.finish("m3")
        advanceTimeBy(DownloadSupervisor.TICK * 2)
        runCurrent()
        assertEquals(setOf("m2", "m3"), case.mediaIds())
    }

    @Test
    fun `a torrent the user paused while waiting for its info keeps no slot and is timed again from when it is resumed`() = runTest {
        val case = Case(this, engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        case.supervisor.submit(request("m1"))
        runCurrent()
        val cache = assertNotNull(case.cacheOf("m1"))
        cache.isAwaitingTorrentInfo.value = true
        fun download() = case.supervisor.downloads.value.orEmpty().single { it.mediaId == "m1" }
        advanceTimeBy(10.minutes)
        runCurrent()
        // 用户在缓存页暂停: 不占名额, 等种子信息不计时
        cache.pause()
        advanceTimeBy(DownloadProblems.NO_TORRENT_INFO_AFTER + 10.minutes)
        runCurrent()
        assertTrue(download().pausedByUser)
        assertNull(download().problem)
        // 继续: 从继续那一刻重新计
        cache.resume()
        advanceTimeBy(DownloadProblems.NO_TORRENT_INFO_AFTER - 2.minutes)
        runCurrent()
        assertFalse(download().pausedByUser)
        assertNull(download().problem)
        advanceTimeBy(3.minutes)
        runCurrent()
        assertIs<DownloadProblem.NoTorrentInfo>(download().problem)
    }

    @Test
    fun `time without progress goes on after a restart and the time the app was gone does not count`() = runTest {
        val case = Case(this, engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        case.supervisor.submit(request("m1"))
        runCurrent()
        val cache = assertNotNull(case.cacheOf("m1"))
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 100.bytes)
        // 开着 90 分钟没进度, 存下了
        advanceTimeBy(90.minutes + DownloadSupervisor.STALL_SAVE_EVERY)
        runCurrent()
        val saved = case.stalls.saved.values.single().stalledMillis
        assertTrue(saved >= 90.minutes.inWholeMilliseconds, "$saved")
        // 被收掉 5 小时再起来: 收掉的那段不算, 起来时不判
        case.restart(gone = 5.hours)
        runCurrent()
        assertNull(case.copies().single().problem)
        // 接着累计, 开着的时间满 2 小时判
        advanceTimeBy(DownloadProblems.STALLED_AFTER_BT - saved.milliseconds + DownloadSupervisor.TICK * 2)
        runCurrent()
        assertIs<DownloadProblem.Stalled>(case.copies().single().problem)
        // 有进度: 清零
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 200.bytes)
        advanceTimeBy(DownloadSupervisor.TICK + 2.seconds)
        runCurrent()
        assertNull(case.copies().single().problem)
        advanceTimeBy(DownloadSupervisor.STALL_SAVE_EVERY)
        runCurrent()
        assertTrue(case.stalls.saved.values.all { it.stalledMillis < 10.minutes.inWholeMilliseconds })
    }

    @Test
    fun `a finished copy stays finished while its disk is unplugged`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        advanceTimeBy(5.minutes)
        case.finish("m1")
        runCurrent()
        val finishedAt = assertNotNull(case.copies().single().finishedAtMillis)
        case.unplug("m1")
        runCurrent()
        val unplugged = case.copies().single()
        assertEquals(Presence.UNREADABLE, unplugged.presence)
        assertTrue(unplugged.finished, "盘拔着不等于没下好")
        assertEquals(finishedAt, unplugged.finishedAtMillis)
        assertNull(unplugged.problem)
    }

    @Test
    fun `after a restart with the disk unplugged its own copy is finished by the record and another one is not known`() = runTest {
        val store = MemoryRequestStore()
        val before = Case(this, store = store)
        before.supervisor.submit(request("m1"))
        runCurrent()
        before.finish("m1")
        advanceTimeBy(2.minutes)
        runCurrent()
        val finishedAt = assertNotNull(store.saved?.copies?.values?.single()?.finishedAtMillis)
        val made = assertNotNull(before.cacheOf("m1")).metadata
        // 拔着盘重启: 订阅建的 m1 (记录照建时的) 与别人的 x1 都是占位的
        val after = Case(this, store = store)
        after.addUnplugged(media("m1"), made)
        after.addUnplugged(media("x1"), testMetadata(episodeId = 2, subjectId = 1))
        runCurrent()
        val copies = after.copies().associateBy { it.mediaId }
        assertEquals(Presence.UNREADABLE, copies.getValue("m1").presence)
        assertTrue(copies.getValue("m1").finished)
        assertEquals(finishedAt, copies.getValue("m1").finishedAtMillis)
        // 别人那一份下没下完这个进程不知道 (要的人照「本机有过」认)
        assertEquals(Presence.UNREADABLE, copies.getValue("x1").presence)
        assertEquals(false, copies.getValue("x1").finished)
        assertEquals(0, after.creates, "读不到的那一份不重建")
    }

    @Test
    fun `a copy remembers when it finished`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        assertNull(case.copies().single().finishedAtMillis)
        advanceTimeBy(5.minutes)
        val finishedAt = testScheduler.currentTime
        case.finish("m1")
        runCurrent()
        assertEquals(finishedAt, case.copies().single().finishedAtMillis)
        // 记进它的归属 (存着, 重启后照它)
        advanceTimeBy(2.minutes)
        runCurrent()
        assertEquals(finishedAt, case.store.saved?.copies?.values?.single()?.finishedAtMillis)
        assertEquals(finishedAt, case.copies().single().finishedAtMillis)
    }

    @Test
    fun `J6_1 a stalled copy handed over keeps downloading until the new copy is created`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1"))
        runCurrent()
        val old = case.copies().single().cacheId
        // 接替它的那一条建不成: 旧的一直留着
        case.failure = { IllegalStateException("bad link") }
        case.supervisor.submit(request("m2", handsOver = setOf(old)))
        runCurrent()
        assertEquals(setOf("m1"), case.mediaIds())
        repeat(DownloadProblems.CREATE_ATTEMPTS + 1) {
            advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
            runCurrent()
        }
        assertTrue(assertNotNull(case.status()).createFailed)
        assertEquals(setOf("m1"), case.mediaIds())
        // 又找到一条: 还在建的时候旧的接着下, 建起来了旧的才删
        case.failure = null
        val gate = CompletableDeferred<Unit>()
        case.gate = gate
        case.supervisor.submit(request("m3", handsOver = setOf(old)))
        runCurrent()
        assertEquals(setOf("m1", "m3"), case.mediaIds())
        gate.complete(Unit)
        advanceTimeBy(DownloadSupervisor.TICK + 1.seconds)
        runCurrent()
        assertEquals(setOf("m3"), case.mediaIds())
        assertEquals(case.copies().single { it.mediaId == "m3" }.cacheId, case.status()?.cacheId)
    }

    @Test
    fun `a change not written is written again by the next update even when nothing changed`() = runTest {
        val store = MemoryRequestStore()
        val requests = DownloadRequests(store)
        store.failing = true
        val removed = DownloadRequestsState(requests = listOf(StoredRequest(request("m1"), generation = 1, submittedAtMillis = 1)))
        assertFalse(requests.update { removed })
        assertNull(store.saved)
        store.failing = false
        assertTrue(requests.update { it })
        assertEquals(removed, store.saved)
    }

    @Test
    fun `a store that failed to read is read again and not taken as empty`() = runTest {
        val store = MemoryRequestStore()
        val stored = DownloadRequestsState(requests = listOf(StoredRequest(request("m1"), generation = 1, submittedAtMillis = 1)))
        store.saved = stored
        store.unreadable = true
        val requests = DownloadRequests(store)
        assertFalse(requests.update { DownloadRequestsState() }, "读不出来不改")
        assertEquals(stored, store.saved)
        store.unreadable = false
        assertEquals(stored, requests.current())
    }

    @Test
    fun `A7 a copy keeps the version of the request that made it when the same media is asked again`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m1").copy(lineageKey = "v1"))
        runCurrent()
        assertEquals("v1", case.copies().single().lineageKey)
        // 换了版本以后照旧交这一条 (不再是用的那一路上查到的): 那一份还是原来那一路
        case.supervisor.submit(request("m1"))
        runCurrent()
        assertEquals("v1", case.copies().single().lineageKey)
    }

    @Test
    fun `A60 D6 a creation the video address rejects is tried again at once and then counted as failed`() = runTest {
        val case = Case(this)
        case.failure = { CacheCreateRejectedException(DownloadRejection.REGION_DENIED, "403 region denied") }
        case.supervisor.submit(request("m1"))
        runCurrent()
        // 头一回被拒马上换新地址再建 (不等 5 分钟), 新地址还被拒就算建不成, 不再白试
        assertEquals(2, case.creates)
        val status = assertNotNull(case.status())
        assertTrue(status.createFailed)
        assertEquals(DownloadRejection.REGION_DENIED, status.rejection)
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY * 3)
        runCurrent()
        assertEquals(2, case.creates)
    }

    @Test
    fun `A60 D6 a rejection once and a new address that works creates the download`() = runTest {
        val case = Case(this)
        // 只有头一回的地址被拒
        case.failure = { CacheCreateRejectedException(DownloadRejection.NOT_FOUND, "404").also { case.failure = null } }
        case.supervisor.submit(request("m1"))
        runCurrent()
        assertEquals(setOf("m1"), case.mediaIds())
        val status = assertNotNull(case.status())
        assertEquals(0, status.attempts)
        assertNull(status.rejection)
    }

    @Test
    fun `D6 a first rejection after two other failures still gets a new address before the creation counts as failed`() = runTest {
        val case = Case(this)
        case.failure = { IllegalStateException("timeout") }
        case.supervisor.submit(request("m1"))
        runCurrent()
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
        runCurrent()
        assertEquals(2, case.creates)
        // 第三回头一次被拒: 照样马上换新地址再建一次, 那一次建成了
        case.failure = { CacheCreateRejectedException(DownloadRejection.FORBIDDEN, "403").also { case.failure = null } }
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
        runCurrent()
        assertEquals(4, case.creates)
        assertEquals(setOf("m1"), case.mediaIds())
    }

    @Test
    fun `D6 a rejection on the last attempt and again on the new address counts as failed`() = runTest {
        val case = Case(this)
        case.failure = { IllegalStateException("timeout") }
        case.supervisor.submit(request("m1"))
        runCurrent()
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
        runCurrent()
        case.failure = { CacheCreateRejectedException(DownloadRejection.FORBIDDEN, "403") }
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
        runCurrent()
        assertEquals(4, case.creates)
        val status = assertNotNull(case.status())
        assertTrue(status.createFailed)
        assertEquals(DownloadRejection.FORBIDDEN, status.rejection)
    }

    @Test
    fun `A214 D6 a creation that cannot connect does not count while nothing outside answers`() = runTest {
        val case = Case(this)
        // 外网不通 (路由器还连着, 系统照样报有网): 建下载连不上, 别的数据源也一个都没答上来
        case.answeredAt = 0
        advanceTimeBy(1.minutes)
        case.failure = { IOException("Failed to connect") }
        case.supervisor.submit(request("m1"))
        advanceTimeBy(1.hours)
        runCurrent()
        assertTrue(case.creates in 10..14, "隔 5 分钟一次: ${case.creates}")
        assertEquals(0, case.status()?.attempts)
        assertEquals(false, case.status()?.createFailed)
        // 通了: 同一条接着建
        case.failure = null
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
        runCurrent()
        assertTrue(case.mediaIds().contains("m1"))
    }

    @Test
    fun `A214 D6 a creation that cannot connect counts once another source answered`() = runTest {
        val case = Case(this)
        case.answeredAt = 0
        advanceTimeBy(1.minutes)
        case.failure = { IOException("Failed to connect") }
        case.supervisor.submit(request("m1"))
        advanceTimeBy(6.minutes)
        assertEquals(0, case.status()?.attempts)
        // 别的站一直答得上来: 是它自己连不上, 照计, 3 次算建不成
        case.answeredAt = null
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY * 3 + 2.minutes)
        runCurrent()
        assertEquals(true, case.status()?.createFailed)
        // 连上了而被站点拒绝的 (不是连不上) 不看这个, 当场计
        val refused = Case(this)
        refused.answeredAt = 0
        refused.failure = { IllegalStateException("404") }
        refused.supervisor.submit(request("m2"))
        runCurrent()
        assertEquals(1, refused.status()?.attempts)
    }

    @Test
    fun `A214 D6 an answer from before the internet went down counts one failure only`() = runTest {
        val case = Case(this)
        case.answeredAt = 0
        advanceTimeBy(1.minutes)
        // 建的中途外网断了: 开始以后、断以前还有别的站答上来过
        case.beforeCreate = {
            if (case.creates == 1) case.answeredAt = testScheduler.currentTime + 1
            delay(30.seconds)
            throw IOException("Socket timeout has expired")
        }
        case.supervisor.submit(request("m1"))
        advanceTimeBy(1.hours)
        runCurrent()
        assertEquals(1, case.status()?.attempts)
        assertEquals(false, case.status()?.createFailed)
    }

    @Test
    fun `D6 other creation failures are tried again five minutes later`() = runTest {
        val case = Case(this)
        case.failure = { IllegalStateException("timeout") }
        case.supervisor.submit(request("m1"))
        runCurrent()
        assertEquals(1, case.creates)
        assertNull(assertNotNull(case.status()).rejection)
        advanceTimeBy(DownloadSupervisor.CREATE_RETRY + 1.minutes)
        runCurrent()
        assertEquals(2, case.creates)
    }

    @Test
    fun `withdraw stops the unfinished copy and keeps the finished one`() = runTest {
        val case = Case(this)
        case.supervisor.submit(request("m2", episodeId = 2))
        case.supervisor.submit(request("m3", episodeId = 3))
        runCurrent()
        case.finish("m2")
        runCurrent()
        case.supervisor.withdraw(owner)
        runCurrent()
        assertEquals(setOf("m2"), case.mediaIds())
        assertTrue(case.supervisor.requests.value.orEmpty().isEmpty())
    }

    @Test
    fun `A209 a finished torrent still seeding is kept when the app restarts after its request was withdrawn`() = runTest {
        val case = Case(this, engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        case.supervisor.submit(request("m1"))
        runCurrent()
        case.finish("m1")
        runCurrent()
        val finishedAt = assertNotNull(case.copies().single().finishedAtMillis)
        case.supervisor.withdraw(owner)
        runCurrent()
        // 还在做种, BT 那边没记下完: 重启后先列成没下完的, 等 BT 服务连上、读出种子信息、核对完才又是下好的
        val cache = assertNotNull(case.cacheOf("m1"))
        cache.state.value = MediaCacheState.IN_PROGRESS
        cache.isAwaitingTorrentService.value = true
        case.restart(gone = 1.minutes)
        runCurrent()
        assertEquals(setOf("m1"), case.mediaIds())
        assertTrue(case.copies().single().finished, "等 BT 服务连上时照记着的算下好")
        assertEquals(finishedAt, case.copies().single().finishedAtMillis)
        cache.isAwaitingTorrentService.value = false
        advanceTimeBy(5.seconds)
        runCurrent()
        assertEquals(setOf("m1"), case.mediaIds(), "核对完以前也不当没下完的清掉")
        cache.state.value = MediaCacheState.COMPLETED
        runCurrent()
        assertEquals(finishedAt, case.copies().single().finishedAtMillis)
    }

    @Test
    fun `requests wait while the owner pauses and the web kernel ones wait while playing`() = runTest {
        val paused = MutableStateFlow(true)
        var playing = true
        val case = Case(this, policy = DownloadRequestPolicy(paused = paused), playing = { playing })
        case.supervisor.submit(request("w1", episodeId = 1, webView = true))
        case.supervisor.submit(request("m2", episodeId = 2))
        runCurrent()
        assertEquals(0, case.creates)
        paused.value = false
        runCurrent()
        assertEquals(setOf("m2"), case.mediaIds())
        playing = false
        advanceTimeBy(DownloadSupervisor.TICK + 1.minutes)
        runCurrent()
        assertEquals(setOf("w1", "m2"), case.mediaIds())
    }

    @Test
    fun `episodes of one torrent share a slot`() = runTest {
        val case = Case(this)
        val magnet = "magnet:?xt=urn:btih:" + "a".repeat(40)
        case.add(media("e1", magnet), testMetadata(episodeId = 1))
        case.add(media("e2", magnet), testMetadata(episodeId = 2))
        case.add(media("e3", "magnet:?xt=urn:btih:" + "b".repeat(40)), testMetadata(episodeId = 3))
        runCurrent()
        val slots = case.copies().associate { it.mediaId to it.slotKey }
        assertEquals(slots["e1"], slots["e2"])
        assertEquals(2, slots.values.toSet().size)
    }

    // 验收 A101
    @Test
    fun `A101 episodes queued in one season pack are not stalled while an earlier one moves and stall together once the torrent stops`() = runTest {
        val case = Case(this, policy = DownloadRequestPolicy(btStalledAfter = flowOf(3.hours)), engine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent))
        val magnet = "magnet:?xt=urn:btih:" + "c".repeat(40)
        // 24 集的合集, 一集一集下: 第 1-23 集是手动下载的 (照 2 小时), 第 24 集是订阅建的 (照订阅设置 3 小时)
        val manual = (1..23).map { episode -> case.add(media("p$episode", magnet), testMetadata(episodeId = episode)) }
        case.supervisor.submit(DownloadRequest(owner, 1, 24, media("p24", magnet)))
        runCurrent()
        val caches = manual + assertNotNull(case.cacheOf("p24"))
        for (cache in caches) cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 0.bytes)
        runCurrent()
        suspend fun stalled() = case.copies().filter { it.problem is DownloadProblem.Stalled }.mapTo(HashSet()) { it.mediaId }
        // 每集下 40 分钟 (每 10 分钟动一下), 下完 6 集共 4 小时, 远过 2 小时: 排着的那几集进度一直是 0, 也都不判
        for (cache in caches.take(6)) {
            for (step in 1..4) {
                advanceTimeBy(10.minutes)
                cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = (step * 250).bytes)
                runCurrent()
                assertEquals(emptySet(), stalled())
            }
            cache.state.value = MediaCacheState.COMPLETED
            runCurrent()
        }
        // 整个种子不动了: 满 2 小时以前一份都不判
        advanceTimeBy(DownloadProblems.STALLED_AFTER_BT - 5.minutes)
        runCurrent()
        assertEquals(emptySet(), stalled())
        // 满 2 小时: 手动下载的剩下几集一起判; 订阅那一集照它自己的 3 小时
        advanceTimeBy(5.minutes + DownloadSupervisor.TICK * 2)
        runCurrent()
        assertEquals((7..23).mapTo(HashSet()) { "p$it" }, stalled())
        advanceTimeBy(1.hours)
        runCurrent()
        assertEquals((7..24).mapTo(HashSet()) { "p$it" }, stalled())
    }

    @Test
    fun `new downloads are held while the selected location cannot take them`() = runTest {
        val locations = FakeLocations()
        val case = Case(this, locations)
        runCurrent()
        assertEquals(null, case.supervisor.deviceHold.value)

        locations.state.value = SelectedCacheLocationState.NOT_CONNECTED
        advanceTimeBy(DownloadSupervisor.TICK + 1.minutes)
        runCurrent()
        assertEquals(DeviceHold.STORAGE, case.supervisor.deviceHold.value)
        case.supervisor.submit(request("m1"))
        runCurrent()
        assertEquals(0, case.creates)
        assertEquals(DeviceHold.STORAGE, case.status()?.hold)
    }

    @Test
    fun `an io error while the location is gone holds instead of failing`() = runTest {
        val locations = FakeLocations()
        val case = Case(this, locations)
        // 建到一半盘拔了
        case.failure = {
            locations.state.value = SelectedCacheLocationState.NOT_CONNECTED
            IOException("disk removed")
        }
        case.supervisor.submit(request("m1"))
        runCurrent()
        val status = assertNotNull(case.status())
        assertEquals(0, status.attempts)
        assertEquals(DeviceHold.STORAGE, status.hold)
    }

    /** 没有接着的盘 (新缓存放内部存储); [state] 是设置里选的位置现在怎样 */
    private class FakeLocations : MediaCacheLocations {
        val state = MutableStateFlow(SelectedCacheLocationState.READY)

        override val locations: StateFlow<List<MediaCacheLocation>> = MutableStateFlow(emptyList())
        override suspend fun locationForNewCache(): String? = null
        override suspend fun selectedLocationReady(): Boolean = state.value == SelectedCacheLocationState.READY

        override val selectedLocationState = state
        override val moving: MutableStateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val moveLock: Mutex = Mutex()
    }

    // 验收 A117 (审查第九轮 #13)
    @Test
    fun `E11 D6 nothing is created while the device is offline and the tries do not count`() = runTest {
        val case = Case(this)
        case.offline.value = true
        case.failure = { IOException("offline") }
        case.supervisor.submit(request("m1"))
        advanceTimeBy(1.hours)
        runCurrent()
        // 整机没网: 不建, 建不成的次数不加, 不算建不成
        assertEquals(0, case.creates)
        assertEquals(0, case.status()?.attempts)
        assertEquals(false, case.status()?.createFailed)
        // 联网: 照常建
        case.failure = null
        case.offline.value = false
        advanceTimeBy(DownloadSupervisor.TICK * 2)
        runCurrent()
        assertEquals(1, case.creates)
        assertTrue(case.mediaIds().contains("m1"))
    }

    /** 条目名没写季号的续作的一集: 系列第 14 集、季内第 2 集 */
    private fun sequelEpisode(): MediaCacheMetadata =
        testMetadata(14).copy(episodeSort = EpisodeSort(14), episodeEp = EpisodeSort(2), subjectNames = listOf("辉夜大小姐想让我告白"))

    private fun torrent(id: String) = media(id, magnet = "magnet:?xt=urn:btih:" + id.hashCode().toUInt().toString(16).padStart(40, '0'))

    /** 推一拍 (下载监督照拍重建各份) 后此刻的各份, 照资源编号 */
    private suspend fun TestScope.copiesAfterTick(case: Case): Map<String, SupervisedDownload> {
        advanceTimeBy(DownloadSupervisor.TICK)
        runCurrent()
        return case.copies().associateBy { it.mediaId }
    }

}
