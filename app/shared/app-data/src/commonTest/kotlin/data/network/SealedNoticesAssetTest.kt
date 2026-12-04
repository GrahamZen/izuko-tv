/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.foundation.RemoteFetch
import me.him188.ani.utils.ktor.ScopedHttpClient
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SealedNoticesAssetTest {
    // GitHub 接口 releases/tags/{tag} 的回应, 删到只剩用得上的几项外加几项不认识的
    private val release = """
        {
          "id": 9001, "tag_name": "notices", "name": "应用内通知", "prerelease": false,
          "assets": [
            {"id": 3141, "name": "other.txt", "size": 9, "download_count": 1, "updated_at": "2026-11-20T10:00:00Z"},
            {"id": 2718, "name": "notices.txt", "size": 43, "download_count": 3848, "updated_at": "2026-11-22T04:50:13Z",
             "uploader": {"login": "someone"}, "browser_download_url": "https://github.com/x/y/releases/download/notices/notices.txt"}
          ]
        }
    """.trimIndent()

    private val uploadedAt = Instant.parse("2026-11-22T04:50:13Z").toEpochMilliseconds()

    @Test
    fun `the asset is found by name with its id and upload time`() {
        assertEquals(
            SealedNoticesAsset.Published("2718@2026-11-22T04:50:13Z", uploadedAt),
            SealedNoticesAsset.parse(release, "notices.txt"),
        )
    }

    @Test
    fun `a release without the asset has no notices`() {
        assertEquals(SealedNoticesAsset.NotPublished, SealedNoticesAsset.parse(release, "missing.txt"))
        assertEquals(SealedNoticesAsset.NotPublished, SealedNoticesAsset.parse("""{"tag_name": "notices", "assets": []}""", "notices.txt"))
    }

    @Test
    fun `the release notes come with the release info`() {
        assertEquals("", SealedNoticesAsset.notes(release))
        assertEquals(
            "应用内通知\n\n<!-- izuko-bells\n2b8c72eca8081ef0 2026-12-04T10:05:00Z\n-->",
            SealedNoticesAsset.notes("""{"assets": [], "body": "应用内通知\n\n<!-- izuko-bells\n2b8c72eca8081ef0 2026-12-04T10:05:00Z\n-->"}"""),
        )
    }

    @Test
    fun `an unreadable reply is not taken as an answer`() {
        assertFailsWith<Exception> { SealedNoticesAsset.parse("<html>rate limited</html>", "notices.txt") }
    }

    @Test
    fun `the same asset as the saved one is not downloaded again`() {
        val asset = SealedNoticesAsset.Published("2718@2026-11-22T04:50:13Z", uploadedAt)
        assertEquals(SealedNoticesAsset.Step.Keep, SealedNoticesAsset.step(asset, "2718@2026-11-22T04:50:13Z"))
    }

    @Test
    fun `a changed asset or nothing saved is downloaded`() {
        val asset = SealedNoticesAsset.Published("2719@2026-11-27T08:00:00Z", uploadedAt)
        assertEquals(SealedNoticesAsset.Step.Download, SealedNoticesAsset.step(asset, "2718@2026-11-22T04:50:13Z"))
        assertEquals(SealedNoticesAsset.Step.Download, SealedNoticesAsset.step(asset, null))
    }

    @Test
    fun `when the release info is unavailable the asset is downloaded as before`() {
        assertEquals(SealedNoticesAsset.Step.Download, SealedNoticesAsset.step(null, "2718@2026-11-22T04:50:13Z"))
        assertEquals(SealedNoticesAsset.Step.Download, SealedNoticesAsset.step(null, null))
    }

    @Test
    fun `no release clears the notices`() {
        assertEquals(SealedNoticesAsset.Step.Clear, SealedNoticesAsset.step(SealedNoticesAsset.NotPublished, "2718@2026-11-22T04:50:13Z"))
    }

    @Test
    fun `a just uploaded asset is not remembered so the next check downloads again`() {
        val asset = SealedNoticesAsset.Published("2718@2026-11-22T04:50:13Z", uploadedAt)
        assertNull(SealedNoticesAsset.remember(asset, uploadedAt + 30.seconds.inWholeMilliseconds))
        assertEquals("2718@2026-11-22T04:50:13Z", SealedNoticesAsset.remember(asset, uploadedAt + 2.minutes.inWholeMilliseconds))
    }

    @Test
    fun `nothing is remembered when the release info was unavailable or there is no release`() {
        assertNull(SealedNoticesAsset.remember(null, uploadedAt + 60.minutes.inWholeMilliseconds))
        assertNull(SealedNoticesAsset.remember(SealedNoticesAsset.NotPublished, uploadedAt))
    }

    private val url = "https://github.com/x/y/releases/download/notices/notices.txt"
    private val mirror = "https://mirror.example/$url"

    /** 引擎跑在测试调度器上, 同 RemoteFetchTest. */
    private fun TestScope.client(
        requests: MutableList<HttpRequestData>,
        handle: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): ScopedHttpClient = HttpClient(MockEngine) {
        engine {
            dispatcher = StandardTestDispatcher(testScheduler)
            addHandler { request ->
                requests += request
                handle(request)
            }
        }
    }.asScopedHttpClient()

    private suspend fun download(client: ScopedHttpClient, previous: RemoteFetch.Revision?) =
        SealedNoticesAsset.download(url, listOf(url, mirror), { client }, previous, 8.seconds) { it.startsWith("v1.") }

    @Test
    fun `without the release info the next download asks the same mirror with its ETag and 304 skips the body`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val client = client(requests) { request ->
            when {
                request.url.host == "github.com" -> error("download host unreachable")
                request.headers[HttpHeaders.IfNoneMatch] == "\"n1\"" -> respond("", HttpStatusCode.NotModified)
                else -> respond("v1.token\n", HttpStatusCode.OK, headersOf(HttpHeaders.ETag, "\"n1\""))
            }
        }
        val first = download(client, previous = null)
        assertIs<RemoteFetch.Conditional.Changed<String>>(first)
        assertEquals("v1.token", first.value)
        assertEquals(mirror, first.source)
        assertEquals("\"n1\"", first.etag)

        val second = download(client, RemoteFetch.Revision(first.source, first.etag))
        assertIs<RemoteFetch.Conditional.NotModified>(second)
        assertEquals(mirror, second.source)
        assertEquals(
            listOf(url to null, mirror to null, url to null, mirror to "\"n1\""),
            requests.map { it.url.toString() to it.headers[HttpHeaders.IfNoneMatch] },
        )
    }

    @Test
    fun `only a 404 at the original address means there are no notices`() = runTest {
        val notFound = client(mutableListOf()) { respond("", HttpStatusCode.NotFound) }
        val none = download(notFound, previous = null)
        assertIs<RemoteFetch.Conditional.Changed<String>>(none)
        assertEquals("", none.value)
        assertEquals(url, none.source)

        val mirrorOnly = client(mutableListOf()) { request ->
            if (request.url.host == "github.com") error("download host unreachable") else respond("", HttpStatusCode.NotFound)
        }
        assertNull(download(mirrorOnly, previous = null))
    }

    @Test
    fun `a body that cannot be opened falls through to the next source`() = runTest {
        val client = client(mutableListOf()) { request ->
            if (request.url.host == "github.com") respond("<html>blocked</html>", HttpStatusCode.OK) else respond(" v1.token ", HttpStatusCode.OK)
        }
        val result = download(client, previous = null)
        assertIs<RemoteFetch.Conditional.Changed<String>>(result)
        assertEquals("v1.token", result.value)
        assertEquals(mirror, result.source)
    }
}
