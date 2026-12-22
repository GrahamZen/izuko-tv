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
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.platform.DevSwitches
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class DebugFakeServerTest {
    private val sent = mutableListOf<Pair<String, String?>>()
    private val client = HttpClient(
        MockEngine { request ->
            sent += request.url.toString() to request.headers[DebugFakeServer.ORIGIN_HEADER]
            if (request.url.encodedPath == "/moved") {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/here?page=2"))
            } else {
                respond("{}", HttpStatusCode.OK)
            }
        },
    ).apply { installDebugNetworkHooks() }

    @AfterTest
    fun tearDown() {
        DevSwitches.fakeServer.set("")
    }

    @Test
    fun `requests go out unchanged without a fake server`() = runTest {
        client.get("https://api.bgm.tv/v0/subjects/1?a=b")
        assertEquals(listOf<Pair<String, String?>>("https://api.bgm.tv/v0/subjects/1?a=b" to null), sent)
    }

    @Test
    fun `a fake server gets the same path with the original site in a header`() = runTest {
        DevSwitches.fakeServer.set("http://127.0.0.1:8899")
        client.get("https://api.bgm.tv/v0/subjects/1?a=b%20c")
        client.get("http://sub.example.org:8080/feed")
        assertEquals(
            listOf<Pair<String, String?>>(
                "http://127.0.0.1:8899/v0/subjects/1?a=b%20c" to "https://api.bgm.tv",
                "http://127.0.0.1:8899/feed" to "http://sub.example.org:8080",
            ),
            sent,
        )
    }

    @Test
    fun `a redirect is followed on the original site through the fake server`() = runTest {
        DevSwitches.fakeServer.set("http://127.0.0.1:8899")
        client.get("https://api.bgm.tv/moved")
        assertEquals("http://127.0.0.1:8899/here?page=2" to "https://api.bgm.tv", sent.last().let { it.first to it.second })
    }

    @Test
    fun `addresses on the local network are not sent to the fake server`() = runTest {
        DevSwitches.fakeServer.set("http://127.0.0.1:8899")
        client.get("http://10.0.0.5:8096/Items")
        client.get("http://192.168.1.2/a")
        assertEquals(listOf("http://10.0.0.5:8096/Items", "http://192.168.1.2/a"), sent.map { it.first })
    }
}
