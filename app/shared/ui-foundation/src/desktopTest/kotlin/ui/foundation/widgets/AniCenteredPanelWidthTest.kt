/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 给了 maxWidth 的面板多宽: 窗口比它窄时, 触屏上两边留空, 遥控器上铺满; 窗口够宽时都照 maxWidth. */
class AniCenteredPanelWidthTest {
    private var touch by mutableStateOf(false)

    /** 面板内容的宽: 遥控器上的减触屏上的 */
    private fun narrowedBy(maxWidth: Dp): Dp {
        var content = 0.dp
        var difference = 0.dp
        runAniComposeUiTest {
            setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalTvTouchInputEnabled provides touch) {
                    AniCenteredPanelDialog(onDismissRequest = {}, heightFraction = null, maxWidth = maxWidth) {
                        Box(Modifier.fillMaxWidth().height(40.dp).onSizeChanged { content = with(density) { it.width.toDp() } })
                    }
                }
            }
            waitForIdle()
            val remote = content
            touch = true
            waitForIdle()
            difference = remote - content
        }
        return difference
    }

    @Test
    fun `a window narrower than the panel keeps a margin on touch only`() =
        assertEquals(CENTERED_PANEL_TOUCH_SIDE_MARGIN * 2, narrowedBy(maxWidth = 5000.dp))

    @Test
    fun `a panel that fits keeps its width on touch`() = assertEquals(0.dp, narrowedBy(maxWidth = 300.dp))
}
