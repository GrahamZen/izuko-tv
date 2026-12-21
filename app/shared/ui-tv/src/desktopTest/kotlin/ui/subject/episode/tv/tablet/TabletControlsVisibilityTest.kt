/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 控制条淡入淡出时给原生按钮的不透明度, 要跟 Compose 画的那一层此刻的一样. */
class TabletControlsVisibilityTest {
    private var visible by mutableStateOf(false)
    private lateinit var alpha: State<Float>

    private fun AniComposeUiTest.show() {
        mainClock.autoAdvance = false
        setContent {
            Box(Modifier.size(20.dp).background(Color.Black).testTag("area")) {
                TabletControlsVisibility(visible, Modifier.matchParentSize()) {
                    alpha = LocalTabletControlsAlpha.current
                    Box(Modifier.size(20.dp).background(Color.White))
                }
            }
        }
    }

    /** 黑底上的白块此刻有多亮 = 那一层的不透明度 */
    private fun AniComposeUiTest.drawnAlpha(): Float =
        onNodeWithTag("area").captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2].red }

    private fun AniComposeUiTest.assertSameWhileAnimating() {
        var between = 0
        repeat(6) {
            mainClock.advanceTimeByFrame()
            mainClock.advanceTimeByFrame()
            val drawn = drawnAlpha()
            assertEquals(drawn, alpha.value, 0.02f)
            if (drawn > 0.05f && drawn < 0.95f) between++
        }
        assertTrue(between >= 2, "the fade was not observed")
    }

    @Test
    fun `the alpha given to native buttons matches the drawn layer while fading in and out`() = runAniComposeUiTest {
        show()
        runOnUiThread { visible = true }
        mainClock.advanceTimeByFrame()
        assertSameWhileAnimating()
        mainClock.advanceTimeBy(1000)
        assertEquals(1f, alpha.value)

        runOnUiThread { visible = false }
        mainClock.advanceTimeByFrame()
        assertSameWhileAnimating()
    }
}
