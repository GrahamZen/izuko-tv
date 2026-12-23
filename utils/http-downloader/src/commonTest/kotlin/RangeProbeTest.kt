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
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.io.files.Path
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Clock

/**
 * 建任务时探测 Range ([KtorHttpDownloader.probeRangeSupport]): 网盘直链靠 Cookie 鉴权, 探测也得原样带上;
 * 探测卡住时不能拖住建任务 (建缓存、删缓存都在等它)。
 */
class RangeProbeTest {
    private val dispatcher = StandardTestDispatcher()
    private val tempDir = SystemTemporaryDirectory.resolve("test-range-probe-${Clock.System.now().toEpochMilliseconds()}")
    private val clients = mutableListOf<HttpClient>()
    private val downloaders = mutableListOf<KtorHttpDownloader>()

    // 网盘登录 Cookie 常见的样子: 值里有 base64 的 + / =
    private val cookie = "sid=a1B+c2/D3e==; uid=AAQ1x/y+z"

    @AfterTest
    fun cleanup() {
        runBlocking {
            downloaders.forEach { it.close() }
            clients.forEach { it.close() }
            if (SystemFileSystem.exists(tempDir)) SystemFileSystem.deleteRecursively(tempDir)
        }
    }

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ScopedHttpClient {
        // 同应用的默认 client: 装了 Cookie 与超时插件
        val client = HttpClient(MockEngine(handler)) {
            expectSuccess = true
            install(HttpCookies)
            install(HttpTimeout)
        }.also { it.installRawCookieHeader() }
        clients += client
        return client.asScopedHttpClient()
    }

    private fun downloader(
        segmentClient: ((lane: Int) -> ScopedHttpClient)? = null,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): KtorHttpDownloader {
        SystemFileSystem.createDirectories(tempDir)
        return object : KtorHttpDownloader(
            client = client(handler),
            fileSystem = SystemFileSystem,
            baseSaveDir = tempDir,
            parentScope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
            segmentClient = segmentClient,
        ) {
            // 同应用的下载器: 提示落库在请求头里, 开始与恢复时都从那里认出来, 发请求时去掉
            override fun optionsFor(options: DownloadOptions): DownloadOptions =
                if (HINT in options.headers) options.copy(headers = options.headers - HINT, adaptiveConcurrency = true) else options
        }.also { downloaders += it }
    }

    /** 按连接限速的网盘直链 (解析器给了并发提示) 的选项 */
    private val hinted = DownloadOptions(headers = mapOf(HttpHeaders.Cookie to cookie, HINT to "4"))

    /** 带对了 Cookie 才给, 按 Range 回 */
    private fun MockRequestHandleScope.driveFile(request: HttpRequestData): HttpResponseData {
        if (request.headers[HttpHeaders.Cookie] != cookie) return respond("require login", HttpStatusCode.Forbidden)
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

    @Test
    fun `range probe sends the drive cookie as is`() = runTest(dispatcher) {
        val downloader = downloader { driveFile(it) }
        val id = DownloadId("drive")
        downloader.downloadWithId(
            url = "https://dl.drive.test/file.mkv?auth_key=1",
            downloadId = id,
            options = DownloadOptions(headers = mapOf(HttpHeaders.Cookie to cookie)),
        )
        val state = assertNotNull(downloader.getState(id))
        // 探测成功: 按 5 MB 分段, 每段有自己的范围
        assertEquals(2, state.segments.size)
        assertEquals(0L, state.segments[0].rangeStart)
    }

    @Test
    fun `the range probe also reads the first bytes when the caller wants to see them`() = runTest(dispatcher) {
        val ranges = mutableListOf<String?>()
        val heads = mutableListOf<Int>()
        val downloader = downloader { request ->
            ranges += request.headers[HttpHeaders.Range]
            driveFile(request)
        }
        suspend fun create(id: String, accept: Boolean) = downloader.downloadWithId(
            url = "https://dl.drive.test/file.mp4?auth_key=$id",
            downloadId = DownloadId(id),
            options = hinted.copy(
                acceptHead = {
                    heads += it.size
                    accept
                },
            ),
        )

        // 不要的只探了那一次, 没有下
        assertNull(create("refused", accept = false))
        assertEquals(listOf<String?>("bytes=0-15"), ranges)
        assertEquals(DownloadStatus.FAILED, assertNotNull(downloader.getState(DownloadId("refused"))).status)

        ranges.clear()
        assertEquals(2, assertNotNull(create("accepted", accept = true)).segments.size)
        downloader.joinDownload(DownloadId("accepted"))
        assertEquals(DownloadStatus.COMPLETED, assertNotNull(downloader.getState(DownloadId("accepted"))).status)
        assertEquals(1, ranges.count { it == "bytes=0-15" })
        assertEquals(3, ranges.size) // 探一次, 两段
        assertEquals(listOf(16, 16), heads)
    }

    @Test
    fun `a server without ranges only has the first bytes read`() = runTest(dispatcher) {
        val heads = mutableListOf<Int>()
        val downloader = downloader {
            respond(ByteArray(FILE_SIZE.toInt()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, "$FILE_SIZE"))
        }
        val state = downloader.downloadWithId(
            url = "https://dl.drive.test/file.mp4?auth_key=whole",
            downloadId = DownloadId("whole"),
            options = hinted.copy(
                acceptHead = {
                    heads += it.size
                    false
                },
            ),
        )
        assertNull(state)
        assertEquals(listOf(16), heads)
    }

    @Test
    fun `a stalled range probe does not hold up the download`() = runTest(dispatcher) {
        val downloader = downloader { request ->
            if (request.headers[HttpHeaders.Range] == "bytes=0-0") awaitCancellation()
            driveFile(request)
        }
        val id = DownloadId("stalled")
        downloader.downloadWithId(
            url = "https://dl.drive.test/file.mkv?auth_key=2",
            downloadId = id,
            options = DownloadOptions(headers = mapOf(HttpHeaders.Cookie to cookie)),
        )
        // 等满探测超时后照样建出任务: 整条下 (单段, 不带范围)
        val state = assertNotNull(downloader.getState(id))
        assertEquals(1, state.segments.size)
        assertNull(state.segments[0].rangeStart)
    }

    @Test
    fun `a probe that times out once is tried again before giving up on ranges`() = runTest(dispatcher) {
        var probes = 0
        val downloader = downloader { request ->
            // 网盘 CDN 首包偶尔慢过探测超时: 第一次卡住, 再探就回了
            if (request.headers[HttpHeaders.Range] == "bytes=0-0" && probes++ == 0) awaitCancellation()
            driveFile(request)
        }
        val id = DownloadId("slow-first-probe")
        downloader.downloadWithId(
            url = "https://dl.drive.test/file.mkv?auth_key=3",
            downloadId = id,
            options = DownloadOptions(headers = mapOf(HttpHeaders.Cookie to cookie)),
        )
        val state = assertNotNull(downloader.getState(id))
        // 照样按范围分段 (整条下只开一条连接, 网盘按连接限速时慢上百倍、也不能续传)
        assertEquals(2, state.segments.size)
        assertEquals(2, probes)
    }

    @Test
    fun `a probe stuck on one connection is answered on another`() = runTest(dispatcher) {
        var stuck = 0
        val downloader = downloader(segmentClient = { client { driveFile(it) } }) { _ ->
            // 主 client 的那条连接卡死了 (iOS 上同一个 client 的请求共用一条): 在它上面再探几次都没用
            stuck++
            awaitCancellation()
        }
        val id = DownloadId("stuck-connection")
        downloader.downloadWithId(url = "https://dl.drive.test/file.mkv?auth_key=6", downloadId = id, options = hinted)
        assertEquals(2, assertNotNull(downloader.getState(id)).segments.size)
        assertEquals(1, stuck)
    }

    @Test
    fun `a limited link is still split when the server answers after the download was created`() = runTest(dispatcher) {
        var probes = 0
        val whole = mutableListOf<String?>()
        val downloader = downloader { request ->
            // 下载节点连不上一分多钟: 建任务时的两次与开始下时的头七次都失败
            if (request.headers[HttpHeaders.Range] == "bytes=0-0" && probes++ < 9) throw IOException("connect timed out")
            if (request.headers[HttpHeaders.Range] == null) whole += request.url.toString()
            driveFile(request)
        }
        val id = DownloadId("late-answer")
        downloader.downloadWithId(url = "https://dl.drive.test/file.mkv?auth_key=7", downloadId = id, options = hinted)
        downloader.joinDownload(id)
        val state = assertNotNull(downloader.getState(id))
        assertEquals(DownloadStatus.COMPLETED, state.status)
        assertEquals(2, state.segments.size)
        assertEquals(2, state.totalSegments)
        assertEquals(FILE_SIZE, state.downloadedBytes)
        assertEquals(emptyList(), whole) // 没有整条下过
        assertEquals(FILE_SIZE, SystemFileSystem.metadataOrNull(tempDir.resolve(state.relativeOutputPath))?.size)
    }

    @Test
    fun `a limited link that never answers the probe is downloaded whole after a while`() = runTest(dispatcher) {
        val downloader = downloader { request ->
            if (request.headers[HttpHeaders.Range] != null) throw IOException("connect timed out")
            driveFile(request)
        }
        val id = DownloadId("never-answers")
        downloader.downloadWithId(url = "https://dl.drive.test/file.mkv?auth_key=8", downloadId = id, options = hinted)
        downloader.joinDownload(id)
        val state = assertNotNull(downloader.getState(id))
        assertEquals(DownloadStatus.COMPLETED, state.status)
        assertEquals(1, state.segments.size)
        assertEquals(FILE_SIZE, state.downloadedBytes)
    }

    @Test
    fun `a server that says it has no ranges is not asked again and again`() = runTest(dispatcher) {
        var probes = 0
        val downloader = downloader { request ->
            if (request.headers[HttpHeaders.Range] != null) probes++
            respond(ByteArray(FILE_SIZE.toInt()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, "$FILE_SIZE"))
        }
        val id = DownloadId("no-ranges")
        downloader.downloadWithId(url = "https://dl.drive.test/file.mkv?auth_key=9", downloadId = id, options = hinted)
        downloader.joinDownload(id)
        assertEquals(DownloadStatus.COMPLETED, assertNotNull(downloader.getState(id)).status)
        assertEquals(2, probes) // 建任务时一次, 开始下时确认一次
    }

    @Test
    fun `a download without the hint does not wait for a late probe`() = runTest(dispatcher) {
        var probes = 0
        val downloader = downloader { request ->
            if (request.headers[HttpHeaders.Range] == "bytes=0-0") {
                probes++
                awaitCancellation()
            }
            driveFile(request)
        }
        val id = DownloadId("no-hint")
        downloader.downloadWithId(url = "https://dl.drive.test/file.mkv?auth_key=10", downloadId = id, options = DownloadOptions(headers = mapOf(HttpHeaders.Cookie to cookie)))
        downloader.joinDownload(id)
        assertEquals(DownloadStatus.COMPLETED, assertNotNull(downloader.getState(id)).status)
        assertEquals(2, probes)
    }

    @Test
    fun `pausing works while the late probe is waiting and resuming splits the file`() = runTest(dispatcher) {
        var answers = false
        val downloader = downloader { request ->
            if (request.headers[HttpHeaders.Range] == "bytes=0-0" && !answers) awaitCancellation()
            driveFile(request)
        }
        val id = DownloadId("paused-while-probing")
        downloader.downloadWithId(url = "https://dl.drive.test/file.mkv?auth_key=11", downloadId = id, options = hinted)
        runCurrent()
        downloader.pause(id)
        assertEquals(DownloadStatus.PAUSED, assertNotNull(downloader.getState(id)).status)

        answers = true
        downloader.resume(id)
        downloader.joinDownload(id)
        val state = assertNotNull(downloader.getState(id))
        assertEquals(DownloadStatus.COMPLETED, state.status)
        assertEquals(2, state.segments.size)
    }

    @Test
    fun `a ranged segment gets a time limit by its size`() = runTest(dispatcher) {
        val timeouts = mutableListOf<Pair<String?, Long?>>()
        val downloader = downloader { request ->
            // 记下每个请求的总时长上限 (null = 用 client 的默认, 正式 client 是 5 分钟)
            synchronized(timeouts) {
                timeouts += request.headers[HttpHeaders.Range] to request.getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis
            }
            driveFile(request)
        }
        val id = DownloadId("slow-segments")
        downloader.downloadWithId(
            url = "https://dl.drive.test/file.mkv?auth_key=5",
            downloadId = id,
            options = DownloadOptions(headers = mapOf(HttpHeaders.Cookie to cookie)),
        )
        downloader.joinDownload(id)

        assertEquals(DownloadStatus.COMPLETED, assertNotNull(downloader.getState(id)).status)
        // 网盘按连接限速时一段 5 MB 也要四五分钟: 5 MB 的那一段按每秒 5 KB 算给 1024 秒, 剩下 1 KB 的那一段不少于 5 分钟;
        // 探测照旧 5 秒
        val segments = timeouts.filter { it.first != "bytes=0-0" }.toMap()
        assertEquals(mapOf<String?, Long?>("bytes=0-5242879" to 1_024_000L, "bytes=5242880-5243903" to 300_000L), segments)
        assertEquals(5_000L, timeouts.first { it.first == "bytes=0-0" }.second)
    }

    @Test
    fun `a whole download cut short is retried instead of being taken as finished`() = runTest(dispatcher) {
        var gets = 0
        val downloader = downloader { request ->
            // 不支持范围: 探测回 200; 整条下的第一次连接中途断开 (说好多长却只给了一半), 第二次给全
            if (request.headers[HttpHeaders.Range] != null) {
                return@downloader respond(ByteArray(FILE_SIZE.toInt()), HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, "$FILE_SIZE"))
            }
            val size = if (gets++ == 0) FILE_SIZE / 2 else FILE_SIZE
            respond(ByteReadChannel(ByteArray(size.toInt())), HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, "$FILE_SIZE"))
        }
        val id = DownloadId("cut-short")
        downloader.downloadWithId(
            url = "https://dl.drive.test/file.mkv?auth_key=4",
            downloadId = id,
            options = DownloadOptions(maxRetriesPerSegment = 3, baseRetryDelayMillis = 1),
        )
        downloader.joinDownload(id)
        val state = assertNotNull(downloader.getState(id))
        assertEquals(DownloadStatus.COMPLETED, state.status)
        assertEquals(FILE_SIZE, state.downloadedBytes)
        // 整条下的那一段从响应里知道了总大小
        assertEquals(FILE_SIZE, state.segments.single().byteSize)
        assertEquals(2, gets)
    }

    private companion object {
        const val HINT = "X-Test-Hint"

        /** 比一段 (5 MB) 大一点 */
        const val FILE_SIZE = 5L * 1024 * 1024 + 1024
    }
}
