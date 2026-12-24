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
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class TvRemoteWatchTest {
    /** 电视在播第 12 部第 34 集 (播放页在前台) */
    private val playing = """
        {"available":true,"background":false,"subjectId":12,"title":"This","episode":"Ep 34","v":"3","device":"TV",
         "playback":{"status":"ready","playWhenReady":true,"buffering":false,"subjectId":12,"episodeId":34,
                     "playing":true,"position":1000,"duration":1420000,"speed":1.0}}
    """.trimIndent()

    /** 电视上没有播放器 */
    private val idle = """{"available":false,"v":"1"}"""

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun snapshot(json: String) = TvPlayerSnapshot.parse(Json.parseToJsonElement(json).jsonObject, null)

    @Test
    fun `the episode on the TV is followed only while the TV has a player`() {
        val root = "http://192.168.1.5:41894/watch-a/"
        assertNull(TvRemoteWatch.followTarget(root, snapshot(idle)))
        assertEquals(12 to 34, TvRemoteWatch.followTarget(root, snapshot(playing)))
        // 退出播放页后留着的后台会话也算电视上有播放器
        assertEquals(12 to 34, TvRemoteWatch.followTarget(root, snapshot(playing.replace("\"background\":false", "\"background\":true"))))
    }

    @Test
    fun `the episode just closed on the phone is not followed again until the TV moves on`() {
        val root = "http://192.168.1.5:41894/watch-b/"
        TvRemoteWatch.dismiss(root, 12, 34)
        // 电视还没关掉 (播放器退场要一会儿): 不跟回来
        assertNull(TvRemoteWatch.followTarget(root, snapshot(playing)))
        // 别的电视不受影响
        assertEquals(12 to 34, TvRemoteWatch.followTarget("http://192.168.1.6:41894/other/", snapshot(playing)))
        // 电视上的播放器没了之后再播这一集, 照样跟
        assertNull(TvRemoteWatch.followTarget(root, snapshot(idle)))
        assertEquals(12 to 34, TvRemoteWatch.followTarget(root, snapshot(playing)))
    }

    @Test
    fun `another episode on the TV is followed even right after closing one`() {
        val root = "http://192.168.1.5:41894/watch-c/"
        TvRemoteWatch.dismiss(root, 12, 33)
        assertEquals(12 to 34, TvRemoteWatch.followTarget(root, snapshot(playing)))
    }

    @Test
    fun `a close the TV did not carry out lets the phone follow the episode again`() = runTest {
        val root = "http://192.168.1.5:41894/watch-e/"
        // 电视没关掉 (播放页没退出): 回拒绝
        val engine = MockEngine { respond("""{"ok":false,"message":"left on"}""", headers = jsonHeaders) }
        val console = TvRemoteConsole(root, HttpClient(engine) { install(HttpTimeout) })
        withContext(Dispatchers.Default) { TvRemoteWatch.closeOnTv(console, 12, 34).join() }
        // 电视还在放这一集: 手机照实跟回来
        assertEquals(12 to 34, TvRemoteWatch.followTarget(root, snapshot(playing)))
    }

    @Test
    fun `a close the TV carried out keeps the episode from being followed`() = runTest {
        val root = "http://192.168.1.5:41894/watch-f/"
        val engine = MockEngine { respond("""{"ok":true,"message":"closed"}""", headers = jsonHeaders) }
        val console = TvRemoteConsole(root, HttpClient(engine) { install(HttpTimeout) })
        withContext(Dispatchers.Default) { TvRemoteWatch.closeOnTv(console, 12, 34).join() }
        // 电视的播放器退场前读到的还是这一集: 不跟回来
        assertNull(TvRemoteWatch.followTarget(root, snapshot(playing)))
    }

    @Test
    fun `a TV without the close endpoint is reported as too old`() = runTest {
        val root = "http://192.168.1.5:41894/watch-g/"
        val engine = MockEngine { request ->
            when {
                request.url.encodedPath.endsWith("api/player/close") -> respond("", HttpStatusCode.NotFound)
                // 核对 token: 是这台电视
                else -> respond("""{"seq":1}""", headers = jsonHeaders)
            }
        }
        val console = TvRemoteConsole(root, HttpClient(engine) { install(HttpTimeout) })
        val failure = async(Dispatchers.Default) { TvRemoteWatch.closeFailures.first() }
        withContext(Dispatchers.Default) {
            // 等收的那一头先订上
            delay(100)
            TvRemoteWatch.closeOnTv(console, 12, 34).join()
        }
        assertEquals(TvRemoteWatch.CloseFailure.Outdated, withContext(Dispatchers.Default) { withTimeout(5.seconds) { failure.await() } })
        assertEquals(12 to 34, TvRemoteWatch.followTarget(root, snapshot(playing)))
    }

    @Test
    fun `asking what is on the TV answers once with its episode or nothing`() = runTest {
        fun console(token: String, json: String?) = TvRemoteConsole(
            "http://192.168.1.5:41894/$token/",
            HttpClient(MockEngine { if (json != null) respond(json, headers = jsonHeaders) else respond("", HttpStatusCode.InternalServerError) }) { install(HttpTimeout) },
        )
        withContext(Dispatchers.Default) {
            assertEquals(12 to 34, TvRemoteWatch.showingOn(console("ask-a", playing)))
            assertNull(TvRemoteWatch.showingOn(console("ask-b", idle)))
            assertNull(TvRemoteWatch.showingOn(console("ask-c", null)))
        }
    }

    @Test
    fun `watching reports the episode once the TV starts playing`() = runTest {
        var reads = 0
        val engine = MockEngine {
            reads++
            respond(if (reads < 3) idle else playing)
        }
        val console = TvRemoteConsole("http://192.168.1.5:41894/watch-d/", HttpClient(engine) { install(HttpTimeout) })
        var followed: Pair<Int, Int>? = null
        // 读电视有真实的间隔: 换到真实时间上跑
        withContext(Dispatchers.Default) {
            withTimeout(10.seconds) { TvRemoteWatch.watch(console) { s, e -> followed = s to e } }
        }
        assertEquals(12 to 34, followed)
        assertEquals(3, reads)
    }
}
