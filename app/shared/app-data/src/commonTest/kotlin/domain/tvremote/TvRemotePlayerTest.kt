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
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.openani.mediamp.features.PlaybackSpeed
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class TvRemotePlayerTest {
    private val root = "http://192.168.1.5:41894/abcd2345ef/"

    /** 电视在播别的番 (第 99 部第 1 集), 暂停着 */
    private val otherShow = """
        {"available":true,"background":false,"subjectId":99,"title":"Other","episode":"Ep 1","v":"7","device":"TV",
         "playback":{"status":"ready","playWhenReady":false,"buffering":false,"subjectId":99,"episodeId":1,
                     "playing":false,"position":1000,"duration":1420000,"speed":1.0}}
    """.trimIndent()

    /** 电视在播手机这一页 (第 12 部第 34 集), 选集列表 33 / 34 / 35, 给了两张封面候选 */
    private val thisEpisode = """
        {"available":true,"background":false,"subjectId":12,"title":"This","episode":"Ep 34","v":"3","device":"TV",
         "art":["api/img?u=still","api/img?u=backdrop"],
         "episodes":[{"id":33,"label":"33","current":false},{"id":34,"label":"34","current":true},{"id":35,"label":"35","current":false}],
         "playback":{"status":"ready","playWhenReady":true,"buffering":false,"subjectId":12,"episodeId":34,
                     "playing":true,"position":1000,"duration":1420000,"speed":1.0}}
    """.trimIndent()

    /** 跑一个接着假电视的播放器 (电视回 [state]; 发出去的操作记进 [posts], 取图照 [images]), 播放页是第 12 部第 34 集 */
    private suspend fun withPlayer(
        state: String,
        posts: MutableStateFlow<List<String>> = MutableStateFlow(emptyList()),
        images: Map<String, ByteArray> = emptyMap(),
        sourceOf: suspend (Int) -> String? = { null },
        block: suspend (TvRemotePlayer) -> Unit,
    ) {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath.removePrefix("/abcd2345ef/")
            when {
                request.method == HttpMethod.Post -> {
                    val form = (request.body as FormDataContent).formData.entries().joinToString("&") { (k, v) -> "$k=${v.single()}" }
                    posts.update { it + "$path?$form" }
                    respond("""{"ok":true,"message":""}""")
                }

                path == "api/img" -> images[request.url.parameters["u"]]?.let { respond(it) } ?: respondError(HttpStatusCode.NotFound)
                else -> respond(state)
            }
        }
        val console = TvRemoteConsole(root, HttpClient(engine) { install(HttpTimeout) })
        val job = Job()
        withContext(Dispatchers.Default) {
            val player = TvRemotePlayer(console, job, Dispatchers.Default, sourceOf)
            try {
                player.endSwitch(12, 34)
                withTimeout(5.seconds) { player.snapshot.first { it != null } }
                block(player)
            } finally {
                player.close()
                job.cancel()
            }
        }
    }

    @Test
    fun `previous and next episode follow the TV episode list while it shows this episode`() = runTest {
        val posts = MutableStateFlow<List<String>>(emptyList())
        withPlayer(thisEpisode, posts) { player ->
            player.stepEpisode(1)
            player.stepEpisode(-1)
            withTimeout(5.seconds) { posts.first { it.size >= 2 } }
            assertEquals(listOf("api/player/episode?id=35", "api/player/episode?id=33"), posts.value)
        }
    }

    @Test
    fun `play once shown sends play when the TV is paused on this episode`() = runTest {
        val posts = MutableStateFlow<List<String>>(emptyList())
        val paused = thisEpisode.replace("\"playWhenReady\":true", "\"playWhenReady\":false").replace("\"playing\":true", "\"playing\":false")
        withPlayer(paused, posts) { player ->
            player.playOnceShown(12, 34)
            withTimeout(5.seconds) { posts.first { it.isNotEmpty() } }
            assertEquals(listOf("api/player/control?action=play"), posts.value)
        }
    }

    @Test
    fun `a gesture cannot advertise volume control for a fixed output`() = runTest {
        val posts = MutableStateFlow<List<String>>(emptyList())
        withPlayer(thisEpisode, posts) { player ->
            player.setTvVolume(0.5f)
            assertNull(player.tvVolume.value)
            withTimeout(5.seconds) { posts.first { it.isNotEmpty() } }
            assertNull(player.tvVolume.value)
        }
    }

    @Test
    fun `setting the TV volume to the same level again is sent again`() = runTest {
        val posts = MutableStateFlow<List<String>>(emptyList())
        withPlayer(thisEpisode, posts) { player ->
            player.setTvVolume(0.5f)
            withTimeout(5.seconds) { posts.first { it.isNotEmpty() } }
            // 期间电视的音量可能被别处调过: 手机再调回同一档也要发
            player.setTvVolume(0.5f)
            withTimeout(5.seconds) { posts.first { it.size >= 2 } }
            assertEquals(2, posts.value.count { it.startsWith("api/player/control?") && "action=volume" in it && "v=0.5" in it })
        }
    }

    @Test
    fun `play once shown sends nothing when the TV already plays this episode`() = runTest {
        val posts = MutableStateFlow<List<String>>(emptyList())
        withPlayer(thisEpisode, posts) { player ->
            player.playOnceShown(12, 34)
            delay(300.milliseconds)
            assertEquals(emptyList(), posts.value)
        }
    }

    @Test
    fun `previous and next episode are not sent while the TV shows something else`() = runTest {
        val posts = MutableStateFlow<List<String>>(emptyList())
        val other = otherShow.replace(
            "\"device\":\"TV\",",
            "\"device\":\"TV\",\"episodes\":[{\"id\":1,\"current\":true},{\"id\":2,\"current\":false}],",
        )
        withPlayer(other, posts) { player ->
            player.stepEpisode(1)
            delay(300.milliseconds)
            assertEquals(emptyList(), posts.value)
        }
    }

    @Test
    fun `now playing art tries the TV candidates in order`() = runTest {
        val backdrop = byteArrayOf(1, 2, 3)
        withPlayer(thisEpisode, images = mapOf("backdrop" to backdrop)) { player ->
            // 剧照那张取不到 (404), 用下一张
            val art = withTimeout(5.seconds) { TvRemoteNowPlayingCard.artwork(player).filterNotNull().first() }
            assertContentEquals(backdrop, art)
        }
    }

    private fun snapshot(json: String) = TvPlayerSnapshot.parse(Json.parseToJsonElement(json).jsonObject, null)

    /** 电视上没有播放页 */
    private val idle = """{"available":false,"background":false,"v":"9"}"""

    @Test
    fun `now playing label and art follow the TV and the page only while the TV shows nothing`() {
        val page = TvRemotePlayer.PageLabel(12, 34, "Page title", "34", "Name")
        val other = snapshot(otherShow)
        assertEquals(LabelSource.FromTv("Other", "Ep 1"), labelSource(other, page))
        assertEquals(LabelSource.FromPage("Page title", "34", "Name"), labelSource(snapshot(idle), page))
        assertEquals(LabelSource.Unknown, labelSource(snapshot(idle), page = null))
        assertEquals(ArtSource(99, onTv = true, emptyList()), artSource(other, pageSubjectId = 12))
        assertEquals(ArtSource(12, onTv = false, emptyList()), artSource(snapshot(idle), pageSubjectId = 12))
    }

    @Test
    fun `the phone follows the TV to another show but not back to what it showed before the phone asked`() = runTest {
        val page = 12 to 34
        // 电视一直是别的番: 跟过去
        assertEquals(99 to 1, flowOf(snapshot(otherShow)).awaitTvMovedAway(page, initial = snapshot(thisEpisode)))
        // 手机叫电视播这一集时电视在播别的、之后还停在那上面: 不跟; 电视退出播放页再播回它才跟
        val stale = snapshot(otherShow)
        val sequence = flowOf(stale, stale, snapshot(idle), stale)
        assertEquals(99 to 1, sequence.awaitTvMovedAway(page, initial = stale))
        val staysThere = flow {
            emit(stale)
            emit(stale)
            awaitCancellation()
        }
        assertEquals(null, withTimeoutOrNull(500.milliseconds) { staysThere.awaitTvMovedAway(page, initial = stale) })
        // 同一部番的另一集
        val nextEpisode = snapshot(thisEpisode.replace("\"episodeId\":34", "\"episodeId\":35"))
        assertEquals(12 to 35, flowOf(snapshot(thisEpisode), nextEpisode).awaitTvMovedAway(page, initial = snapshot(thisEpisode)))
    }

    @Test
    fun `play asks the TV for this episode while it shows something else and other commands are not sent`() = runTest {
        val posts = MutableStateFlow<List<String>>(emptyList())
        val engine = MockEngine { request ->
            if (request.method == HttpMethod.Post) {
                val form = (request.body as FormDataContent).formData.entries().joinToString("&") { (k, v) -> "$k=${v.single()}" }
                posts.update { it + (request.url.encodedPath.removePrefix("/abcd2345ef/") + "?" + form) }
                respond("""{"ok":true,"message":""}""")
            } else {
                respond(otherShow)
            }
        }
        val console = TvRemoteConsole(root, HttpClient(engine) { install(HttpTimeout) })
        val job = Job()
        withContext(Dispatchers.Default) {
            val player = TvRemotePlayer(console, job, Dispatchers.Default)
            try {
                // 手机这一页是第 12 部第 34 集
                player.endSwitch(12, 34)
                withTimeout(5.seconds) { player.snapshot.first { it != null } }

                player.pause()
                player.seekTo(60_000)
                player.features[PlaybackSpeed]!!.set(1.5f)
                player.play()
                withTimeout(5.seconds) { posts.first { it.isNotEmpty() } }
                // 等一下, 确认别的操作没有跟着发出去
                delay(300.milliseconds)
                assertEquals(listOf("api/player/play?subject=12&episode=34"), posts.value)
            } finally {
                player.close()
                job.cancel()
            }
        }
    }

    @Test
    fun `asking the TV to play brings the source remembered for that show`() = runTest {
        val posts = MutableStateFlow<List<String>>(emptyList())
        withPlayer(otherShow, posts, sourceOf = { if (it == 12) "remembered" else null }) { player ->
            player.askToPlay(12, 34)
            player.askToPlay(13, 1)
            assertEquals(listOf("api/player/play?subject=12&episode=34&source=remembered", "api/player/play?subject=13&episode=1"), posts.value)
        }
    }

    @Test
    fun `waits for the switch while the TV still reports what it played before`() = runTest {
        withPlayer(otherShow) { player ->
            player.askToPlay(12, 34)
            assertTrue(player.awaitingSwitch(12, 34))
            // 换集前电视自己先报一次变化 (还是原来那一集)、播放页退出那一下: 都还在换
            assertTrue(player.awaitingSwitch(12, 34, snapshot(otherShow.replace("\"v\":\"7\"", "\"v\":\"8\""))))
            assertTrue(player.awaitingSwitch(12, 34, snapshot(idle)))
            // 被别处换到了另一集: 照电视此刻的样子写
            assertFalse(player.awaitingSwitch(12, 34, snapshot(otherShow.replace("\"episodeId\":1", "\"episodeId\":2"))))
            assertFalse(player.awaitingSwitch(12, 35))
        }
    }

    @Test
    fun `switching to another episode drops the progress of the previous one until the TV plays it`() = runTest {
        withPlayer(thisEpisode) { player ->
            withTimeout(5.seconds) { player.currentPositionMillis.first { it >= 1000 } }
            // 手机上点了第 35 集, 电视还在播第 34 集: 进度不能还是第 34 集的 (退出投屏时会被当成第 35 集看到的地方存下)
            player.endSwitch(12, 35)
            assertEquals(0L, player.currentPositionMillis.value)
            delay(1500.milliseconds)
            assertEquals(0L, player.currentPositionMillis.value)
        }
    }

    @Test
    fun `progress stops at the last reading once the TV is lost`() = runTest {
        val down = MutableStateFlow(false)
        val engine = MockEngine {
            if (down.value) throw IOException("TV powered off")
            respond(thisEpisode)
        }
        val console = TvRemoteConsole(root, HttpClient(engine) { install(HttpTimeout) })
        val job = Job()
        withContext(Dispatchers.Default) {
            val player = TvRemotePlayer(console, job, Dispatchers.Default)
            try {
                player.endSwitch(12, 34)
                withTimeout(5.seconds) { player.currentPositionMillis.first { it >= 1000 } }
                down.value = true
                withTimeout(15.seconds) { player.reachable.first { it == false } }
                // 电视断了电: 不再按倍速往前推 (不然一直推到片尾, 退出时存下的是推出来的位置)
                val held = player.currentPositionMillis.value
                delay(1500.milliseconds)
                assertEquals(held, player.currentPositionMillis.value)
            } finally {
                player.close()
                job.cancel()
            }
        }
    }

    @Test
    fun `the TV player is reported gone once it disappears after showing this episode`() = runTest {
        val state = MutableStateFlow(thisEpisode)
        val engine = MockEngine { respond(state.value) }
        val console = TvRemoteConsole(root, HttpClient(engine) { install(HttpTimeout) })
        val job = Job()
        withContext(Dispatchers.Default) {
            val player = TvRemotePlayer(console, job, Dispatchers.Default)
            try {
                player.endSwitch(12, 34)
                withTimeout(5.seconds) { player.snapshot.first { it?.available == true } }
                // 在播时不算没了
                assertEquals(false, withTimeout(5.seconds) { player.tvPlayerGone().first() })
                // 电视上退出播放页又关掉了后台会话: 过一会儿算没了, 跟着它的后台会话据此结束
                state.value = """{"available":false,"v":"9"}"""
                withTimeout(15.seconds) { player.tvPlayerGone().first { it } }
            } finally {
                player.close()
                job.cancel()
            }
        }
    }
}
