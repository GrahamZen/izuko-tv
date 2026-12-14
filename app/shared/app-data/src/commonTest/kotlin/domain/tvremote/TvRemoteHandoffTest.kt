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

    private companion object {
        const val SUBJECT = 400602
        const val EPISODE = 1_234_567
        const val TV = "http://192.168.1.20:8790"
    }
}
