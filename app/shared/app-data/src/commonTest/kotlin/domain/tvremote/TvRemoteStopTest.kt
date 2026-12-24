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
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.him188.ani.app.domain.tvremote.TvRemoteStop.pauseEpisode
import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** 切走时让电视停下 ([TvRemoteStop]), 与连着切时进度怎么一路传下去 ([TvRemoteHandoff]) */
class TvRemoteStopTest {
    private val pages = mutableListOf<TvRemoteHandoff.Page>()

    /** 假电视: 每次读回 [state] 此刻的样子, 收到的操作记进 [posts]; 收到暂停就真的停下 */
    private class FakeTv(@Volatile var state: String) {
        val posts = MutableStateFlow<List<String>>(emptyList())
        val console = TvRemoteConsole(
            ROOT,
            HttpClient(
                MockEngine { request ->
                    if (request.method == HttpMethod.Post) {
                        val form = (request.body as FormDataContent).formData.entries().joinToString("&") { (k, v) -> "$k=${v.single()}" }
                        posts.update { it + "${request.url.encodedPath.substringAfterLast("/")}?$form" }
                        if (form == "action=pause") state = state.replace("\"playWhenReady\":true", "\"playWhenReady\":false")
                        respond("""{"ok":true,"message":""}""")
                    } else {
                        respond(state)
                    }
                },
            ) { install(HttpTimeout) },
        )
    }

    @AfterTest
    fun cleanup() {
        pages.forEach { TvRemoteHandoff.detach(it) }
        TvRemoteHandoff.takeOver(SUBJECT, root = "cleanup")
    }

    @Test
    fun `a TV playing the episode is paused at once`() = runTest {
        val tv = FakeTv(tvState(EPISODE, "ready", playing = true))
        realTime { withTimeout(5.seconds) { tv.console.pauseEpisode(SUBJECT to EPISODE, starting = false) } }
        assertEquals(listOf(PAUSE), tv.posts.value)
    }

    @Test
    fun `a TV showing something else is left alone`() = runTest {
        val tv = FakeTv(tvState(OTHER_EPISODE, "ready", playing = true))
        realTime { withTimeout(5.seconds) { tv.console.pauseEpisode(SUBJECT to EPISODE, starting = false) } }
        assertEquals(emptyList(), tv.posts.value)
    }

    @Test
    fun `an episode the TV is still switching to is paused once it starts`() = runTest {
        val tv = FakeTv(tvState(OTHER_EPISODE, "ready", playing = true))
        realTime {
            val job = Job()
            val stopping = CoroutineScope(coroutineContext + job).launch { tv.console.pauseEpisode(SUBJECT to EPISODE, starting = true) }
            delay(700.milliseconds)
            // 还是原来那一集: 不动它
            assertEquals(emptyList(), tv.posts.value)
            tv.state = tvState(EPISODE, "ready", playing = true)
            withTimeout(5.seconds) { tv.posts.first { it.isNotEmpty() } }
            stopping.join()
            job.cancel()
        }
        assertEquals(listOf(PAUSE), tv.posts.value)
    }

    @Test
    fun `an episode the TV keeps loading is paused once it starts however long it takes`() = runTest {
        val tv = FakeTv(tvState(EPISODE, "idle", playing = false))
        realTime {
            val job = Job()
            val stopping = CoroutineScope(coroutineContext + job).launch {
                tv.console.pauseEpisode(SUBJECT to EPISODE, starting = false, startWait = 600.milliseconds)
            }
            // 早就过了等它换过来的时间, 还在装
            delay(3.seconds)
            assertEquals(emptyList(), tv.posts.value)
            tv.state = tvState(EPISODE, "ready", playing = true)
            withTimeout(5.seconds) { tv.posts.first { it.isNotEmpty() } }
            stopping.join()
            job.cancel()
        }
        assertEquals(listOf(PAUSE), tv.posts.value)
    }

    @Test
    fun `waiting ends when the TV leaves the episode it was loading`() = runTest {
        val tv = FakeTv(tvState(EPISODE, "opening", playing = false))
        realTime {
            val job = Job()
            val stopping = CoroutineScope(coroutineContext + job).launch {
                tv.console.pauseEpisode(SUBJECT to EPISODE, starting = false, startWait = 600.milliseconds)
            }
            delay(1.seconds)
            tv.state = tvState(OTHER_EPISODE, "ready", playing = true)
            withTimeout(6.seconds) { stopping.join() }
            job.cancel()
        }
        assertEquals(emptyList(), tv.posts.value)
    }

    @Test
    fun `the previous episode the TV still plays is paused when the phone has just picked another`() = runTest {
        val tv = FakeTv(tvState(OTHER_EPISODE, "ready", playing = true))
        realTime { withTimeout(5.seconds) { tv.console.pauseEpisode(SUBJECT to EPISODE, starting = false, previous = SUBJECT to OTHER_EPISODE) } }
        assertEquals(listOf(PAUSE), tv.posts.value)
    }

    @Test
    fun `quick toggles pass the position and the play state on`() = runTest {
        val tv = FakeTv(tvState(OTHER_EPISODE, "ready", playing = false))
        realTime {
            val job = Job()
            val player = TvRemotePlayer(tv.console, job, Dispatchers.Default)
            try {
                player.endSwitch(SUBJECT, EPISODE)
                player.startAt = TvRemoteHandoff.Progress(EPISODE, 600_000L, playing = true)
                TvRemoteHandoff.Page(SUBJECT, player) { EPISODE }.also {
                    pages += it
                    TvRemoteHandoff.attach(it)
                }
                // 电视还没播起来就又切回手机: 交回当初交给它的那份, 不是电视自己的进度
                assertTrue(TvRemoteHandoff.isPlaying(SUBJECT, EPISODE, player))
                assertEquals(TvRemoteHandoff.Progress(EPISODE, 600_000L, playing = true), TvRemoteHandoff.takeOver(SUBJECT, root = null))
            } finally {
                player.close()
                job.cancel()
            }
        }
    }

    @Test
    fun `a TV still loading another episode counts as playing and a paused one does not`() = runTest {
        for ((state, playing) in listOf(
            tvState(OTHER_EPISODE, "idle", playing = false) to true,
            tvState(OTHER_EPISODE, "opening", playing = false) to true,
            tvState(OTHER_EPISODE, "ready", playing = true) to true,
            tvState(OTHER_EPISODE, "ready", playing = false) to false,
            tvState(EPISODE, "ready", playing = false) to false,
        )) realTime {
            val job = Job()
            val player = TvRemotePlayer(FakeTv(state).console, job, Dispatchers.Default)
            try {
                player.endSwitch(SUBJECT, EPISODE)
                withTimeout(5.seconds) { player.snapshot.first { it != null } }
                withTimeout(5.seconds) { player.reachable.first { it == true } }
                delay(100.milliseconds)
                assertEquals(playing, TvRemoteHandoff.isPlaying(SUBJECT, EPISODE, player), state)
            } finally {
                player.close()
                job.cancel()
            }
        }
    }

    @Test
    fun `pausing on the phone before the TV has started is kept`() = runTest {
        val tv = FakeTv(tvState(OTHER_EPISODE, "ready", playing = false))
        realTime {
            val job = Job()
            val player = TvRemotePlayer(tv.console, job, Dispatchers.Default)
            try {
                player.endSwitch(SUBJECT, EPISODE)
                player.startAt = TvRemoteHandoff.Progress(EPISODE, 600_000L, playing = true)
                player.pause()
                assertEquals(TvRemoteHandoff.Progress(EPISODE, 600_000L, playing = false), player.startAt)
            } finally {
                player.close()
                job.cancel()
            }
        }
    }

    private suspend fun realTime(block: suspend CoroutineScope.() -> Unit) = withContext(Dispatchers.Default, block)

    private companion object {
        const val ROOT = "http://192.168.1.5:41894/abcd2345ef/"
        const val SUBJECT = 400603
        const val EPISODE = 1_234_570
        const val OTHER_EPISODE = 1_234_571
        const val PAUSE = "control?action=pause"

        fun tvState(episodeId: Int, status: String, playing: Boolean) = """
            {"available":true,"background":false,"subjectId":$SUBJECT,"title":"T","episode":"E","v":"1","device":"TV",
             "playback":{"status":"$status","playWhenReady":$playing,"buffering":false,"subjectId":$SUBJECT,"episodeId":$episodeId,
                         "playing":$playing,"position":1000,"duration":1420000,"speed":1.0}}
        """.trimIndent()
    }
}
