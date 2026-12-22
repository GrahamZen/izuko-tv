/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.subject.episode.tv.TvPlayerOverlayState
import me.him188.ani.app.videoplayer.videoenhancement.VideoEnhancementController
import me.him188.ani.app.videoplayer.videoenhancement.VideoEnhancementMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** 播放器右上角的画质增强: 点开选档, 控件在菜单开着时不收, 开不起来时说一声. 文字按英文界面找. */
class TabletVideoEnhancementButtonTest {
    private class FakeEnhancement : VideoEnhancementController {
        override val mode = MutableStateFlow(VideoEnhancementMode.OFF)
        override val unavailable = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        override fun setMode(mode: VideoEnhancementMode) {
            this.mode.value = mode
        }

        override fun setViewportSize(width: Int, height: Int) {}
        override fun close() {}
    }

    private val enhancement = FakeEnhancement()
    private val overlay = TvPlayerOverlayState()
    private val toasts = mutableListOf<String>()

    private fun AniComposeUiTest.show(enhancement: VideoEnhancementController?) = setContent {
        CompositionLocalProvider(
            LocalToaster provides object : Toaster {
                override fun toast(text: String) {
                    toasts += text
                }
            },
        ) {
            TabletVideoEnhancementButton(enhancement, overlay, TabletControlSizes.Phone)
        }
    }

    private fun AniComposeUiTest.open() = onNodeWithContentDescription("Video enhancement").performClick()

    @Test
    fun `nothing is drawn where enhancement is not supported`() = runAniComposeUiTest {
        show(null)
        onNodeWithContentDescription("Video enhancement").assertDoesNotExist()
    }

    @Test
    fun `picking an option applies it and closes the menu`() = runAniComposeUiTest {
        show(enhancement)
        open()
        runOnIdle { assertEquals(1, overlay.openPopupCount) }
        val tops = listOf("Prioritize performance", "Highest quality", "Off").map { onNodeWithText(it).getBoundsInRoot().top }
        assertEquals(tops.sorted(), tops)

        onNodeWithText("Highest quality").performClick()
        runOnIdle {
            assertEquals(VideoEnhancementMode.QUALITY, enhancement.mode.value)
            assertEquals(0, overlay.openPopupCount)
        }
        onNodeWithText("Highest quality").assertDoesNotExist()

        open()
        onNodeWithText("Off").performClick()
        runOnIdle { assertEquals(VideoEnhancementMode.OFF, enhancement.mode.value) }
    }

    @Test
    fun `failure is reported only after picking here`() = runAniComposeUiTest {
        show(enhancement)
        runOnIdle { enhancement.unavailable.tryEmit(Unit) }
        runOnIdle { assertEquals(emptyList(), toasts) }

        open()
        onNodeWithText("Prioritize performance").performClick()
        runOnIdle { enhancement.unavailable.tryEmit(Unit) }
        runOnIdle { assertEquals(listOf("Video enhancement isn’t available for this video"), toasts) }
    }
}
