/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.httpdownloader

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.ktor.asScopedHttpClient
import me.him188.ani.utils.ktor.installRawCookieHeader
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock

/**
 * 同时下的几段各借一个 client ([SegmentClients]): iOS 上一个 client 同时发出的请求会被挤进一条 HTTP/2 连接,
 * 每路一个 client 才各是一条连接.
 */
class SegmentClientsTest {
    private val dispatcher = StandardTestDispatcher()
    private val tempDir = SystemTemporaryDirectory.resolve("test-segment-clients-${Clock.System.now().toEpochMilliseconds()}")
    private val httpClients = mutableListOf<HttpClient>()
    private val downloaders = mutableListOf<KtorHttpDownloader>()

    @AfterTest
    fun cleanup() {
        runBlocking {
            downloaders.forEach { it.close() }
            httpClients.forEach { it.close() }
            if (SystemFileSystem.exists(tempDir)) SystemFileSystem.deleteRecursively(tempDir)
        }
    }

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ScopedHttpClient =
        HttpClient(MockEngine(handler)) {
            expectSuccess = true
            install(HttpTimeout)
        }.also {
            it.installRawCookieHeader()
            httpClients += it
        }.asScopedHttpClient()

    private fun idleClients(count: Int) = List(count) { client { respond("") } }

    @Test
    fun `segments in flight together each hold their own client`() = runTest {
        val all = idleClients(3)
        val pool = SegmentClients(all)
        val held = mutableListOf<ScopedHttpClient>()
        val release = CompletableDeferred<Unit>()
        val jobs = List(3) {
            launch {
                pool.use {
                    held += it
                    release.await()
                }
            }
        }
        runCurrent()
        assertEquals(all.toSet(), held.toSet())

        // 都借出去了: 下一段等有人还回来
        val next = async { pool.use { it } }
        runCurrent()
        assertFalse(next.isCompleted)
        release.complete(Unit)
        jobs.joinAll()
        assertEquals(held.first(), next.await())
    }

    @Test
    fun `the client given back last is lent last`() = runTest {
        val all = idleClients(3)
        val pool = SegmentClients(all)
        assertEquals(all[0], pool.use { it })
        assertEquals(all[1], pool.use { it })
        assertEquals(all[2], pool.use { it })
        assertEquals(all[0], pool.use { it })
    }

    @Test
    fun `segments downloaded together go out on separate clients`() = runTest(dispatcher) {
        SystemFileSystem.createDirectories(tempDir)
        val mainSegmentRequests = Channel<String?>(Channel.UNLIMITED)
        val main = client { request ->
            if (request.headers[HttpHeaders.Range] != PROBE_RANGE) mainSegmentRequests.trySend(request.headers[HttpHeaders.Range])
            rangeResponse(request)
        }
        // 引擎可能在别的线程上回应
        val counting = Mutex()
        val inFlight = IntArray(LANES)
        val maxInFlight = IntArray(LANES)
        val lanes = List(LANES) { lane ->
            client { request ->
                counting.withLock {
                    inFlight[lane]++
                    maxInFlight[lane] = maxOf(maxInFlight[lane], inFlight[lane])
                }
                try {
                    delay(1_000) // 几段同时在传
                    rangeResponse(request)
                } finally {
                    counting.withLock { inFlight[lane]-- }
                }
            }
        }
        val downloader = KtorHttpDownloader(
            client = main,
            fileSystem = SystemFileSystem,
            baseSaveDir = tempDir,
            parentScope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
            segmentClient = { lanes[it % LANES] },
        ).also { downloaders += it }

        val id = DownloadId("lanes")
        downloader.downloadWithId(
            url = "https://dl.drive.test/file.mp4",
            downloadId = id,
            options = DownloadOptions(maxConcurrentSegments = SEGMENTS),
        )
        downloader.joinDownload(id)

        assertEquals(DownloadStatus.COMPLETED, assertNotNull(downloader.getState(id)).status)
        // 探测走主 client, 三段各在一个 client 上, 没有哪个 client 同时传两段
        assertNull(mainSegmentRequests.tryReceive().getOrNull())
        assertEquals(SEGMENTS, maxInFlight.count { it == 1 })
        assertEquals(0, maxInFlight.count { it > 1 })
    }

    @Test
    fun `the global limit caps all downloads together`() = runTest(dispatcher) {
        SystemFileSystem.createDirectories(tempDir)
        val counting = Mutex()
        var inFlight = 0
        var most = 0
        val downloader = KtorHttpDownloader(
            client = client { request ->
                if (request.headers[HttpHeaders.Range] != PROBE_RANGE) {
                    counting.withLock { most = maxOf(most, ++inFlight) }
                    delay(300)
                    counting.withLock { inFlight-- }
                }
                rangeResponse(request)
            },
            fileSystem = SystemFileSystem,
            baseSaveDir = tempDir,
            parentScope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
            maxGlobalSegments = 4,
        ).also { downloaders += it }
        val ids = List(2) { DownloadId("capped-$it") }
        ids.forEach { downloader.downloadWithId(url = "https://dl.drive.test/${it.value}.mp4", downloadId = it, options = DownloadOptions(maxConcurrentSegments = SEGMENTS)) }
        ids.forEach { downloader.joinDownload(it) }
        assertEquals(4, most) // 两个下载各开三段, 合计只放四段
    }

    @Test
    fun `downloads with slow connections have their own limit`() = runTest(dispatcher) {
        SystemFileSystem.createDirectories(tempDir)
        val counting = Mutex()
        val inFlight = mutableMapOf<String, Int>()
        val most = mutableMapOf<String, Int>()
        var mostTogether = 0
        val downloader = KtorHttpDownloader(
            client = client { request ->
                if (request.headers[HttpHeaders.Range] != PROBE_RANGE) {
                    val name = request.url.encodedPath
                    counting.withLock {
                        val now = (inFlight[name] ?: 0) + 1
                        inFlight[name] = now
                        most[name] = maxOf(most[name] ?: 0, now)
                        mostTogether = maxOf(mostTogether, inFlight.values.sum())
                    }
                    delay(300)
                    counting.withLock { inFlight[name] = inFlight.getValue(name) - 1 }
                }
                rangeResponse(request)
            },
            fileSystem = SystemFileSystem,
            baseSaveDir = tempDir,
            parentScope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
            maxGlobalSegments = 1,
        ).also { downloaders += it }
        val slow = DownloadOptions(maxConcurrentSegments = SLOW_CONNECTIONS_HINT, adaptiveConcurrency = true)
        val fast = DownloadOptions(maxConcurrentSegments = 4, adaptiveConcurrency = true)
        val downloads = mapOf("slow" to slow, "fast" to fast)
        downloads.forEach { (name, options) ->
            downloader.downloadWithId(url = "https://dl.drive.test/$name.mp4", downloadId = DownloadId(name), options = options)
        }
        downloads.keys.forEach { downloader.joinDownload(DownloadId(it)) }
        assertEquals(mapOf("/slow.mp4" to SEGMENTS, "/fast.mp4" to 1), most)
        assertEquals(SEGMENTS + 1, mostTogether) // 慢的那个占满时, 别的照样下
    }

    @Test
    fun `each limit lends its own lanes`() {
        val lanes = mutableListOf<Int>()
        val any = idleClients(1).single()
        SegmentLimits(maxSegments = 4) { lane -> lanes += lane; any }
        assertEquals(List(4 + MAX_SLOW_SEGMENTS) { it }, lanes)
    }

    @Test
    fun `a tuned download starts from at least the given number`() = runTest(dispatcher) {
        SystemFileSystem.createDirectories(tempDir)
        val counting = Mutex()
        var inFlight = 0
        var most = 0
        val downloader = KtorHttpDownloader(
            client = client { request ->
                if (request.headers[HttpHeaders.Range] != PROBE_RANGE) {
                    counting.withLock { most = maxOf(most, ++inFlight) }
                    delay(300)
                    counting.withLock { inFlight-- }
                }
                rangeResponse(request)
            },
            fileSystem = SystemFileSystem,
            baseSaveDir = tempDir,
            parentScope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
            minStartSegments = 3,
        ).also { downloaders += it }
        suspend fun mostOf(name: String, options: DownloadOptions): Int {
            most = 0
            downloader.downloadWithId(url = "https://dl.drive.test/$name.mp4", downloadId = DownloadId(name), options = options)
            downloader.joinDownload(DownloadId(name))
            return most
        }
        assertEquals(3, mostOf("tuned", DownloadOptions(maxConcurrentSegments = 1, adaptiveConcurrency = true)))
        assertEquals(1, mostOf("fixed", DownloadOptions(maxConcurrentSegments = 1))) // 不自己调的照旧
    }

    /** 量速度要当场知道收到了多少: 慢连接攒够一次进度要二十多秒, 比量速度的窗口还长 */
    @Test
    fun `bytes are counted for tuning before there is enough to report progress`() = runTest(dispatcher) {
        SystemFileSystem.createDirectories(tempDir)
        val body = ByteChannel()
        val slow = client { respond(body, HttpStatusCode.PartialContent, headersOf(HttpHeaders.ContentLength, "$SLOW_SEGMENT_SIZE")) }
        val read = Channel<Int>(Channel.UNLIMITED)
        var reported = 0L
        val downloader = object : KtorHttpDownloader(
            client = slow,
            fileSystem = SystemFileSystem,
            baseSaveDir = tempDir,
            parentScope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
        ) {
            suspend fun segment() = downloadSingleSegment(
                SegmentInfo(
                    index = 0, url = "https://dl.drive.test/slow.mp4", isDownloaded = false, byteSize = SLOW_SEGMENT_SIZE,
                    relativeTempFilePath = "0.part", rangeStart = 0, rangeEnd = SLOW_SEGMENT_SIZE - 1,
                ),
                DownloadOptions(),
                onRead = { read.trySend(it) },
                onReceived = { reported += it },
            )
        }.also { downloaders += it }
        val job = launch { downloader.segment() }
        body.writeFully(ByteArray(FIRST_BYTES))
        body.flush()
        var counted = 0
        while (counted < FIRST_BYTES) counted += read.receive()
        assertEquals(0L, reported)
        body.writeFully(ByteArray(SLOW_SEGMENT_SIZE.toInt() - FIRST_BYTES))
        body.flushAndClose()
        job.join()
        assertEquals(SLOW_SEGMENT_SIZE, reported)
    }

    /** 按 Range 回零字节 */
    private fun MockRequestHandleScope.rangeResponse(request: HttpRequestData): HttpResponseData {
        val range = request.headers[HttpHeaders.Range]?.removePrefix("bytes=")?.split("-")
            ?: return respond(ByteArray(FILE_SIZE.toInt()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, "$FILE_SIZE"))
        val start = range[0].toLong()
        val end = range[1].toLongOrNull() ?: (FILE_SIZE - 1)
        return respond(
            ByteArray((end - start + 1).toInt()),
            HttpStatusCode.PartialContent,
            headersOf(
                HttpHeaders.ContentRange to listOf("bytes $start-$end/$FILE_SIZE"),
                HttpHeaders.ContentLength to listOf("${end - start + 1}"),
            ),
        )
    }

    private companion object {
        const val PROBE_RANGE = "bytes=0-0"
        const val SEGMENTS = 3
        const val LANES = 16
        const val FIRST_BYTES = 64 * 1024
        const val SLOW_SEGMENT_SIZE = 128 * 1024L

        // 三段 (每段 5 MiB)
        const val FILE_SIZE = 3 * 5 * 1024 * 1024L
    }
}
