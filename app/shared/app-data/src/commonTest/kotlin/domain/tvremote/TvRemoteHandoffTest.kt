/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.tvremote

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.episode.PlaybackStartGate
import org.openani.mediamp.source.UriMediaData
import org.openani.mediamp.test.TestMediampPlayer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvRemoteHandoffTest {
    private val pages = mutableListOf<TvRemoteHandoff.Page>()

    @AfterTest
    fun cleanup() {
        pages.forEach { TvRemoteHandoff.detach(it) }
        // 没被拿走的交出记录清掉, 不留给别的测试
        TvRemoteHandoff.takeOver(SUBJECT, root = "cleanup")
    }

    @Test
    fun `a retained session handed over while its player page is open passes on that it was playing`() = runTest {
        val player = TestMediampPlayer(StandardTestDispatcher(testScheduler))
        player.setMediaData(UriMediaData("https://example.com/ep1.mp4"))
        player.resume()
        player.seekTo(60_000L)
        advanceUntilIdle()
        assertTrue(player.state.value.playWhenReady)
        // 保留会话的播放页还开着: 它登记的播放器与保留会话交出的是同一个
        TvRemoteHandoff.Page(SUBJECT, player) { EPISODE }.also {
            pages += it
            TvRemoteHandoff.attach(it)
        }

        TvRemoteHandoff.offer(SUBJECT, EPISODE, player)
        advanceUntilIdle()
        val progress = TvRemoteHandoff.takeOver(SUBJECT, root = TV)

        assertEquals(TvRemoteHandoff.Progress(EPISODE, 60_000L, playing = true), progress)
        assertFalse(player.state.value.playWhenReady)
    }

    /** 接电视的第 [EPISODE] 集停着或在播 ([playing]) 时切回手机, 回新的本机播放器装好就播之前问的那道门 */
    private fun gateBackOnPhone(playing: Boolean, phone: TestMediampPlayer, episodeId: () -> Int = { EPISODE }): PlaybackStartGate {
        TvRemoteHandoff.handBack(SUBJECT, TvRemoteHandoff.Progress(EPISODE, 60_000L, playing))
        return TvRemoteHandoff.startGate(SUBJECT, phone, episodeId, PlaybackStartGate.Always)
    }

    @Test
    fun `an episode paused on the TV opens paused on the phone once`() = runTest {
        val gate = gateBackOnPhone(playing = false, TestMediampPlayer(StandardTestDispatcher(testScheduler)))
        assertFalse(gate.admit())
        assertTrue(gate.admit())
    }

    @Test
    fun `an episode playing on the TV goes on playing on the phone`() = runTest {
        assertTrue(gateBackOnPhone(playing = true, TestMediampPlayer(StandardTestDispatcher(testScheduler))).admit())
    }

    @Test
    fun `another episode picked on the phone plays`() = runTest {
        assertTrue(gateBackOnPhone(playing = false, TestMediampPlayer(StandardTestDispatcher(testScheduler))) { EPISODE + 1 }.admit())
    }

    @Test
    fun `a player not asked for by the user is marked once and only for its show`() {
        TvRemoteHandoff.followNext(SUBJECT)
        assertTrue(TvRemoteHandoff.takeFollowNext(SUBJECT))
        assertFalse(TvRemoteHandoff.takeFollowNext(SUBJECT))
        TvRemoteHandoff.followNext(SUBJECT + 1)
        assertFalse(TvRemoteHandoff.takeFollowNext(SUBJECT))
        assertFalse(TvRemoteHandoff.takeFollowNext(SUBJECT + 1))
    }

    private companion object {
        const val SUBJECT = 400602
        const val EPISODE = 1_234_567
        const val TV = "http://192.168.1.20:8790"
    }
}
