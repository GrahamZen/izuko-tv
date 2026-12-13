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
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import me.him188.ani.app.platform.LanServiceInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TvRemoteNearbyTest {
    private val tv = NearbyTv(id = "abc", name = "Living Room", ip = "192.168.1.5", port = 41892)
    private val requests = mutableListOf<String>()

    private fun nearby(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) = TvRemoteNearby(
        browser = { null },
        newClient = {
            HttpClient(
                MockEngine { request ->
                    requests += request.url.encodedPath + "?" + request.url.encodedQuery
                    handler(request)
                },
            ) { install(HttpTimeout) }
        },
    )

    /** 请求有超时、取结果之间要等: 换到真实时间上跑 (同 TvRemoteConsoleTest) */
    private suspend fun <T> real(block: suspend () -> T): T = withContext(Dispatchers.Default) { block() }

    @Test
    fun `services without an id are skipped and the address comes from the TXT record`() {
        val tvs = TvRemoteNearby.nearbyTvsOf(
            listOf(
                LanServiceInfo(host = null, port = 0, txt = mapOf("id" to "b", "name" to "Bedroom", "ip" to "10.0.0.2", "port" to "41893")),
                LanServiceInfo(host = "10.0.0.9", port = 41892, txt = mapOf("id" to "a")),
                LanServiceInfo(host = "10.0.0.3", port = 41892, txt = mapOf("name" to "No id")),
                LanServiceInfo(host = null, port = 0, txt = mapOf("id" to "b", "ip" to "10.0.0.2", "port" to "41893")),
            ),
        )
        assertEquals(
            listOf(NearbyTv("a", "", "10.0.0.9", 41892), NearbyTv("b", "Bedroom", "10.0.0.2", 41893)),
            tvs,
        )
    }

    @Test
    fun `an allowed request gives the console root after reporting that Izuko is away`() = runTest {
        var polls = 0
        val progress = mutableListOf<TvPairingProgress>()
        val outcome = real {
            nearby { request ->
                when (request.url.encodedPath) {
                    "/izuko-pair" -> respond("""{"request":"r1"}""")
                    else -> if (++polls == 1) respond("""{"state":"waiting","away":true}""") else respond("""{"state":"allowed","token":"tok"}""")
                }
            }.pair(tv, "My Phone") { progress += it }
        }
        assertEquals(TvPairingOutcome.Allowed("http://192.168.1.5:41892/tok/"), outcome)
        assertTrue(TvPairingProgress.Waiting(away = true) in progress)
        assertTrue(requests.first().let { it.contains("device=My%20Phone") || it.contains("device=My+Phone") }, requests.first())
        // 有结果了不撤回
        assertTrue(requests.none { it.contains("cancel=1") })
    }

    @Test
    fun `a busy TV and an old TV are told apart`() = runTest {
        assertEquals(TvPairingOutcome.Busy, real { nearby { respond("""{"state":"busy"}""") }.pair(tv, "P") {} })
        assertEquals(TvPairingOutcome.Outdated, real { nearby { respond("", HttpStatusCode.NotFound) }.pair(tv, "P") {} })
        assertEquals(TvPairingOutcome.Unreachable, real { nearby { throw IOException("refused") }.pair(tv, "P") {} })
    }

    @Test
    fun `cancelling while waiting withdraws the request`() = runTest {
        val waiting = CompletableDeferred<Unit>()
        real {
            coroutineScope {
                val n = nearby { request ->
                    when (request.url.encodedPath) {
                        "/izuko-pair" -> respond(if (request.url.encodedQuery.contains("cancel=1")) """{"state":"denied"}""" else """{"request":"r1"}""")
                        else -> {
                            waiting.complete(Unit)
                            respond("""{"state":"waiting","away":false}""")
                        }
                    }
                }
                val job = async { n.pair(tv, "P") {} }
                waiting.await()
                job.cancel()
                job.join()
            }
        }
        assertTrue(requests.any { it.startsWith("/izuko-pair?") && it.contains("cancel=1") }, requests.toString())
    }
}
