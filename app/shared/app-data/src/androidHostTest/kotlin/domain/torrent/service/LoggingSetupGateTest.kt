/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.torrent.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** BT 服务进程在后台配日志: 配好以前要写的日志等配好再写, 不丢 ([LoggingSetupGate]) */
class LoggingSetupGateTest {
    @Test
    fun `logs wait until logging is configured in the background and are all written`() = runBlocking {
        val gate = LoggingSetupGate()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val written = CopyOnWriteArrayList<String>()
        val release = CountDownLatch(1)
        gate.configureInBackground {
            release.await(5, TimeUnit.SECONDS)
            written += "configured"
        }
        gate.afterConfigured(scope) { written += "notification up" }
        gate.afterConfigured(scope) { written += "onStartCommand" }
        assertTrue(written.isEmpty(), "配好以前一条都不写")
        release.countDown()
        withTimeout(5_000) { gate.awaitConfigured() }
        withTimeout(5_000) { while (written.size < 3) delay(10) }
        assertEquals("configured", written.first())
        assertEquals(setOf("notification up", "onStartCommand"), written.drop(1).toSet())
        // 配好以后当场写
        gate.afterConfigured(scope) { written += "client bind" }
        assertEquals("client bind", written.last())
        scope.cancel()
    }

    @Test
    fun `without background setup logs are written at once`() {
        val gate = LoggingSetupGate()
        val written = mutableListOf<String>()
        gate.afterConfigured(CoroutineScope(Dispatchers.Unconfined)) { written += "now" }
        assertEquals(listOf("now"), written)
    }
}
