/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 手机竖屏播放器顶上那一排放不下时收掉几颗 ([TabletOverflowRow]): 收掉的报给 ⋮, 剩下的靠右. */
class TabletOverflowRowTest {
    private val order = listOf("a", "c", "b")

    @Test
    fun `nothing is dropped when everything fits`() {
        assertEquals(emptySet(), tabletOverflowDropped(listOf("a" to 40, null to 60, "b" to 40), 140, order))
    }

    @Test
    fun `drops in order until the rest fits`() {
        val widths = listOf("a" to 40, "b" to 40, null to 60, "c" to 40)
        assertEquals(setOf("a"), tabletOverflowDropped(widths, 140, order))
        assertEquals(setOf("a", "c"), tabletOverflowDropped(widths, 139, order))
        assertEquals(setOf("a", "c", "b"), tabletOverflowDropped(widths, 60, order))
    }

    @Test
    fun `an item that is not in the row is never reported`() {
        assertEquals(setOf("a", "b"), tabletOverflowDropped(listOf("a" to 40, "b" to 40, null to 60), 60, order))
    }

    @Test
    fun `row drops and restores items as its width changes`() = runAniComposeUiTest {
        var width by mutableStateOf<Dp>(160.dp)
        var dropped = emptySet<String>()
        setContent {
            Box(Modifier.width(width)) {
                TabletOverflowRow(listOf("a", "b"), onDropped = { dropped = it }) {
                    for (id in listOf("a", "b", "c")) Box(Modifier.layoutId(id).testTag(id).size(40.dp))
                }
            }
        }
        runOnIdle { assertEquals(emptySet(), dropped) }
        onNodeWithTag("a").assertLeftPositionInRootIsEqualTo(40.dp)
        onNodeWithTag("c").assertLeftPositionInRootIsEqualTo(120.dp)

        width = 100.dp
        runOnIdle { assertEquals(setOf("a"), dropped) }
        onNodeWithTag("a").assertIsNotDisplayed()
        onNodeWithTag("b").assertLeftPositionInRootIsEqualTo(20.dp)

        width = 160.dp
        runOnIdle { assertEquals(emptySet(), dropped) }
        onNodeWithTag("a").assertIsDisplayed()
    }
}
