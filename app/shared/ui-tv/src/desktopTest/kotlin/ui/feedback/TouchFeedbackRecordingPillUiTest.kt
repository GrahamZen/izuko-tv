/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.feedback

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_feedback_discard
import me.him188.ani.app.ui.lang.touch_feedback_recording
import me.him188.ani.app.ui.lang.touch_feedback_stop
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 现场录制条 ([TouchFeedbackRecordingPill]) 在窄屏与大字号下的排法 */
class TouchFeedbackRecordingPillUiTest {
    private var area by mutableStateOf(600.dp)
    private var fontScale by mutableStateOf(1f)

    private fun text(resource: StringResource) = runBlocking { getString(resource) }

    @Test
    fun `both buttons fit in one line on narrow phones and with large text`() = runAniComposeUiTest {
        var stopped = 0
        var discarded = 0
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.width(area)) {
                    TouchFeedbackRecordingPill(8_000, 300_000, { stopped++ }, { discarded++ }, Modifier.testTag("pill"))
                }
            }
        }
        fun bounds(resource: StringResource) = onNodeWithText(text(resource)).getUnclippedBoundsInRoot()

        // 屏幕宽 320 ~ 420, 减去两边各 12
        for (scale in listOf(1f, 1.15f, 1.3f)) for (screen in listOf(320, 360, 393, 420)) {
            fontScale = scale
            area = 600.dp
            waitForIdle()
            val stopWide = bounds(Lang.touch_feedback_stop)
            val discardWide = bounds(Lang.touch_feedback_discard)

            area = (screen - 24).dp
            waitForIdle()
            val pill = onNodeWithTag("pill").getUnclippedBoundsInRoot()
            val stop = bounds(Lang.touch_feedback_stop)
            val discard = bounds(Lang.touch_feedback_discard)
            val case = "screen=$screen fontScale=$scale"
            assertTrue(pill.width <= area, "$case pill=$pill")
            // 按钮和宽处一样大: 字没有换行, 也没有被压窄
            assertSame(stopWide.width, stop.width, case)
            assertSame(discardWide.width, discard.width, case)
            assertSame(discardWide.height, discard.height, case)
            // 「放弃」整颗在条里面, 右边还有条的留白 8
            assertTrue(discard.right + 8.dp <= pill.right + 1.dp, "$case discard=$discard pill=$pill")
        }
        onNodeWithText(text(Lang.touch_feedback_stop)).performClick()
        onNodeWithText(text(Lang.touch_feedback_discard)).performClick()
        assertEquals(1 to 1, stopped to discarded)
    }

    @Test
    fun `the time moves below the label only when the line is too narrow`() = runAniComposeUiTest {
        setContent {
            Box(Modifier.width(area)) { TouchFeedbackRecordingPill(8_000, 300_000, {}, {}) }
        }
        fun bounds(text: String) = onNodeWithText(text).getUnclippedBoundsInRoot()
        val label = text(Lang.touch_feedback_recording)
        waitForIdle()
        assertSame(bounds(label).top, bounds("0:08 / 5:00").top, "wide")

        area = 336.dp
        waitForIdle()
        assertTrue(bounds("0:08 / 5:00").top >= bounds(label).bottom - 1.dp, "narrow")
        assertSame(bounds(label).left, bounds("0:08 / 5:00").left, "narrow")
    }

    private fun assertSame(expected: Dp, actual: Dp, case: String) =
        assertEquals(expected.value, actual.value, 1f, case)
}
