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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeWithVelocity
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 平板模式的 Compose 列表 ([tvTouchScroll], 与 iPad 上同一套): 拖到头再往外拉, 内容跟着挪 (橡皮筋, 比手指挪得少), 松手弹回原位;
 * 甩到头冲出去一点再弹回. 横排卡片行 ([rememberTvRowLandingFlingBehavior]) 松手落到一张贴着行首的位置.
 */
@OptIn(ExperimentalTestApi::class)
class TvTouchScrollTest {
    @Composable
    private fun TouchList(state: LazyListState) {
        CompositionLocalProvider(*tvTouchScroll(touchInput = true)) {
            LazyColumn(Modifier.size(200.dp, 400.dp).testTag(LIST), state = state, flingBehavior = tvTouchFlingBehavior()) {
                items(30) { Box(Modifier.fillMaxWidth().height(50.dp).testTag("item$it")) }
            }
        }
    }

    @Test
    fun `pulling past the top shifts the content and it springs back`() = runAniComposeUiTest {
        setContent { TouchList(LazyListState()) }
        val top = onNodeWithTag("item0").getUnclippedBoundsInRoot().top
        onNodeWithTag(LIST).performTouchInput {
            down(center)
            moveBy(Offset(0f, 100f))
            moveBy(Offset(0f, 200f))
        }
        val pulled = onNodeWithTag("item0").getUnclippedBoundsInRoot().top - top
        assertTrue(pulled > 0.dp, "内容跟着往下挪: $pulled")
        // 橡皮筋: 手指拉了 300 像素 (减去起拖的那一截), 内容挪得更少
        assertTrue(pulled.value * density.density < 300f, "比手指挪得少: $pulled")
        onNodeWithTag(LIST).performTouchInput { up() }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(top, onNodeWithTag("item0").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun `a fling into the top bounces past the edge and comes back`() = runAniComposeUiTest {
        setContent { TouchList(LazyListState(firstVisibleItemIndex = 10)) }
        val listTop = onNodeWithTag(LIST).getUnclippedBoundsInRoot().top
        mainClock.autoAdvance = false
        onNodeWithTag(LIST).performTouchInput {
            swipeWithVelocity(center, center + Offset(0f, 100f), endVelocity = 5000f)
        }
        // 第一项冲到列表顶以下 (内容整体往下挪了), 最远多少
        var peak = 0f
        repeat(180) {
            mainClock.advanceTimeByFrame()
            val item = onAllNodesWithTag("item0").fetchSemanticsNodes().firstOrNull() ?: return@repeat
            peak = maxOf(peak, item.positionInRoot.y - listTop.value * density.density)
        }
        assertTrue(peak > 1f, "冲出去 $peak 像素")
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(listTop, onNodeWithTag("item0").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun `a pull past half the detent stays there and scrolling up collapses it first`() = runAniComposeUiTest {
        lateinit var overscroll: TvTouchDetentOverscroll
        val detentPx = 120f
        setContent {
            overscroll = rememberTvTouchDetentOverscroll { detentPx }
            LazyColumn(
                Modifier.size(200.dp, 400.dp).testTag(LIST),
                flingBehavior = tvTouchFlingBehavior(),
                overscrollEffect = overscroll,
            ) {
                items(30) { Box(Modifier.fillMaxWidth().height(50.dp).testTag("item$it")) }
            }
        }
        val top = onNodeWithTag("item0").getUnclippedBoundsInRoot().top
        // 慢慢拉过停靠位的一半再停住松手: 吸到停靠位, 停在那里
        onNodeWithTag(LIST).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 12f), delayMillis = 50) }
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(detentPx, overscroll.pullPx, 1f)
        val held = onNodeWithTag("item0").getUnclippedBoundsInRoot().top - top
        assertEquals(detentPx, held.value * density.density, 1.5f)
        // 往上拖: 先收回停靠位, 内容不滚
        onNodeWithTag(LIST).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, -10f), delayMillis = 50) }
        }
        assertTrue(overscroll.pullPx < detentPx - 50f, "往上拖先收回: ${overscroll.pullPx}")
        onNodeWithTag(LIST).performTouchInput { up() }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(0f, overscroll.pullPx, 1f)
    }

    @Test
    fun `a short pull under half the detent springs back`() = runAniComposeUiTest {
        lateinit var overscroll: TvTouchDetentOverscroll
        setContent {
            overscroll = rememberTvTouchDetentOverscroll { 300f }
            LazyColumn(Modifier.size(200.dp, 400.dp).testTag(LIST), overscrollEffect = overscroll) {
                items(30) { Box(Modifier.fillMaxWidth().height(50.dp)) }
            }
        }
        onNodeWithTag(LIST).performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, 12f), delayMillis = 50) }
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(0f, overscroll.pullPx, 1f)
    }

    @Test
    fun `a pull keeps the detent it started with`() = runAniComposeUiTest {
        lateinit var overscroll: TvTouchDetentOverscroll
        var detent by mutableStateOf(0f)
        setContent {
            overscroll = rememberTvTouchDetentOverscroll { detent }
            LazyColumn(Modifier.size(200.dp, 400.dp).testTag(LIST), overscrollEffect = overscroll) {
                items(30) { Box(Modifier.fillMaxWidth().height(50.dp)) }
            }
        }
        // 没有停靠位时拉开 (橡皮筋), 拉着的途中页面给了停靠位: 内容不跳, 这一下照原来的算法弹回
        onNodeWithTag(LIST).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 20f), delayMillis = 50) }
        }
        val before = overscroll.pullPx
        assertTrue(before > 0f)
        detent = 300f
        waitForIdle()
        assertEquals(before, overscroll.pullPx, 0.5f)
        onNodeWithTag(LIST).performTouchInput {
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(0f, overscroll.pullPx, 1f)
    }

    @Test
    fun `catching the bounce of a fling into the top and pulling past half the detent holds it there`() = runAniComposeUiTest {
        lateinit var overscroll: TvTouchDetentOverscroll
        val detentPx = 120f
        setContent {
            overscroll = rememberTvTouchDetentOverscroll { detentPx }
            LazyColumn(
                Modifier.size(200.dp, 400.dp).testTag(LIST),
                state = remember { LazyListState(firstVisibleItemIndex = 10) },
                flingBehavior = tvTouchFlingBehavior(),
                overscrollEffect = overscroll,
            ) {
                items(30) { Box(Modifier.fillMaxWidth().height(50.dp)) }
            }
        }
        mainClock.autoAdvance = false
        onNodeWithTag(LIST).performTouchInput {
            swipeWithVelocity(center, center + Offset(0f, 100f), endVelocity = 5000f)
        }
        // 甩到头冲出去 (这一下没有停靠位, 照橡皮筋)
        var frames = 0
        while (overscroll.pullPx < 1f && frames++ < 180) mainClock.advanceTimeByFrame()
        assertTrue(overscroll.pullPx >= 1f, "甩到头冲出去了")
        // 弹的途中手指接住, 慢慢往下拉过停靠位的一半再停住松手: 照拉开算, 停在停靠位 (不是弹回 0)
        onNodeWithTag(LIST).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 12f), delayMillis = 50) }
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(detentPx, overscroll.pullPx, 1f)
    }

    @Test
    fun `resting on the detent a tap on an item clicks it`() = runAniComposeUiTest {
        lateinit var overscroll: TvTouchDetentOverscroll
        var clicked = -1
        val detentPx = 120f
        setContent {
            overscroll = rememberTvTouchDetentOverscroll { detentPx }
            LazyColumn(
                Modifier.size(200.dp, 400.dp).testTag(LIST),
                flingBehavior = tvTouchFlingBehavior(),
                overscrollEffect = overscroll,
            ) {
                items(30) { i -> Box(Modifier.fillMaxWidth().height(50.dp).testTag("item$i").clickable { clicked = i }) }
            }
        }
        onNodeWithTag(LIST).performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, 12f), delayMillis = 50) }
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(detentPx, overscroll.pullPx, 1f)
        // 停在停靠位上 (大图状态) 点下面的一项: 照常收到点击, 不被列表当成接住
        onNodeWithTag("item2").performTouchInput { click() }
        waitForIdle()
        assertEquals(2, clicked)
        assertEquals(detentPx, overscroll.pullPx, 1f)
    }

    @Test
    fun `resting on the detent can be restored without a spring`() = runAniComposeUiTest {
        lateinit var overscroll: TvTouchDetentOverscroll
        val detentPx = 120f
        setContent {
            overscroll = rememberTvTouchDetentOverscroll { detentPx }
            LazyColumn(Modifier.size(200.dp, 400.dp).testTag(LIST), overscrollEffect = overscroll) {
                items(30) { Box(Modifier.fillMaxWidth().height(50.dp).testTag("item$it")) }
            }
        }
        val top = onNodeWithTag("item0").getUnclippedBoundsInRoot().top
        // 返回本页时恢复大图状态: 当场停在停靠位上, 过一会儿也不收回
        runOnIdle { assertTrue(overscroll.restOnDetent()) }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertTrue(overscroll.restingOnDetent)
        assertEquals(detentPx, overscroll.pullPx, 0.5f)
        val held = onNodeWithTag("item0").getUnclippedBoundsInRoot().top - top
        assertEquals(detentPx, held.value * density.density, 1.5f)
    }

    /** 横排卡片行: 每张 80dp、列距 10dp, 行首留 20dp. */
    @Composable
    private fun TouchRow(state: LazyListState) {
        CompositionLocalProvider(*tvTouchScroll(touchInput = true)) {
            LazyRow(
                Modifier.size(400.dp, 100.dp).testTag(LIST),
                state = state,
                flingBehavior = rememberTvRowLandingFlingBehavior(state),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp),
            ) {
                items(30) { Box(Modifier.size(80.dp, 100.dp)) }
            }
        }
    }

    /** 贴着行首的那张 (偏移 0 = 左缘贴着 contentPadding 的起点), 没有就 null. */
    private fun LazyListState.itemOnStartLine(): Int? = layoutInfo.visibleItemsInfo.firstOrNull { it.offset == 0 }?.index

    @Test
    fun `a row flicked sideways lands with an item on the row start`() = runAniComposeUiTest {
        val state = LazyListState()
        setContent { TouchRow(state) }
        onNodeWithTag(LIST).performTouchInput {
            swipeWithVelocity(center, center - Offset(100f, 0f), endVelocity = 2000f)
        }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        val landed = state.itemOnStartLine()
        assertTrue(landed != null && landed > 1, "落到第 $landed 张贴着行首")
    }

    @Test
    fun `a row released between two items settles on the nearer one`() = runAniComposeUiTest {
        val state = LazyListState()
        setContent { TouchRow(state) }
        val step = (80 + 10) * density.density
        // 慢慢往左拖 1.3 张再停住松手 (不带速度): 落回第 1 张; 再拖 1.7 张: 落到第 3 张
        for ((cards, expected) in listOf(1.3f to 1, 1.7f to 3)) {
            onNodeWithTag(LIST).performTouchInput {
                down(center)
                // 先过起拖的门槛 (那一截不算进拖动)
                moveBy(Offset(-viewConfiguration.touchSlop - 1f, 0f), delayMillis = 50)
                repeat(10) { moveBy(Offset(-step * cards / 10, 0f), delayMillis = 50) }
                moveBy(Offset.Zero, delayMillis = 300)
                up()
            }
            mainClock.advanceTimeBy(2000)
            waitForIdle()
            assertEquals(expected, state.itemOnStartLine())
        }
    }

    private companion object {
        const val LIST = "list"
    }
}
