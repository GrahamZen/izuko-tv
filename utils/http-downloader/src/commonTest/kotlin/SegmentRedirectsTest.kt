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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Clock

/**
 * 下载地址被跳到别处 ([SegmentRedirects]): 各段直接请求跳到的地址; 跳到的地址出错时当场退回原地址, 不算原地址被拒.
 */
class SegmentRedirectsTest {
    private val dispatcher = StandardTestDispatcher()
    private val tempDir = SystemTemporaryDirectory.resolve("test-segment-redirects-${Clock.System.now().toEpochMilliseconds()}")
    private val clients = mutableListOf<HttpClient>()
    private val downloaders = mutableListOf<KtorHttpDownloader>()

    /** 各地址收到的请求 (含探测) */
    private val requests = mutableListOf<HttpRequestData>()

    @AfterTest
    fun cleanup() {
        runBlocking {
            downloaders.forEach { it.close() }
            clients.forEach { it.close() }
            if (SystemFileSystem.exists(tempDir)) SystemFileSystem.deleteRecursively(tempDir)
        }
    }

    private fun downloader(handler: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): KtorHttpDownloader {
        SystemFileSystem.createDirectories(tempDir)
        val client = HttpClient(MockEngine { request ->
            synchronized(requests) { requests += request }
            handler(request)
        }) {
            expectSuccess = true
            install(HttpTimeout)
        }
        clients += client
        return KtorHttpDownloader(
            client = client.asScopedHttpClient(),
            fileSystem = SystemFileSystem,
            baseSaveDir = tempDir,
            parentScope = CoroutineScope(SupervisorJob() + dispatcher),
            ioDispatcher = dispatcher,
        ).also { downloaders += it }
    }

    private fun requestsTo(host: String) = synchronized(requests) { requests.filter { it.url.host == host } }

    private fun MockRequestHandleScope.redirect(status: HttpStatusCode, location: String): HttpResponseData =
        respond("", status, headersOf(HttpHeaders.Location, location))

    /** 按 Range 回 */
    private fun MockRequestHandleScope.file(request: HttpRequestData): HttpResponseData {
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
    fun `segments go straight to where the link was redirected`() = runTest(dispatcher) {
        val downloader = downloader { request ->
            when (request.url.host) {
                ORIGIN -> redirect(HttpStatusCode.MovedPermanently, "https://$CDN/file.mkv")
                else -> file(request)
            }
        }
        val id = DownloadId("moved")
        downloader.downloadWithId(url = "https://$ORIGIN/file.mkv", downloadId = id, options = DownloadOptions())
        downloader.joinDownload(id)

        assertEquals(DownloadStatus.COMPLETED, assertNotNull(downloader.getState(id)).status)
        // 只有探测撞了一次跳转, 两段都直接请求跳到的地址
        assertEquals(1, requestsTo(ORIGIN).size)
        assertEquals(listOf("bytes=0-0", "bytes=0-5242879", "bytes=5242880-5243903"), requestsTo(CDN).mapNotNull { it.headers[HttpHeaders.Range] }.sorted())
    }

    @Test
    fun `an expired redirect target falls back to the original link without refreshing the source`() = runTest(dispatcher) {
        var signature = 0
        val downloader = downloader { request ->
            when (request.url.host) {
                // 每次跳转现发一个带签名的地址
                ORIGIN -> redirect(HttpStatusCode.Found, "https://$CDN/file.mkv?sig=${++signature}")
                // 第一个签名只够探测用, 之后就过期了
                else -> if (request.url.parameters["sig"] == "1" && request.headers[HttpHeaders.Range] != "bytes=0-0") {
                    respond("expired", HttpStatusCode.Forbidden)
                } else {
                    file(request)
                }
            }
        }
        var refreshes = 0
        downloader.sourceRefresher = DownloadSourceRefresher { refreshes++; null }
        val id = DownloadId("expired")
        downloader.downloadWithId(
            url = "https://$ORIGIN/file.mkv",
            downloadId = id,
            options = DownloadOptions(maxRetriesPerSegment = 1, baseRetryDelayMillis = 1),
        )
        downloader.joinDownload(id)

        assertEquals(DownloadStatus.COMPLETED, assertNotNull(downloader.getState(id)).status)
        // 过期的签名地址被拒是跳到的地址的事, 不去换下载地址
        assertEquals(0, refreshes)
        assertEquals(setOf("1", "2", "3"), requestsTo(CDN).mapNotNull { it.url.parameters["sig"] }.toSet())
    }

    @Test
    fun `authorization is not sent to the host the link was redirected to`() = runTest(dispatcher) {
        val downloader = downloader { request ->
            when (request.url.host) {
                ORIGIN -> if (request.headers[HttpHeaders.Authorization] != TOKEN) {
                    respond("unauthorized", HttpStatusCode.Unauthorized)
                } else {
                    redirect(HttpStatusCode.Found, "https://$CDN/file.mkv?sig=1")
                }
                // 签名地址带着别的鉴权头会被拒 (同对象存储)
                else -> if (request.headers[HttpHeaders.Authorization] != null) {
                    respond("only one auth mechanism allowed", HttpStatusCode.BadRequest)
                } else {
                    file(request)
                }
            }
        }
        val id = DownloadId("auth")
        downloader.downloadWithId(
            url = "https://$ORIGIN/file.mkv",
            downloadId = id,
            options = DownloadOptions(headers = mapOf(HttpHeaders.Authorization to TOKEN), maxRetriesPerSegment = 1),
        )
        downloader.joinDownload(id)

        assertEquals(DownloadStatus.COMPLETED, assertNotNull(downloader.getState(id)).status)
        assertEquals(1, requestsTo(ORIGIN).size)
        assertEquals(3, requestsTo(CDN).size)
    }

    private companion object {
        const val ORIGIN = "dl.origin.test"
        const val CDN = "cdn.mirror.test"
        const val TOKEN = "Basic dXNlcjpwYXNz"
        const val FILE_SIZE = 5L * 1024 * 1024 + 1024
    }
}
