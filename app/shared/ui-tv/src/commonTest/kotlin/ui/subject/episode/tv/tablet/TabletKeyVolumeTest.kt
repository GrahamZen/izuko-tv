/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode.tv.tablet

import kotlinx.coroutines.test.runTest
import me.him188.ani.app.videoplayer.ui.gesture.LevelController
import kotlin.test.Test
import kotlin.test.assertEquals

/** 键盘调音量与静音 ([TabletLevelGestures.stepVolume] / [TabletLevelGestures.toggleMute]). */
class TabletKeyVolumeTest {
    private class FakeVolume(private var current: Float, override val levelStep: Float) : LevelController {
        override val level: Float get() = current
        override val range: ClosedRange<Float> = 0f..1f
        override fun setLevel(level: Float) {
            current = level
        }
    }

    private fun check(start: Float, step: Float, block: TabletLevelGestures.(FakeVolume) -> Unit) = runTest {
        val volume = FakeVolume(start, step)
        TabletLevelGestures(brightnessManager = null, volume, scope = backgroundScope).block(volume)
    }

    @Test
    fun `one press moves five percent and shift moves the smallest step`() = check(start = 0.5f, step = 0.01f) { volume ->
        stepVolume(up = true, fine = false)
        assertEquals(0.55f, volume.level, 0.001f)
        stepVolume(up = false, fine = true)
        assertEquals(0.54f, volume.level, 0.001f)
    }

    @Test
    fun `a device with coarse steps moves one of its own steps`() = check(start = 0.5f, step = 0.1f) { volume ->
        stepVolume(up = false, fine = false)
        assertEquals(0.4f, volume.level, 0.001f)
    }

    @Test
    fun `volume stays within the range`() = check(start = 0.98f, step = 0.01f) { volume ->
        stepVolume(up = true, fine = false)
        assertEquals(1f, volume.level)
    }

    @Test
    fun `mute goes to zero and back to the earlier volume`() = check(start = 0.6f, step = 0.01f) { volume ->
        toggleMute()
        assertEquals(0f, volume.level)
        toggleMute()
        assertEquals(0.6f, volume.level, 0.001f)
    }

    @Test
    fun `unmuting a device that was already silent turns it up one press`() = check(start = 0f, step = 0.01f) { volume ->
        toggleMute()
        assertEquals(0.05f, volume.level, 0.001f)
    }
}
