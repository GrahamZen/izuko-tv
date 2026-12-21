/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 触屏的横滑 / 竖滑翻页 ([tvTouchHorizontalSwipe] / [tvTouchVerticalSwipe]): 号码同遥控器的左右 / 上下键 (往左、往上滑看下一条 = +1),
 * 只认沿着自己那个方向的滑动; 遥控器上 (不是触屏) 什么都不装.
 */
class TvTouchSwipeTest {
    private val swipes = mutableListOf<Int>()

    private fun AniComposeUiTest.setSwipeBox(vertical: Boolean, touch: Boolean = true) {
        setContent {
            CompositionLocalProvider(LocalTvTouchInputEnabled provides touch) {
                val swipe = if (vertical) Modifier.tvTouchVerticalSwipe { swipes += it } else Modifier.tvTouchHorizontalSwipe { swipes += it }
                Box(Modifier.size(400.dp).testTag(TAG).then(swipe))
            }
        }
    }

    @Test
    fun `vertical swipe up is the next one and down the previous one`() = runAniComposeUiTest {
        setSwipeBox(vertical = true)
        onNodeWithTag(TAG).performTouchInput { swipeUp() }
        onNodeWithTag(TAG).performTouchInput { swipeDown() }
        runOnIdle { assertEquals(listOf(1, -1), swipes) }
    }

    @Test
    fun `vertical swipe ignores sideways swipes`() = runAniComposeUiTest {
        setSwipeBox(vertical = true)
        onNodeWithTag(TAG).performTouchInput { swipeLeft() }
        onNodeWithTag(TAG).performTouchInput { swipeRight() }
        runOnIdle { assertEquals(emptyList(), swipes) }
    }

    @Test
    fun `horizontal swipe left is the next one and right the previous one`() = runAniComposeUiTest {
        setSwipeBox(vertical = false)
        onNodeWithTag(TAG).performTouchInput { swipeLeft() }
        onNodeWithTag(TAG).performTouchInput { swipeRight() }
        onNodeWithTag(TAG).performTouchInput { swipeUp() }
        runOnIdle { assertEquals(listOf(1, -1), swipes) }
    }

    @Test
    fun `swipes do nothing with a remote`() = runAniComposeUiTest {
        setSwipeBox(vertical = true, touch = false)
        onNodeWithTag(TAG).performTouchInput { swipeUp() }
        runOnIdle { assertEquals(emptyList(), swipes) }
    }

    private companion object {
        const val TAG = "swipe"
    }
}
