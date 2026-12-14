/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ContentSwipeBackTest {
    private val events = mutableListOf<String>()
    private var lastProgress = 0f
    private var maxProgress = 0f
    private var progressAtCancel = -1f
    private val dispatcher = NavigationEventDispatcher()
    private val owner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher: NavigationEventDispatcher = dispatcher
    }
    private val handler = object : NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, true) {
        override fun onBackStarted(event: NavigationEvent) {
            events += "started"
        }

        override fun onBackProgressed(event: NavigationEvent) {
            lastProgress = event.progress
            maxProgress = maxOf(maxProgress, event.progress)
        }

        override fun onBackCompleted() {
            events += "completed"
        }

        override fun onBackCancelled() {
            events += "cancelled"
            progressAtCancel = lastProgress
        }
    }
    private lateinit var row: LazyListState
    private var clicks = 0

    /** 400 × 600 的页面: 上面一条横排 (100 高), 下面竖滚的列表 */
    private fun AniComposeUiTest.show(enabled: Boolean = true, rowStart: Int = 0, cancelRelease: Boolean = false) {
        dispatcher.addHandler(handler)
        setContent {
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                row = rememberLazyListState(rowStart)
                // 系统取消在 Compose 中是已消费的抬起。桌面注入器的 cancel 只清注入状态，在分派首轮模拟该事件。
                val gesture = if (cancelRelease) Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.filter { !it.pressed }.forEach { it.consume() }
                        }
                    }
                } else Modifier
                Column(Modifier.size(400.dp, 600.dp).then(gesture).then(rememberContentSwipeBack { enabled })) {
                    LazyRow(Modifier.fillMaxWidth().height(100.dp).testTag("row"), state = row) {
                        items(20) { Box(Modifier.size(100.dp)) }
                    }
                    LazyColumn(Modifier.fillMaxWidth().height(500.dp).testTag("list")) {
                        // 点得动的一行行 (点按会先吃掉按下那一下)
                        items(50) { Box(Modifier.fillMaxWidth().height(60.dp).clickable { clicks++ }) }
                    }
                }
            }
        }
    }

    private fun AniComposeUiTest.dragOn(tag: String, from: Offset, to: Offset, millis: Long = 300) {
        onNodeWithTag(tag).performTouchInput { swipe(from, to, millis) }
        waitForIdle()
    }

    @Test
    fun `swipe right on the page goes back`() = runAniComposeUiTest {
        show()
        dragOn("list", Offset(100f, 200f), Offset(350f, 200f))
        assertEquals(listOf("started", "completed"), events)
        assertEquals(0, clicks)
    }

    @Test
    fun `tap on a row still clicks`() = runAniComposeUiTest {
        show()
        onNodeWithTag("list").performTouchInput { click(Offset(200f, 30f)) }
        waitForIdle()
        assertEquals(1, clicks)
        assertEquals(emptyList(), events)
    }

    @Test
    fun `short slow swipe goes back to where it was`() = runAniComposeUiTest {
        show()
        dragOn("list", Offset(100f, 200f), Offset(150f, 200f), millis = 1500)
        assertEquals(listOf("started", "cancelled"), events)
        assertTrue(maxProgress > 0f && maxProgress < CONTENT_SWIPE_COMPLETE_FRACTION)
        // 进度先回到 0 才报取消 (页面导航收到取消时已在原位)
        assertEquals(0f, progressAtCancel)
    }

    @Test
    fun `new swipe while settling back is ignored`() = runAniComposeUiTest {
        show()
        mainClock.autoAdvance = false
        onNodeWithTag("list").performTouchInput { swipe(Offset(100f, 200f), Offset(160f, 200f), 1500) }
        // 松手后退回的动画还在跑: 马上再往右拖一次
        mainClock.advanceTimeByFrame()
        onNodeWithTag("list").performTouchInput { swipe(Offset(100f, 300f), Offset(350f, 300f), 300) }
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(listOf("started", "cancelled"), events)
    }

    @Test
    fun `vertical drag scrolls the list instead`() = runAniComposeUiTest {
        show()
        dragOn("list", Offset(200f, 400f), Offset(220f, 100f))
        assertEquals(emptyList(), events)
    }

    @Test
    fun `leftward drag is not back`() = runAniComposeUiTest {
        show()
        dragOn("list", Offset(350f, 200f), Offset(100f, 200f))
        assertEquals(emptyList(), events)
    }

    @Test
    fun `drag starting at the left edge is left to the platform`() = runAniComposeUiTest {
        show()
        dragOn("list", Offset(8f, 200f), Offset(300f, 200f))
        assertEquals(emptyList(), events)
    }

    @Test
    fun `row at its start hands the drag to back`() = runAniComposeUiTest {
        show(rowStart = 0)
        dragOn("row", Offset(100f, 50f), Offset(350f, 50f))
        assertEquals(listOf("started", "completed"), events)
        assertEquals(0, row.firstVisibleItemIndex)
    }

    @Test
    fun `row scrolled away keeps the drag`() = runAniComposeUiTest {
        show(rowStart = 5)
        dragOn("row", Offset(100f, 50f), Offset(350f, 50f))
        assertEquals(emptyList(), events)
        assertTrue(row.firstVisibleItemIndex < 5)
    }

    @Test
    fun `cancellation never commits back on the page or a nested row`() = runAniComposeUiTest {
        show(cancelRelease = true)
        for (tag in listOf("list", "row")) {
            events.clear()
            onNodeWithTag(tag).performTouchInput {
                down(Offset(100f, 50f))
                moveTo(Offset(150f, 50f))
                moveTo(Offset(350f, 50f))
                up()
            }
            waitForIdle()
            assertEquals(listOf("started", "cancelled"), events, tag)
        }
    }

    @Test
    fun `disabled page does nothing`() = runAniComposeUiTest {
        show(enabled = false)
        dragOn("list", Offset(100f, 200f), Offset(350f, 200f))
        assertEquals(emptyList(), events)
    }

    @Test
    fun `nothing to go back to does nothing`() = runAniComposeUiTest {
        handler.isBackEnabled = false
        show()
        dragOn("list", Offset(100f, 200f), Offset(350f, 200f))
        assertEquals(emptyList(), events)
    }

    @Test
    fun `release rule follows distance and fling direction`() {
        val density = Density(2f)
        assertTrue(contentSwipeShouldComplete(0.31f, 0f, density))
        assertFalse(contentSwipeShouldComplete(0.1f, 0f, density))
        // 往右甩: 每秒 500dp = 1000px
        assertTrue(contentSwipeShouldComplete(0.1f, 1200f, density))
        // 拖过了但往左甩回去
        assertFalse(contentSwipeShouldComplete(0.5f, -1200f, density))
    }
}
