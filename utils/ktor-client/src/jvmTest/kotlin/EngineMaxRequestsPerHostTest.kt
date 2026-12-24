/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.utils.ktor

import com.sun.net.httpserver.HttpServer
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readByte
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class EngineMaxRequestsPerHostTest {
    /** 每个还没收完的回应占着一个线程; 占的不能是 Dispatchers.IO 全应用共用的那些. */
    @Test
    fun `responses still being received leave Dispatchers IO free`() = runBlocking {
        val finish = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 256).apply {
            executor = Executors.newCachedThreadPool()
            createContext("/") { exchange ->
                exchange.sendResponseHeaders(200, 2)
                exchange.responseBody.use {
                    it.write(1)
                    it.flush()
                    finish.await(30, TimeUnit.SECONDS)
                    it.write(2)
                }
            }
            start()
        }
        val client = createDefaultHttpClient { engineMaxRequestsPerHost(SLOW_RESPONSES) }
        try {
            val started = AtomicInteger()
            val downloads = List(SLOW_RESPONSES) {
                async(Dispatchers.Default) {
                    client.prepareGet("http://127.0.0.1:${server.address.port}/").execute { response ->
                        val channel = response.bodyAsChannel()
                        channel.readByte()
                        started.incrementAndGet()
                        channel.readByte()
                    }
                }
            }
            try {
                withTimeoutOrNull(10.seconds) { while (started.get() < SLOW_RESPONSES) delay(20.milliseconds) }
                assertEquals(SLOW_RESPONSES, started.get(), "all responses are being received")
                withTimeout(5.seconds) { withContext(Dispatchers.IO) {} }
            } finally {
                finish.countDown()
            }
            assertEquals(List(SLOW_RESPONSES) { 2.toByte() }, downloads.awaitAll())
        } finally {
            client.close()
            server.stop(0)
        }
    }

    private companion object {
        // 占满 Dispatchers.IO 所需的个数
        val SLOW_RESPONSES = maxOf(64, Runtime.getRuntime().availableProcessors())
    }
}
