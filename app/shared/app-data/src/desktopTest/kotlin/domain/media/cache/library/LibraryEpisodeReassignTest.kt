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
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.domain.media.cache.LocalFileMediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocation
import me.him188.ani.app.domain.media.cache.location.TestMediaCacheLocations
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.download.DisplacedCopy
import me.him188.ani.app.domain.media.download.EpisodeFileChain
import me.him188.ani.app.domain.media.download.EpisodeFileChainOutcome
import me.him188.ani.app.domain.media.download.HandoverStart
import me.him188.ani.app.domain.media.download.handoverChoices
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.changeEpisodeFiles
import me.him188.ani.app.domain.media.download.displacedCopyOf
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.MediaProperties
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
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** 验收 O10b: 片库里的那几份认集 (改名、改说明文件、字幕跟着走, 链里要的名字被占着先藏起来再放到位, 撞到别的文件加序号) */
class LibraryEpisodeReassignTest {
    @TempDir
    lateinit var dir: File

    private val internalRoot: File get() = File(dir, "internal").apply { mkdirs() }
    private val locations by lazy { TestMediaCacheLocations(internalRoot.toKtPath().inSystem) }
    private val datastore = MemoryDataStore(emptyList<MediaCacheSave>())
    private val storages = mutableListOf<LibraryMediaCacheStorage>()

    private object Access : MediaLibraryAccess {
        override val isSupported: Boolean get() = true
        override fun isGranted(): Boolean = true
        override fun volumeRootOf(location: MediaCacheLocation): SystemPath = location.root
    }

    private fun runTest(testBody: suspend TestScope.() -> Unit) = runCoroutineTest(timeout = 30.seconds) {
        try {
            testBody()
        } finally {
            storages.forEach { it.close() }
            storages.clear()
        }
    }

    private fun TestScope.createStorage(): LibraryMediaCacheStorage = createLibraryMediaCacheStorage(
        mediaSourceId = MediaDownloadManager.LOCAL_FS_MEDIA_SOURCE_ID,
        datastore = datastore,
        indexFile = File(dir, "index.json").toKtPath().inSystem,
        locations = locations,
        access = Access,
        enabled = { true },
        parentCoroutineContext = backgroundScope.coroutineContext,
    ).also { storages += it }

    private val subjectDir: File get() = File(internalRoot, "Izuko/番 [bgm-1]")

    /** 片库里第 [episodeId] 集 ([sort]) 这条资源 [mediaId] 的一份 (扩展名 [extension]), 内容是 [content] 个字节的 [content] */
    private fun putCopy(
        episodeId: Int,
        sort: Int,
        content: Int,
        mediaId: String = "dmhy.1",
        suffix: String = "",
        pathInTorrent: String? = null,
        extension: String = "mkv",
    ): File {
        val video = File(subjectDir, "番 - 0$sort [bgmep-$episodeId]$suffix.$extension").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(content) { content.toByte() })
        }
        writeLibrarySidecar(video.toKtPath().inSystem, MediaCacheSave(originMedia(mediaId), metadataOf(episodeId, sort), LibraryEngineKey), pathInTorrent)
        return video
    }

    /** 建立时刻照集编号定 (第 11 集 11000), 认集换名字后照旧 */
    private fun metadataOf(episodeId: Int, sort: Int) = MediaCacheMetadata(
        subjectId = "1", episodeId = episodeId.toString(), subjectNameCN = "番", subjectNames = listOf("番"),
        episodeSort = EpisodeSort(sort), episodeName = "", creationTime = episodeId * 1000L,
    )

    private fun key(episodeId: Int) = MediaCacheKey("dmhy.1", "1", episodeId.toString())

    private fun episode(episodeId: Int, sort: Int) = EpisodeInfo(episodeId, EpisodeType.MainStory, name = "", sort = EpisodeSort(sort), ep = EpisodeSort(sort))

    private fun file(name: String) = File(subjectDir, name)

    private fun hiddenFiles() = subjectDir.listFiles().orEmpty().filter { it.name.startsWith(".") }

    @Test
    fun `a copy handed over to another episode is renamed with its sidecar and subtitles`() = runTest {
        putCopy(11, 1, content = 5)
        File(subjectDir, "番 - 01 [bgmep-11].chs.ass").writeText("subtitle")
        val storage = createStorage()
        storage.restorePersistedCaches()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        assertEquals(DisplacedCopy.InLibrary(null), manager.displacedCopyOf(key(11), "x.mkv"))

        val result = manager.changeEpisodeFiles(EpisodeFileChain(key(11), "x.mkv", listOf(episode(12, 2)), deleteLast = false))
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(listOf(key(12)), result.assigned)
        val moved = file("番 - 02 [bgmep-12].mkv")
        assertContentEquals(ByteArray(5) { 5 }, moved.readBytes())
        assertEquals("subtitle", file("番 - 02 [bgmep-12].chs.ass").readText())
        assertFalse(file("番 - 01 [bgmep-11].mkv").exists())
        assertFalse(file("番 - 01 [bgmep-11].chs.ass").exists())
        assertFalse(File(subjectDir, "番 - 01 [bgmep-11].mkv" + MediaLibraryLayout.SIDECAR_SUFFIX).exists())
        assertEquals("12", readLibrarySidecar(moved.toKtPath().inSystem)?.metadata?.episodeId)
        assertEquals("dmhy.1", readLibrarySidecar(moved.toKtPath().inSystem)?.origin?.mediaId)
        assertEquals(emptyList(), hiddenFiles())
        val cache = assertIs<LocalFileMediaCache>(storage.listFlow.first().single())
        assertEquals(key(12), cache.mediaCacheKey, "一开始那一集本机没有了, 照新文件另下")
    }

    // 验收 O10b 规则 4: 第 12 集要的名字正被第 12 集原来那份占着 (它接着认给第 13 集); 第 13 集的名字被别的资源占着, 加序号
    @Test
    fun `a chain of renames frees the names it needs and numbers a name another resource holds`() = runTest {
        putCopy(11, 1, content = 5)
        putCopy(12, 2, content = 6)
        val otherResource = putCopy(13, 3, content = 7, mediaId = "dmhy.7")
        val storage = createStorage()
        storage.restorePersistedCaches()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        val chain = EpisodeFileChain(key(11), "x.mkv", listOf(episode(12, 2), episode(13, 3)), deleteLast = false)
        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(chain).outcome)
        assertContentEquals(ByteArray(5) { 5 }, file("番 - 02 [bgmep-12].mkv").readBytes())
        assertContentEquals(ByteArray(6) { 6 }, file("番 - 03 [bgmep-13] (2).mkv").readBytes())
        assertContentEquals(ByteArray(7) { 7 }, otherResource.readBytes(), "别的资源那份不动")
        assertEquals("dmhy.7", readLibrarySidecar(otherResource.toKtPath().inSystem)?.origin?.mediaId)
        assertFalse(file("番 - 01 [bgmep-11].mkv").exists())
        assertEquals(emptyList(), hiddenFiles())
        val caches = storage.listFlow.first()
        assertEquals(setOf(key(12), key(13), MediaCacheKey("dmhy.7", "1", "13")), caches.mapTo(HashSet()) { it.mediaCacheKey })
    }

    @Test
    fun `the last copy handed over to no episode is deleted`() = runTest {
        putCopy(11, 1, content = 5)
        val replaced = putCopy(12, 2, content = 6)
        val storage = createStorage()
        storage.restorePersistedCaches()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        assertEquals(EpisodeFileChainOutcome.DONE, manager.changeEpisodeFiles(EpisodeFileChain(key(11), "x.mkv", listOf(episode(12, 2)), deleteLast = true)).outcome)
        assertContentEquals(ByteArray(5) { 5 }, replaced.readBytes(), "第 12 集现在是认给它的那份")
        assertEquals(listOf("番 - 02 [bgmep-12].mkv", "番 - 02 [bgmep-12].mkv" + MediaLibraryLayout.SIDECAR_SUFFIX), subjectDir.list().orEmpty().sorted())
        assertEquals(listOf(key(12)), storage.listFlow.first().map { it.mediaCacheKey })
    }

    // 验收 O10b 规则 3: 片库先改了名, 种子目录那步没办成时改回去 (连说明文件、字幕), 要删的也放回来
    @Test
    fun `reassigned library files are put back when the rest of the chain fails`() = runTest {
        val first = putCopy(11, 1, content = 5)
        val second = putCopy(12, 2, content = 6)
        File(subjectDir, "番 - 01 [bgmep-11].chs.ass").writeText("subtitle")
        val storage = createStorage()
        storage.restorePersistedCaches()

        val changes = listOf(LibraryCopyChange("dmhy.1", metadataOf(11, 1), metadataOf(12, 2)), LibraryCopyChange("dmhy.1", metadataOf(12, 2), null))
        val done = assertIs<LibraryReassignResult.Done>(storage.reassignCopies(changes))
        assertContentEquals(ByteArray(5) { 5 }, second.readBytes(), "改好了: 第 12 集的名字是第 11 集那份")
        done.reassignment.undo()

        assertContentEquals(ByteArray(5) { 5 }, first.readBytes())
        assertContentEquals(ByteArray(6) { 6 }, second.readBytes())
        assertEquals("subtitle", file("番 - 01 [bgmep-11].chs.ass").readText())
        assertEquals("11", readLibrarySidecar(first.toKtPath().inSystem)?.metadata?.episodeId)
        assertEquals("12", readLibrarySidecar(second.toKtPath().inSystem)?.metadata?.episodeId)
        assertEquals(emptyList(), hiddenFiles())
        assertEquals(setOf(key(11), key(12)), storage.listFlow.first().mapTo(HashSet()) { it.mediaCacheKey })
    }

    // 验收 O10b: 第 11 集挑了 B, 片库里第 12 集那份搬进来时记下的路径就是 B: 认回给第 11 集, 两集互换, 不下载、不删;
    // 同一个文件只是换了名字, 建立时刻与记下的路径都照它原来的
    @Test
    fun `a library copy recorded as the chosen file goes back to the first episode and the two swap`() = runTest {
        putCopy(11, 1, content = 5)
        putCopy(12, 2, content = 6, pathInTorrent = "Show/B.mkv")
        File(subjectDir, "番 - 01 [bgmep-11].chs.ass").writeText("subtitle")
        val storage = createStorage()
        storage.restorePersistedCaches()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val start = HandoverStart(episode(11, 1), "Show/B.mkv")
        val episodes = listOf(episode(11, 1), episode(12, 2), episode(13, 3))

        val first = assertIs<DisplacedCopy.InLibrary>(manager.displacedCopyOf(key(11), "Show/B.mkv", claimed = setOf("Show/B.mkv")))
        val firstChoices = manager.handoverChoices("dmhy.1", 1, first, episodes, chain = setOf(11), listing = null, claimed = setOf("Show/B.mkv"), start = start)
        assertTrue(firstChoices.none { it.backToStart }, "问的是第 11 集自己那份")
        assertTrue(firstChoices.single { it.episode.episodeId == 12 }.asksNext)

        val second = assertIs<DisplacedCopy.InLibrary>(manager.displacedCopyOf(key(12), null, claimed = setOf("Show/B.mkv")))
        assertEquals("Show/B.mkv", second.path)
        val secondChoices = manager.handoverChoices("dmhy.1", 1, second, episodes, chain = setOf(11, 12), listing = null, claimed = setOf("Show/B.mkv"), start = start)
        assertEquals(11, secondChoices.first().episode.episodeId)
        assertTrue(secondChoices.first().backToStart)

        val result = manager.changeEpisodeFiles(EpisodeFileChain(key(11), "Show/B.mkv", listOf(episode(12, 2)), deleteLast = false, lastToStart = true))
        assertEquals(EpisodeFileChainOutcome.DONE, result.outcome)
        assertEquals(listOf(key(12), key(11)), result.assigned)
        assertContentEquals(ByteArray(6) { 6 }, file("番 - 01 [bgmep-11].mkv").readBytes(), "第 11 集现在是 B")
        assertContentEquals(ByteArray(5) { 5 }, file("番 - 02 [bgmep-12].mkv").readBytes())
        assertEquals("subtitle", file("番 - 02 [bgmep-12].chs.ass").readText(), "字幕跟着它的视频走")
        assertEquals("11", readLibrarySidecar(file("番 - 01 [bgmep-11].mkv").toKtPath().inSystem)?.metadata?.episodeId)
        assertEquals("12", readLibrarySidecar(file("番 - 02 [bgmep-12].mkv").toKtPath().inSystem)?.metadata?.episodeId)
        assertEquals(5, subjectDir.list().orEmpty().size, "两个视频、两个说明文件、一个字幕, 什么都没删")
        assertEquals(setOf(key(11), key(12)), storage.listFlow.first().mapTo(HashSet()) { it.mediaCacheKey })

        assertEquals(12000L, readLibrarySidecar(file("番 - 01 [bgmep-11].mkv").toKtPath().inSystem)?.metadata?.creationTime, "第 11 集现在那份原来是第 12 集的")
        assertEquals(11000L, readLibrarySidecar(file("番 - 02 [bgmep-12].mkv").toKtPath().inSystem)?.metadata?.creationTime)
        assertEquals("Show/B.mkv", readLibrarySidecarFile(file("番 - 01 [bgmep-11].mkv").toKtPath().inSystem)?.pathInTorrent, "还是原来那个文件")
        assertEquals("Show/B.mkv", manager.libraryPathInTorrentOf("dmhy.1", "11"))
        assertEquals(null, readLibrarySidecarFile(file("番 - 02 [bgmep-12].mkv").toKtPath().inSystem)?.pathInTorrent, "原来没记的照旧没记")
    }

    // 一份视频连字幕、说明文件占一个基名: 第 12 集那个基名被别的资源的 MP4 与它的字幕占着, 认过去的 MKV 另起 (2), 别的资源的字幕不动
    @Test
    fun `a copy reassigned to an episode whose base name a video in another container holds takes a free base name`() = runTest {
        putCopy(11, 1, content = 5)
        File(subjectDir, "番 - 01 [bgmep-11].chs.ass").writeText("subtitle")
        val other = putCopy(12, 2, content = 7, mediaId = "dmhy.7", extension = "mp4")
        File(subjectDir, "番 - 02 [bgmep-12].chs.ass").writeText("sub-other")
        val storage = createStorage()
        storage.restorePersistedCaches()

        val changes = listOf(LibraryCopyChange("dmhy.1", metadataOf(11, 1), metadataOf(12, 2)))
        assertIs<LibraryReassignResult.Done>(storage.reassignCopies(changes)).reassignment.commit()
        assertContentEquals(ByteArray(5) { 5 }, file("番 - 02 [bgmep-12] (2).mkv").readBytes())
        assertEquals("subtitle", file("番 - 02 [bgmep-12] (2).chs.ass").readText())
        assertEquals("sub-other", file("番 - 02 [bgmep-12].chs.ass").readText(), "别的资源那份的字幕不动")
        assertContentEquals(ByteArray(7) { 7 }, other.readBytes())
        assertFalse(file("番 - 01 [bgmep-11].chs.ass").exists(), "只有它用的字幕跟着走")
        assertEquals(emptyList(), hiddenFiles())
    }

    // 以前留下的同基名两个视频 (MKV 与 MP4) 分不出字幕是谁的: 认走一份时复制一份字幕带走、原处的留着; 没办成时复制的删掉
    @Test
    fun `subtitles another video of the same base name uses are copied along and stay in place`() = runTest {
        putCopy(11, 1, content = 5)
        val other = putCopy(11, 1, content = 7, mediaId = "dmhy.7", extension = "mp4")
        File(subjectDir, "番 - 01 [bgmep-11].chs.ass").writeText("shared")
        val storage = createStorage()
        storage.restorePersistedCaches()
        val changes = listOf(LibraryCopyChange("dmhy.1", metadataOf(11, 1), metadataOf(12, 2)))

        val undone = assertIs<LibraryReassignResult.Done>(storage.reassignCopies(changes))
        assertEquals("shared", file("番 - 02 [bgmep-12].chs.ass").readText())
        assertEquals("shared", file("番 - 01 [bgmep-11].chs.ass").readText(), "另一个视频还用着")
        undone.reassignment.undo()
        assertFalse(file("番 - 02 [bgmep-12].chs.ass").exists(), "没办成: 复制的那份删掉")
        assertEquals("shared", file("番 - 01 [bgmep-11].chs.ass").readText())
        assertContentEquals(ByteArray(5) { 5 }, file("番 - 01 [bgmep-11].mkv").readBytes())

        assertIs<LibraryReassignResult.Done>(storage.reassignCopies(changes)).reassignment.commit()
        assertContentEquals(ByteArray(5) { 5 }, file("番 - 02 [bgmep-12].mkv").readBytes())
        assertEquals("shared", file("番 - 02 [bgmep-12].chs.ass").readText())
        assertEquals("shared", file("番 - 01 [bgmep-11].chs.ass").readText())
        assertContentEquals(ByteArray(7) { 7 }, other.readBytes())
        assertEquals(emptyList(), hiddenFiles())
    }

    @Test
    fun `deleting a copy keeps subtitles another video of the same base name uses`() = runTest {
        putCopy(11, 1, content = 5)
        val other = putCopy(11, 1, content = 7, mediaId = "dmhy.7", extension = "mp4")
        File(subjectDir, "番 - 01 [bgmep-11].chs.ass").writeText("shared")
        val storage = createStorage()
        storage.restorePersistedCaches()

        val changes = listOf(LibraryCopyChange("dmhy.1", metadataOf(11, 1), null))
        assertIs<LibraryReassignResult.Done>(storage.reassignCopies(changes)).reassignment.commit()
        assertFalse(file("番 - 01 [bgmep-11].mkv").exists())
        assertEquals("shared", file("番 - 01 [bgmep-11].chs.ass").readText())
        assertContentEquals(ByteArray(7) { 7 }, other.readBytes())
        assertEquals(emptyList(), hiddenFiles())
    }

    // 片库里没记种子路径的那一份 (原有的、外面放进去的) 认不出是哪个文件: 不出认回给起点那一项, 照它交的命令什么都不动
    @Test
    fun `a library copy without a recorded path cannot go back to the first episode`() = runTest {
        val start = putCopy(11, 1, content = 5)
        val second = putCopy(12, 2, content = 6)
        val storage = createStorage()
        storage.restorePersistedCaches()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        val displaced = assertIs<DisplacedCopy.InLibrary>(manager.displacedCopyOf(key(12), null))
        assertEquals(null, displaced.path)

        val choices = manager.handoverChoices(
            "dmhy.1", 1, displaced, listOf(episode(11, 1), episode(12, 2), episode(13, 3)), chain = setOf(11, 12), listing = null,
            claimed = setOf("Show/B.mkv"), start = HandoverStart(episode(11, 1), "Show/B.mkv"),
        )
        assertTrue(choices.none { it.backToStart })
        assertEquals(listOf(13), choices.map { it.episode.episodeId })

        val chain = EpisodeFileChain(key(11), "Show/B.mkv", listOf(episode(12, 2)), deleteLast = false, lastToStart = true)
        assertEquals(EpisodeFileChainOutcome.STALE, manager.changeEpisodeFiles(chain).outcome)
        assertContentEquals(ByteArray(5) { 5 }, start.readBytes())
        assertContentEquals(ByteArray(6) { 6 }, second.readBytes())
    }

    // 不认就删片库那份: 一份下载没了, 交给调用方照「删除并下载」删 (订阅那头记账), 这里什么都不动
    @Test
    fun `a library copy belonging to no episode is left to the caller to delete`() = runTest {
        val video = putCopy(11, 1, content = 5)
        val storage = createStorage()
        storage.restorePersistedCaches()
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)

        assertEquals(EpisodeFileChainOutcome.NEEDS_DELETE, manager.changeEpisodeFiles(EpisodeFileChain(key(11), "x.mkv", emptyList(), deleteLast = true)).outcome)
        assertTrue(video.exists())
        assertEquals(listOf(key(11)), storage.listFlow.first().map { it.mediaCacheKey })
    }

    private fun originMedia(mediaId: String) = DefaultMedia(
        mediaId = mediaId,
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/$mediaId",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$mediaId"),
        originalTitle = "[字幕组] 番 01-12",
        publishedTime = 0,
        properties = MediaProperties(
            subjectName = "番",
            episodeName = null,
            subtitleLanguageIds = listOf("CHS"),
            resolution = "1080P",
            alliance = "字幕组",
            size = 64.bytes,
            subtitleKind = null,
        ),
        episodeRange = EpisodeRange.range(EpisodeSort(1), EpisodeSort(12)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )
}
