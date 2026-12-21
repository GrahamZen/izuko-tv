/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import me.him188.ani.app.ui.foundation.playback.PlaybackProgress
import kotlin.test.Test
import kotlin.test.assertEquals

class TouchPhoneAccessoryPreviewLinesTest {
    @Test
    fun `status line carries position and duration`() {
        assertEquals(
            listOf("EP 3 · Title", "Continue · 12:34 / 23:40"),
            touchPhoneAccessoryPreviewLines("EP 3 · Title", "Continue", PlaybackProgress(754_000, 1_420_000)),
        )
    }

    @Test
    fun `unknown duration writes only the position`() {
        assertEquals(
            listOf("EP 3", "Playing · 01:05"),
            touchPhoneAccessoryPreviewLines("EP 3", "Playing", PlaybackProgress(65_000, 0)),
        )
    }

    @Test
    fun `no progress writes only the status`() {
        assertEquals(listOf("EP 4", "Start"), touchPhoneAccessoryPreviewLines("EP 4", "Start", null))
    }

    @Test
    fun `blank lines are dropped`() {
        assertEquals(listOf("00:30"), touchPhoneAccessoryPreviewLines("", "", PlaybackProgress(30_000, 0)))
        assertEquals(emptyList(), touchPhoneAccessoryPreviewLines("", "", null))
    }
}
