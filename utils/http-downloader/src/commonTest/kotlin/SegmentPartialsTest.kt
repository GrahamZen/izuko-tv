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
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.io.IOException
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.readByteArray
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/** 每条连接都很慢的下载停下 (连接断了、暂停) 再下时, 各段从收到一半的地方接着要 ([SegmentPartials]). */
class SegmentPartialsTest {
    private val dispatcher = StandardTestDispatcher()
    private val tempDir = SystemTemporaryDirectory.resolve("test-partials-${Clock.System.now().toEpochMilliseconds()}-${Random.nextInt()}")
    private val content = Random(1).nextBytes(SIZE)
    private val id = DownloadId("a")

    /** 各次分段请求从文件的第几个字节起要 */
    private val requested = mutableListOf<Int>()

    /** 第几次分段请求收了一半断开 */
    private var breaking = emptySet<Int>()
    private var resumesAsSlow = true
    private var client: HttpClient? = null
    private var downloader: KtorHttpDownloader? = null

    @AfterTest
    fun cleanup() {
        downloader?.close()
        client?.close()
        SystemFileSystem.deleteRecursively(tempDir)
    }

    private fun TestScope.downloader(): KtorHttpDownloader {
        SystemFileSystem.createDirectories(tempDir)
        val http = HttpClient(
            MockEngine.create {
                dispatcher = this@SegmentPartialsTest.dispatcher
                addHandler { request ->
                    val (from, to) = request.headers[HttpHeaders.Range]!!.removePrefix("bytes=").split('-').map { it.toInt() }
                    if (to == 0) {
                        respond(content.copyOf(1), HttpStatusCode.PartialContent, headersOf(HttpHeaders.ContentRange, "bytes 0-0/$SIZE"))
                    } else {
                        requested += from
                        slowly(this@downloader, from, to)
                    }
                }
            },
        ) { install(HttpTimeout) }.also { client = it }
        return object : KtorHttpDownloader(
            client = http.asScopedHttpClient(),
            fileSystem = SystemFileSystem,
            baseSaveDir = tempDir,
            parentScope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
        ) {
            // 选项不落库, 继续下时另算 (应用里按请求头里的提示)
            override fun optionsFor(options: DownloadOptions): DownloadOptions = if (resumesAsSlow) SLOW else options
        }.also { downloader = it }
    }

    /** 每秒给 [CHUNK] 字节 */
    private fun MockRequestHandleScope.slowly(scope: CoroutineScope, from: Int, to: Int): HttpResponseData {
        val body = ByteChannel()
        val breaks = requested.size in breaking
        scope.launch {
            try {
                for ((sent, at) in (from..to step CHUNK).withIndex()) {
                    if (breaks && sent == 3) return@launch body.cancel(IOException("connection reset"))
                    delay(1.seconds)
                    body.writeFully(content, at, minOf(at + CHUNK, to + 1))
                    body.flush()
                }
                body.flushAndClose()
            } catch (_: IOException) {
            }
        }
        return respond(body, HttpStatusCode.PartialContent, headersOf(HttpHeaders.ContentLength, "${to - from + 1}"))
    }

    private suspend fun KtorHttpDownloader.start(options: DownloadOptions = SLOW) =
        downloadWithId(url = "https://dl.drive.test/a.mp4", downloadId = id, options = options)

    private suspend fun KtorHttpDownloader.downloaded() = getProgressFlow(id).first().downloadedBytes

    private suspend fun KtorHttpDownloader.awaitContent() {
        joinDownload(id)
        val state = getState(id)!!
        assertEquals(DownloadStatus.COMPLETED, state.status)
        assertContentEquals(content, SystemFileSystem.source(tempDir.resolve(state.relativeOutputPath)).buffered().use { it.readByteArray() })
        assertEquals(SIZE.toLong(), downloaded())
    }

    @Test
    fun `a broken connection is continued where it broke`() = runTest(dispatcher) {
        breaking = setOf(1)
        val downloader = downloader()
        downloader.start()
        downloader.awaitContent()
        assertEquals(listOf(0, SEGMENT), requested.take(2))
        assertEquals(3, requested.size)
        assertTrue(requested[2] in 2 * CHUNK..3 * CHUNK, "went on from ${requested[2]}")
    }

    @Test
    fun `a paused download keeps what each segment got`() = runTest(dispatcher) {
        val downloader = downloader()
        downloader.start()
        delay(4.5.seconds)
        downloader.pause(id)
        delay(30.seconds)
        val kept = downloader.downloaded()
        assertTrue(kept >= 6 * CHUNK, "still shows $kept bytes")

        downloader.resume(id)
        delay(0.5.seconds)
        assertTrue(downloader.downloaded() >= kept)
        downloader.awaitContent()
        assertEquals(4, requested.size)
        assertTrue(requested[2] >= 3 * CHUNK && requested[3] >= SEGMENT + 3 * CHUNK, "$requested")
        assertEquals(SIZE.toLong(), downloader.receivedBytesFlow.first())
    }

    @Test
    fun `going on right after pausing does not mix the two`() = runTest(dispatcher) {
        val downloader = downloader()
        downloader.start()
        repeat(5) {
            delay(1.3.seconds)
            downloader.pause(id)
            downloader.resume(id)
        }
        downloader.awaitContent()
        assertTrue(requested.last() > SEGMENT, "$requested")
    }

    @Test
    fun `segments start over when the connections are not slow any more`() = runTest(dispatcher) {
        resumesAsSlow = false
        val downloader = downloader()
        downloader.start()
        delay(4.5.seconds)
        downloader.pause(id)
        delay(1.seconds)
        downloader.resume(id)
        downloader.awaitContent()
        assertEquals(listOf(0, SEGMENT, 0, SEGMENT), requested)
    }

    @Test
    fun `other downloads start the segment over`() = runTest(dispatcher) {
        resumesAsSlow = false
        breaking = setOf(1)
        val downloader = downloader()
        downloader.start(DownloadOptions(maxConcurrentSegments = 4, adaptiveConcurrency = true))
        downloader.awaitContent()
        assertEquals(listOf(0, SEGMENT, 0), requested)
    }

    @Test
    fun `a removed download leaves nothing behind`() = runTest(dispatcher) {
        val downloader = downloader()
        downloader.start()
        delay(4.5.seconds)
        downloader.pause(id)
        delay(1.seconds)
        downloader.remove(id)
        assertEquals(0L, downloader.receivedBytesFlow.first())
        requested.clear()
        downloader.start()
        downloader.awaitContent()
        assertEquals(listOf(0, SEGMENT), requested)
    }

    @Test
    fun `only one writes a segment at a time and a changed file starts over`() = runTest(dispatcher) {
        SystemFileSystem.createDirectories(tempDir)
        val partials = SegmentPartials(SystemFileSystem)
        val file: Path = tempDir.resolve("0.part")
        fun write(bytes: Int) = SystemFileSystem.sink(file).buffered().use { it.write(ByteArray(bytes)) }
        val first = async {
            partials.use(file) { from, partial ->
                assertEquals(0L, from)
                delay(5.seconds)
                write(100)
                partial.bytes = 100
            }
        }
        yield()
        val second = async { partials.use(file) { from, _ -> from } }
        delay(1.seconds)
        assertFalse(second.isCompleted)
        first.await()
        assertEquals(100L, second.await())

        write(99) // 盘满时没写全
        assertEquals(0L, partials.use(file) { from, _ -> from })
        write(100)
        assertEquals(0L, partials.use(file) { from, _ -> from })

        partials.use(file) { _, partial -> partial.bytes = 100 }
        val cancelled = async { partials.use(file) { _, _ -> delay(60.seconds) } }
        yield()
        cancelled.cancelAndJoin()
        assertEquals(100L, partials.use(file) { from, _ -> from })
        partials.forget(file)
        assertEquals(0L, partials.bytesOf(file))
    }

    private companion object {
        val SLOW = DownloadOptions(maxConcurrentSegments = SLOW_CONNECTIONS_HINT, adaptiveConcurrency = true)
        const val SEGMENT = 5 * 1024 * 1024
        const val CHUNK = 512 * 1024
        const val SIZE = SEGMENT + 4 * 1024 * 1024 + 7
    }
}
