/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.person

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 角色、人物的简介: 不露记号, 遮罩点一下揭开那一段, 点别处照旧展开; 遥控器按确定先一起揭开, 再按才展开 */
class PeopleSummarySectionTest {
    private fun AniComposeUiTest.setSummary(summary: String, touch: Boolean = true) {
        setContent {
            ProvideCompositionLocalsForPreview {
                CompositionLocalProvider(
                    LocalTvTouchInputEnabled provides touch,
                    LocalAniUiBehavior provides AniUiBehavior(focusDrivenNavigation = true),
                ) {
                    Box(Modifier.width(300.dp)) { PeopleSummarySection(summary) }
                }
            }
        }
    }

    private fun AniComposeUiTest.summary() = onNodeWithText(BEFORE, substring = true)

    private fun SemanticsNodeInteraction.text(): AnnotatedString = fetchSemanticsNode().config[SemanticsProperties.Text].single()

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
        return results.single()
    }

    /** 盖着的字 */
    private fun SemanticsNodeInteraction.hidden(): List<String> = text().let { text ->
        text.spanStyles.filter { it.item.color == it.item.background }.map { text.text.substring(it.start, it.end) }
    }

    private fun SemanticsNodeInteraction.tapOn(word: String) {
        val box = layout().getBoundingBox(text().text.indexOf(word))
        performTouchInput { click(Offset(box.center.x, box.center.y)) }
    }

    @Test
    fun `tapping a mask uncovers only that part and does not expand`() = runAniComposeUiTest {
        setSummary(SUMMARY + LONG)
        assertFalse("[" in summary().text().text)
        assertEquals(listOf(FIRST, SECOND), summary().hidden())
        assertTrue(summary().layout().hasVisualOverflow)

        summary().tapOn(FIRST)
        waitForIdle()
        assertEquals(listOf(SECOND), summary().hidden())
        assertTrue(summary().layout().hasVisualOverflow)

        // 揭开了的那一段再点, 同点别的字 (隔一会儿, 不算连点两下)
        mainClock.advanceTimeBy(1000)
        summary().tapOn(FIRST)
        waitForIdle()
        assertEquals(listOf(SECOND), summary().hidden())
        assertFalse(summary().layout().hasVisualOverflow)
    }

    @Test
    fun `tapping other text expands and keeps the masks`() = runAniComposeUiTest {
        setSummary(SUMMARY + LONG)
        summary().tapOn(BEFORE)
        waitForIdle()
        assertFalse(summary().layout().hasVisualOverflow)
        assertEquals(listOf(FIRST, SECOND), summary().hidden())
    }

    private fun AniComposeUiTest.pressConfirm() {
        onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        waitForIdle()
    }

    @Test
    fun `the confirm key uncovers everything first and expands after that`() = runAniComposeUiTest {
        setSummary(SUMMARY + LONG, touch = false)
        summary().requestFocus()
        assertEquals(listOf(FIRST, SECOND), summary().hidden())

        pressConfirm()
        assertEquals(emptyList(), summary().hidden())
        assertTrue(summary().layout().hasVisualOverflow)

        pressConfirm()
        assertFalse(summary().layout().hasVisualOverflow)

        pressConfirm()
        assertTrue(summary().layout().hasVisualOverflow)
    }

    @Test
    fun `the confirm key expands first when the mask is below the fold`() = runAniComposeUiTest {
        setSummary(BEFORE + LONG + "[mask]$FIRST[/mask].", touch = false)
        summary().requestFocus()

        pressConfirm()
        assertFalse(summary().layout().hasVisualOverflow)
        assertEquals(listOf(FIRST), summary().hidden())

        pressConfirm()
        assertFalse(summary().layout().hasVisualOverflow)
        assertEquals(emptyList(), summary().hidden())

        pressConfirm()
        assertTrue(summary().layout().hasVisualOverflow)
    }

    private companion object {
        const val BEFORE = "She is "
        const val FIRST = "culprit"
        const val SECOND = "ghost"
        const val SUMMARY = "$BEFORE[mask]$FIRST[/mask] and [mask]$SECOND[/mask]."
        val LONG = " More words follow here.".repeat(40)
    }
}
