/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.him188.ani.app.domain.tvremote.NearbyTv
import me.him188.ani.app.domain.tvremote.TvPairingOutcome
import me.him188.ani.app.domain.tvremote.TvRemoteDiscoveryProtocol
import me.him188.ani.app.domain.tvremote.TvRemoteNearby
import me.him188.ani.app.domain.tvremote.TvSyncLoginResponder
import me.him188.ani.app.domain.tvremote.TvSyncResponder
import me.him188.ani.app.domain.tvremote.platformTvRemoteSelf
import me.him188.ani.app.platform.LanServiceInfo
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** iPhone 与 iPad 上给别的设备同步用的小服务 ([SyncOnlyServer]): 真的监听本机端口, 对面是手机那一头的 [TvRemoteNearby] */
class SyncOnlyServerTest {
    private val dir = SystemPaths.createTempDirectory("sync-only-server-test")
    private val advertised = MutableStateFlow<SyncOnlyAdvertisement?>(null)
    private val scopes = mutableListOf<CoroutineScope>()

    @AfterTest
    fun cleanup() = runBlocking {
        scopes.forEach { it.coroutineContext.job.apply { cancel(); join() } }
        dir.deleteRecursively()
    }

    private fun startServer(): SyncOnlyServer {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes += it }
        return SyncOnlyServer(
            SyncOnlyServerConfig(
                dir.resolve("state.json"),
                deviceName = { "My iPad" },
                lanAddress = { "127.0.0.1" },
                inForeground = { true },
                advertise = { advertised.value = it },
                defaultPort = 0,
            ),
            TvSyncResponder(
                store = { error("not signed in here") },
                items = { error("not signed in here") },
                scope,
                picksHere = { true },
                link = { error("no devices here") },
                login = TvSyncLoginResponder(account = { error("not signed in here") }),
            ),
            scope,
        ).apply { start() }
    }

    /** 「电视」面板开着, 直到取消 */
    private fun openPanel(server: SyncOnlyServer): Job = CoroutineScope(Dispatchers.Default).also { scopes += it }.launch { server.discoverable() }

    private suspend fun nearby(): NearbyTv = withTimeout(10_000) { advertised.filterNotNull().first() }
        .let { TvRemoteNearby.nearbyTvsOf(listOf(LanServiceInfo(host = null, port = it.port, txt = it.txt))).single() }

    private fun status(method: String, url: String): Int = (URI(url).toURL().openConnection() as HttpURLConnection).run {
        requestMethod = method
        if (method == "POST") {
            doOutput = true
            outputStream.use { it.write("data={}".encodeToByteArray()) }
        }
        responseCode.also { disconnect() }
    }

    private suspend fun pair(server: SyncOnlyServer, tv: NearbyTv): String {
        val codes = Channel<String>(Channel.CONFLATED)
        val watching = scopes.first().launch {
            codes.send(server.pairing.book.pending.filterNotNull().first().code)
        }
        val outcome = withTimeout(20_000) { TvRemoteNearby(browser = { null }).pair(tv, "My phone", codes) {} }
        watching.cancel()
        return (outcome as TvPairingOutcome.Allowed).root
    }

    @Test
    fun `it is off until the panel opens and stays on once a device has paired`() = runBlocking {
        val server = startServer()
        assertNull(advertised.value)
        val panel = openPanel(server)
        val tv = nearby()
        assertEquals(true to "My iPad", tv.syncOnly to tv.name)
        assertEquals(server.id, tv.id)
        panel.cancel()
        withTimeout(10_000) { advertised.first { it == null } }

        openPanel(server).let { again ->
            val root = pair(server, nearby())
            again.cancel()
            assertEquals(404, status("GET", root + "api/player"))
            assertTrue(advertised.value != null, "配对过: 面板关了也开着")
        }
    }

    @Test
    fun `only the sync interfaces answer and nothing answers without the token`() = runBlocking {
        val server = startServer()
        openPanel(server)
        val root = pair(server, nearby())
        val base = "http://${nearby().hostPort}/"
        assertEquals(200, status("GET", base + TvRemoteDiscoveryProtocol.PATH_WHOAMI))
        for (path in listOf("api/player", "api/logs", "api/settings", "api/notice/x", "")) assertEquals(404, status("GET", root + path), path)
        // 同步的只收 POST; 口令不对的一律没有
        assertEquals(404, status("GET", root + "api/sync"))
        assertNotEquals(404, status("POST", root + "api/sync"))
        assertNotEquals(404, status("POST", root + "api/sync/items"))
        assertEquals(404, status("GET", root + "api/sync/login"))
        assertEquals(200, status("POST", root + "api/sync/login"))
        for (path in listOf("api/sync", "wrong/api/sync", "api/sync/items", "api/sync/login", "wrong/api/sync/login")) assertEquals(404, status("POST", base + path), path)
        assertEquals(404, status("GET", base + "wrong/api/notice"))
    }

    @Test
    fun `handing out the address turns it on for good`() = runBlocking {
        val server = startServer()
        withTimeout(10_000) { while (server.id == null) delay(20) }
        assertNull(advertised.value)
        val self = assertNotNull(platformTvRemoteSelf())
        val root = assertNotNull(self.root())
        assertEquals(server.id, self.id)
        assertTrue(root.startsWith("http://${nearby().hostPort}/"))
        assertNotEquals(404, status("POST", root + "api/sync"))
        assertEquals(404, status("GET", root + "api/sync/device"))
        assertEquals(200, status("POST", root + "api/sync/device"))
    }

    @Test
    fun `the address stays the same after a restart`() = runBlocking {
        val first = startServer()
        openPanel(first)
        val root = pair(first, nearby())
        scopes.forEach { it.coroutineContext.job.apply { cancel(); join() } }
        scopes.clear()
        advertised.value = null
        val second = startServer()
        // 配对过的不用打开面板
        val tv = nearby()
        assertEquals(first.id, second.id)
        assertTrue(root.startsWith("http://${tv.hostPort}/"), "$root / ${tv.hostPort}")
        assertNotEquals(404, status("POST", root + "api/sync"))
    }
}
