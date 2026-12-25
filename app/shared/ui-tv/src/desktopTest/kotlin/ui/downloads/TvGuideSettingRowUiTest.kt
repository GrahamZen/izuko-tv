/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 引导第 7 步的一行 ([TvGuideSettingRow]): 名字与值一行放得下时一左一右, 放不下时值写在名字下面, 两样都写全 */
class TvGuideSettingRowUiTest {
    @Test
    fun `a short value sits at the right end of the same line`() = runAniComposeUiTest {
        setContent { Box(Modifier.width(WIDTH)) { TvGuideSettingRow(LABEL, "On") {} } }
        val label = onNodeWithText(LABEL, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val value = onNodeWithText("On ›", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(label.top, value.top)
        assertEquals(WIDTH - 12.dp, value.right)
    }

    @Test
    fun `a value that does not fit goes below the name and nothing is cut`() = runAniComposeUiTest {
        val long = "After usual release time: BT 1 day, Cloud drives 1 day, Online 6 hours, and some more words to fill the line"
        setContent { Box(Modifier.width(WIDTH)) { TvGuideSettingRow(LABEL, long) {} } }
        val label = onNodeWithText(LABEL, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val value = onNodeWithText("$long ›", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(label.left, value.left)
        assertTrue(value.top >= label.bottom)
        // 值自己一行也放不下: 折行, 比名字高
        assertTrue(value.height > label.height)
    }

    private companion object {
        const val LABEL = "Late episode wait"
        val WIDTH = 416.dp
    }
}
