/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.TestSubjectCollections
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.selection.TitleEpisodes
import me.him188.ani.app.torrent.api.TorrentHandleState
import me.him188.ani.app.torrent.api.TorrentSession
import me.him188.ani.app.torrent.api.files.TorrentFileEntry
import me.him188.ani.app.torrent.api.peer.PeerInfo
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 验收 A172: 长按一条 BT 资源取它种子里的文件 ([TorrentFileListing]), 只取种子信息不下载; 会话怎么收 ([withTorrentInfoSession]) */
class TorrentFileListingTest {
    private fun media(id: String = "dmhy.1", kind: MediaSourceKind = MediaSourceKind.BitTorrent, range: EpisodeRange? = null): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$id"),
        originalTitle = "[Group] Show [01-12]",
        publishedTime = 0,
        properties = createTestMediaProperties(),
        episodeRange = range,
        location = MediaSourceLocation.Online,
        kind = kind,
    )

    /** 第 [first]..[last] 集 (系列集号), 本季从 1 编起; 分集名「Episode name N」(N 为本季集号) */
    private fun subject(first: Int, last: Int): SubjectCollectionInfo = TestSubjectCollections.first().copy(
        episodes = (first..last).map { sort ->
            val ep = sort - first + 1
            EpisodeCollectionInfo(EpisodeInfo(1000 + sort, EpisodeType.MainStory, name = "Episode name $ep", sort = EpisodeSort(sort), ep = EpisodeSort(ep)), UnifiedCollectionType.WISH)
        },
    )

    /** [recorded] 本机那一份记下的种子里的文件 (BT 缓存的记录、搬进片库时记的; 按资源与集); [arrival] 给了时取种子信息等它 */
    private class FakeSource(
        var files: Map<String, List<ListedTorrentFile>?> = emptyMap(),
        var recorded: Map<Pair<String, String>, String> = emptyMap(),
        val arrival: CompletableDeferred<Unit>? = null,
    ) : TorrentFileSource {
        var fetches = 0
        var cancelled = 0
        override suspend fun files(media: Media, timeout: Duration): List<ListedTorrentFile>? {
            fetches++
            try {
                arrival?.await()
            } catch (e: CancellationException) {
                cancelled++
                throw e
            }
            return files[media.mediaId]
        }

        override suspend fun copyFileOf(media: Media, episodeId: String): String? = recorded[media.mediaId to episodeId]
    }

    private fun TestScope.listing(source: FakeSource) = TorrentFileListing(backgroundScope) { source }

    private val pack = listOf(
        ListedTorrentFile("Show/Show - 01.mkv", 100),
        ListedTorrentFile("Show/Show - 02.mkv", 100),
        ListedTorrentFile("Show/Show - 02.ass", 1),
        ListedTorrentFile("Show/menu.mkv", 10),
    )

    @Test
    fun `a long press lists the videos and marks the file a cache would take and the files matching the episode`() = runTest {
        val listing = listing(FakeSource(mapOf("dmhy.1" to pack)))
        val states = listing.files(media(), subject(1, 12), 1002).toList()
        assertEquals(TorrentFilesState.Fetching, states.first())
        val listed = assertIs<TorrentFilesState.Listed>(states.last())
        assertEquals(listOf("Show/Show - 01.mkv", "Show/Show - 02.mkv", "Show/menu.mkv"), listed.files.map { it.path }, "只列视频")
        assertEquals("Show/Show - 02.mkv", listed.defaultPath)
        assertNull(listed.cachedPath)
        assertEquals(listOf(false, true, false), listed.files.map { it.matches })
        assertIs<TitleEpisodes.Single>(listed.files[1].episodes).let { assertEquals(EpisodeSort(2), it.number) }
    }

    @Test
    fun `files of several seasons with the episode number are each marked as matching`() = runTest {
        val files = listOf(ListedTorrentFile("Show.S01E02.mkv", 200), ListedTorrentFile("Show.S02E02.mkv", 100))
        val listing = listing(FakeSource(mapOf("dmhy.1" to files)))
        // 第二季第 2 集 (系列第 14 集)
        val listed = assertIs<TorrentFilesState.Listed>(listing.files(media(), subject(13, 24), 1014).toList().last())
        assertEquals(listOf(true, true), listed.files.map { it.matches })
        assertEquals("Show.S01E02.mkv", listed.defaultPath, "平常的挑法取的那个")
    }

    @Test
    fun `the file the cache of this episode took is the default`() = runTest {
        val source = FakeSource(mapOf("dmhy.1" to pack), recorded = mapOf(("dmhy.1" to "1002") to "Show/Show - 01.mkv"))
        val listed = assertIs<TorrentFilesState.Listed>(listing(source).files(media(), subject(1, 12), 1002).toList().last())
        assertEquals("Show/Show - 01.mkv", listed.defaultPath)
        assertEquals("Show/Show - 01.mkv", listed.cachedPath)
    }

    @Test
    fun `none matching the episode leaves the first video as the default`() = runTest {
        val files = listOf(ListedTorrentFile("Show - 05.mkv", 100), ListedTorrentFile("Show - 06.mkv", 100))
        val listed = assertIs<TorrentFilesState.Listed>(listing(FakeSource(mapOf("dmhy.1" to files))).files(media(), subject(1, 12), 1002).toList().last())
        assertTrue(listed.files.none { it.matches })
        assertEquals("Show - 05.mkv", listed.defaultPath)
    }

    // 验收 A208: 标题没写集数的包里只有一个视频 (演唱会), 没有哪个是这一集的, 也不标「默认下载」
    @Test
    fun `a whole season pack with fewer videos than episodes has no default file`() = runTest {
        val files = listOf(ListedTorrentFile("Show Band LIVE [1080p ASSx2].mkv", 100))
        val twelve = subject(1, 12).let { it.copy(subjectInfo = it.subjectInfo.copy(totalEpisodes = 12)) }
        val media = media(range = EpisodeRange.unknownSeason())
        val listed = assertIs<TorrentFilesState.Listed>(listing(FakeSource(mapOf("dmhy.1" to files))).files(media, twelve, 1002).toList().last())
        assertEquals(listOf(false), listed.files.map { it.matches })
        assertNull(listed.defaultPath)
    }

    @Test
    fun `a listing is fetched once and is known afterwards without fetching`() = runTest {
        val source = FakeSource(mapOf("dmhy.1" to pack))
        val listing = listing(source)
        assertNull(listing.known(media(), subject(1, 12), 1002), "没取到过")
        assertEquals(0, source.fetches)
        listing.files(media(), subject(1, 12), 1002).toList()
        val again = listing.files(media(), subject(1, 12), 1001).toList()
        assertEquals(1, again.size, "取到过的不再写正在获取")
        assertEquals("Show/Show - 01.mkv", assertIs<TorrentFilesState.Listed>(again.single()).defaultPath)
        assertEquals("Show/Show - 02.mkv", listing.known(media(), subject(1, 12), 1002)?.defaultPath)
        assertEquals(1, source.fetches)
    }

    @Test
    fun `a torrent whose info cannot be fetched ends and is fetched again on the next long press`() = runTest {
        val source = FakeSource(mapOf("dmhy.1" to null))
        val listing = listing(source)
        assertEquals(listOf(TorrentFilesState.Fetching, TorrentFilesState.Unavailable), listing.files(media(), subject(1, 12), 1002).toList())
        assertNull(listing.known(media(), subject(1, 12), 1002))
        advanceTimeBy(TorrentFileListing.LINGER + 1.seconds)
        listing.files(media(), subject(1, 12), 1002).toList()
        assertEquals(2, source.fetches)
    }

    @Test
    fun `the same resource asked for twenty times while it is being fetched opens one session`() = runTest {
        val source = FakeSource(mapOf("dmhy.1" to pack), arrival = CompletableDeferred())
        val listing = listing(source)
        // 界面每次重组都换一个来收的 (先走一个再来一个), 再加几个同时等的
        repeat(15) {
            val job = launch { listing.files(media(), subject(1, 12), 1002).toList() }
            runCurrent()
            job.cancel()
        }
        val waiting = List(5) { async { listing.files(media(), subject(1, 12), 1002).toList() } }
        runCurrent()
        assertEquals(1, source.fetches, "同一条正在取, 后来的等那一次")
        assertEquals(0, source.cancelled)
        source.arrival!!.complete(Unit)
        waiting.forEach { assertIs<TorrentFilesState.Listed>(it.await().last()) }
        assertEquals(1, source.fetches)
    }

    @Test
    fun `a fetch nobody waits for any more stops a little later and is not reused`() = runTest {
        val source = FakeSource(mapOf("dmhy.1" to pack), arrival = CompletableDeferred())
        val listing = listing(source)
        val job = launch { listing.files(media(), subject(1, 12), 1002).toList() }
        runCurrent()
        job.cancel()
        advanceTimeBy(TorrentFileListing.LINGER - 1.seconds)
        assertEquals(0, source.cancelled, "刚走, 还留着")
        advanceTimeBy(2.seconds)
        assertEquals(1, source.cancelled, "等的都走了, 停下 (会话照 withTorrentInfoSession 收掉)")
        backgroundScope.launch { listing.files(media(), subject(1, 12), 1002).toList() }
        runCurrent()
        assertEquals(2, source.fetches, "停下以后再要就再取")
    }

    // 片库里没记种子路径的那一份 (原有的、外面放进去的) 认不出是哪个文件: 不标当前下载, 照平常的挑法
    @Test
    fun `a copy without a recorded path marks no current file`() = runTest {
        val files = listOf(ListedTorrentFile("Show - 01.mkv", 100), ListedTorrentFile("Show - 02.mkv", 100))
        val listed = assertIs<TorrentFilesState.Listed>(listing(FakeSource(mapOf("dmhy.1" to files))).files(media(), subject(1, 12), 1002).toList().last())
        assertNull(listed.cachedPath)
        assertEquals("Show - 02.mkv", listed.defaultPath)
    }

    @Test
    fun `a resource that is not BitTorrent is unavailable without fetching`() = runTest {
        val source = FakeSource(mapOf("web.1" to pack))
        val listing = listing(source)
        assertEquals(listOf(TorrentFilesState.Unavailable), listing.files(media("web.1", MediaSourceKind.WEB), subject(1, 12), 1002).toList())
        assertEquals(0, source.fetches)
    }

    // region withTorrentInfoSession

    /** 种子信息 [info] 来了才给文件列表; 关掉时让等的那一下跟着结束 (同 BT 服务那边); [inUse] 有缓存开着文件 */
    private class FakeSession(val info: CompletableDeferred<List<ListedTorrentFile>> = CompletableDeferred(), var inUse: Boolean = false) : TorrentSession {
        var closed = false
        override val sessionStats: Flow<TorrentSession.Stats?> = emptyFlow()
        override suspend fun getName(): String = "Show"
        override suspend fun getFiles(): List<TorrentFileEntry> = error("read through the listing")
        override fun getPeers(): List<PeerInfo> = emptyList()
        override fun getState(): TorrentHandleState? = null
        override suspend fun close() {
            closed = true
            info.cancel()
        }

        override suspend fun closeIfNotInUse() {
            if (!inUse) close()
        }
    }

    private suspend fun TestScope.list(session: FakeSession, waiters: TorrentSessionWaiters = TorrentSessionWaiters()) =
        withTorrentInfoSession("key", waiters, 2.minutes, coroutineContext[ContinuationInterceptor]!!, open = { session }, use = { (it as FakeSession).info.await() })

    @Test
    fun `the torrent info arriving gives the files and closes the session nobody else uses`() = runTest {
        val session = FakeSession()
        session.info.complete(pack)
        assertEquals(pack, list(session))
        assertTrue(session.closed)
    }

    @Test
    fun `closing the dialog while the torrent info is coming closes the session it opened`() = runTest {
        val session = FakeSession()
        val job = launch { list(session) }
        advanceTimeBy(10.seconds)
        assertFalse(session.closed)
        job.cancel()
        runCurrent()
        assertTrue(session.closed, "关弹窗当场收会话, 不等种子信息")
    }

    @Test
    fun `a torrent whose info never comes is given up after two minutes and its session closed`() = runTest {
        val session = FakeSession()
        var result: List<ListedTorrentFile>? = pack
        launch { result = list(session) }
        advanceTimeBy(119.seconds)
        assertFalse(session.closed)
        advanceTimeBy(2.seconds)
        runCurrent()
        assertNull(result)
        assertTrue(session.closed)
    }

    @Test
    fun `a session closed elsewhere while the torrent info is coming ends the listing without files`() = runTest {
        val session = FakeSession()
        var result: List<ListedTorrentFile>? = pack
        var done = false
        launch {
            result = list(session)
            done = true
        }
        advanceTimeBy(10.seconds)
        // 删了这个种子的缓存, 会话被关掉
        session.close()
        runCurrent()
        assertTrue(done)
        assertNull(result)
    }

    @Test
    fun `a session a cache is waiting on or has a file open in is not closed`() = runTest {
        val waiters = TorrentSessionWaiters()
        waiters.begin("key")
        val waitedOn = FakeSession().apply { info.complete(pack) }
        list(waitedOn, waiters)
        assertFalse(waitedOn.closed, "有缓存在等这个种子")

        val inUse = FakeSession(inUse = true).apply { info.complete(pack) }
        list(inUse)
        assertFalse(inUse.closed, "有缓存开着文件")
    }

    // endregion
}
