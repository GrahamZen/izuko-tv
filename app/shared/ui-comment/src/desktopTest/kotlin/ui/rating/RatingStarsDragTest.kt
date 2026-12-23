/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.rating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.utils.platform.annotations.TestOnly
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(TestOnly::class)
class RatingStarsDragTest {
    private fun ComposeUiTest.setEditor(initial: Int): MutableIntState {
        val score = mutableIntStateOf(initial)
        setContent {
            ProvideCompositionLocalsForPreview {
                Box(Modifier.width(400.dp)) {
                    RatingEditor(
                        score = score.intValue,
                        onScoreChange = { score.intValue = it },
                        comment = "",
                        onCommentChange = {},
                        isPrivate = false,
                        onIsPrivateChange = {},
                    )
                }
            }
        }
        return score
    }

    /** 第 [star] 颗星 (1..10) 的中心横坐标, 星星行内的坐标. */
    private fun starX(width: Int, star: Int): Float = width * (star - 0.5f) / 10f

    @Test
    fun `tapping a star sets that score`() = runAniComposeUiTest {
        val score = setEditor(initial = 3)
        onNodeWithTag(RATING_STARS_TEST_TAG).performTouchInput { click(Offset(starX(width, 7), centerY)) }
        waitForIdle()
        assertEquals(7, score.intValue)
    }

    @Test
    fun `dragging across the stars follows the finger`() = runAniComposeUiTest {
        val score = setEditor(initial = 3)
        onNodeWithTag(RATING_STARS_TEST_TAG).performTouchInput {
            swipe(Offset(starX(width, 2), centerY), Offset(starX(width, 8), centerY), durationMillis = 400)
        }
        waitForIdle()
        assertEquals(8, score.intValue)
    }

    @Test
    fun `dragging back toward the start lowers the score`() = runAniComposeUiTest {
        val score = setEditor(initial = 9)
        onNodeWithTag(RATING_STARS_TEST_TAG).performTouchInput {
            swipe(Offset(starX(width, 9), centerY), Offset(starX(width, 4), centerY), durationMillis = 400)
        }
        waitForIdle()
        assertEquals(4, score.intValue)
    }

    @Test
    fun `dragging past the ends stops at one and ten`() = runAniComposeUiTest {
        val score = setEditor(initial = 5)
        onNodeWithTag(RATING_STARS_TEST_TAG).performTouchInput {
            swipe(Offset(starX(width, 5), centerY), Offset(-80f, centerY), durationMillis = 400)
        }
        waitForIdle()
        assertEquals(1, score.intValue)
        onNodeWithTag(RATING_STARS_TEST_TAG).performTouchInput {
            swipe(Offset(starX(width, 5), centerY), Offset(width + 80f, centerY), durationMillis = 400)
        }
        waitForIdle()
        assertEquals(10, score.intValue)
    }

    @Test
    fun `dragging vertically leaves the score alone`() = runAniComposeUiTest {
        val score = setEditor(initial = 3)
        onNodeWithTag(RATING_STARS_TEST_TAG).performTouchInput {
            swipe(Offset(starX(width, 8), top + 1f), Offset(starX(width, 8), bottom + 200f), durationMillis = 400)
        }
        waitForIdle()
        assertEquals(3, score.intValue)
    }
}
