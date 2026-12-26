/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_details_tv_feedback
import me.him188.ani.app.ui.lang.touch_tv_notices_title
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 「电视」面板的标题行 ([TouchTvPanelTitle]): 「反馈」在第一页的右边, 翻到别的页或没连电视时没有 */
class TouchTvPanelTitleUiTest {
    private val feedback = runBlocking { getString(Lang.subject_details_tv_feedback) }
    private var atRoot by mutableStateOf(true)
    private var connected by mutableStateOf(true)
    private var opened = 0

    @Test
    fun `feedback sits at the right end of the first page only while a tv is connected`() = runAniComposeUiTest {
        setContent {
            Box(Modifier.width(WIDTH).testTag(ROW)) {
                TouchTvPanelTitle(onBack = if (atRoot) null else ({}), title = "Notifications", onFeedback = if (connected) ({ opened++ }) else null)
            }
        }
        val button = onNode(hasText(feedback) and hasClickAction())
        button.assertHasClickAction()
        assertEquals(WIDTH, button.getUnclippedBoundsInRoot().right)
        val height = onNodeWithTag(ROW).getUnclippedBoundsInRoot().height
        button.performClick()
        runOnIdle { assertEquals(1, opened) }

        atRoot = false
        waitForIdle()
        assertTrue(onAllNodesWithText(feedback).fetchSemanticsNodes().isEmpty())
        assertEquals(height, onNodeWithTag(ROW).getUnclippedBoundsInRoot().height)

        atRoot = true
        connected = false
        waitForIdle()
        assertTrue(onAllNodesWithText(feedback).fetchSemanticsNodes().isEmpty())
        assertEquals(height, onNodeWithTag(ROW).getUnclippedBoundsInRoot().height)
    }

    private companion object {
        const val ROW = "row"
        val WIDTH = 342.dp
    }
}
