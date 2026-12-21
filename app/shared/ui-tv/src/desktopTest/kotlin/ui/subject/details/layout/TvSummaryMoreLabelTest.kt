/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 简介末尾的「展开」([TvSummaryMoreLabel]): 正好落在末行里, 不把行撑高, 选中复制时不带它. */
class TvSummaryMoreLabelTest {
    @Test
    fun `label sits on the last line and is not copied`() = runAniComposeUiTest {
        val state = SelectionState()
        var layout: TextLayoutResult? = null
        var plainLineHeight = 0f
        setContent {
            val style = MaterialTheme.typography.bodyMedium
            val label = rememberTvSummaryMoreLabel(LABEL, style, MaterialTheme.colorScheme.primary)
            val measurer = rememberTextMeasurer()
            val width = with(LocalDensity.current) { 300.dp.roundToPx() }
            plainLineHeight = measurer.measure("字", style).size.height.toFloat()
            Column(Modifier.width(300.dp)) {
                SelectionContainer(state) {
                    Text(
                        label.collapse(measurer, SUMMARY, style, width, maxLines = 3),
                        style = style,
                        maxLines = 3,
                        inlineContent = label.inlineContent,
                        onTextLayout = { layout = it },
                    )
                }
            }
        }
        onNodeWithText(LABEL, useUnmergedTree = true).assertExists()
        runOnIdle { state.selectAll() }
        waitForIdle()
        runOnIdle {
            val result = layout!!
            assertEquals(3, result.lineCount)
            assertFalse(result.hasVisualOverflow)
            // 带「展开」的末行与别的行一样高
            assertEquals(plainLineHeight * 3, result.size.height.toFloat(), 2f)
            val copied = state.selectedTexts.joinToString("") { it.text }
            assertTrue(copied.trimEnd().endsWith("…"), copied)
            assertFalse(LABEL in copied, copied)
        }
    }

    private companion object {
        const val LABEL = "展开"
        val SUMMARY = "这是一段很长的简介文字, 用来看收着时末尾怎么截断. ".repeat(10)
    }
}
