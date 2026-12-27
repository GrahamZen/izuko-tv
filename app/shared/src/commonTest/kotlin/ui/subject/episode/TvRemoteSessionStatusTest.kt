/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.him188.ani.app.domain.player.VideoLoadingState
import me.him188.ani.app.ui.foundation.playback.PlaybackPreparingStage
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionStatus
import me.him188.ani.app.ui.foundation.playback.TvPlaybackStep
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [tvRemoteSessionStatus]: 接电视的会话在动作面板上照电视的来, 不照手机这边停着的选源流水线.
 */
class TvRemoteSessionStatusTest {
    private val host = "192.168.1.20:41894"

    private fun status(
        reachable: Boolean? = true,
        onPage: Boolean = true,
        session: JsonObject? = null,
        playerError: Boolean = false,
        background: Boolean = false,
        awaitingSwitch: Boolean = true,
        tvTitle: String? = null,
    ) = tvRemoteSessionStatus(reachable, onPage, session, playerError, host, background, awaitingSwitch, tvTitle)

    /** 电视那边写进 `session` 的样子: 给网页的三项加上码 */
    private fun sessionOf(status: PlaybackSessionStatus) = JsonObject(
        mapOf("kind" to JsonPrimitive("busy"), "label" to JsonPrimitive("x"), "text" to JsonPrimitive("y")) +
                tvRemoteSessionCode(status),
    )

    @Test
    fun `unreachable TV is reported with its host`() {
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.Unreachable, host), status(reachable = false, onPage = false))
    }

    @Test
    fun `TV not on this episode yet is starting`() {
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.Starting), status(onPage = false))
        // 还没读到电视
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.Starting), status(reachable = null, onPage = false))
    }

    @Test
    fun `TV that moved on to something else is reported with its title`() {
        assertEquals(
            PlaybackSessionStatus.OnTv(TvPlaybackStep.OtherContent, title = "Other show"),
            status(onPage = false, awaitingSwitch = false, tvTitle = "Other show"),
        )
        // 什么也没在播
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.OtherContent), status(onPage = false, awaitingSwitch = false))
    }

    @Test
    fun `TV on this episode without a session step is playing`() {
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.Playing), status())
        assertEquals(PlaybackSessionStatus.PlayerError, status(playerError = true))
    }

    @Test
    fun `session steps from the TV round trip`() {
        val steps = listOf(
            PlaybackSessionStatus.Preparing(PlaybackPreparingStage.SearchingSources, sourcesFinished = 9, sourcesTotal = 14, found = 3),
            PlaybackSessionStatus.Preparing(PlaybackPreparingStage.ResolvingSource),
            PlaybackSessionStatus.Buffering,
            PlaybackSessionStatus.NeedsSelection,
            PlaybackSessionStatus.NoMedia,
            PlaybackSessionStatus.PlayerError,
            PlaybackSessionStatus.LoadFailed(VideoLoadingState.NetworkError),
        )
        for (step in steps) {
            assertEquals(step, status(session = sessionOf(step)))
        }
        // 电视在后台保留着这一集、已就绪
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.Playing), status(session = sessionOf(PlaybackSessionStatus.Ready)))
        // 原因说不出来的加载失败
        assertEquals(
            PlaybackSessionStatus.PlayerError,
            status(session = sessionOf(PlaybackSessionStatus.LoadFailed(VideoLoadingState.UnknownError(IllegalStateException())))),
        )
    }

    @Test
    fun `session without a known code falls back to the player`() {
        val unknown = JsonObject(mapOf("kind" to JsonPrimitive("busy"), "label" to JsonPrimitive("x"), "text" to JsonPrimitive("y")))
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.Playing), status(session = unknown))
        assertEquals(PlaybackSessionStatus.PlayerError, status(session = unknown, playerError = true))
    }

    @Test
    fun `TV that left the player keeps the episode in the background`() {
        val left = PlaybackSessionStatus.OnTv(TvPlaybackStep.LeftPlayer)
        assertEquals(left, status(background = true))
        assertEquals(left, status(background = true, session = sessionOf(PlaybackSessionStatus.Ready)))
        // 后台还在准备 / 出了问题时照电视报的那一步
        assertEquals(PlaybackSessionStatus.Buffering, status(background = true, session = sessionOf(PlaybackSessionStatus.Buffering)))
        assertEquals(PlaybackSessionStatus.PlayerError, status(background = true, playerError = true))
    }

    @Test
    fun `TV step is ignored while the TV is unreachable or elsewhere`() {
        val session = sessionOf(PlaybackSessionStatus.Buffering)
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.Unreachable, host), status(reachable = false, session = session))
        assertEquals(PlaybackSessionStatus.OnTv(TvPlaybackStep.Starting), status(onPage = false, session = session))
    }
}
