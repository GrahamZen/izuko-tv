/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 手机的排法 ([TouchPhoneLayout]) 与手机上有上游手机写法的弹窗照上游 ([forTouchPhone]) */
class TouchPhoneTest {
    private val tvBehavior = AniUiBehavior(panelsAsCenteredDialogs = true, immersiveShell = true)

    @Test
    fun `a narrow touch window opens panels the upstream way and other forms keep centered panels`() = runAniComposeUiTest {
        var width by mutableStateOf(390.dp)
        var touchInput by mutableStateOf(true)
        var result: AniUiBehavior? = null
        setContent {
            val px = with(LocalDensity.current) { IntSize(width.roundToPx(), 844.dp.roundToPx()) }
            CompositionLocalProvider(LocalWindowInfo provides FixedWindowInfo(px)) {
                result = tvBehavior.forTouchPhone(touchInput)
            }
        }

        waitForIdle()
        assertEquals(tvBehavior.copy(panelsAsCenteredDialogs = false), result, "手机: 只换弹窗那一项")

        width = 820.dp
        waitForIdle()
        assertEquals(tvBehavior, result, "平板宽度: 原样")

        width = 390.dp
        touchInput = false
        waitForIdle()
        assertEquals(tvBehavior, result, "遥控器 (不是触屏): 原样")
    }

    @Test
    fun `a phone keeps the phone layout in landscape and with a small interface scale`() {
        fun of(width: Int, height: Int, phoneDevice: Boolean, touchInput: Boolean = true) =
            TouchPhoneLayout.of(touchInput, phoneDevice, DpSize(width.dp, height.dp))
        assertEquals(TouchPhoneLayout(phone = true, upright = true), of(393, 852, phoneDevice = true))
        // 播放页全屏横过来
        assertEquals(TouchPhoneLayout(phone = true, upright = false), of(852, 393, phoneDevice = true))
        // 界面缩放调小: 竖着也宽过 600dp
        assertEquals(TouchPhoneLayout(phone = true, upright = true), of(655, 1420, phoneDevice = true))
        // 平板: 分屏成窄窗口才照手机排
        assertEquals(TouchPhoneLayout(phone = false, upright = false), of(820, 1180, phoneDevice = false))
        assertEquals(TouchPhoneLayout(phone = true, upright = true), of(507, 400, phoneDevice = false))
        assertEquals(TouchPhoneLayout(phone = false, upright = false), of(393, 852, phoneDevice = true, touchInput = false))
    }

    private class FixedWindowInfo(override val containerSize: IntSize) : WindowInfo {
        override val isWindowFocused: Boolean get() = true
    }
}
