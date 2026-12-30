/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.player.extension

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.videoplayer.link.PlaybackLink
import me.him188.ani.app.videoplayer.link.PlaybackLinks
import me.him188.ani.app.videoplayer.link.RefreshablePlaybackLink
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.PlayerState
import org.openani.mediamp.source.MediaData
import org.openani.mediamp.source.UriMediaData
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 从配对的设备播着时那台没了 ([PairedDeviceGoneExtension]): 几秒内记成接不上; 一直在、只是答得慢的不误认;
 * 缓冲还在涨、暂停着、不是从配对的设备播时不问; 它回来了撤销.
 */
class PairedDeviceGoneExtensionTest {
    private val uri = "http://192.168.1.20:41892/files/v/1/a.mp4"
    private val link = RefreshablePlaybackLink(PlaybackLink(uri, emptyMap())) { null }
    private val mediaData = MutableStateFlow<MediaData?>(null)
    private val state = MutableStateFlow(playing())
    private var buffered = 60_000L

    /** 那台隔多久回话; `null` = 不回话 */
    private var answersAfter: Duration? = 20.milliseconds
    private var asked = 0

    private fun playing(buffering: Boolean = false, playWhenReady: Boolean = true) =
        PlayerState(MediaStatus.Ready, playWhenReady = playWhenReady, isBuffering = buffering)

    private fun TestScope.start(paired: Boolean = true) {
        PlaybackLinks.register(uri, link)
        mediaData.value = UriMediaData(uri)
        val extension = PairedDeviceGoneExtension(
            mediaData = mediaData,
            state = state,
            bufferedPositionMillis = { buffered },
            device = {
                if (!paired) null
                else { timeout ->
                    asked++
                    withTimeoutOrNull(timeout) {
                        delay(answersAfter ?: Duration.INFINITE)
                        true
                    } ?: false
                }
            },
        )
        backgroundScope.launch { extension.watchPlayback() }
        runCurrent()
    }

    @AfterTest
    fun unregister() = PlaybackLinks.unregister(uri, link)

    @Test
    fun `a silent device is found gone within seconds of waiting for data`() = runTest {
        start()
        answersAfter = null
        // 跳到没缓冲的地方
        state.value = playing(buffering = true)
        advanceTimeBy(5.seconds)
        assertFalse(link.unreachable.value)
        advanceTimeBy(1.seconds)
        assertTrue(link.unreachable.value)
    }

    @Test
    fun `a device gone while the buffer still plays is found before it runs out`() = runTest {
        start()
        answersAfter = null
        advanceTimeBy(12.seconds)
        assertTrue(link.unreachable.value)
    }

    @Test
    fun `a device that is there but slow to answer is not taken as gone`() = runTest {
        start()
        // 第一次没等到, 第二次等到了
        answersAfter = PairedDeviceGoneExtension.FIRST_TIMEOUT + 500.milliseconds
        state.value = playing(buffering = true)
        advanceTimeBy(1.minutes)
        assertFalse(link.unreachable.value)
        assertTrue(asked > 2)
    }

    @Test
    fun `a device too busy to answer is not taken as gone while data keeps coming`() = runTest {
        start()
        answersAfter = null
        state.value = playing(buffering = true)
        backgroundScope.launch {
            while (true) {
                delay(1.seconds)
                buffered += 200
            }
        }
        advanceTimeBy(1.minutes)
        assertFalse(link.unreachable.value)
    }

    @Test
    fun `a device that is there is left alone for the whole episode`() = runTest {
        start()
        repeat(20) {
            state.value = playing(buffering = it % 4 == 0)
            advanceTimeBy(1.minutes)
            assertFalse(link.unreachable.value)
        }
    }

    @Test
    fun `it is not asked while the buffer grows or playback is paused`() = runTest {
        backgroundScope.launch {
            while (true) {
                delay(1.seconds)
                buffered += 1_000
            }
        }
        start()
        advanceTimeBy(1.minutes)
        assertEquals(0, asked)

        state.value = playing(playWhenReady = false)
        advanceTimeBy(PairedDeviceGoneExtension.CHECK_INTERVAL * 2)
        val askedBefore = asked
        answersAfter = null
        advanceTimeBy(10.minutes)
        assertEquals(askedBefore, asked)
        assertFalse(link.unreachable.value)
    }

    @Test
    fun `a device that comes back before the switch is played from again and can go again`() = runTest {
        start()
        answersAfter = null
        advanceTimeBy(12.seconds)
        assertTrue(link.unreachable.value)

        answersAfter = 20.milliseconds
        advanceTimeBy(10.seconds)
        assertFalse(link.unreachable.value)

        answersAfter = null
        advanceTimeBy(15.seconds)
        assertTrue(link.unreachable.value)
    }

    @Test
    fun `other sources are not watched`() = runTest {
        start(paired = false)
        state.value = playing(buffering = true)
        advanceTimeBy(1.minutes)
        assertEquals(0, asked)
        assertFalse(link.unreachable.value)
    }
}
