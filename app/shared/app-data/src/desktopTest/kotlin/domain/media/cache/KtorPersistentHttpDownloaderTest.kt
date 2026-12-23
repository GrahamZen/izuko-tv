/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import me.him188.ani.app.data.persistent.database.dao.HttpCacheDownloadStateDao
import me.him188.ani.app.domain.media.cache.engine.KtorPersistentHttpDownloader
import me.him188.ani.utils.httpdownloader.DownloadId
import me.him188.ani.utils.httpdownloader.DownloadOptions
import me.him188.ani.utils.httpdownloader.DownloadState
import me.him188.ani.utils.httpdownloader.DownloadStatus
import me.him188.ani.utils.httpdownloader.MediaType
import me.him188.ani.utils.httpdownloader.SegmentInfo
import me.him188.ani.utils.ktor.asScopedHttpClient
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 下载进度攒着写库 ([KtorPersistentHttpDownloader]) */
@OptIn(ExperimentalCoroutinesApi::class)
class KtorPersistentHttpDownloaderTest {
    private val dir = Files.createTempDirectory("persistent-downloader")
    private val id = DownloadId("d")

    @AfterTest
    fun cleanup() {
        dir.toFile().deleteRecursively()
    }

    /** 记下每一次写入 */
    private class RecordingDao(initial: List<DownloadState>, private val writeTime: Duration = Duration.ZERO) : HttpCacheDownloadStateDao {
        val rows = initial.associateByTo(LinkedHashMap()) { it.downloadId }
        val upserts = mutableListOf<DownloadState>()
        override fun getAll(): Flow<List<DownloadState>> = flowOf(rows.values.toList())
        override suspend fun listAll(): List<DownloadState> = rows.values.toList()
        override suspend fun upsert(state: DownloadState) {
            delay(writeTime)
            upserts += state
            rows[state.downloadId] = state
        }

        override suspend fun updateStatus(id: DownloadId, status: DownloadStatus) {
            rows[id]?.let { rows[id] = it.copy(status = status) }
        }

        override suspend fun deleteAll() = rows.clear()
        override suspend fun deleteById(id: DownloadId) {
            rows.remove(id)
        }

        override suspend fun getById(id: DownloadId): DownloadState? = rows[id]
    }

    private fun state(segments: Int, id: DownloadId = this.id) = DownloadState(
        downloadId = id, url = "https://download.example.com/a.mp4", relativeOutputPath = "/a.mp4",
        segments = List(segments) {
            SegmentInfo(it, "https://download.example.com/a.mp4", isDownloaded = false, relativeTempFilePath = "/s/$it.part", rangeStart = it * 10L, rangeEnd = it * 10L + 9)
        },
        totalSegments = segments, downloadedBytes = 0, timestamp = 0, status = DownloadStatus.DOWNLOADING,
        relativeSegmentCacheDir = "/s", requestHeaders = emptyMap(), mediaType = MediaType.MP4,
    )

    private class Downloader(dao: HttpCacheDownloadStateDao, engine: MockEngine, dir: Path, test: TestScope, scope: CoroutineScope) : KtorPersistentHttpDownloader(
        dao, HttpClient(engine).asScopedHttpClient(), SystemFileSystem, dir,
        ioDispatcher = StandardTestDispatcher(test.testScheduler), scope = scope, progressSaveInterval = 3.seconds,
        timeSource = test.testScheduler.timeSource,
    ) {
        suspend fun progress(id: DownloadId, bytes: Long) = updateState(id) { it.copy(status = DownloadStatus.DOWNLOADING, downloadedBytes = bytes) }
        suspend fun change(id: DownloadId, status: DownloadStatus) = updateState(id) { it.copy(status = status) }
    }

    private suspend fun TestScope.downloader(dao: HttpCacheDownloadStateDao, engine: MockEngine = MockEngine { respond("") }) =
        Downloader(dao, engine, Path(dir.toString()), this, backgroundScope).also { it.init() }

    @Test
    fun `progress of many segments is written once per interval`() = runTest {
        val dao = RecordingDao(listOf(state(10)))
        val downloader = downloader(dao)
        for (i in 1..50) {
            downloader.progress(id, i.toLong())
            delay(20)
        }
        assertEquals(0, dao.upserts.size)
        delay(3.seconds)
        assertEquals(listOf(50L), dao.upserts.map { it.downloadedBytes })

        downloader.progress(id, 51)
        delay(4.seconds)
        assertEquals(listOf(50L, 51L), dao.upserts.map { it.downloadedBytes })
    }

    @Test
    fun `progress of many downloads on a slow device leaves the database mostly free`() = runTest {
        val ids = List(9) { DownloadId("d$it") }
        val dao = RecordingDao(ids.map { state(10, it) }, writeTime = 300.milliseconds)
        val downloader = downloader(dao)
        for (i in 1..600) {
            ids.forEach { downloader.progress(it, i.toLong()) }
            delay(100)
        }
        val busy = 300.milliseconds * dao.upserts.size
        assertTrue(busy <= 60.seconds * 0.21, "writing for $busy of 60s")
        for (id in ids) {
            assertTrue(dao.rows.getValue(id).downloadedBytes > 600 - 200, "progress of $id is over 20s old")
        }
    }

    @Test
    fun `status changes are written at once together with pending progress`() = runTest {
        val dao = RecordingDao(listOf(state(10)))
        val downloader = downloader(dao)
        downloader.progress(id, 5)
        downloader.pause(id)
        runCurrent()
        assertEquals(listOf(5L to DownloadStatus.PAUSED), dao.upserts.map { it.downloadedBytes to it.status })
        delay(10.seconds)
        assertEquals(1, dao.upserts.size)

        downloader.progress(id, 9)
        downloader.change(id, DownloadStatus.COMPLETED)
        runCurrent()
        assertEquals(9L to DownloadStatus.COMPLETED, dao.rows.getValue(id).let { it.downloadedBytes to it.status })
        delay(10.seconds)
        assertEquals(2, dao.upserts.size)
    }

    @Test
    fun `a removed download is not written back by pending progress`() = runTest {
        val dao = RecordingDao(listOf(state(10)))
        val downloader = downloader(dao)
        downloader.progress(id, 5)
        assertTrue(downloader.remove(id))
        advanceTimeBy(10.seconds)
        runCurrent()
        assertNull(dao.getById(id))
        assertEquals(0, dao.upserts.size)
    }

    @Test
    fun `a whole download ends up completely recorded with few writes`() = runTest {
        val body = ByteArray(300) { it.toByte() }
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler) // 默认的走真实时间, 而写库的间隔走虚拟时间
                addHandler { request ->
                    val (from, to) = request.headers[HttpHeaders.Range]!!.removePrefix("bytes=").split("-").map { it.toInt() }
                    delay(500)
                    respond(body.copyOfRange(from, to + 1), HttpStatusCode.PartialContent, headersOf(HttpHeaders.ContentLength, "${to - from + 1}"))
                }
            },
        )
        val dao = RecordingDao(listOf(state(30)))
        val downloader = downloader(dao, engine)
        assertTrue(downloader.resume(id))
        downloader.getProgressFlow(id).first { it.status == DownloadStatus.COMPLETED }
        runCurrent()
        val saved = dao.rows.getValue(id)
        assertEquals(DownloadStatus.COMPLETED, saved.status)
        assertTrue(saved.segments.all { it.isDownloaded })
        assertEquals(body.toList(), Files.readAllBytes(dir.resolve("a.mp4")).toList())
        assertTrue(dao.upserts.size < 15, "wrote the state ${dao.upserts.size} times for 30 segments")
    }
}
