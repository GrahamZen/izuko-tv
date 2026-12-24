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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.io.buffered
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
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/** 让路时 ([DownloadThroughputGate]) 每条连接都很慢的下载断开连接, 放行后从断开的地方接着要; 别的下载留着连接等. */
class SegmentPauseTest {
    private val dispatcher = StandardTestDispatcher()
    private val tempDir = SystemTemporaryDirectory.resolve("test-segment-pause-${Clock.System.now().toEpochMilliseconds()}-${Random.nextInt()}")
    private val content = Random(1).nextBytes(SIZE)
    private val paused = MutableStateFlow(false)
    private val requested = mutableListOf<String?>()
    private val closed = mutableListOf<Int>()
    private var client: HttpClient? = null
    private var downloader: Downloader? = null

    @AfterTest
    fun cleanup() {
        downloader?.close()
        client?.close()
        SystemFileSystem.deleteRecursively(tempDir)
    }

    private val gate = object : DownloadThroughputGate {
        override suspend fun acquire(bytes: Int) {
            paused.first { !it }
        }

        override suspend fun acquireUnlessPaused(bytes: Int): Boolean = !paused.value
    }

    private inner class Downloader(client: HttpClient, scope: CoroutineScope) : KtorHttpDownloader(
        client = client.asScopedHttpClient(),
        fileSystem = SystemFileSystem,
        baseSaveDir = tempDir,
        parentScope = scope,
        ioDispatcher = dispatcher,
        throughputGate = gate,
    ) {
        suspend fun segment(options: DownloadOptions, onReceived: (Long) -> Unit) = downloadSingleSegment(
            SegmentInfo(
                index = 0, url = "https://dl.drive.test/a.mp4", isDownloaded = false, byteSize = SIZE.toLong(),
                relativeTempFilePath = "0.part", rangeStart = OFFSET, rangeEnd = OFFSET + SIZE - 1,
            ),
            options,
            onReceived = onReceived,
        )
    }

    private fun TestScope.downloader(respond: MockRequestHandleScope.(from: Int) -> HttpResponseData = { slowly(this@downloader, it) }): Downloader {
        SystemFileSystem.createDirectories(tempDir)
        val http = HttpClient(
            MockEngine.create {
                dispatcher = this@SegmentPauseTest.dispatcher
                addHandler { request ->
                    val range = request.headers[HttpHeaders.Range]
                    requested += range
                    respond((range!!.removePrefix("bytes=").substringBefore('-').toLong() - OFFSET).toInt())
                }
            },
        ) { install(HttpTimeout) }.also { client = it }
        return Downloader(http, CoroutineScope(SupervisorJob() + dispatcher)).also { downloader = it }
    }

    /** 从 [from] 起每秒给 [CHUNK] 字节 */
    private fun MockRequestHandleScope.slowly(scope: CoroutineScope, from: Int, status: HttpStatusCode = HttpStatusCode.PartialContent): HttpResponseData {
        val body = ByteChannel()
        val index = requested.size
        scope.launch {
            try {
                for (at in from until SIZE step CHUNK) {
                    delay(1.seconds)
                    body.writeFully(content, at, minOf(at + CHUNK, SIZE))
                    body.flush()
                }
                body.flushAndClose()
            } catch (_: IOException) {
                closed += index
            }
        }
        return respond(body, status, headersOf(HttpHeaders.ContentLength, "${SIZE - from}"))
    }

    private fun written() = SystemFileSystem.source(tempDir.resolve("0.part")).buffered().use { it.readByteArray() }

    @Test
    fun `slow connections hang up while paused and go on from there`() = runTest(dispatcher) {
        var reported = 0L
        val downloader = downloader()
        val received = async { downloader.segment(SLOW) { reported += it } }
        delay(3.5.seconds)
        paused.value = true
        delay(60.seconds)
        assertEquals(1, requested.size)
        assertEquals(listOf(1), closed) // 停着的时候没有连接在收
        assertFalse(received.isCompleted)

        paused.value = false
        assertEquals(SIZE.toLong(), received.await())
        assertEquals(2, requested.size)
        val from = requested.last()!!.removePrefix("bytes=").substringBefore('-').toLong() - OFFSET
        assertTrue(from >= 3 * CHUNK, "kept what had arrived, went on from $from")
        assertTrue(requested.last()!!.endsWith("-${OFFSET + SIZE - 1}"))
        assertContentEquals(content, written())
        assertEquals(SIZE.toLong(), reported)
    }

    @Test
    fun `a slow segment does not connect before it may read`() = runTest(dispatcher) {
        paused.value = true
        val downloader = downloader()
        val received = async { downloader.segment(SLOW) {} }
        delay(60.seconds)
        assertEquals(emptyList(), requested)
        paused.value = false
        assertEquals(SIZE.toLong(), received.await())
        assertEquals(1, requested.size)
        assertContentEquals(content, written())
    }

    @Test
    fun `other downloads keep the connection`() = runTest(dispatcher) {
        val downloader = downloader()
        val received = async { downloader.segment(DownloadOptions(maxConcurrentSegments = 4, adaptiveConcurrency = true)) {} }
        delay(3.5.seconds)
        paused.value = true
        delay(60.seconds)
        paused.value = false
        assertEquals(SIZE.toLong(), received.await())
        assertEquals(1, requested.size)
        assertContentEquals(content, written())
    }

    @Test
    fun `a server that sends the whole file again is not appended`() = runTest(dispatcher) {
        val downloader = downloader { from -> slowly(this@runTest, from, if (from == 0) HttpStatusCode.PartialContent else HttpStatusCode.OK) }
        val failure = async { assertFailsWith<IOException> { downloader.segment(SLOW) {} } }
        delay(3.5.seconds)
        paused.value = true
        delay(5.seconds)
        paused.value = false
        assertTrue("cannot go on" in failure.await().message.orEmpty())
        assertTrue(written().size < SIZE)
        coroutineContext[Job]!!.children.forEach { it.cancel() }
    }

    private companion object {
        val SLOW = DownloadOptions(maxConcurrentSegments = SLOW_CONNECTIONS_HINT, adaptiveConcurrency = true)
        const val OFFSET = 1000L
        const val CHUNK = 16 * 1024
        const val SIZE = 10 * CHUNK + 123
    }
}
