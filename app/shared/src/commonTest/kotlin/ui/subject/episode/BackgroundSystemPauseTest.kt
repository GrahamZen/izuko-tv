/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class BackgroundSystemPauseTest {
    private val foreground = MutableStateFlow(true)
    private val playing = MutableStateFlow(true)
    private val pictureInPicture = MutableStateFlow(0)
    private val clock = TestTimeSource()
    private var counted = 0
    private var pending = false

    private fun TestScope.watch() {
        backgroundScope.launch {
            watchPausesByGoingToBackground(foreground, playing, pictureInPicture, clock) {
                pending = it
                if (it) counted++
            }
        }
        runCurrent()
    }

    @Test
    fun `a pause right after the app went to the background is the system pausing it`() = runTest {
        watch()
        foreground.value = false
        runCurrent()
        clock += 300.milliseconds
        playing.value = false
        runCurrent()
        assertEquals(1, counted)
        // 回来接着播了, 再来一次照样认
        foreground.value = true
        playing.value = true
        runCurrent()
        clock += 5.seconds
        foreground.value = false
        runCurrent()
        playing.value = false
        runCurrent()
        assertEquals(2, counted)
    }

    @Test
    fun `the system pausing just before the app is told it left counts as well`() = runTest {
        watch()
        playing.value = false
        runCurrent()
        clock += 50.milliseconds
        foreground.value = false
        runCurrent()
        assertEquals(1, counted)
    }

    @Test
    fun `playback paused by the user before leaving stays paused`() = runTest {
        watch()
        playing.value = false
        runCurrent()
        clock += 2.seconds
        foreground.value = false
        runCurrent()
        assertEquals(0, counted)
    }

    @Test
    fun `pausing later from the lock screen is not the system pausing it`() = runTest {
        watch()
        foreground.value = false
        runCurrent()
        clock += 20.seconds
        playing.value = false
        runCurrent()
        assertEquals(0, counted)
    }

    @Test
    fun `pausing in the picture in picture window stays paused`() = runTest {
        watch()
        foreground.value = false
        runCurrent()
        pictureInPicture.value = 1
        clock += 1.seconds
        playing.value = false
        runCurrent()
        assertEquals(0, counted)
    }

    @Test
    fun `a pause on the way into picture in picture is forgotten once playback goes on`() = runTest {
        watch()
        foreground.value = false
        runCurrent()
        playing.value = false
        runCurrent()
        assertEquals(true, pending)
        clock += 400.milliseconds
        playing.value = true
        pictureInPicture.value = 1
        runCurrent()
        assertEquals(false, pending)
        // 之后在系统小窗里按的暂停是用户自己停的
        clock += 1.seconds
        playing.value = false
        runCurrent()
        assertEquals(false, pending)
        assertEquals(1, counted)
    }

    @Test
    fun `pausing in the foreground is never counted`() = runTest {
        watch()
        playing.value = false
        runCurrent()
        assertEquals(0, counted)
    }
}
