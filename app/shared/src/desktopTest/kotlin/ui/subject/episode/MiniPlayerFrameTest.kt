/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 应用内小窗的框: 拖动吸角、拖到边上收起、捏合缩放、双击切两档. 区域 1000×600 (dp), 默认宽 0.28 = 280, 在右下角. */
class MiniPlayerFrameTest {
    private val corner = mutableIntStateOf(MINI_PLAYER_DEFAULT_CORNER)
    private val widthFraction = mutableFloatStateOf(MINI_PLAYER_SMALL_FRACTION)
    private var taps = 0

    private fun AniComposeUiTest.setFrame() {
        setContent {
            Box(Modifier.size(1000.dp, 600.dp)) {
                MiniPlayerFrame(corner, widthFraction, onTap = { taps++ }, video = {}, controls = {})
            }
        }
        waitForIdle()
    }

    private fun AniComposeUiTest.bounds() = onNodeWithTag(TOUCH_MINI_PLAYER_TAG).getUnclippedBoundsInRoot()

    @Test
    fun `starts in the bottom right corner at the small size`() = runAniComposeUiTest {
        setFrame()
        val b = bounds()
        assertEquals(280f, b.width.value, 1f)
        assertEquals(1000f, b.right.value, 1f)
        assertEquals(600f, b.bottom.value, 1f)
    }

    @Test
    fun `dragging toward the top left snaps there`() = runAniComposeUiTest {
        setFrame()
        onNodeWithTag(TOUCH_MINI_PLAYER_TAG).performTouchInput {
            swipe(center, center - Offset(width * 2f, height * 3f), durationMillis = 300)
        }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertEquals(0, corner.intValue)
        val b = bounds()
        assertEquals(0f, b.left.value, 1f)
        assertEquals(0f, b.top.value, 1f)
    }

    @Test
    fun `dragging past the side edge stashes it and a tap brings it back`() = runAniComposeUiTest {
        val stashed = mutableStateOf(false)
        setContent {
            Box(Modifier.size(1000.dp, 600.dp)) {
                MiniPlayerFrame(corner, widthFraction, onTap = { taps++ }, stashed = stashed, video = {}, controls = {})
            }
        }
        waitForIdle()
        onNodeWithTag(TOUCH_MINI_PLAYER_TAG).performTouchInput {
            swipe(center, center + Offset(width * 0.8f, 0f), durationMillis = 300)
        }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertTrue(stashed.value)
        // 只露左边一条
        assertEquals(1000f - MINI_PLAYER_STASH_PEEK.value, bounds().left.value, 1f)
        assertEquals(600f, bounds().bottom.value, 1f)

        // 点露出来的那一条: 回到右下角, 不算点小窗
        onNodeWithTag(TOUCH_MINI_PLAYER_TAG).performTouchInput { click(Offset(10f, height / 2f)) }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertFalse(stashed.value)
        assertEquals(1000f, bounds().right.value, 1f)
        assertEquals(0, taps)
    }

    /** 底下让开 [inset] (底栏), 最低能停到离底边 20; 小窗高 157.5 */
    private fun AniComposeUiTest.setFrameAboveBar(inset: () -> Dp, lowered: MutableState<Boolean>) {
        setContent {
            Box(Modifier.size(1000.dp, 600.dp)) {
                MiniPlayerFrame(
                    corner, widthFraction, onTap = { taps++ },
                    padding = PaddingValues(bottom = inset()), lowestBottom = 20.dp, lowered = lowered,
                    video = {}, controls = {},
                )
            }
        }
        waitForIdle()
    }

    private fun AniComposeUiTest.dragBy(dy: Dp, millis: Long) {
        onNodeWithTag(TOUCH_MINI_PLAYER_TAG).performTouchInput { swipe(center, center + Offset(0f, dy.toPx()), durationMillis = millis) }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
    }

    @Test
    fun `dragging below the bar rests on it and dragging up goes back above`() = runAniComposeUiTest {
        val lowered = mutableStateOf(false)
        setFrameAboveBar({ 150.dp }, lowered)
        assertEquals(450f, bounds().bottom.value, 1f)

        dragBy(110.dp, millis = 600)
        assertTrue(lowered.value)
        assertEquals(580f, bounds().bottom.value, 1f)

        dragBy((-110).dp, millis = 600)
        assertFalse(lowered.value)
        assertEquals(3, corner.intValue)
        assertEquals(450f, bounds().bottom.value, 1f)
    }

    @Test
    fun `a flick down from the top stops above the bar`() = runAniComposeUiTest {
        val lowered = mutableStateOf(false)
        corner.intValue = 1
        setFrameAboveBar({ 150.dp }, lowered)
        assertEquals(0f, bounds().top.value, 1f)

        dragBy(250.dp, millis = 60)
        assertEquals(3, corner.intValue)
        assertFalse(lowered.value)
        assertEquals(450f, bounds().bottom.value, 1f)
    }

    @Test
    fun `resting above the bar follows it when it collapses`() = runAniComposeUiTest {
        val inset = mutableStateOf(150.dp)
        setFrameAboveBar({ inset.value }, mutableStateOf(false))
        assertEquals(450f, bounds().bottom.value, 1f)

        inset.value = 90.dp
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertEquals(510f, bounds().bottom.value, 1f)
    }

    @Test
    fun `double tap toggles between the two sizes and stays in its corner`() = runAniComposeUiTest {
        setFrame()
        onNodeWithTag(TOUCH_MINI_PLAYER_TAG).performTouchInput { doubleClick() }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertEquals(MINI_PLAYER_LARGE_FRACTION, widthFraction.floatValue)
        val b = bounds()
        assertEquals(450f, b.width.value, 1f)
        assertEquals(1000f, b.right.value, 1f)
        assertEquals(600f, b.bottom.value, 1f)
        assertEquals(0, taps)

        onNodeWithTag(TOUCH_MINI_PLAYER_TAG).performTouchInput { doubleClick() }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        assertEquals(280f, bounds().width.value, 1f)
    }

    @Test
    fun `pinching out enlarges it within the limit`() = runAniComposeUiTest {
        setFrame()
        onNodeWithTag(TOUCH_MINI_PLAYER_TAG).performTouchInput {
            pinch(
                start0 = center - Offset(20f, 0f), end0 = center - Offset(200f, 0f),
                start1 = center + Offset(20f, 0f), end1 = center + Offset(200f, 0f),
                durationMillis = 400,
            )
        }
        mainClock.advanceTimeBy(1000)
        waitForIdle()
        val b = bounds()
        assertTrue(b.width.value > 300f, "width ${b.width}")
        // 上限: 区域宽的一半
        assertTrue(b.width.value <= 500f + 1f, "width ${b.width}")
        assertEquals(b.width.value / 1000f, widthFraction.floatValue, 0.01f)
        // 松手吸回一个角
        assertTrue(b.right.value > 999f || b.left.value < 1f)
    }
}
