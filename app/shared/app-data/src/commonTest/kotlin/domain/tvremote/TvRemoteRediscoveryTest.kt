/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import me.him188.ani.app.platform.LanServiceBrowseCallback
import me.him188.ani.app.platform.LanServiceInfo
import me.him188.ani.app.platform.PlatformLanServiceBrowser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvRemoteRediscoveryTest {
    /** 手机记着的地址 (电视原来的 IP) */
    private val oldRoot = "http://192.168.1.5:41894/abcd2345ef/"

    private val status = """
        {"available":true,"background":false,"subjectId":12,"title":"Show","episode":"Ep 3","v":"1",
         "playback":{"status":"ready","playWhenReady":true,"buffering":false,"subjectId":12,"episodeId":34,
                     "playing":true,"position":1000,"duration":1420000,"speed":1.0}}
    """.trimIndent()

    private fun whoami(id: String) = """{"app":"izuko","id":"$id"}"""

    /**
     * 假的局域网: [tvs] = IP → 那台电视的设备编号 (这些地址上有 Izuko, 都答身份), [tokenAt] = 认得手机这个 token 的那台的 IP;
     * 别的地址连不上。发出去的请求 (地址 + 路径) 记进 [requests]。
     */
    private fun client(tvs: Map<String, String>, tokenAt: String?, requests: MutableStateFlow<List<String>>) = HttpClient(
        MockEngine { request ->
            val host = request.url.host
            val path = request.url.encodedPath
            requests.update { it + "$host$path" }
            val id = tvs[host] ?: throw IOException("No route to $host")
            when (path) {
                "/" + TvRemoteDiscoveryProtocol.PATH_WHOAMI -> respond(whoami(id))
                "/abcd2345ef/" + TvRemoteConsole.PATH_PLAYER ->
                    if (host == tokenAt) respond(status) else respondError(HttpStatusCode.NotFound)

                else -> respondError(HttpStatusCode.NotFound)
            }
        },
    ) { install(HttpTimeout) }

    /** 请求有超时: runTest 的虚拟时间在等请求时会直接跳到超时, 换到真实时间上跑 */
    private suspend fun <T> real(block: suspend () -> T): T = withContext(Dispatchers.Default) { block() }

    @Test
    fun `scanning finds the TV at its new address by id and only sends the token there`() = runTest {
        val requests = MutableStateFlow<List<String>>(emptyList())
        // 同一段里还有另一台电视 (编号不同), 手机的电视换到了 .37
        val client = client(mapOf("192.168.1.37" to "tv1", "192.168.1.50" to "other"), tokenAt = "192.168.1.37", requests)
        val found = real { TvRemoteRediscovery.find(oldRoot, "tv1", client, browser = null) }
        assertEquals("http://192.168.1.37:41894/abcd2345ef/", found)
        assertTrue(requests.value.none { it.startsWith("192.168.1.50/abcd2345ef/") }, "the token went to another TV: ${requests.value}")
    }

    @Test
    fun `lan advertising is tried before scanning`() = runTest {
        val requests = MutableStateFlow<List<String>>(emptyList())
        val client = client(mapOf("192.168.1.60" to "tv1"), tokenAt = "192.168.1.60", requests)
        val browser = object : PlatformLanServiceBrowser {
            override fun browse(type: String, timeoutMillis: Long, callback: LanServiceBrowseCallback) {
                callback.onFinished(
                    listOf(
                        LanServiceInfo(
                            host = null,
                            port = 0,
                            txt = mapOf(
                                TvRemoteDiscoveryProtocol.KEY_ID to "tv1",
                                TvRemoteDiscoveryProtocol.KEY_IP to "192.168.1.60",
                                TvRemoteDiscoveryProtocol.KEY_PORT to "41894",
                            ),
                        ),
                    ),
                )
            }
        }
        val found = real { TvRemoteRediscovery.find(oldRoot, "tv1", client, browser) }
        assertEquals("http://192.168.1.60:41894/abcd2345ef/", found)
        // 广播里就找到了, 没有扫网段
        assertTrue(requests.value.none { it.endsWith(TvRemoteDiscoveryProtocol.PATH_WHOAMI) }, "scanned anyway: ${requests.value}")
    }

    @Test
    fun `a TV that answers at its old address again is not searched for`() = runTest {
        val requests = MutableStateFlow<List<String>>(emptyList())
        val client = client(mapOf("192.168.1.5" to "tv1"), tokenAt = "192.168.1.5", requests)
        assertEquals(oldRoot, real { TvRemoteRediscovery.find(oldRoot, "tv1", client, browser = null) })
        assertTrue(requests.value.none { it.endsWith(TvRemoteDiscoveryProtocol.PATH_WHOAMI) }, "scanned anyway: ${requests.value}")
    }

    @Test
    fun `nothing is found when no Izuko on the LAN answers`() = runTest {
        val requests = MutableStateFlow<List<String>>(emptyList())
        val client = client(emptyMap(), tokenAt = null, requests)
        assertNull(real { TvRemoteRediscovery.find(oldRoot, "tv1", client, browser = null) })
    }

    @Test
    fun `an iPhone or iPad is only looked for in lan advertising`() = runTest {
        val requests = MutableStateFlow<List<String>>(emptyList())
        val client = HttpClient(
            MockEngine { request ->
                requests.update { it + "${request.url.host}${request.url.encodedPath}" }
                if (request.url.host != "192.168.1.60") throw IOException("No route")
                if (request.url.encodedPath == "/abcd2345ef/" + TvRemoteConsole.PATH_NOTICE) respond("""{"seq":0,"kind":"sync"}""") else respondError(HttpStatusCode.NotFound)
            },
        ) { install(HttpTimeout) }
        assertNull(real { TvRemoteRediscovery.find(oldRoot, "pad", client, browser = null, syncOnly = true) })
        assertTrue(requests.value.none { it.endsWith(TvRemoteDiscoveryProtocol.PATH_WHOAMI) }, "scanned anyway: ${requests.value}")
        val browser = object : PlatformLanServiceBrowser {
            override fun browse(type: String, timeoutMillis: Long, callback: LanServiceBrowseCallback) =
                callback.onFinished(listOf(LanServiceInfo(host = null, port = 0, txt = mapOf("id" to "pad", "ip" to "192.168.1.60", "port" to "8792"))))
        }
        assertEquals("http://192.168.1.60:8792/abcd2345ef/", real { TvRemoteRediscovery.find(oldRoot, "pad", client, browser, syncOnly = true) })
    }

    @Test
    fun `only IPv4 addresses are scanned`() {
        assertEquals("192.168.1", TvRemoteRediscovery.ipv4Prefix("192.168.1.5"))
        assertNull(TvRemoteRediscovery.ipv4Prefix("fe80::1"))
        assertNull(TvRemoteRediscovery.ipv4Prefix("tv.local"))
    }
}
