/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.library

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest as runCoroutineTest
import me.him188.ani.app.data.persistent.DataStoreJson
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.domain.media.cache.LocalFileMediaCache
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.TestMediaCache
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocation
import me.him188.ani.app.domain.media.cache.location.TestMediaCacheLocations
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.cache.storage.MediaCacheStorage
import me.him188.ani.app.domain.media.download.DownloadSpaceGuard
import me.him188.ani.app.domain.media.download.DownloadTestStorage
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.MediaExtraFiles
import me.him188.ani.datasources.api.MediaProperties
import me.him188.ani.datasources.api.Subtitle
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * 发布 ([MediaLibraryPublisher]): 下完的缓存复制进同一个位置的片库, 片库认下后删原缓存;
 * 在播的、没下完的、没编号的不动; 出错时原缓存照留; 上次认下了没删成的这次只删原缓存.
 */
class MediaLibraryPublisherTest {
    @TempDir
    lateinit var dir: File

    private val internalRoot: File get() = File(dir, "internal").apply { mkdirs() }
    private val libraryRoot: File get() = File(internalRoot, MediaLibraryAccess.LIBRARY_DIR_NAME)
    private val locations by lazy { TestMediaCacheLocations(internalRoot.toKtPath().inSystem) }
    private val datastore = MemoryDataStore(emptyList<MediaCacheSave>())
    private val access = object : MediaLibraryAccess {
        override val isSupported: Boolean get() = true
        override fun isGranted(): Boolean = true
        override fun volumeRootOf(location: MediaCacheLocation): SystemPath = location.root
    }
    private var enabled = true
    private var playing: String? = null
    private var free: Long? = null
    private val downloads = DownloadTestStorage()
    private val deleted = mutableListOf<MediaCache>()
    private val libraries = mutableListOf<LibraryMediaCacheStorage>()

    private fun runTest(testBody: suspend TestScope.() -> Unit) = runCoroutineTest(timeout = 30.seconds) {
        downloads.onDelete = { deleted += it }
        try {
            testBody()
        } finally {
            libraries.forEach { it.close() }
            libraries.clear()
        }
    }

    private fun TestScope.createLibrary(): LibraryMediaCacheStorage = createLibraryMediaCacheStorage(
        mediaSourceId = MediaDownloadManager.LOCAL_FS_MEDIA_SOURCE_ID,
        datastore = datastore,
        indexFile = File(dir, "index.json").toKtPath().inSystem,
        locations = locations,
        access = access,
        enabled = { enabled },
        parentCoroutineContext = backgroundScope.coroutineContext,
    ).also { libraries += it }

    /** 每次问「在不在播」时调用: 第一次在复制之前, 第二次在片库收下之后、删原缓存之前 */
    private var onPlayingCheck: () -> Unit = {}

    /** 看剩余空间时调用, 紧接着就开始复制 */
    private var beforeCopy: () -> Unit = {}

    private fun publisher(
        library: LibraryMediaCacheStorage,
        pathInTorrentOf: suspend (MediaCacheStorage, MediaCache) -> String? = ::recordedPathInTorrent,
    ) = MediaLibraryPublisher(
        library = library,
        storages = { listOf(downloads, library) },
        locations = locations,
        isPlayingSubject = {
            onPlayingCheck()
            it == playing
        },
        isMoving = { false },
        freeBytes = {
            beforeCopy()
            free
        },
        pathInTorrentOf = pathInTorrentOf,
    )

    /** 用户从下载列表删掉 [cache] */
    private fun userDeletes(cache: MediaCache) {
        downloads.listFlow.value -= cache
        deleted += cache
    }

    /** 下载那边一份缓存, 文件在内部存储的缓存目录里 */
    private fun completedCache(
        subjectId: String = "1",
        episodeId: String = "11",
        fileName: String = "video.mkv",
        subtitles: List<Subtitle> = emptyList(),
        state: MediaCacheState = MediaCacheState.COMPLETED,
    ): TestMediaCache {
        val file = File(internalRoot, "cache/$episodeId/$fileName").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(128) { it.toByte() })
        }
        val origin = originMedia("dmhy.$episodeId").copy(extraFiles = MediaExtraFiles(subtitles))
        val cached = CachedMedia(
            origin, MediaDownloadManager.LOCAL_FS_MEDIA_SOURCE_ID, ResourceLocation.LocalFile(file.absolutePath),
            extraFiles = MediaExtraFiles(subtitles),
        )
        return TestMediaCache(cached, metadata(subjectId, episodeId)).also {
            it.state.value = state
            downloads.listFlow.value += it
        }
    }

    private fun subtitleFile(name: String): Subtitle {
        val file = File(internalRoot, "izuko-subtitles/$name").apply {
            parentFile.mkdirs()
            writeText("[Script Info]")
        }
        return Subtitle(uri = "file://" + file.absolutePath, mimeType = "text/x-ssa", language = "chs")
    }

    @Test
    fun `a completed cache is copied into the library and the original is deleted`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        val cache = completedCache()

        val result = publisher(library).publishCompleted()

        assertEquals(1, result.published)
        val video = File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11].mkv")
        assertTrue(video.exists())
        assertEquals(128, video.length())
        assertEquals(listOf<MediaCache>(cache), deleted, "the original cache is deleted through its storage")
        val published = assertIs<LocalFileMediaCache>(library.listFlow.first().single())
        assertEquals(cache.cacheId, published.cacheId, "the library keeps the cache id")
        assertEquals("dmhy.11", readLibrarySidecar(video.toKtPath().inSystem)?.origin?.mediaId)
        assertEquals(listOf(LibraryEngineKey), datastore.data.first().map { it.engine })
    }

    // 用户定「记下原路径」: 合集里简繁两个文件常常一样大, 片库那份只照大小认不出是哪个文件
    @Test
    fun `a copy published from a torrent records its path in the torrent`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache()
        val path = "Show [01~06]/Show [02][JPN_CHS].mp4"

        assertEquals(1, publisher(library, pathInTorrentOf = { _, _ -> path }).publishCompleted().published)

        val video = File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11].mkv").toKtPath().inSystem
        assertEquals(path, readLibrarySidecarFile(video)?.pathInTorrent)
        assertEquals(path, library.entries.single().pathInTorrent)
        assertEquals(path, MediaDownloadManager(listOf(library), backgroundScope).libraryPathInTorrentOf("dmhy.11", "11"))
        // 片库重扫 (换了索引文件) 照说明文件记回来
        File(dir, "index.json").delete()
        val rescanned = createLibrary()
        rescanned.restorePersistedCaches()
        assertEquals(path, rescanned.entries.single().pathInTorrent)
    }

    @Test
    fun `a copy not from a torrent records no path`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache()

        assertEquals(1, publisher(library).publishCompleted().published)

        val video = File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11].mkv").toKtPath().inSystem
        assertNull(readLibrarySidecarFile(video)?.pathInTorrent)
        assertNull(library.entries.single().pathInTorrent)
        assertNull(MediaDownloadManager(listOf(library), backgroundScope).libraryPathInTorrentOf("dmhy.11", "11"))
    }

    @Test
    fun `a sidecar with the path still reads as a plain save and one without reads with no path`() {
        val video = File(dir, "番 - 01 [bgmep-11].mkv").apply { writeBytes(ByteArray(8)) }.toKtPath().inSystem
        // 建的时刻固定 (缺省值是「此刻」, 同一毫秒里写出读回会被当成缺省值省掉)
        val save = MediaCacheSave(originMedia("dmhy.11"), metadata("1", "11").copy(creationTime = 1_000), LibraryEngineKey)
        writeLibrarySidecar(video, save, pathInTorrent = "Show/Show [01].mp4")
        val text = File(dir, "番 - 01 [bgmep-11].mkv" + MediaLibraryLayout.SIDECAR_SUFFIX).readText()
        assertSameSave(save, DataStoreJson.decodeFromString(MediaCacheSave.serializer(), text))
        val withPath = assertNotNull(readLibrarySidecarFile(video))
        assertSameSave(save, withPath.save)
        assertEquals("Show/Show [01].mp4", withPath.pathInTorrent)
        // 只有 MediaCacheSave 那几项的说明文件 (片库里已有的旧文件): 读出来没有路径
        File(dir, "番 - 01 [bgmep-11].mkv" + MediaLibraryLayout.SIDECAR_SUFFIX).writeText(DataStoreJson.encodeToString(MediaCacheSave.serializer(), save))
        val withoutPath = assertNotNull(readLibrarySidecarFile(video))
        assertSameSave(save, withoutPath.save)
        assertNull(withoutPath.pathInTorrent)
        assertSameSave(save, assertNotNull(readLibrarySidecar(video)))
    }

    /** 说明文件读出来的与写进去的是同一份 (资源 [Media] 里的附加文件不是数据类, 不整个比) */
    private fun assertSameSave(expected: MediaCacheSave, actual: MediaCacheSave) {
        assertEquals(expected.origin.mediaId, actual.origin.mediaId)
        assertEquals(expected.metadata, actual.metadata)
        assertEquals(expected.engine, actual.engine)
    }

    @Test
    fun `local subtitles are copied next to the video`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache(subtitles = listOf(subtitleFile("0.ass")))

        publisher(library).publishCompleted()

        assertTrue(File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11].chs.ass").exists())
        val published = library.listFlow.first().single()
        val subtitle = published.getCachedMedia().extraFiles.subtitles.single()
        assertEquals("chs", subtitle.language)
        assertTrue(subtitle.uri.endsWith("番 - 01 [bgmep-11].chs.ass"), subtitle.uri)
        val sidecar = readLibrarySidecar(File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11].mkv").toKtPath().inSystem)
        assertTrue(sidecar!!.origin.extraFiles.subtitles.isEmpty(), "the sidecar does not point into the old cache folder")
    }

    @Test
    fun `caches of the playing subject wait`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache()
        playing = "1"

        val result = publisher(library).publishCompleted()

        assertEquals(1, result.skipped)
        assertFalse(libraryRoot.exists())
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `unfinished caches and caches without ids are left alone`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache(episodeId = "12", state = MediaCacheState.IN_PROGRESS)
        completedCache(subjectId = "", episodeId = "13")
        completedCache(episodeId = "14", fileName = "video.rmvb")

        val result = publisher(library).publishCompleted()

        assertEquals(MediaLibraryPublisher.Result(0, 0, 0), result)
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `pending counts what turning the library on would move`() = runTest {
        enabled = false
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache()
        completedCache(episodeId = "12", state = MediaCacheState.IN_PROGRESS)
        completedCache(subjectId = "", episodeId = "13")
        val publisher = publisher(library)

        assertEquals(MediaLibraryPublisher.Pending(1, 128), publisher.pending(null), "counted even while the library is off")

        enabled = true
        publisher.publishCompleted()
        assertEquals(MediaLibraryPublisher.Pending(0, 0), publisher.pending(null))
    }

    @Test
    fun `nothing is published while the library is off`() = runTest {
        enabled = false
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache()

        publisher(library).publishCompleted()

        assertFalse(libraryRoot.exists())
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `a cache finished while the drive is away goes into the library on the drive once it is back`() = runTest {
        locations.selected = "usb"
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache()

        publisher(library).publishCompleted()

        assertFalse(libraryRoot.exists(), "it does not go into the library on the internal storage")
        assertTrue(deleted.isEmpty())

        val usbRoot = File(dir, "usb").apply { mkdirs() }
        locations.connect("usb", usbRoot.toKtPath().inSystem)
        locations.forNewCache = "usb"
        val result = publisher(library).publishCompleted()

        assertEquals(1, result.published)
        assertEquals(1, deleted.size)
        assertTrue(File(usbRoot, MediaLibraryAccess.LIBRARY_DIR_NAME).walk().any { it.extension == "mkv" })
        assertFalse(libraryRoot.exists())
    }

    @Test
    fun `low space stops publishing on that drive`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache()
        free = DownloadSpaceGuard.LOW_SPACE_BYTES

        val result = publisher(library).publishCompleted()

        assertEquals(1, result.skipped)
        assertTrue(deleted.isEmpty())
    }

    @Test
    fun `a failed delete is retried without copying again`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        val cache = completedCache()
        var failDelete = true
        downloads.onDelete = {
            if (failDelete) error("busy")
            deleted += it
        }
        val publisher = publisher(library)

        assertEquals(1, publisher.publishCompleted().failed)
        assertEquals(listOf<MediaCache>(cache), downloads.listFlow.value, "the original stays when it cannot be deleted")

        failDelete = false
        assertEquals(1, publisher.publishCompleted().published)
        assertEquals(listOf<MediaCache>(cache), deleted)
        assertEquals(1, File(libraryRoot, "番 [bgm-1]").listFiles()!!.count { it.name.endsWith(".mkv") }, "no second copy")
    }

    @Test
    fun `a cache deleted while it is copied is not taken into the library`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        val cache = completedCache()
        beforeCopy = { userDeletes(cache) }

        val result = publisher(library).publishCompleted()

        assertEquals(MediaLibraryPublisher.Result(0, 0, 0), result)
        assertTrue(library.listFlow.first().isEmpty(), "the deleted episode is back: ${library.listFlow.first()}")
        assertFalse(File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11].mkv").exists(), "the copy is left in the library")
        assertTrue(datastore.data.first().isEmpty())
        assertEquals(listOf<MediaCache>(cache), deleted, "the original is deleted once, by the user")
    }

    @Test
    fun `a cache deleted right after the library takes it is dropped from the library`() = runTest {
        val library = createLibrary()
        library.restorePersistedCaches()
        val cache = completedCache()
        var checks = 0
        onPlayingCheck = { if (++checks == 2) userDeletes(cache) }

        publisher(library).publishCompleted()

        assertEquals(2, checks)
        assertTrue(library.listFlow.first().isEmpty(), "the deleted episode is back: ${library.listFlow.first()}")
        assertFalse(File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11].mkv").exists(), "the copy is left in the library")
        assertTrue(datastore.data.first().isEmpty())
        assertEquals(listOf<MediaCache>(cache), deleted, "the original is deleted once, by the user")
    }

    @Test
    fun `another release of the same episode gets a numbered name`() = runTest {
        File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11].mkv").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(8))
        }
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache()

        publisher(library).publishCompleted()

        assertTrue(File(libraryRoot, "番 [bgm-1]/番 - 01 [bgmep-11] (2).mkv").exists())
        assertEquals(2, library.listFlow.first().size)
    }

    // 外部审查 #51: 同一集已有 MP4 与它的外挂字幕, 再搬进一份 MKV: 视频、字幕、说明文件整套用一个没人占着的基名, 原来那份的字幕不被覆盖
    @Test
    fun `a release in another container takes a base name no file of the episode uses`() = runTest {
        val episodeDir = File(libraryRoot, "番 [bgm-1]").apply { mkdirs() }
        File(episodeDir, "番 - 01 [bgmep-11].mp4").writeBytes(ByteArray(8))
        val otherSubtitle = File(episodeDir, "番 - 01 [bgmep-11].chs.ass").apply { writeText("sub-other") }
        val library = createLibrary()
        library.restorePersistedCaches()
        completedCache(subtitles = listOf(subtitleFile("0.ass")))

        publisher(library).publishCompleted()

        assertTrue(File(episodeDir, "番 - 01 [bgmep-11] (2).mkv").exists())
        assertTrue(File(episodeDir, "番 - 01 [bgmep-11] (2).chs.ass").exists())
        assertEquals("sub-other", otherSubtitle.readText(), "the other release keeps its own subtitle")
    }

    // 外部审查 #51: 以前留下的同基名、扩展名不同的两个视频分不出字幕是谁的: 删一个时字幕留着; 对照: 只有它自己时连字幕一起删
    @Test
    fun `deleting a video keeps the subtitles another video of the same base name still uses`() {
        val episodeDir = File(libraryRoot, "番 [bgm-1]").apply { mkdirs() }
        val mp4 = File(episodeDir, "番 - 01 [bgmep-11].mp4").apply { writeBytes(ByteArray(8)) }
        val mkv = File(episodeDir, "番 - 01 [bgmep-11].mkv").apply { writeBytes(ByteArray(8)) }
        val shared = File(episodeDir, "番 - 01 [bgmep-11].chs.ass").apply { writeText("sub") }
        deleteLibraryFile(mkv.toKtPath().inSystem)
        assertFalse(mkv.exists())
        assertTrue(mp4.exists())
        assertTrue(shared.exists(), "the mp4 still uses it")
        // 对照
        val alone = File(episodeDir, "番 - 02 [bgmep-12].mkv").apply { writeBytes(ByteArray(8)) }
        val own = File(episodeDir, "番 - 02 [bgmep-12].chs.ass").apply { writeText("sub") }
        deleteLibraryFile(alone.toKtPath().inSystem)
        assertFalse(own.exists())
    }

    @Test
    fun `an unfinished copy left by a crash is cleaned up`() = runTest {
        val leftover = File(libraryRoot, "番 [bgm-1]/.番 - 01 [bgmep-11].mkv.izuko-moving").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(8))
        }
        val library = createLibrary()
        library.restorePersistedCaches()

        publisher(library).publishCompleted()

        assertFalse(leftover.exists())
    }

    @Test
    fun `subtitle tags use the language and number repeats`() {
        val subtitles = listOf(
            Subtitle(uri = "file:///a.ass", language = "chs"),
            Subtitle(uri = "file:///b.ass", language = "chs"),
            Subtitle(uri = "file:///c.ass", language = "简体中文"),
            Subtitle(uri = "file:///d.ass"),
        )
        assertEquals(listOf("chs-1", "chs-2", "3", "4"), subtitles.indices.map { MediaLibraryPublisher.subtitleTag(subtitles, it) })
    }

    private fun metadata(subjectId: String, episodeId: String) = MediaCacheMetadata(
        subjectId = subjectId,
        episodeId = episodeId,
        subjectNameCN = "番",
        subjectNames = listOf("番"),
        episodeSort = EpisodeSort("1"),
        episodeName = "",
    )

    private fun originMedia(mediaId: String) = DefaultMedia(
        mediaId = mediaId,
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/1",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:1"),
        originalTitle = "[字幕组] 番 01",
        publishedTime = 0,
        properties = MediaProperties(
            subjectName = "番",
            episodeName = null,
            subtitleLanguageIds = listOf("CHS"),
            resolution = "1080P",
            alliance = "字幕组",
            size = 128.bytes,
            subtitleKind = null,
        ),
        episodeRange = EpisodeRange.single(EpisodeSort("1")),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )
}
