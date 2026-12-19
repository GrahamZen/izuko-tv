/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.foundation

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** 数据源页面的短时共用: 同一个 GET 几分钟内只真发一次, 正在要的一起用, 「要晚于」照样管用 */
class SourcePageCacheTest {
    private var now = 1_000_000L
    private var sent = 0
    private var gate: CompletableDeferred<Unit>? = null
    private var failure: Throwable? = null
    private var status = HttpStatusCode.OK
    private var type = ContentType.Text.Html

    private fun client(ttl: Duration = 5.minutes): Pair<HttpClient, SourcePageCache> {
        val cache = SourcePageCache({ ttl }, clock = { now })
        val engine = MockEngine {
            sent++
            gate?.await()
            failure?.let { throw it }
            respond("page $sent", status, headersOf(HttpHeaders.ContentType, type.toString()))
        }
        val client = HttpClient(engine) {
            expectSuccess = false
            SourcePageCacheFeatureHandler.applyToConfig(this, cache)
        }
        return client to cache
    }

    @Test
    fun `a page asked again within the time is sent once`() = runTest {
        val (client, _) = client()
        assertEquals("page 1", client.get("https://bt.example/search?q=a").bodyAsText())
        now += 4.minutes.inWholeMilliseconds
        assertEquals("page 1", client.get("https://bt.example/search?q=a").bodyAsText())
        assertEquals(1, sent)
        // 别的地址照发
        assertEquals("page 2", client.get("https://bt.example/search?q=b").bodyAsText())
    }

    @Test
    fun `pages asked at the same time are sent once`() = runTest {
        val (client, _) = client()
        gate = CompletableDeferred()
        val first = async { client.get("https://bt.example/search?q=a").bodyAsText() }
        val second = async { client.get("https://bt.example/search?q=a").bodyAsText() }
        runCurrent()
        gate!!.complete(Unit)
        assertEquals("page 1", first.await())
        assertEquals("page 1", second.await())
        assertEquals(1, sent)
    }

    @Test
    fun `a failure of a page asked at the same time is shared`() = runTest {
        val (client, _) = client()
        gate = CompletableDeferred()
        failure = IOException("site down")
        val first = async { runCatching { client.get("https://bt.example/search?q=a") } }
        val second = async { runCatching { client.get("https://bt.example/search?q=a") } }
        runCurrent()
        gate!!.complete(Unit)
        assertEquals("site down", first.await().exceptionOrNull()?.message)
        assertEquals("site down", second.await().exceptionOrNull()?.message)
        assertEquals(1, sent)
        // 失败的不记: 再要照发
        gate = null
        assertFailsWith<IOException> { client.get("https://bt.example/search?q=a") }
        assertEquals(2, sent)
    }

    @Test
    fun `a page kept before the asked time is sent again`() = runTest {
        val (client, _) = client()
        client.get("https://bt.example/search?q=a")
        now += 1.minutes.inWholeMilliseconds
        // 查询中心要的是此刻以后的 (按了刷新、到点查新集): 早于它记下的不用
        val fresh = withContext(SourcePageFreshness(now)) { client.get("https://bt.example/search?q=a").bodyAsText() }
        assertEquals("page 2", fresh)
        // 要的是记下以前的那一刻以后的: 用记着的
        val older = withContext(SourcePageFreshness(now - 1)) { client.get("https://bt.example/search?q=a").bodyAsText() }
        assertEquals("page 2", older)
        assertEquals(2, sent)
    }

    @Test
    fun `a page is sent again after the time or when cleared`() = runTest {
        val (client, cache) = client()
        client.get("https://bt.example/search?q=a")
        now += 5.minutes.inWholeMilliseconds
        client.get("https://bt.example/search?q=a")
        assertEquals(2, sent)
        cache.clear()
        client.get("https://bt.example/search?q=a")
        assertEquals(3, sent)
    }

    @Test
    fun `a zero time keeps nothing`() = runTest {
        val (client, _) = client(ttl = Duration.ZERO)
        client.get("https://bt.example/search?q=a")
        client.get("https://bt.example/search?q=a")
        assertEquals(2, sent)
    }

    @Test
    fun `failed answers other methods ranges and non text pages are not kept`() = runTest {
        val (client, _) = client()
        status = HttpStatusCode.BadGateway
        client.get("https://bt.example/search?q=a")
        client.get("https://bt.example/search?q=a")
        assertEquals(2, sent)
        status = HttpStatusCode.OK

        client.post("https://bt.example/api/search")
        client.post("https://bt.example/api/search")
        assertEquals(4, sent)

        client.get("https://bt.example/file") { header(HttpHeaders.Range, "bytes=0-99") }
        client.get("https://bt.example/file") { header(HttpHeaders.Range, "bytes=0-99") }
        assertEquals(6, sent)

        type = ContentType.Image.PNG
        client.get("https://bt.example/cover.png")
        client.get("https://bt.example/cover.png")
        assertEquals(8, sent)
    }

    @Test
    fun `pages asked with different cookies are kept apart`() = runTest {
        val (client, _) = client()
        client.get("https://bt.example/search?q=a") { header(HttpHeaders.Cookie, "a=1") }
        client.get("https://bt.example/search?q=a") { header(HttpHeaders.Cookie, "a=2") }
        client.get("https://bt.example/search?q=a") { header(HttpHeaders.Cookie, "a=1") }
        assertEquals(2, sent)
    }
}
