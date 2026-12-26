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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import me.him188.ani.app.platform.LanServiceInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TvRemoteNearbyTest {
    private val tv = NearbyTv(id = "abc", name = "Living Room", ip = "192.168.1.5", port = 41892)

    /** 发出去的请求 (路径?参数); 问请求在不在与交码同时在发, 用原子的方式记 */
    private val sent = MutableStateFlow(emptyList<String>())
    private val requests: List<String> get() = sent.value

    private fun nearby(
        account: TvPairingAccount? = null,
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) = TvRemoteNearby(
        browser = { null },
        account = { account },
        newClient = {
            HttpClient(
                MockEngine { request ->
                    sent.update { it + (request.url.encodedPath + "?" + request.url.encodedQuery) }
                    handler(request)
                },
            ) { install(HttpTimeout) }
        },
    )

    /** 请求有超时、问结果之间要等: 换到真实时间上跑 (同 TvRemoteConsoleTest) */
    private suspend fun <T> real(block: suspend () -> T): T = withContext(Dispatchers.Default) { block() }

    private fun noCodes(): Channel<String> = Channel(Channel.CONFLATED)

    @Test
    fun `services without an id are skipped and the address comes from the TXT record`() {
        val tvs = TvRemoteNearby.nearbyTvsOf(
            listOf(
                LanServiceInfo(host = null, port = 0, txt = mapOf("id" to "b", "name" to "Bedroom", "ip" to "10.0.0.2", "port" to "41893")),
                LanServiceInfo(host = "10.0.0.9", port = 41892, txt = mapOf("id" to "a")),
                LanServiceInfo(host = "10.0.0.3", port = 41892, txt = mapOf("name" to "No id")),
                LanServiceInfo(host = null, port = 0, txt = mapOf("id" to "b", "ip" to "10.0.0.2", "port" to "41893")),
                LanServiceInfo(host = null, port = 0, txt = mapOf("id" to "c", "name" to "iPad", "ip" to "10.0.0.4", "port" to "8792", "kind" to "sync")),
            ),
        )
        assertEquals(
            listOf(
                NearbyTv("a", "", "10.0.0.9", 41892),
                NearbyTv("b", "Bedroom", "10.0.0.2", 41893),
                NearbyTv("c", "iPad", "10.0.0.4", 8792, syncOnly = true),
            ),
            tvs,
        )
    }

    @Test
    fun `a wrong code is reported and the right one gives the console root`() = runTest {
        val progress = MutableStateFlow(emptyList<TvPairingProgress>())
        val codes = noCodes()
        codes.trySend("0000")
        val outcome = real {
            nearby(account = TvPairingAccount(7, "sai")) { request ->
                when (request.url.encodedPath) {
                    "/izuko-pair" -> respond("""{"request":"r1"}""")
                    "/izuko-pair-code" -> if (request.url.parameters["code"] == "1234") {
                        respond("""{"state":"allowed","token":"tok"}""")
                    } else {
                        respond("""{"state":"wrong"}""")
                    }

                    else -> respond("""{"state":"waiting","away":false}""")
                }
            }.pair(tv, "My Phone", codes) { p ->
                progress.update { it + p }
                // 不对: 像手机上那样重新输一个
                if (p == TvPairingProgress.WrongCode) codes.trySend("1234")
            }
        }
        assertEquals(TvPairingOutcome.Allowed("http://192.168.1.5:41892/tok/"), outcome)
        assertTrue(TvPairingProgress.WrongCode in progress.value, progress.value.toString())
        val ask = requests.first()
        assertTrue(ask.contains("device=My%20Phone") || ask.contains("device=My+Phone"), ask)
        assertTrue(ask.contains("account_id=7") && ask.contains("account_name=sai"), ask)
        // 有结果了不撤回
        assertTrue(requests.none { it.contains("cancel=1") }, requests.toString())
    }

    @Test
    fun `while the TV refuses codes for a moment the same code is sent again after the wait`() = runTest {
        val codes = noCodes()
        codes.trySend("1234")
        var submissions = 0
        val outcome = real {
            nearby { request ->
                when (request.url.encodedPath) {
                    "/izuko-pair" -> respond("""{"request":"r1"}""")
                    "/izuko-pair-code" -> if (++submissions == 1) {
                        respond("""{"state":"wait","retryAfter":150}""")
                    } else {
                        respond("""{"state":"allowed","token":"tok"}""")
                    }

                    else -> respond("""{"state":"waiting","away":true}""")
                }
            }.pair(tv, "P", codes) {}
        }
        assertEquals(TvPairingOutcome.Allowed("http://192.168.1.5:41892/tok/"), outcome)
        val submitted = requests.filter { it.startsWith("/izuko-pair-code?") }
        assertEquals(2, submitted.size, submitted.toString())
        assertTrue(submitted.all { it.contains("code=1234") }, submitted.toString())
    }

    @Test
    fun `cancelled on the TV and Izuko away are reported without withdrawing`() = runTest {
        val progress = MutableStateFlow(emptyList<TvPairingProgress>())
        var polls = 0
        val outcome = real {
            nearby { request ->
                when (request.url.encodedPath) {
                    "/izuko-pair" -> respond("""{"request":"r1"}""")
                    else -> if (++polls == 1) respond("""{"state":"waiting","away":true}""") else respond("""{"state":"denied"}""")
                }
            }.pair(tv, "P", noCodes()) { p -> progress.update { it + p } }
        }
        assertEquals(TvPairingOutcome.Cancelled, outcome)
        assertTrue(TvPairingProgress.Waiting(away = true) in progress.value, progress.value.toString())
        assertTrue(requests.none { it.contains("cancel=1") }, requests.toString())
        // 没登录不报账号
        assertTrue(requests.none { it.contains("account_id") }, requests.toString())
    }

    @Test
    fun `a busy TV and an old TV are told apart`() = runTest {
        assertEquals(TvPairingOutcome.Busy, real { nearby { respond("""{"state":"busy"}""") }.pair(tv, "P", noCodes()) {} })
        assertEquals(TvPairingOutcome.Outdated, real { nearby { respond("", HttpStatusCode.NotFound) }.pair(tv, "P", noCodes()) {} })
        assertEquals(TvPairingOutcome.Unreachable, real { nearby { throw IOException("refused") }.pair(tv, "P", noCodes()) {} })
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
                val job = async { n.pair(tv, "P", noCodes()) {} }
                waiting.await()
                job.cancel()
                job.join()
            }
        }
        assertTrue(requests.any { it.startsWith("/izuko-pair?") && it.contains("cancel=1") }, requests.toString())
    }

    @Test
    fun `a pairing that ended allowed without a token waits for the full result`() = runTest {
        // 交码那一下的回包丢了, 重试时电视说「已经配上了」却不带 token (请求已经结束): 等问结果那边带着 token 的
        var results = 0
        val codes = noCodes()
        codes.trySend("1234")
        val outcome = real {
            nearby { request ->
                when (request.url.encodedPath) {
                    "/izuko-pair" -> respond("""{"request":"r1"}""")
                    "/izuko-pair-code" -> respond("""{"state":"allowed"}""")
                    else -> if (++results < 3) respond("""{"state":"waiting","away":false}""") else respond("""{"state":"allowed","token":"tok"}""")
                }
            }.pair(tv, "P", codes) {}
        }
        assertEquals(TvPairingOutcome.Allowed("http://192.168.1.5:41892/tok/"), outcome)
    }

    @Test
    fun `cancelling before the TV answers the request still withdraws it`() = runTest {
        val asked = CompletableDeferred<Unit>()
        real {
            coroutineScope {
                val n = nearby { request ->
                    if (request.url.encodedQuery.contains("cancel=1")) {
                        respond("""{"state":"denied"}""")
                    } else {
                        // 发起那一下电视还没回 (或回包丢了) 时手机上就点了取消
                        asked.complete(Unit)
                        awaitCancellation()
                    }
                }
                val job = async { n.pair(tv, "P", noCodes()) {} }
                asked.await()
                job.cancel()
                job.join()
            }
        }
        assertTrue(requests.any { it.startsWith("/izuko-pair?") && it.contains("cancel=1") }, requests.toString())
    }
}
