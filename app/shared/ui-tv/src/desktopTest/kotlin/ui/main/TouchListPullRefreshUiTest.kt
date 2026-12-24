/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 列表页的下拉刷新 ([rememberTouchListPullRefresh]): 列表跟着手指往下走, 拉过触发距离松手才刷, 刷完收回 */
class TouchListPullRefreshUiTest {
    private var refreshed = 0
    private var busy by mutableStateOf(false)
    private lateinit var refresh: TouchListPullRefresh
    private lateinit var scope: CoroutineScope

    private fun content(): @Composable () -> Unit = {
        refresh = rememberTouchListPullRefresh(onRefresh = { refreshed++; busy = true }, busy = { busy }, enabled = true)!!
        scope = rememberCoroutineScope()
        Box(Modifier.size(360.dp, 640.dp)) {
            LazyColumn(Modifier.fillMaxSize().testTag(LIST), overscrollEffect = refresh.overscroll) {
                items(40) { Box(Modifier.fillMaxWidth().height(60.dp).testTag("item$it")) }
            }
            TouchListPullRefreshIndicator(refresh, top = 0.dp)
        }
    }

    @Test
    fun `pulling far down moves the list with the finger and refreshes on release until the page is done`() = runAniComposeUiTest {
        setContent(content())
        val top = onNodeWithTag("item0").getUnclippedBoundsInRoot().top
        onNodeWithTag(LIST).performTouchInput {
            down(Offset(centerX, 20f))
            repeat(20) { moveBy(Offset(0f, 30f), delayMillis = 30) }
        }
        // 拉着时整个列表跟着往下走 (不是盖一个圈在上面)
        assertTrue(onNodeWithTag("item0").getUnclippedBoundsInRoot().top > top + 60.dp, "列表跟着往下走")
        assertEquals(0, refreshed)
        onNodeWithTag(LIST).performTouchInput {
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.advanceTimeBy(500)
        assertEquals(1, refreshed)
        assertTrue(refresh.refreshing)
        // 停在让出圈的那一截
        val held = onNodeWithTag("item0").getUnclippedBoundsInRoot().top - top
        assertEquals(TOUCH_PULL_REFRESH_DETENT.value, held.value, 2f)
        // 页面刷完 (至少转一会儿) 收回
        Snapshot.withMutableSnapshot { busy = false }
        // 等的那段 (至少转一会儿) 按真实时间算
        waitUntil(timeoutMillis = 5_000) { !refresh.refreshing }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertTrue(!refresh.refreshing)
        assertEquals(top, onNodeWithTag("item0").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun `refreshing without a finger moves the list down to the spinner and back when done`() = runAniComposeUiTest {
        setContent(content())
        val top = onNodeWithTag("item0").getUnclippedBoundsInRoot().top
        // 同点了底栏那一格: 不经手指拉开、出圈、开始刷
        runOnIdle { scope.launch { refresh.refreshWithIndicator() } }
        mainClock.advanceTimeBy(1000)
        assertEquals(1, refreshed)
        assertTrue(refresh.refreshing)
        val held = onNodeWithTag("item0").getUnclippedBoundsInRoot().top - top
        assertEquals(TOUCH_PULL_REFRESH_DETENT.value, held.value, 2f)
        Snapshot.withMutableSnapshot { busy = false }
        waitUntil(timeoutMillis = 5_000) { !refresh.refreshing }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(top, onNodeWithTag("item0").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun `a short pull springs back without refreshing`() = runAniComposeUiTest {
        setContent(content())
        val top = onNodeWithTag("item0").getUnclippedBoundsInRoot().top
        onNodeWithTag(LIST).performTouchInput {
            down(Offset(centerX, 20f))
            repeat(6) { moveBy(Offset(0f, 15f), delayMillis = 30) }
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(0, refreshed)
        assertEquals(top, onNodeWithTag("item0").getUnclippedBoundsInRoot().top)
    }

    private fun shortGrid(): @Composable () -> Unit = {
        refresh = rememberTouchListPullRefresh(onRefresh = { refreshed++; busy = true }, busy = { busy }, enabled = true)!!
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.size(360.dp, 640.dp).testTag(LIST).touchListShortPull(refresh), overscrollEffect = refresh.overscroll) {
            items(2) { Box(Modifier.fillMaxWidth().height(60.dp).testTag("item$it")) }
        }
    }

    @Test
    fun `a grid with only a few items can be pulled to refresh`() = runAniComposeUiTest {
        setContent(shortGrid())
        val top = onNodeWithTag("item0").getUnclippedBoundsInRoot().top
        onNodeWithTag(LIST).performTouchInput {
            down(Offset(centerX, 20f))
            repeat(20) { moveBy(Offset(0f, 30f), delayMillis = 30) }
        }
        assertTrue(onNodeWithTag("item0").getUnclippedBoundsInRoot().top > top + 60.dp, "列表跟着往下走")
        assertEquals(0, refreshed)
        onNodeWithTag(LIST).performTouchInput {
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.advanceTimeBy(500)
        assertEquals(1, refreshed)
        assertEquals(TOUCH_PULL_REFRESH_DETENT.value, (onNodeWithTag("item0").getUnclippedBoundsInRoot().top - top).value, 2f)
        Snapshot.withMutableSnapshot { busy = false }
        waitUntil(timeoutMillis = 5_000) { !refresh.refreshing }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(top, onNodeWithTag("item0").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun `a grid with only a few items pulled back or pushed up does not refresh`() = runAniComposeUiTest {
        setContent(shortGrid())
        val top = onNodeWithTag("item0").getUnclippedBoundsInRoot().top
        // 拉开又推回去, 再接着往上推: 松手回到原位, 不刷
        onNodeWithTag(LIST).performTouchInput {
            down(Offset(centerX, 20f))
            repeat(20) { moveBy(Offset(0f, 20f), delayMillis = 30) }
            repeat(30) { moveBy(Offset(0f, -20f), delayMillis = 30) }
            moveBy(Offset.Zero, delayMillis = 300)
            up()
        }
        mainClock.advanceTimeBy(2000)
        waitForIdle()
        assertEquals(0, refreshed)
        assertEquals(top, onNodeWithTag("item0").getUnclippedBoundsInRoot().top)
    }

    private companion object {
        private const val LIST = "list"
    }
}
