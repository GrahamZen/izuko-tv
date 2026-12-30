/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.RecyclerView
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.focus.rememberTvFocusScope
import me.him188.ani.app.ui.foundation.focus.rememberTvGridFocus
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TvBackdropTreatment
import me.him188.ani.app.ui.foundation.tv.TvTouchScrollPhysics
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 触屏上网格页 ([TvNativeGridPageHost]) 停在手指滚到的地方: 进详情页再返回 (页面重建)、换标签再换回来, 都原样停在那里 —— 停的地方可以在两行之间,
 * 选中的那张可以已经滚出屏外. 没看过的标签从头排. 见 [TvNativeGridView.placeAt].
 */
class TvNativeGridPageTouchRestoreTest {
    private val host = TvNativeTestHost()
    private var shown by mutableStateOf(true)
    private var key by mutableIntStateOf(0)
    private var count by mutableIntStateOf(60)

    /** 这几张换了内容 (那一部的资料刷新了) */
    private var refreshed by mutableStateOf(emptySet<Int>())
    private val clicks = mutableListOf<Int>()
    private lateinit var state: TvNativeGridPageState

    private fun launch() {
        host.launch()
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(
                    LocalSketch provides host.sketch,
                    LocalThemeSettings provides ThemeSettings.Default,
                    LocalTvTouchInputEnabled provides true,
                ) {
                    val pages = rememberSaveableStateHolder()
                    if (shown) {
                        pages.SaveableStateProvider("page") {
                            val page = rememberTvNativeGridPageState()
                            state = page
                            val cards = testCards(count).mapIndexed { i, card -> if (i in refreshed) card?.copy(title = "刷新 $i") else card }
                            TvNativeGridPageHost(
                                state = page,
                                metrics = testGridPageMetrics(),
                                cardWidth = 120.dp,
                                gridKey = key,
                                slideDirection = { _, _ -> 0 },
                                items = cards,
                                cards = cards,
                                focusableCount = { cards.size },
                                heroEnabled = false,
                                badge = null,
                                fadeColor = Color.Black,
                                treatment = TvBackdropTreatment(),
                                gridFocus = rememberTvGridFocus(rememberTvFocusScope()),
                                farJump = { false },
                                onFarJumpConsumed = {},
                                callbacks = TvNativeGridPageCallbacks(
                                    onCardFocused = { _, _ -> },
                                    onCardClick = { index, _ -> clicks += index },
                                    onTopRowUp = { false },
                                    onGridFocusChanged = {},
                                    onScrollingChanged = {},
                                ),
                                menuFor = null,
                            )
                        }
                    }
                }
            }
        }
        waitForCards()
    }

    @AfterTest
    fun tearDown() = host.close()

    private fun waitForCards() {
        host.waitUntil("卡片排出来") { state.view?.isAttachedToWindow == true && (state.view?.grid?.childCount ?: 0) > 0 }
        host.instrumentation.waitForIdleSync()
    }

    /** 第 [index] 张的顶在网格里的位置; 没排出来 = null. 在主线程上调. */
    private fun topOf(index: Int): Int? = state.view?.grid?.findViewHolderForAdapterPosition(index)?.itemView?.top

    /** 滚了多远: 露出的第一张与它的顶; 一张都没有 = null. 在主线程上调. */
    private fun firstShown(): Pair<Int, Int>? {
        val grid = state.view?.grid ?: return null
        return (0 until grid.childCount).map { grid.getChildAt(it) }.filter { it.bottom > 0 && grid.getChildAdapterPosition(it) >= 0 }
            .minByOrNull { grid.getChildAdapterPosition(it) }
            ?.let { grid.getChildAdapterPosition(it) to it.top }
    }

    /** 停稳以后的 [firstShown] */
    private fun place(): Pair<Int, Int> {
        host.waitUntil("停稳") { state.view?.grid?.scrollState == RecyclerView.SCROLL_STATE_IDLE }
        return assertNotNull(host.onMain { firstShown() })
    }

    private fun scroll(dy: Int) {
        host.onMain { state.view!!.grid!!.scrollBy(0, dy) }
        host.instrumentation.waitForIdleSync()
    }

    /** 手指碰网格页一下: 直接派给视图, 坐标是视图里的. 在主线程上调. */
    private fun touch(action: Int, down: Long, at: Long, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, at, action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        state.view!!.dispatchTouchEvent(event)
        event.recycle()
    }

    /** 从下往上甩一下, 松手时网格还在滑 */
    private fun flingUp(steps: Int = 8, stepMillis: Long = 16) = host.onMain {
        val view = state.view!!
        val down = SystemClock.uptimeMillis() - steps * stepMillis
        val x = view.width / 2f
        for (i in 0..steps) {
            val y = view.height * (0.8f - 0.4f * i / steps)
            touch(if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE, down, down + i * stepMillis, x, y)
        }
        touch(MotionEvent.ACTION_UP, down, down + steps * stepMillis, x, view.height * 0.4f)
    }

    /** 屏幕中间那一行的一张 (第几张, 中心在网格页里的位置). 在主线程上调. */
    private fun cardInTheMiddle(): Triple<Int, Float, Float> {
        val view = state.view!!
        val grid = view.grid!!
        val index = assertNotNull(grid.indexNearestViewportCenter(2))
        val card = assertNotNull(grid.findViewHolderForAdapterPosition(index)).itemView as TvNativeCardView
        val rect = card.coverRectInWindow()
        val origin = IntArray(2).also { view.getLocationInWindow(it) }
        return Triple(index, rect.exactCenterX() - origin[0], rect.exactCenterY() - origin[1])
    }

    private fun leaveAndComeBack(whileAway: () -> Unit = {}) {
        val before = state.view
        host.onMain { shown = false }
        host.waitUntil("页面离开组合") { before?.isAttachedToWindow != true }
        host.onMain {
            whileAway()
            shown = true
        }
        host.waitUntil("页面重建") { state.view !== before && state.view != null }
    }

    private fun assertSamePlace(before: Pair<Int, Int>) {
        host.instrumentation.waitForIdleSync()
        assertEquals(before, place(), "停在原处")
    }

    @Test
    fun `coming back from a details page keeps the place the finger scrolled to`() {
        launch()
        scroll(1234)
        // 点的那张: 屏上中间一行
        host.onMain { state.view!!.grid!!.let { it.focusItem(it.indexNearestViewportCenter(2)!!) } }
        host.instrumentation.waitForIdleSync()
        val before = place()
        assertTrue(before.first > 0, "滚下去了: $before")
        leaveAndComeBack()
        waitForCards()
        assertSamePlace(before)
    }

    @Test
    fun `a card tapped while the wall is still gliding is where the page comes back to`() {
        launch()
        host.onMain { state.view!!.grid!!.focusItem(1) }
        host.instrumentation.waitForIdleSync()
        val speed = TvNativeScrollSpeed()
        host.onMain { state.view!!.grid!!.addOnScrollListener(speed) }
        flingUp()
        // 滑得慢下来、还没停: 这时点算点中卡片
        host.waitUntil("滑慢了") {
            val grid = state.view!!.grid!!
            val slow = grid.scrollState == RecyclerView.SCROLL_STATE_SETTLING && speed.pxPerSecond > 0f &&
                TvTouchScrollPhysics.tapPassesScroll(speed.pxPerSecond / grid.resources.displayMetrics.density)
            if (slow) {
                val (index, x, y) = cardInTheMiddle()
                val now = SystemClock.uptimeMillis()
                touch(MotionEvent.ACTION_DOWN, now, now, x, y)
                touch(MotionEvent.ACTION_UP, now, now + 40, x, y)
                assertEquals(listOf(index), clicks, "点中了")
            }
            slow
        }
        host.instrumentation.waitForIdleSync()
        val before = place()
        assertTrue(before.first > 0, "滚下去了: $before")
        leaveAndComeBack()
        waitForCards()
        assertSamePlace(before)
    }

    @Test
    fun `the place is kept when the selected card has been scrolled out of view`() {
        launch()
        host.onMain { state.view!!.grid!!.focusItem(1) }
        host.instrumentation.waitForIdleSync()
        host.onMain { state.view!!.scrollToTop() }
        scroll(1500)
        val before = place()
        leaveAndComeBack()
        waitForCards()
        assertSamePlace(before)
    }

    @Test
    fun `cards that arrive after the page is rebuilt still land at the same place`() {
        launch()
        scroll(1234)
        host.onMain { state.view!!.grid!!.let { it.focusItem(it.indexNearestViewportCenter(2)!!) } }
        host.instrumentation.waitForIdleSync()
        val before = place()
        leaveAndComeBack(whileAway = { count = 0 })
        host.instrumentation.waitForIdleSync()
        host.onMain { count = 60 }
        waitForCards()
        assertSamePlace(before)
    }

    @Test
    fun `refreshed cards do not move the wall`() {
        launch()
        // 连着滚三段, 每段停下后换几张屏上的
        repeat(3) { round ->
            scroll(1234)
            val before = place()
            host.onMain { refreshed = setOf(before.first + 1, before.first + 7 + round) }
            assertSamePlace(before)
        }
    }

    @Test
    fun `cards refreshed right after coming back do not move the wall`() {
        launch()
        scroll(1234)
        host.onMain { state.view!!.grid!!.let { it.focusItem(it.indexNearestViewportCenter(2)!!) } }
        host.instrumentation.waitForIdleSync()
        val before = place()
        leaveAndComeBack()
        waitForCards()
        // 点开的那一部, 焦点也在它身上
        host.onMain { refreshed = setOf(state.view!!.grid!!.indexNearestViewportCenter(2)!!) }
        assertSamePlace(before)
    }

    @Test
    fun `more pages arriving while the finger drags do not pull the wall back`() {
        launch()
        scroll(1234)
        val drags = 10
        val step = 40f
        val down = SystemClock.uptimeMillis()
        val tops = mutableListOf<Pair<Int, Int>>()
        host.onMain {
            val view = state.view!!
            touch(MotionEvent.ACTION_DOWN, down, down, view.width / 2f, view.height * 0.8f)
        }
        for (i in 1..drags) {
            // 拖到一半: 后面一页到了, 屏上又有一张换了内容
            if (i == drags / 2) {
                host.onMain {
                    count = 90
                    refreshed = setOf(firstShown()!!.first + 1)
                }
                host.instrumentation.waitForIdleSync()
            }
            host.onMain {
                val view = state.view!!
                touch(MotionEvent.ACTION_MOVE, down, SystemClock.uptimeMillis(), view.width / 2f, view.height * 0.8f - step * i)
            }
            host.instrumentation.waitForIdleSync()
            tops += assertNotNull(host.onMain { firstShown() })
        }
        host.onMain {
            val view = state.view!!
            touch(MotionEvent.ACTION_UP, down, SystemClock.uptimeMillis(), view.width / 2f, view.height * 0.8f - step * drags)
        }
        assertEquals(tops.sortedWith(compareBy({ it.first }, { -it.second })), tops, "一路往下, 没有往回跳")
        assertTrue(tops.last() != tops.first(), "拖动了: $tops")
    }

    @Test
    fun `switching tabs and back keeps each tab where it was`() {
        launch()
        val top = assertNotNull(host.onMain { topOf(0) })
        scroll(900)
        val first = place()
        // 三个标签轮着看: 第三个用的是第一个让出来的那份网格, 要从头排
        host.onMain { key = 1 }
        host.waitUntil("换到第二个标签, 从头排") { state.view!!.currentKey == 1 && topOf(0) == top }
        scroll(400)
        val second = place()
        host.onMain { key = 2 }
        host.waitUntil("换到第三个标签, 从头排") { state.view!!.currentKey == 2 && topOf(0) == top }
        host.onMain { key = 0 }
        host.waitUntil("换回第一个标签") { state.view!!.currentKey == 0 }
        assertSamePlace(first)
        host.onMain { key = 1 }
        host.waitUntil("换回第二个标签") { state.view!!.currentKey == 1 }
        assertSamePlace(second)
    }
}
