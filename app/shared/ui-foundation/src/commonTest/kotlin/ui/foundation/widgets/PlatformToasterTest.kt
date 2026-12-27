/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import me.him188.ani.app.platform.PlatformToast
import me.him188.ani.app.platform.PlatformToastTap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PlatformToasterTest {
    private class RecordingPlatformToast : PlatformToast {
        val shown = mutableListOf<Pair<String, PlatformToastTap?>>()
        override fun show(text: String, onTap: PlatformToastTap?) {
            shown += text to onTap
        }
    }

    @Test
    fun `a plain toast is shown without a tap action`() {
        val platform = RecordingPlatformToast()
        PlatformToaster(platform).toast("copied")
        val (text, tap) = platform.shown.single()
        assertEquals("copied", text)
        assertNull(tap)
    }

    @Test
    fun `a toast with an action passes a tap that runs the action`() {
        val platform = RecordingPlatformToast()
        var clicks = 0
        PlatformToaster(platform).toastWithAction("ready", "open") { clicks++ }
        val (text, tap) = platform.shown.single()
        assertEquals("ready", text)
        assertNotNull(tap).onTap()
        assertEquals(1, clicks)
    }
}
