/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 「全部订阅」页的一行 ([TouchSubscriptionRow]) */
class TouchSubscriptionRowUiTest {
    @Test
    fun `tapping a row opens the title and unwatched episodes are shown`() = runAniComposeUiTest {
        var opened = 0
        setContent { Row(unwatched = "2 unwatched", onOpen = { opened++ }) }
        onNodeWithText("2 unwatched", substring = true).assertExists()
        onNodeWithText("Show").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `a row without unwatched episodes has no unwatched line`() = runAniComposeUiTest {
        setContent { Row(unwatched = null) }
        onNodeWithText("Next: Ep 3").assertExists()
        onNodeWithText("unwatched", substring = true).assertDoesNotExist()
    }

    @Test
    fun `unsubscribe is offered as an accessibility action`() = runAniComposeUiTest {
        var unsubscribed = 0
        setContent { Row(unwatched = null, onUnsubscribe = { unsubscribed++ }) }
        val actions = onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        actions.first { it.label == "Unsubscribe" }.action()
        assertEquals(1, unsubscribed)
    }

    @Test
    fun `swiping right offers play and swiping left offers unsubscribe`() = runAniComposeUiTest {
        var played = 0
        var unsubscribed = 0
        setContent { Row(unwatched = null, onPlay = { played++ }, onUnsubscribe = { unsubscribed++ }) }
        onNodeWithText("Show").performTouchInput { swipeRight(startX = centerX, endX = centerX + 150.dp.toPx()) }
        waitForIdle()
        onNodeWithText("Play").performClick()
        waitForIdle()
        assertEquals(1, played)
        onNodeWithText("Show").performTouchInput { swipeLeft(startX = centerX, endX = centerX - 150.dp.toPx()) }
        waitForIdle()
        onNodeWithText("Unsubscribe").performClick()
        waitForIdle()
        assertEquals(1, unsubscribed)
        assertEquals(1, played)
    }

    @Test
    fun `tapping a swiped row closes it instead of opening the title`() = runAniComposeUiTest {
        var opened = 0
        setContent { Row(unwatched = null, onOpen = { opened++ }) }
        onNodeWithText("Show").performTouchInput { swipeRight(startX = centerX, endX = centerX + 150.dp.toPx()) }
        waitForIdle()
        onNodeWithText("Show").performClick()
        waitForIdle()
        assertEquals(0, opened)
        onNodeWithText("Show").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `in selection a tap toggles the row instead of opening it`() = runAniComposeUiTest {
        var opened = 0
        var toggled = 0
        setContent { Row(unwatched = null, onOpen = { opened++ }, selecting = true, onToggle = { toggled++ }) }
        onNodeWithText("Show").performClick()
        assertEquals(0, opened)
        assertEquals(1, toggled)
    }

    @Composable
    private fun Row(
        unwatched: String?,
        onOpen: () -> Unit = {},
        onPlay: () -> Unit = {},
        onUnsubscribe: () -> Unit = {},
        selecting: Boolean = false,
        onToggle: () -> Unit = {},
    ) {
        ProvideCompositionLocalsForPreview {
            TouchSubscriptionRow(
                title = "Show",
                subtitle = "Next: Ep 3",
                cover = "",
                obscured = false,
                unwatched = unwatched,
                divider = true,
                background = Color.Black,
                selecting = selecting,
                selected = false,
                onOpen = onOpen,
                onMore = {},
                onToggle = onToggle,
                onPlay = onPlay,
                onUnsubscribe = onUnsubscribe,
                modifier = Modifier.width(360.dp),
            )
        }
    }
}
