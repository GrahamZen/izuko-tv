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
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TvRemoteConsoleTest {
    private val root = "http://192.168.1.5:41894/abcd2345ef/"

    /** 同应用里的客户端: 4xx / 5xx 默认抛异常 (控制台自己按状态码判断) */
    private fun console(engine: MockEngine) = TvRemoteConsole(root, HttpClient(engine) {
        install(HttpTimeout)
        expectSuccess = true
    })

    /** 请求有超时: runTest 的虚拟时间在等请求时会直接跳到超时, 换到真实时间上跑 */
    private suspend fun <T> real(block: suspend () -> T): T = withContext(Dispatchers.Default) { block() }

    private val full = """
        {"available":true,"background":false,"subjectId":12,"title":"Show","episode":"Ep 3","selectedId":"m1",
         "session":{"kind":"busy","label":"Preparing","text":"3/9 sources"},
         "v":"100",
         "playback":{"status":"ready","playWhenReady":true,"buffering":false,"subjectId":12,"episodeId":34,
                     "playing":true,"position":61000,"duration":1420000,"speed":1.5,"volume":0.5,"muted":false}}
    """.trimIndent()

    @Test
    fun `a full answer is read into a snapshot`() = runTest {
        var url: String? = null
        val s = real {
            console(MockEngine { request ->
                url = request.url.toString()
                respond(full)
            }).player(previous = null)
        }
        assertEquals(root + "api/player", url)
        s!!
        assertEquals("100", s.version)
        assertTrue(s.available)
        assertEquals(12, s.subjectId)
        assertEquals(34, s.episodeId)
        assertEquals("Show", s.title)
        assertEquals("Ep 3", s.episodeText)
        assertEquals("ready", s.status)
        assertTrue(s.playWhenReady)
        assertTrue(s.playing)
        assertEquals(61000, s.positionMillis)
        assertEquals(1420000, s.durationMillis)
        assertEquals(1.5f, s.speed)
        assertEquals("Preparing", s.sessionLabel)
        assertEquals("3/9 sources", s.sessionText)
    }

    @Test
    fun `an unchanged answer keeps the previous content and takes the new progress`() = runTest {
        val first = real { console(MockEngine { respond(full) }).player(previous = null) }!!
        var url: String? = null
        val second = real {
            console(MockEngine { request ->
                url = request.url.toString()
                respond("""{"v":"100","same":true,"playback":{"status":"ready","playWhenReady":false,"subjectId":12,"episodeId":34,"playing":false,"position":65000,"duration":1420000}}""")
            }).player(previous = first)
        }!!
        assertEquals(root + "api/player/wait?v=100&pk=none", url)
        assertSame(first.content, second.content)
        assertEquals("Show", second.title)
        assertEquals(65000, second.positionMillis)
        assertEquals(false, second.playWhenReady)
    }

    @Test
    fun `a TV that is not on the player has no episode`() = runTest {
        val s = real { console(MockEngine { respond("""{"available":false,"reason":"none","v":"7"}""") }).player(previous = null) }!!
        assertEquals(false, s.available)
        assertNull(s.episodeId)
        assertNull(s.status)
    }

    @Test
    fun `a player page still loading reports no episode instead of the placeholder`() = runTest {
        val s = real {
            console(MockEngine { respond("""{"available":true,"v":"2","playback":{"subjectId":12,"episodeId":-1,"playing":false,"position":0,"duration":0}}""") })
                .player(previous = null)
        }!!
        assertEquals(12, s.subjectId)
        assertNull(s.episodeId)
    }

    @Test
    fun `an older TV without the status fields falls back to playing`() = runTest {
        val s = real {
            console(MockEngine { respond("""{"available":true,"v":"1","playback":{"playing":true,"position":1,"duration":2}}""") })
                .player(previous = null)
        }!!
        assertNull(s.status)
        assertTrue(s.playWhenReady)
    }

    @Test
    fun `a file goes in the body and its name in the address`() = runTest {
        var url: String? = null
        var body: ByteArray? = null
        val result = real {
            console(MockEngine { request ->
                url = request.url.toString()
                body = request.body.toByteArray()
                respond("""{"ok":false,"message":"not a danmaku file"}""")
            }).postBytes("api/danmaku/import/file", byteArrayOf(1, 2, 3), "name" to "a b.xml")
        }
        assertEquals(root + "api/danmaku/import/file?name=a+b.xml", url)
        assertEquals(listOf<Byte>(1, 2, 3), body?.toList())
        assertEquals("not a danmaku file", assertIs<TvRemoteResult.Rejected>(result).message)
    }

    @Test
    fun `an unreachable or refusing TV gives no snapshot`() = runTest {
        assertNull(real { console(MockEngine { throw IOException("connect failed") }).player(previous = null) })
        assertNull(real { console(MockEngine { respond("", HttpStatusCode.NotFound) }).player(previous = null) })
    }

    @Test
    fun `a dropped connection is tried once more`() = runTest {
        var calls = 0
        val s = real {
            console(MockEngine {
                calls++
                if (calls == 1) throw IOException("unexpected end of stream")
                respond(full)
            }).player(previous = null)
        }
        assertEquals(2, calls)
        assertEquals("100", s?.version)
    }

    @Test
    fun `an answer of any status counts as reaching the TV and a failed connection does not`() = runTest {
        var answered = 0
        var unreachable = 0
        fun counted(engine: MockEngine) = console(engine).apply {
            onAnswered = { answered++ }
            onUnreachable = { unreachable++ }
        }
        real { counted(MockEngine { respond("", HttpStatusCode.Forbidden) }).player(previous = null) }
        assertEquals(1, answered)
        assertEquals(0, unreachable)
        real { counted(MockEngine { throw IOException("connect failed") }).player(previous = null) }
        assertEquals(1, answered)
        assertEquals(1, unreachable)
    }

    @Test
    fun `later reads wait on the TV with the last key and the phone position`() = runTest {
        val urls = mutableListOf<String>()
        val console = console(MockEngine { request ->
            urls += request.url.toString()
            respond(full.replace("\"speed\":1.5", "\"speed\":1.5,\"pk\":\"k1\""))
        })
        val first = real { console.player(previous = null) }!!
        assertEquals("k1", first.playbackKey)
        real { console.player(previous = first, positionMillis = 62000) }
        assertEquals(root + "api/player", urls[0])
        assertEquals(root + "api/player/wait?v=100&pk=k1&pos=62000", urls[1])
        assertEquals(true, console.longPolling)
    }

    @Test
    fun `an older TV without long polling is read once a second`() = runTest {
        val urls = mutableListOf<String>()
        val console = console(MockEngine { request ->
            urls += request.url.encodedPath
            if (request.url.encodedPath.endsWith("/wait")) respond("", HttpStatusCode.MethodNotAllowed) else respond(full)
        })
        val first = real { console.player(previous = null) }!!
        val second = real { console.player(previous = first, positionMillis = 1) }
        assertEquals("100", second?.version)
        assertEquals(false, console.longPolling)
        assertEquals(listOf("/abcd2345ef/api/player", "/abcd2345ef/api/player/wait", "/abcd2345ef/api/player"), urls)
        // 之后不再试长轮询
        real { console.player(previous = first, positionMillis = 1) }
        assertEquals("/abcd2345ef/api/player", urls.last())
    }

    @Test
    fun `commands are posted as forms and their answers told apart`() = runTest {
        var url: String? = null
        var form: String? = null
        val ok = real {
            console(MockEngine { request ->
                url = request.url.toString()
                form = (request.body as FormDataContent).formData.entries().joinToString("&") { (k, v) -> "$k=${v.single()}" }
                respond("""{"ok":true,"message":""}""")
            }).control("seek", "ms" to "120000")
        }
        assertIs<TvRemoteResult.Ok>(ok)
        assertEquals(root + "api/player/control", url)
        assertEquals("action=seek&ms=120000", form)

        val rejected = real { console(MockEngine { respond("""{"ok":false,"message":"not on the player"}""") }).play(1, 2) }
        assertIs<TvRemoteResult.Rejected>(rejected)
        assertEquals("not on the player", rejected.message)

        val down = real { console(MockEngine { throw IOException("connect failed") }).control("pause") }
        assertSame(TvRemoteResult.Unreachable, down)
    }

    @Test
    fun `an older TV without the remote commands is marked outdated until they work`() = runTest {
        var missing = true
        val console = console(MockEngine {
            if (missing) respond("405 Method Not Allowed", HttpStatusCode.MethodNotAllowed) else respond("""{"ok":true,"message":""}""")
        })
        // 遥控用的接口回 405: 算电视拒绝 (不当成连不上重试), 记下电视太旧
        val refused = real { console.play(1, 2) }
        assertIs<TvRemoteResult.Rejected>(refused)
        assertTrue(console.outdated.value)
        // 网页版控制台本来就有的接口不算
        missing = false
        real { console.control("pause") }
        assertTrue(console.outdated.value)
        // 电视更新了: 遥控用的接口通了就清掉
        assertIs<TvRemoteResult.Ok>(real { console.play(1, 2) })
        assertEquals(false, console.outdated.value)
    }

    @Test
    fun `a device at the address that does not take the token is reported unreachable instead of outdated`() = runTest {
        // 电视换了 IP, 旧地址上是另一台 Izuko: 带这个 token 的路径一律 404
        var unreachable = 0
        val console = console(MockEngine { respond("", HttpStatusCode.NotFound) }).apply { onUnreachable = { unreachable++ } }
        assertSame(TvRemoteResult.Unreachable, real { console.play(1, 2) })
        assertEquals(false, console.outdated.value)
        assertEquals(1, unreachable)
        assertEquals(false, real { console.verifyToken() })
        assertEquals(2, unreachable)
    }

    @Test
    fun `only the TV state answer counts as the bound TV when checking the token`() = runTest {
        // 旧地址上换成了别的服务: 拒绝、出错、回一张网页都不能当成那台电视, 之后的观看记录就不会发过去
        suspend fun check(status: HttpStatusCode, body: String): Pair<Boolean?, Int> {
            var unreachable = 0
            val console = console(MockEngine { respond(body, status) }).apply { onUnreachable = { unreachable++ } }
            return real { console.verifyToken() } to unreachable
        }
        assertEquals(true to 0, check(HttpStatusCode.OK, """{"seq":3,"away":false}"""))
        assertEquals(false to 1, check(HttpStatusCode.OK, "<html><body>router</body></html>"))
        assertEquals(false to 1, check(HttpStatusCode.OK, """{"status":"ok"}"""))
        assertEquals(false to 1, check(HttpStatusCode.Unauthorized, ""))
        assertEquals(false to 1, check(HttpStatusCode.Forbidden, ""))
        assertEquals(null to 0, check(HttpStatusCode.InternalServerError, ""))
    }

    @Test
    fun `a TV that takes the token but lacks a remote command is outdated and the token is checked once`() = runTest {
        val urls = mutableListOf<String>()
        val console = console(MockEngine { request ->
            urls += request.url.encodedPath
            if (request.url.encodedPath.endsWith("/api/notice")) respond("""{"seq":0}""") else respond("", HttpStatusCode.NotFound)
        })
        assertIs<TvRemoteResult.Rejected>(real { console.play(1, 2) })
        assertTrue(console.outdated.value)
        // 刚核对过认得: 再回 404 不再核对
        assertIs<TvRemoteResult.Rejected>(real { console.play(1, 2) })
        assertEquals(listOf("/abcd2345ef/api/player/play", "/abcd2345ef/api/notice", "/abcd2345ef/api/player/play"), urls)
    }

    @Test
    fun `the TV app state comes from the notice poll and picks the front action`() = runTest {
        var url: String? = null
        val state = real {
            console(MockEngine { request ->
                url = request.url.toString()
                respond("""{"seq":0,"away":true,"user":"u1","launchDialog":true,"notices":{"fresh":0,"rev":"r1","items":[]},"frontOn":true,"frontGranted":false,"cachePending":true}""")
            }).appState()
        }
        assertEquals(root + "api/notice", url)
        assertEquals(
            TvAppState(
                away = true, frontOn = true, frontGranted = false, launchDialog = true, cachePending = true, bgRestricted = false,
                noticesMarker = "r1", user = "u1",
            ),
            state,
        )
        assertEquals(TvFrontAction.HowToGrant, state!!.frontAction)
        assertEquals(TvFrontAction.Open, state.copy(frontGranted = true).frontAction)
        assertEquals(TvFrontAction.Enable, state.copy(frontOn = false, frontGranted = true).frontAction)

        assertNull(real { console(MockEngine { throw IOException("connect failed") }).appState() })
    }

    @Test
    fun `closing the launch QR code reports whether it was open`() = runTest {
        var form: String? = null
        val closed = real {
            console(MockEngine { request ->
                form = (request.body as FormDataContent).formData.entries().joinToString("&") { (k, v) -> "$k=${v.single()}" }
                respond("""{"closed":true}""")
            }).closeLaunchDialog(auto = true)
        }
        assertEquals(true, closed)
        assertEquals("auto=1", form)
        assertEquals(false, real { console(MockEngine { respond("""{"closed":false}""") }).closeLaunchDialog(auto = false) })
        assertNull(real { console(MockEngine { throw IOException("connect failed") }).closeLaunchDialog(auto = false) })
    }

    @Test
    fun `closing the player names the episode the phone shows`() = runTest {
        val posts = mutableListOf<String>()
        val console = console(MockEngine { request ->
            val path = request.url.encodedPath.removePrefix("/abcd2345ef/")
            val form = (request.body as? FormDataContent)?.formData?.entries()?.joinToString("&") { (k, v) -> "$k=${v.single()}" }.orEmpty()
            posts += "$path?$form"
            respond("""{"ok":true,"message":"done"}""")
        })
        assertIs<TvRemoteResult.Ok>(real { console.closePlayer(subjectId = 12, episodeId = 34) })
        assertEquals(listOf("api/player/close?subject=12&episode=34"), posts)
    }

    @Test
    fun `a TV playing another episode refuses to close and nothing else is sent`() = runTest {
        val posts = mutableListOf<String>()
        val console = console(MockEngine { request ->
            posts += request.url.encodedPath.removePrefix("/abcd2345ef/")
            respond("""{"ok":false,"message":"not this one"}""")
        })
        val result = assertIs<TvRemoteResult.Rejected>(real { console.closePlayer(subjectId = 12, episodeId = 34) })
        assertEquals("not this one", result.message)
        assertEquals(listOf("api/player/close"), posts)
    }
}
