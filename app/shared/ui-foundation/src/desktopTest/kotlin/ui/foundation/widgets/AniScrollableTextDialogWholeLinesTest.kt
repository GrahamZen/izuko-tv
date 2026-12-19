/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.TextLayoutResult
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 正文放不下时视口正好是整几行, 底下的按钮紧跟着 (不露半行): 一颗按钮与上下叠着两颗时都是.
 * @see AniScrollableTextDialog
 */
class AniScrollableTextDialogWholeLinesTest {
    private val text = (1..60).joinToString(" ") { "word$it and some more words" }

    @Test
    fun `the text shows whole lines above a single button`() = runAniComposeUiTest {
        show(twoButtons = false)
        assertWholeLines()
    }

    @Test
    fun `the text shows whole lines above two stacked buttons`() = runAniComposeUiTest {
        show(twoButtons = true)
        assertWholeLines()
    }

    private fun AniComposeUiTest.show(twoButtons: Boolean) {
        setContent {
            AniScrollableTextDialog(
                title = "title",
                text = text,
                onDismissRequest = {},
                aspectRatio = 16f / 9f,
                topAction = if (twoButtons) {
                    { modifier -> AniFocusActionButton(onClick = {}, modifier = modifier) { Text("top") } }
                } else {
                    null
                },
                action = { modifier -> AniFocusActionButton(onClick = {}, modifier = modifier.testTag("action")) { Text("action") } },
                meta = "24 min",
            )
        }
        waitForIdle()
    }

    private fun AniComposeUiTest.assertWholeLines() {
        val viewport = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange), useUnmergedTree = true).fetchSemanticsNode()
        val textNode = onNode(hasText("word1 and", substring = true), useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        textNode.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        val layout = layouts.single()
        val height = viewport.boundsInRoot.height
        val fit = (0 until layout.lineCount).count { layout.getLineBottom(it) <= height + 1f }
        assertTrue(fit in 1 until layout.lineCount, "the text overflows the viewport ($fit of ${layout.lineCount} lines fit)")
        val bottom = layout.getLineBottom(fit - 1)
        assertTrue(abs(height - bottom) <= 1.5f, "viewport $height px ends on a line bound ($bottom px after $fit lines)")
    }
}
