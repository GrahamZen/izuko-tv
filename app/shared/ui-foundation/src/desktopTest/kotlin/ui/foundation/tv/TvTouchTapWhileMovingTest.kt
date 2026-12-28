/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 触屏上的 Compose 列表还在动时轻点里面的一项: 滑得慢 (减速的尾巴) 或快弹回原位了照常算点; 滑得快只停住列表.
 * 安卓根部给的 ([tvTouchScroll]) 与 iPad、iPhone 根部给的 ([tvTouchPlatformScroll], 甩动用平台自带的) 都过一遍.
 */
@OptIn(ExperimentalTestApi::class)
class TvTouchTapWhileMovingTest {
    private val clicked = mutableListOf<Int>()

    /** 列表的甩动用平台自带的 (iPad 与 iPhone 的那种). */
    private var platformFling = false

    private fun onBoth(test: AniComposeUiTest.() -> Unit) {
        for (platform in listOf(false, true)) {
            platformFling = platform
            clicked.clear()
            runAniComposeUiTest { test() }
        }
    }

    @Composable
    private fun TouchList(state: LazyListState) {
        CompositionLocalProvider(*if (platformFling) tvTouchPlatformScroll() else tvTouchScroll(touchInput = true)) {
            LazyColumn(Modifier.size(200.dp, 400.dp).testTag(LIST), state = state, flingBehavior = tvTouchFlingBehavior()) {
                items(200) { i -> Box(Modifier.fillMaxWidth().height(50.dp).testTag("item$i").clickable { clicked += i }) }
            }
        }
    }

    private fun LazyListState.position() = firstVisibleItemIndex * 50f + firstVisibleItemScrollOffset

    /** 往上甩 (内容往下滚), 走到每秒不到 [slowerThan] 像素时停在那一帧. 之后动画时钟由测试自己走. */
    private fun AniComposeUiTest.flingUntil(state: LazyListState, slowerThan: Float) {
        mainClock.autoAdvance = false
        onNodeWithTag(LIST).performTouchInput { swipeWithVelocity(center, center - Offset(0f, 100f), endVelocity = 2000f) }
        mainClock.advanceTimeByFrame()
        var speed = Float.MAX_VALUE
        while (speed >= slowerThan) {
            val from = state.position()
            // 量 5 帧: 慢下来以后一帧只挪几个像素
            repeat(5) { mainClock.advanceTimeByFrame() }
            speed = abs(state.position() - from) / 0.08f
        }
        assertTrue(state.isScrollInProgress, "还在滑")
    }

    @Test
    fun `a tap on the slow tail of a fling clicks the item and stops the list`() = onBoth {
        val state = LazyListState()
        setContent { TouchList(state) }
        flingUntil(state, slowerThan = 200f)
        onNodeWithTag(LIST).performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        val at = state.position()
        assertEquals(1, clicked.size, "点到了一项")
        assertFalse(state.isScrollInProgress, "列表停住了")
        mainClock.advanceTimeBy(500)
        assertEquals(at, state.position())
    }

    @Test
    fun `a tap on a fast fling only stops the list`() = onBoth {
        val state = LazyListState()
        setContent { TouchList(state) }
        flingUntil(state, slowerThan = 1000f)
        onNodeWithTag(LIST).performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertEquals(emptyList(), clicked)
        val at = state.position()
        mainClock.advanceTimeBy(500)
        assertEquals(at, state.position(), "停住了")
    }

    @Test
    fun `a drag started on the slow tail of a fling moves the list and clicks nothing`() = onBoth {
        val state = LazyListState()
        setContent { TouchList(state) }
        flingUntil(state, slowerThan = 200f)
        val before = state.position()
        onNodeWithTag(LIST).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, -10f)) }
        }
        mainClock.advanceTimeByFrame()
        // 手指挪了 100 像素, 减去起拖的那一截
        assertTrue(state.position() - before in 50f..100f, "跟着手指滚了 ${state.position() - before}")
        onNodeWithTag(LIST).performTouchInput { up() }
        mainClock.advanceTimeByFrame()
        assertEquals(emptyList(), clicked)
    }

    @Test
    fun `a tap late in the bounce of a fling into the top clicks the item`() = onBoth {
        val state = LazyListState(firstVisibleItemIndex = 6)
        setContent { TouchList(state) }
        mainClock.autoAdvance = false
        onNodeWithTag(LIST).performTouchInput { swipeWithVelocity(center, center + Offset(0f, 100f), endVelocity = 5000f) }
        fun shift() = onNodeWithTag("item0").fetchSemanticsNode().positionInRoot.y
        fun atTop() = state.position() == 0f
        repeat(300) { if (!atTop()) mainClock.advanceTimeByFrame() }
        assertTrue(atTop(), "甩到头了")
        // 冲出去再往回走, 走到离原位几个像素
        var peak = 0f
        while (true) {
            mainClock.advanceTimeByFrame()
            val now = shift()
            peak = maxOf(peak, now)
            if (peak > 20f && now < 6f) break
        }
        assertTrue(shift() > 0f, "还在弹")
        onNodeWithTag("item3").performTouchInput { click() }
        mainClock.advanceTimeByFrame()
        assertEquals(listOf(3), clicked)
        mainClock.advanceTimeBy(1000)
        assertEquals(0f, shift(), "弹回原位")
    }

    @Test
    fun `the platform fling travels as far as it does without the stop on press`() {
        fun travel(content: @Composable (LazyListState) -> Unit): Float {
            val state = LazyListState()
            runAniComposeUiTest {
                setContent { content(state) }
                onNodeWithTag(LIST).performTouchInput { swipeWithVelocity(center, center - Offset(0f, 100f), endVelocity = 2000f) }
                waitForIdle()
            }
            return state.position()
        }
        platformFling = true
        val plain = travel { state ->
            LazyColumn(Modifier.size(200.dp, 400.dp).testTag(LIST), state = state) {
                items(200) { Box(Modifier.fillMaxWidth().height(50.dp)) }
            }
        }
        assertTrue(plain > 200f, "甩出去了 $plain")
        assertEquals(plain, travel { TouchList(it) })
    }

    @Test
    fun `the mouse wheel leaves no inertia behind`() = onBoth {
        val state = LazyListState()
        setContent { TouchList(state) }
        mainClock.autoAdvance = false
        onNodeWithTag(LIST).performMouseInput {
            moveTo(center)
            repeat(5) { scroll(3f) }
        }
        // 滚轮的动画走完、过了等下一格的时间
        mainClock.advanceTimeBy(300)
        val at = state.position()
        assertTrue(at > 0f, "滚了 $at")
        mainClock.advanceTimeBy(2000)
        assertEquals(at, state.position())
        assertFalse(state.isScrollInProgress)
    }

    private companion object {
        const val LIST = "list"
    }
}
