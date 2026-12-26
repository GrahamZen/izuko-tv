/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.ui.progress

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import org.openani.mediamp.test.TestMediampPlayer
import kotlin.test.Test
import kotlin.test.assertEquals

/** 拖动进度条时叫的是最近一次组合给的回调 ([rememberMediaProgressSliderState]) */
class MediaProgressSliderCallbacksTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `dragging calls the callbacks of the latest composition`() = runAniComposeUiTest {
        val calls = mutableListOf<String>()
        var target by mutableStateOf("phone")
        lateinit var state: PlayerProgressSliderState
        setContent {
            val player = remember { TestMediampPlayer(UnconfinedTestDispatcher()) }
            val current = target
            state = rememberMediaProgressSliderState(
                player,
                onPreview = { calls += "preview $current" },
                onPreviewFinished = { calls += "seek $current" },
            )
        }
        fun drag() = runOnIdle {
            state.previewPositionRatio(0.5f)
            state.finishPreview()
        }
        drag()
        runOnIdle { target = "tv" }
        drag()
        assertEquals(listOf("preview phone", "seek phone", "preview tv", "seek tv"), calls)
    }
}
