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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TouchFeedCardUiTest {
    @Test
    fun `long summary folds and expands in place`() = runAniComposeUiTest {
        setContent { Card(item(summary = LONG_SUMMARY)) }
        onNodeWithText("Collapse").assertDoesNotExist()
        onNodeWithText("Expand").performClick()
        onNodeWithText("Expand").assertDoesNotExist()
        onNodeWithText("Collapse").performClick()
        onNodeWithText("Expand").assertExists()
    }

    @Test
    fun `short summary has no expand link`() = runAniComposeUiTest {
        setContent { Card(item(summary = "One line.")) }
        onNodeWithText("One line.").assertExists()
        onNodeWithText("Expand").assertDoesNotExist()
    }

    @Test
    fun `comments button opens the comments of that episode`() = runAniComposeUiTest {
        var opened = 0
        setContent { Card(item(summary = ""), onOpenComments = { opened++ }) }
        onNodeWithText("Comments").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `more button asks for the actions sheet`() = runAniComposeUiTest {
        var asked = 0
        setContent { Card(item(summary = ""), onMore = { asked++ }) }
        onNodeWithContentDescription("More").performClick()
        assertEquals(1, asked)
    }

    @Composable
    private fun Card(item: TouchFeedItem, onOpenComments: () -> Unit = {}, onMore: () -> Unit = {}) {
        ProvideCompositionLocalsForPreview {
            TouchFeedCard(
                item = item,
                media = null,
                obscured = false,
                nowMillis = item.airedAtMillis + 3_600_000,
                onPlay = {},
                onMarkWatched = {},
                onOpenComments = onOpenComments,
                onOpenIntro = {},
                onOpenSubject = {},
                onMore = onMore,
                modifier = Modifier.width(360.dp),
            )
        }
    }

    private fun item(summary: String) = TouchFeedItem(
        subjectId = 1,
        subjectTitle = "Show",
        cover = "",
        nsfw = false,
        episodeId = 10,
        sort = "3",
        episodeName = "Name",
        summary = summary,
        airedAtMillis = 1_800_000_000_000,
        final = false,
        durationSeconds = 1440,
    )

    private companion object {
        val LONG_SUMMARY = List(12) { "A long synopsis sentence that keeps going." }.joinToString(" ")
    }
}
