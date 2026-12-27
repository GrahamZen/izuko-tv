/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.collection

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.RecyclerView
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TvBackdropTreatment
import me.him188.ani.app.ui.foundation.tv.TvTouchScrollPhysics
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCardView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageHost
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeScrollSpeed
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import me.him188.ani.app.ui.foundation.tv.nativeview.rememberTvNativeGridPageState
import me.him188.ani.app.ui.foundation.tv.nativeview.testCards
import me.him188.ani.app.ui.foundation.tv.nativeview.testGridPageMetrics
import me.him188.ani.app.ui.foundation.tv.nativeview.view
import me.him188.ani.app.ui.main.TvPosterWallPreviewPage
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 平板上标签页骨架 ([TvTabWallPage], 订阅页、追番页): 手指滚过的海报墙, 点开一部再返回停在原处 —— 停稳了点、还在滑时点都一样. */
class TvTabWallPageTouchReturnTest {
    private val host = TvNativeTestHost()
    private var shown by mutableStateOf(true)
    private val opened = mutableListOf<Int>()
    private lateinit var state: TvNativeGridPageState
    private val speed = TvNativeScrollSpeed()

    @BeforeTest
    fun setUp() {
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
                    if (shown) pages.SaveableStateProvider("page") { Page() }
                }
            }
        }
        waitForCards()
        host.onMain {
            state.view!!.grid!!.addOnScrollListener(speed)
        }
    }

    @Composable
    private fun Page() {
        val page = rememberTvNativeGridPageState()
        state = page
        TvTabWallPage(
            nativeState = page,
            tabs = listOf(0, 1),
            gridTab = { 0 },
            showGridTab = {},
            gridKeyOf = { it },
            counts = { SUBJECTS.size },
            label = { "tab $it" },
            items = TvTabWallListItems { SUBJECTS },
            subjectIdOf = { it },
            onOpen = { opened += it },
            onPlay = {},
            onRefresh = {},
            page = "test",
            wallScalePage = TvPosterWallPreviewPage.COLLECTION,
        ) {
            TvNativeGridPageHost(
                state = nativeState,
                metrics = testGridPageMetrics(),
                cardWidth = 120.dp,
                gridKey = gridKey,
                slideDirection = slideDirection,
                items = SUBJECTS,
                cards = CARDS,
                focusableCount = { SUBJECTS.size },
                heroEnabled = false,
                badge = null,
                fadeColor = Color.Black,
                treatment = TvBackdropTreatment(),
                gridFocus = gridFocus,
                farJump = farJump,
                onFarJumpConsumed = onFarJumpConsumed,
                callbacks = callbacks,
                menuFor = null,
                landingIndex = landingIndex,
                extensions = extensions,
            )
        }
    }

    @AfterTest
    fun tearDown() = host.close()

    private fun waitForCards() {
        host.waitUntil("卡片排出来") { state.view?.isAttachedToWindow == true && (state.view?.grid?.childCount ?: 0) > 0 }
        host.instrumentation.waitForIdleSync()
    }

    /** 滚了多远: 露出的第一张与它的顶. */
    private fun place(): Pair<Int, Int> = host.onMain {
        val grid = state.view!!.grid!!
        val first = (0 until grid.childCount).map { grid.getChildAt(it) }.filter { it.bottom > 0 && grid.getChildAdapterPosition(it) >= 0 }
            .minBy { grid.getChildAdapterPosition(it) }
        grid.getChildAdapterPosition(first) to first.top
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
        for (i in 0..steps) {
            val y = view.height * (0.8f - 0.4f * i / steps)
            touch(if (i == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_MOVE, down, down + i * stepMillis, view.width / 2f, y)
        }
        touch(MotionEvent.ACTION_UP, down, down + steps * stepMillis, view.width / 2f, view.height * 0.4f)
    }

    /** 点屏幕中间那一行的一张: 按下, 隔几帧 (排版照常走) 再抬起. [ready] 为真的那一刻按下. 返回点的是第几张 */
    private fun tapMiddleCard(ready: () -> Boolean): Int {
        var index = -1
        var x = 0f
        var y = 0f
        var down = 0L
        host.waitUntil("可以点了") {
            if (!ready()) return@waitUntil false
            val view = state.view!!
            val grid = view.grid!!
            index = assertNotNull(grid.indexNearestViewportCenter(2))
            val rect = (assertNotNull(grid.findViewHolderForAdapterPosition(index)).itemView as TvNativeCardView).coverRectInWindow()
            val origin = IntArray(2).also { view.getLocationInWindow(it) }
            x = rect.exactCenterX() - origin[0]
            y = rect.exactCenterY() - origin[1]
            down = SystemClock.uptimeMillis()
            touch(MotionEvent.ACTION_DOWN, down, down, x, y)
            true
        }
        SystemClock.sleep(64)
        host.onMain { touch(MotionEvent.ACTION_UP, down, SystemClock.uptimeMillis(), x, y) }
        host.instrumentation.waitForIdleSync()
        return index
    }

    private fun assertComesBackToTheSamePlace(ready: () -> Boolean) {
        val index = tapMiddleCard(ready)
        assertEquals(listOf(SUBJECTS[index]), opened, "点中了")
        // 详情页盖上来, 转场走完本页才离开组合. 点的那张露着半截时网格把它挪出来, 也在这段时间里
        SystemClock.sleep(400)
        val before = place()
        assertTrue(before.first > 0, "滚下去了: $before")
        val old = state.view
        host.onMain { shown = false }
        host.waitUntil("页面离开组合") { old?.isAttachedToWindow != true }
        host.onMain { shown = true }
        host.waitUntil("页面重建") { state.view !== old && state.view != null }
        waitForCards()
        SystemClock.sleep(500)
        assertEquals(before, place(), "停在原处")
    }

    private val atRest: () -> Boolean = { state.view!!.grid!!.scrollState == RecyclerView.SCROLL_STATE_IDLE }

    /** 滑得慢下来、还没停: 这时点算点中卡片 */
    private val gliding: () -> Boolean = {
        val grid = state.view!!.grid!!
        grid.scrollState == RecyclerView.SCROLL_STATE_SETTLING && speed.pxPerSecond > 0f &&
            TvTouchScrollPhysics.tapPassesScroll(speed.pxPerSecond / grid.resources.displayMetrics.density)
    }

    @Test
    fun `opening a title at rest and coming back keeps the place`() {
        flingUp()
        assertComesBackToTheSamePlace(atRest)
    }

    @Test
    fun `opening a title while the wall is gliding and coming back keeps the place`() {
        flingUp()
        assertComesBackToTheSamePlace(gliding)
    }

    @Test
    fun `opening a title while a second glide is running keeps the place`() {
        flingUp()
        host.waitUntil("停稳") { atRest() }
        flingUp()
        assertComesBackToTheSamePlace(gliding)
    }

    private companion object {
        val SUBJECTS = List(90) { 100 + it }
        val CARDS = testCards(SUBJECTS.size)
    }
}
