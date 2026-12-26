/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(InternalComposeUiApi::class)
class TabletPlayerShortcutsTest {
    private class Recorder : TabletShortcutActions {
        val log = mutableListOf<String>()
        var fastForwarded = false
        var onPicture = true

        override fun perform(shortcut: TabletShortcut) {
            log += shortcut.name
        }

        override fun seek(deltaMillis: Long) {
            log += "seek $deltaMillis"
        }

        override fun beginHold() {
            log += "hold"
        }

        override fun endHold(): Boolean {
            log += "release"
            return fastForwarded
        }

        override fun changeVolume(up: Boolean, fine: Boolean) {
            log += "volume $up $fine"
        }

        override fun pictureFocused() = onPicture
    }

    private val actions = Recorder()
    private val shortcuts = TabletPlayerShortcuts(actions)

    private fun down(key: Key, shift: Boolean = false) = shortcuts.onKey(KeyEvent(key, KeyEventType.KeyDown, isShiftPressed = shift))
    private fun up(key: Key) = shortcuts.onKey(KeyEvent(key, KeyEventType.KeyUp))

    /** 按下再松开, 返回做了什么. */
    private fun press(key: Key, shift: Boolean = false): List<String> {
        actions.log.clear()
        down(key, shift)
        up(key)
        return actions.log.toList()
    }

    @Test
    fun `letters act when released so the key is not typed into what they open`() {
        assertTrue(down(Key.G))
        assertEquals(emptyList(), actions.log)
        up(Key.G)
        assertEquals(listOf("JUMP_TO_TIME"), actions.log)
        assertEquals(listOf("PLAY_PAUSE"), press(Key.Spacebar))
        assertEquals(listOf("PLAY_PAUSE"), press(Key.K))
        assertEquals(listOf("NEXT_EPISODE"), press(Key.PageDown))
        assertEquals(listOf("NEXT_EPISODE"), press(Key.N, shift = true))
        assertEquals(listOf("HELP"), press(Key.Slash, shift = true))
    }

    @Test
    fun `back and letter seeks jump once however long the key is held`() {
        repeat(4) { assertTrue(down(Key.DirectionLeft)) }
        up(Key.DirectionLeft)
        assertEquals(listOf("seek -5000"), actions.log)
        assertEquals(listOf("seek -10000"), press(Key.J))
        assertEquals(listOf("seek 10000"), press(Key.L))
        assertEquals(listOf("seek -5000"), press(Key.DirectionLeft))
    }

    @Test
    fun `right seeks after a short press and only restores the speed after a hold`() {
        assertEquals(listOf("hold", "release", "seek 5000"), press(Key.DirectionRight))

        actions.log.clear()
        actions.fastForwarded = true
        repeat(3) { down(Key.DirectionRight) }
        up(Key.DirectionRight)
        assertEquals(listOf("hold", "release"), actions.log)
    }

    @Test
    fun `shift right skips the opening without speeding up`() {
        assertEquals(listOf("SKIP_OP_ED"), press(Key.DirectionRight, shift = true))
    }

    @Test
    fun `volume follows key repeat and shift makes it fine`() {
        repeat(2) { down(Key.DirectionUp) }
        up(Key.DirectionUp)
        assertEquals(listOf("volume true false", "volume true false"), actions.log)
        assertEquals(listOf("volume false true"), press(Key.DirectionDown, shift = true))
    }

    @Test
    fun `enter toggles full screen on the picture and is left to a focused button`() {
        assertEquals(listOf("FULL_SCREEN"), press(Key.Enter))
        actions.onPicture = false
        actions.log.clear()
        assertFalse(down(Key.Enter))
        assertFalse(up(Key.Enter))
        assertEquals(emptyList(), actions.log)
    }

    @Test
    fun `cancelling a hold restores the speed without seeking`() {
        down(Key.DirectionRight)
        shortcuts.cancel()
        assertEquals(listOf("hold", "release"), actions.log)
        assertFalse(up(Key.DirectionRight))
        assertEquals(listOf("hold", "release"), actions.log)
    }

    @Test
    fun `other keys are left alone and no key means two things`() {
        for (key in listOf(Key.Escape, Key.Back, Key.Tab, Key.DirectionCenter, Key.MediaPlayPause, Key.Q)) assertFalse(down(key))
        val keys = TabletShortcut.entries.flatMap { it.keys }
        assertEquals(keys.size, keys.toSet().size)
    }
}
