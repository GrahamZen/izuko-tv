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
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 配对一次互相记住 ([TvPeers]): 几台设备各有自己的 [TvRemoteLink] 与答的那一头, 之间的请求走假的局域网 */
class TvPeersTest {
    private val dir = SystemPaths.createTempDirectory("tv-peers-test")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val devices = mutableListOf<Device>()

    @AfterTest
    fun cleanup() {
        // 等后台写文件的停下再删目录: 还开着的文件在 Windows 上删不掉
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        dir.deleteRecursively()
    }

    /** @param remembers 手机与平板为 true, 电视为 false; [old] = 没有互相记住的旧版本 */
    private inner class Device(val name: String, private val remembers: Boolean = true, private val old: Boolean = false) {
        val host = "10.0.0.${devices.size + 2}"
        val root = "http://$host:8792/token-$name/"
        var online = true

        /** 回不回答身份查询 (连上后靠它问来编号) */
        var tellsId = true

        /** 给别的设备连的服务起来了没有 */
        var serving = true
        private val me = object : TvRemoteSelf {
            override val id = "id-${this@Device.name}"
            override val name = this@Device.name
            override suspend fun root() = this@Device.root.takeIf { serving }
        }
        val link = TvRemoteLink(
            dir.resolve("$name.json"), dir.resolve("$name-known.json"), dir.resolve("$name-prefs.json"), scope,
            self = { me.takeIf { remembers && !old } },
            newClient = { HttpClient(MockEngine { request -> answer(request) }) { install(HttpTimeout) } },
        )
        private val responder = TvPeerResponder({ link }, { remembers })

        init {
            devices += this
        }

        suspend fun respond(request: HttpRequestData): String? = when (request.url.encodedPath.substringAfterLast("token-$name/")) {
            "/${TvRemoteDiscoveryProtocol.PATH_WHOAMI}" -> if (tellsId) """{"app":"izuko","id":"$id"}""" else null
            TvRemoteConsole.PATH_NOTICE -> responder.stateOf(request.url.parameters[TvPeers.PARAM_PEER]).takeUnless { old }
                .let { if (it == null) """{"seq":0}""" else """{"seq":0,"peer":"$it"}""" }

            TvPeers.PATH -> if (old) null else responder.answer((request.body as FormDataContent).formData[TV_SYNC_FIELD]).toString()
            else -> null
        }

        fun knows() = link.known.value.associate { it.name to it.syncOnly }
        val id get() = "id-$name"
    }

    private suspend fun MockRequestHandleScope.answer(request: HttpRequestData) =
        devices.first { it.host == request.url.host }.takeIf { it.online }.let { device ->
            if (device == null) throw IOException("unreachable")
            val body = device.respond(request)
            if (body == null) respond("", HttpStatusCode.NotFound) else respond(body)
        }

    private fun test(block: suspend () -> Unit) = runBlocking { withTimeout(20_000) { block() } }

    private suspend fun Device.untilKnows(expected: Map<String, Boolean>) {
        link.known.first { list -> list.associate { it.name to it.syncOnly } == expected }
    }

    @Test
    fun `pairing on one side makes both remember each other`() = test {
        val phone = Device("phone")
        val tablet = Device("tablet")
        phone.link.addSyncOnly(tablet.root, "tablet", tablet.id)
        assertEquals(true, phone.link.meet(tablet.root))
        assertEquals(mapOf("phone" to true), tablet.knows())
        assertEquals(phone.root, tablet.link.known.value.single().root)
        // 反过来也认得, 不会再多一条
        assertEquals(true, tablet.link.meet(phone.root))
        assertEquals(true, phone.link.meet(tablet.root))
        assertEquals(mapOf("tablet" to true), phone.knows())
        assertEquals(1, tablet.link.known.value.size)
        assertNull(tablet.link.target.value)
    }

    @Test
    fun `a device that is controlled stays controllable when the other side introduces itself first`() = test {
        val phone = Device("phone")
        val tablet = Device("tablet")
        tablet.tellsId = false
        phone.link.connect(tablet.root, "tablet")
        // 平板先来: 手机还没有它的编号
        tablet.link.addSyncOnly(phone.root, "phone", phone.id)
        assertEquals(true, tablet.link.meet(phone.root))
        assertEquals(mapOf("tablet" to false), phone.knows())
        assertEquals(tablet.id, phone.link.known.value.single().tvId)
        assertEquals(tablet.root, phone.link.target.value?.root)
    }

    @Test
    fun `a device that was not reachable itself yet is remembered while it stays connected`() = test {
        val phone = Device("phone")
        val tablet = Device("tablet")
        phone.serving = false
        phone.link.connect(tablet.root, "tablet")
        assertEquals(true, phone.link.meet(tablet.root))
        assertEquals(emptyMap(), tablet.knows())
        phone.serving = true
        val watching = scope.launch { phone.link.appState.collect {} }
        tablet.untilKnows(mapOf("phone" to true))
        watching.cancel()
    }

    @Test
    fun `TVs and old versions neither list phones nor get their address`() = test {
        val phone = Device("phone")
        val tv = Device("tv", remembers = false)
        val old = Device("old", old = true)
        for (device in listOf(tv, old)) {
            phone.link.connect(device.root, device.name)
            assertEquals(true, phone.link.meet(device.root))
            assertEquals(emptyMap(), device.knows())
        }
        phone.link.forget(tv.root)
        assertEquals(mapOf("old" to false), phone.knows())
    }

    @Test
    fun `removing on either side removes both`() = test {
        val phone = Device("phone")
        val tablet = Device("tablet")
        phone.link.connect(tablet.root, "tablet")
        phone.link.known.first { it.single().tvId == tablet.id }
        phone.link.meet(tablet.root)
        tablet.link.forget(phone.root)
        phone.untilKnows(emptyMap())
        assertNull(phone.link.target.value)
    }

    @Test
    fun `a device that was offline is removed the next time it comes`() = test {
        val phone = Device("phone")
        val tablet = Device("tablet")
        phone.link.addSyncOnly(tablet.root, "tablet", tablet.id)
        phone.link.meet(tablet.root)
        phone.online = false
        tablet.link.forget(phone.root)
        phone.online = true
        assertEquals(mapOf("tablet" to true), phone.knows())
        assertEquals(false, phone.link.meet(tablet.root))
        assertEquals(emptyMap(), phone.knows())
        assertEquals(emptyMap(), tablet.knows())
    }

    @Test
    fun `pairing again after a removal works from both sides`() = test {
        val phone = Device("phone")
        val tablet = Device("tablet")
        phone.link.addSyncOnly(tablet.root, "tablet", tablet.id)
        phone.link.meet(tablet.root)
        phone.online = false
        tablet.link.forget(phone.root)
        phone.online = true
        // 手机还没来过, 用户在手机上又连了一次: 平板上删过它的不算数
        phone.link.addSyncOnly(tablet.root, "tablet", tablet.id)
        assertEquals(true, phone.link.meet(tablet.root))
        assertEquals(mapOf("phone" to true), tablet.knows())
        // 删的那一边自己连回去
        tablet.link.forget(phone.root)
        phone.untilKnows(emptyMap())
        tablet.link.addSyncOnly(phone.root, "phone", phone.id)
        assertEquals(true, tablet.link.meet(phone.root))
        assertEquals(mapOf("tablet" to true), phone.knows())
        assertEquals(true, phone.link.meet(tablet.root))
    }

    @Test
    fun `an unreadable or incomplete introduction is refused`() = test {
        val tablet = Device("tablet")
        val responder = TvPeerResponder({ tablet.link }, { true })
        val bad = listOf(null, "{", """{"id":""}""", """{"id":"x","root":"http://10.0.0.9/"}""", """{"id":"x","root":"https://example.com:1/a/b/"}""")
        for (data in bad) assertEquals("""{"ok":false}""", responder.answer(data).toString(), data)
        assertEquals(emptyMap(), tablet.knows())
        assertNull(responder.stateOf(null))
        assertNull(TvPeerResponder({ tablet.link }, { false }).stateOf("id-phone"))
    }
}
