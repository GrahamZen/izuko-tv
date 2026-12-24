/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.videoplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 竖屏时播放信息几乎盖满画面, 点在它上面要当作点画面, 不然控制栏叫不出来. */
class PlayerStatsOverlayTouchTest {
    @Test
    fun `tapping the stats overlay reaches the video behind it`() = runAniComposeUiTest {
        var taps = 0
        setContent {
            ProvideCompositionLocalsForPreview {
                Box(Modifier.size(360.dp, 200.dp)) {
                    Box(Modifier.matchParentSize().clickable { taps++ })
                    PlayerStatsRowsOverlay(
                        List(4) { "Label $it" to "Value $it" },
                        Modifier.testTag(TAG_STATS),
                    )
                }
            }
        }
        waitForIdle()

        onNodeWithTag(TAG_STATS).performTouchInput { click(center) }
        waitForIdle()

        assertEquals(1, taps)
    }

    private companion object {
        const val TAG_STATS = "stats"
    }
}
