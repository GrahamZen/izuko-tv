/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.nativeview

import android.graphics.Color
import androidx.compose.ui.geometry.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 探索页在触屏设备上的轮播 (见 [TvNativeExploreView.touchInput]): hero 按钮第一下点就是点击, 轮播区左右滑翻轮播;
 * 触摸开关关着 (电视) 时这些都不装. 平板模式下页面的拉过头 / 大图停靠位, 横排卡片行的方向锁与松手落位 (TvNativeTouchScroll).
 * 触摸经 Instrumentation.sendPointerSync 走窗口的输入派发 (同真触摸).
 */
class TvNativeExploreTouchTest {
    private val host = TvNativeTestHost()
    private val scope = MainScope()
    private val listener = TouchListener()
    private lateinit var view: TvNativeExploreView

    private class TouchListener : TvNativeExploreListener {
        val heroButtonClicked = mutableListOf<Int>()
        val switchCarousel = mutableListOf<Int>()
        val cardClicks = mutableListOf<Pair<String, Int>>()

        override fun onCardFocused(rowKey: String, index: Int, column: Int) = Unit
        override fun onCardClick(rowKey: String, index: Int) {
            cardClicks += rowKey to index
        }

        override fun onCardLongPress(rowKey: String, index: Int, anchor: Rect) = Unit
        override fun onBindCard(rowKey: String, index: Int) = Unit
        override fun onHeroButtonFocused(button: Int) = Unit
        override fun onHeroButtonClick(button: Int) {
            heroButtonClicked += button
        }

        override fun onSwitchCarousel(delta: Int): Boolean {
            switchCarousel += delta
            return true
        }

        override fun onExitLeft() = Unit
        override fun onHeroActiveChanged(active: Boolean) = Unit
        override fun onCardAreaFocusChanged(hasFocus: Boolean) = Unit
        override fun onToneChanged(tone: Float, splitY: Float) = Unit
        override fun onScrollingChanged(scrolling: Boolean) = Unit
    }

    @BeforeTest
    fun setUp() {
        host.launch()
        buildView()
    }

    /**
     * 探索页: 轮播 + 推荐一行; [moreRows] 行再往下排 (要能往下滚时用). [inCompose] = 同应用里一样挂在 Compose 的 AndroidView 里
     * (触摸经 Compose 的指针派发转给原生视图), 否则直接挂在窗口上.
     */
    private fun buildView(moreRows: Int = 0, inCompose: Boolean = false) {
        host.onMain {
            val style = testWallStyle()
            view = TvNativeExploreView(
                host.activity, host.sketch, scope, style, testExploreMetrics(style),
                testHeroTextStyle(), testHeroButtonStyle(), testTextStyle(32f, 44),
            )
            view.transitions = false
            view.animatedScroll = false
            view.listener = listener
            view.setButtons("立即观看", null, "新番时间表", null)
            view.setCarousel(3, 0, Color.WHITE)
            val empty = TvNativeHeroSource(backdrop = null, dimming = false, rawSubjectId = null, text = null)
            view.setSources(empty, empty)
            view.setItems(
                listOf(
                    TvNativeExploreItem.Spacer("spacer"),
                    TvNativeExploreItem.Header("rec-header", "推荐"),
                    TvNativeExploreItem.Row(REC, testCards(12, "推荐")),
                ) + (1..moreRows).flatMap {
                    listOf(TvNativeExploreItem.Header("more-header-$it", "更多 $it"), TvNativeExploreItem.Row("more-$it", testCards(12, "更多 $it")))
                },
            )
            val fill = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            if (inCompose) {
                val explore = view
                host.root.addView(ComposeView(host.activity).apply { setContent { AndroidView({ explore }, Modifier.fillMaxSize()) } }, fill)
            } else {
                host.root.addView(view, fill)
            }
        }
        host.waitUntil("页面排好") { view.isLaidOut }
        host.onMain { view.focusHeroButton(0) }
        host.instrumentation.waitForIdleSync()
    }

    @AfterTest
    fun tearDown() {
        host.onMain { scope.cancel() }
        host.close()
    }

    private fun heroButtons(): List<TvNativeHeroButton> = host.onMain {
        val found = mutableListOf<TvNativeHeroButton>()
        fun walk(v: View) {
            if (v is TvNativeHeroButton) found += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(view)
        found
    }

    /** 控件中心的屏幕坐标. */
    private fun centerOf(target: View): Pair<Float, Float> = host.onMain {
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        location[0] + target.width / 2f to location[1] + target.height / 2f
    }

    /** 一笔触摸: 第一点按下、中间各点移动、最后一点抬起, 相邻两点隔 [stepMillis]. */
    private fun stroke(points: List<Pair<Float, Float>>, stepMillis: Long = 16, awaitIdle: Boolean = true) {
        val start = SystemClock.uptimeMillis() - points.size * stepMillis
        points.forEachIndexed { i, (x, y) ->
            val action = when (i) {
                0 -> MotionEvent.ACTION_DOWN
                points.lastIndex -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val event = MotionEvent.obtain(start, start + i * stepMillis, action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            host.instrumentation.sendPointerSync(event)
            event.recycle()
        }
        if (awaitIdle) host.instrumentation.waitForIdleSync()
    }

    private fun tap(target: View) {
        val (x, y) = centerOf(target)
        stroke(listOf(x to y, x to y))
    }

    /** 从 [fromX] 横着滑到 [toX] (纵坐标 [y]), 分 [steps] 步. */
    private fun swipe(fromX: Float, toX: Float, y: Float, steps: Int = 10, stepMillis: Long = 16) =
        stroke((0..steps).map { fromX + (toX - fromX) * it / steps to y }, stepMillis)

    private fun width(): Float = host.onMain { view.width.toFloat() }

    @Test
    fun `tapping an unfocused hero button clicks it on the first tap`() {
        host.onMain { view.touchInput = true }
        val (_, schedule) = heroButtons()
        tap(schedule)
        assertEquals(listOf(1), listener.heroButtonClicked)
        tap(heroButtons()[0])
        assertEquals(listOf(1, 0), listener.heroButtonClicked)
    }

    @Test
    fun `swiping left on the carousel shows the next item`() {
        host.onMain { view.touchInput = true }
        val (_, y) = centerOf(heroButtons()[0])
        swipe(width() * 0.7f, width() * 0.2f, y)
        assertEquals(listOf(1), listener.switchCarousel)
    }

    @Test
    fun `swiping right from a hero button shows the previous item without clicking`() {
        host.onMain { view.touchInput = true }
        val (x, y) = centerOf(heroButtons()[1])
        swipe(x, x + width() * 0.5f, y)
        assertEquals(listOf(-1), listener.switchCarousel)
        assertEquals(emptyList(), listener.heroButtonClicked)
    }

    @Test
    fun `a short slow horizontal drag does not switch`() {
        host.onMain { view.touchInput = true }
        val (x, y) = centerOf(heroButtons()[0])
        val density = host.onMain { view.resources.displayMetrics.density }
        swipe(x + 300f, x + 300f - 30f * density, y, steps = 10, stepMillis = 60)
        assertEquals(emptyList(), listener.switchCarousel)
    }

    /** 页面里第一个 [type] 的视图. */
    private fun <T : View> find(type: Class<T>): T = host.onMain {
        fun walk(v: View): T? {
            if (type.isInstance(v)) return type.cast(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
            return null
        }
        walk(view)!!
    }

    private fun screenY(target: View): Int = host.onMain {
        val location = IntArray(2)
        target.getLocationOnScreen(location)
        location[1]
    }

    @Test
    fun `in tablet mode pulling down at the top zooms the carousel picture and fades the lines under the title`() {
        TvNativeTouchScroll.enabled = true
        try {
            // 建列表时才装上拉过头: 换一份新的页面
            host.onMain { host.root.removeView(view) }
            buildView()
            host.onMain { view.touchInput = true }
            val text = find(TvNativeHeroTextView::class.java)
            val backdrop = find(TvNativeBackdropView::class.java)
            val list = find(TvNativeExploreList::class.java)
            val textY = screenY(text)
            val x = width() * 0.6f
            val y0 = host.onMain { view.height * 0.7f }
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, at: Long, y: Float) {
                val event = MotionEvent.obtain(down, at, action, x, y, 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                host.instrumentation.sendPointerSync(event)
                event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, down, y0)
            for (i in 1..12) send(MotionEvent.ACTION_MOVE, down + i * 40L, y0 + i * 30f)
            host.instrumentation.waitForIdleSync()
            val pulled = host.onMain { list.touchPullPx }
            assertTrue(pulled > 0f, "顶上拉开: $pulled")
            // 文字跟着卡片下来 (同一段), 图以右上角为轴放大到底边跟着拉下来
            assertEquals(textY + pulled, screenY(text).toFloat(), 2f)
            val scale = host.onMain { backdrop.scaleX }
            assertEquals(1f + pulled / host.onMain { backdrop.height }, scale, 0.01f)
            // 拉到图高的四分之一就算到底: 标题以外几行淡没
            val reveal = host.onMain { pulled / (backdrop.height * 0.25f) }
            if (reveal >= 1f) assertEquals(0f, host.onMain { text.detailAlpha }, 0.01f)
            assertTrue(host.onMain { text.detailAlpha } < 1f, "标题以外几行在淡")
            send(MotionEvent.ACTION_UP, down + 13 * 40L, y0 + 12 * 30f)
            host.waitUntil("弹回", timeoutMillis = 3000) { list.touchPullPx == 0f }
            assertEquals(textY, screenY(text))
            assertEquals(1f, host.onMain { backdrop.scaleX })
            assertEquals(1f, host.onMain { text.detailAlpha })
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    /** 竖着拖一笔: 从 [fromY] 每 40ms 挪 [stepPx], 共 [steps] 步, 停 300ms 再松手 (松手时不带速度). */
    private fun drag(fromY: Float, stepPx: Float, steps: Int) {
        val x = width() * 0.6f
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, at: Long, y: Float) {
            val event = MotionEvent.obtain(down, at, action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            host.instrumentation.sendPointerSync(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, down, fromY)
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, down + i * 40L, fromY + i * stepPx)
        val end = fromY + steps * stepPx
        send(MotionEvent.ACTION_MOVE, down + steps * 40L + 300L, end)
        send(MotionEvent.ACTION_UP, down + steps * 40L + 300L, end)
        host.instrumentation.waitForIdleSync()
    }

    @Test
    fun `in tablet mode a pull past half the detent holds the big picture and dragging up collapses it`() {
        TvNativeTouchScroll.enabled = true
        try {
            host.onMain { host.root.removeView(view) }
            buildView()
            host.onMain {
                view.touchInput = true
                view.padHero = true
            }
            host.waitUntil("平板版画法排好") { view.isLaidOut && !view.isLayoutRequested }
            val text = find(TvNativeHeroTextView::class.java)
            val backdrop = find(TvNativeBackdropView::class.java)
            val list = find(TvNativeExploreList::class.java)
            val card = host.onMain { list.findViewHolderForAdapterPosition(2)!!.itemView }
            val cardY = screenY(card)
            val y0 = host.onMain { view.height * 0.6f }
            // 一直往下拉 (过了停靠位还拉得动, 照橡皮筋) 再松手: 落回停靠位停在那里, 标题以下几行淡没, 卡片真的挪下去 (点击的位置跟着走)
            drag(y0, 40f, 16)
            host.waitUntil("停在大图状态", timeoutMillis = 3000) { list.touchRestingOnDetent }
            val detent = host.onMain { list.touchDetentPx }
            assertTrue(detent > 0f)
            assertEquals(detent, host.onMain { list.touchPullPx }, 1f)
            assertEquals(0f, host.onMain { text.detailAlpha }, 0.01f)
            assertEquals(cardY + detent, screenY(card).toFloat(), 2f)
            // 图放大到左缘不越过文字的左缘 (不伸进侧边栏那边)
            val imageLeft = host.onMain { IntArray(2).also(backdrop::getLocationOnScreen)[0] }
            val textLeft = host.onMain { IntArray(2).also(text::getLocationOnScreen)[0] }
            assertTrue(imageLeft >= textLeft - 2, "图的左缘 $imageLeft, 文字的左缘 $textLeft")
            // 往上拖过停靠位那么长: 先收回大图状态
            val fromY = host.onMain { view.height * 0.95f }
            val steps = ((detent + 120f) / 30f).toInt() + 1
            assertTrue(steps * 30f < fromY, "停靠位 $detent 拖得下")
            drag(fromY, -30f, steps)
            host.waitUntil("收回轮播", timeoutMillis = 3000) { list.touchPullPx == 0f }
            assertEquals(1f, host.onMain { text.detailAlpha })
            // 只拉一点 (不到停靠位的一半): 弹回去
            host.onMain { list.scrollToPosition(0) }
            host.instrumentation.waitForIdleSync()
            drag(y0, 6f, 6)
            host.waitUntil("弹回", timeoutMillis = 3000) { list.touchPullPx == 0f }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a slow pull moves the cards with the finger every step`() {
        TvNativeTouchScroll.enabled = true
        try {
            host.onMain { host.root.removeView(view) }
            buildView()
            host.onMain {
                view.touchInput = true
                view.padHero = true
            }
            host.waitUntil("平板版画法排好") { view.isLaidOut && !view.isLayoutRequested }
            val list = find(TvNativeExploreList::class.java)
            val x = width() * 0.6f
            val y0 = host.onMain { view.height * 0.4f }
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, at: Long, y: Float) {
                val event = MotionEvent.obtain(down, at, action, x, y, 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                host.instrumentation.sendPointerSync(event)
                event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, down, y0)
            // 先过起拖的门槛
            for (i in 1..5) send(MotionEvent.ACTION_MOVE, down + i * 50L, y0 + i * 10f)
            // 停靠位以内跟手: 手指每挪一步, 列表跟着挪同样一步 (列表自己往下挪不能把手指的这一步抵消掉)
            val step = 10f
            var last = host.onMain { list.touchPullPx }
            for (i in 6..20) {
                send(MotionEvent.ACTION_MOVE, down + i * 50L, y0 + i * step)
                val now = host.onMain { list.touchPullPx }
                if (now >= host.onMain { list.touchDetentPx }) break
                assertEquals(step, now - last, 1f, "第 $i 步")
                last = now
            }
            send(MotionEvent.ACTION_UP, down + 21 * 50L, y0 + 20 * step)
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    /**
     * 从行里 ([fromX], [fromY]) 起每 40ms 挪 ([stepX], [stepY]), 共 [steps] 步, 停住时 ([check]) 再松手. 手指还按着时量: 松手后的回弹不算.
     */
    private fun dragOnRow(fromX: Float, fromY: Float, stepX: Float, stepY: Float, steps: Int, check: () -> Unit) {
        val down = SystemClock.uptimeMillis() - steps * 40L
        fun send(action: Int, at: Long, i: Int) {
            val event = MotionEvent.obtain(down, at, action, fromX + i * stepX, fromY + i * stepY, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            host.instrumentation.sendPointerSync(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, down, 0)
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, down + i * 40L, i)
        host.instrumentation.waitForIdleSync()
        check()
        send(MotionEvent.ACTION_UP, SystemClock.uptimeMillis(), steps)
        host.instrumentation.waitForIdleSync()
    }

    /** 平板模式的探索页 (参数见 [buildView]), 卡片行与行在屏幕上的中线. */
    private fun tabletRow(moreRows: Int = 0, inCompose: Boolean = false): Triple<TvNativeExploreList, TvNativeRowView, Pair<Float, Float>> {
        host.onMain { host.root.removeAllViews() }
        buildView(moreRows, inCompose)
        host.onMain {
            view.touchInput = true
            view.padHero = true
        }
        host.waitUntil("平板版画法排好") { view.isLaidOut && !view.isLayoutRequested }
        val row = find(TvNativeRowView::class.java)
        val (x, y) = centerOf(row)
        return Triple(find(TvNativeExploreList::class.java), row, x - width() * 0.2f to y)
    }

    @Test
    fun `in tablet mode catching the bounce of a fling into the top and pulling past half the detent holds the big picture`() {
        TvNativeTouchScroll.enabled = true
        try {
            host.onMain { host.root.removeView(view) }
            buildView(moreRows = 20)
            host.onMain {
                view.touchInput = true
                view.padHero = true
            }
            host.waitUntil("平板版画法排好") { view.isLaidOut && !view.isLayoutRequested }
            val list = find(TvNativeExploreList::class.java)
            host.onMain { list.scrollBy(0, view.height / 2) }
            host.instrumentation.waitForIdleSync()
            assertTrue(host.onMain { list.scrolledPx() } > 0, "先往下滚了一截")
            // 往下甩回顶上: 到头冲出去 (这一下没有停靠位, 照橡皮筋)
            val x = width() * 0.6f
            val h = host.onMain { view.height.toFloat() }
            stroke((0..6).map { x to h * 0.3f + h * 0.08f * it }, stepMillis = 10, awaitIdle = false)
            host.waitUntil("甩到头冲出去", timeoutMillis = 3000) { list.touchPullPx > 0f }
            // 弹的途中手指接住, 慢慢往下拉过停靠位的一半, 停住松手: 照拉开算, 停在大图上 (不是弹回轮播)
            val detent = host.onMain { list.touchDetentPx }
            assertTrue(detent > 0f)
            val steps = (detent / 30f).toInt() + 2
            drag(h * 0.3f, 30f, steps)
            host.waitUntil("停在大图状态", timeoutMillis = 3000) { list.touchRestingOnDetent }
            assertEquals(detent, host.onMain { list.touchPullPx }, 1f)
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a tap on a card while the bounce is almost back opens the card`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (list, row, _) = tabletRow(moreRows = 20)
            // 平板默认点海报直接打开 (不先进 hero 态)
            host.onMain { view.heroEnabled = false }
            host.instrumentation.waitForIdleSync()
            // 停在顶上时这一行第二张卡的位置: 弹回原位以后就在这里
            val (cardX, cardY) = centerOf(host.onMain { row.getChildAt(1) })
            host.onMain { list.scrollBy(0, view.height / 2) }
            host.instrumentation.waitForIdleSync()
            val x = width() * 0.6f
            val h = host.onMain { view.height.toFloat() }
            stroke((0..6).map { x to h * 0.3f + h * 0.08f * it }, stepMillis = 10, awaitIdle = false)
            // 甩到头冲出去再往回弹, 离原位几个像素
            val near = 6f * host.onMain { view.resources.displayMetrics.density }
            var peak = 0f
            host.waitUntil("快弹回原位", timeoutMillis = 3000) {
                peak = maxOf(peak, list.touchPullPx)
                peak > near && list.touchPullPx < near
            }
            assertTrue(host.onMain { list.touchPullPx } > 0f, "按下时还在弹")
            stroke(listOf(cardX to cardY, cardX to cardY))
            assertEquals(listOf(REC to 1), listener.cardClicks)
            host.waitUntil("弹回原位") { list.touchPullPx == 0f }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a sideways drag at the row start with a little vertical drift stays in the row`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (list, row, start) = tabletRow()
            val offset = host.onMain { list.computeVerticalScrollOffset() }
            // 行首往右拉 (行滚不动, 只是橡皮筋), 手指每步往下偏一点: 整页不能被拉动
            dragOnRow(start.first, start.second, stepX = 30f, stepY = 6f, steps = 10) {
                assertEquals(RecyclerView.SCROLL_STATE_DRAGGING, host.onMain { row.scrollState }, "手势归这一行")
                assertEquals(0f, host.onMain { list.touchPullPx }, "整页没被往下拉")
                assertEquals(offset, host.onMain { list.computeVerticalScrollOffset() })
            }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a mostly vertical drag starting on a row moves the page`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (list, row, start) = tabletRow()
            dragOnRow(start.first, start.second, stepX = 6f, stepY = 30f, steps = 10) {
                assertTrue(host.onMain { list.touchPullPx } > 0f, "竖着的多: 交给整页 (顶上往下拉开)")
                assertTrue(host.onMain { row.scrollState } != RecyclerView.SCROLL_STATE_DRAGGING, "这一行没在拖")
            }
            // 拉过停靠位一半的停在大图上, 不到的弹回
            host.waitUntil("松手停稳", timeoutMillis = 3000) { list.touchPullPx == 0f || list.touchRestingOnDetent }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode inside Compose a mostly vertical drag starting on a row moves the page`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (list, row, start) = tabletRow(moreRows = 3, inCompose = true)
            val offset = host.onMain { list.computeVerticalScrollOffset() }
            // 往上推: 整页往下滚 (Compose 那一层不能把手势取消掉)
            dragOnRow(start.first, start.second, stepX = 4f, stepY = -30f, steps = 10) {
                assertTrue(host.onMain { list.computeVerticalScrollOffset() } > offset, "整页跟着手指滚")
                assertTrue(host.onMain { row.scrollState } != RecyclerView.SCROLL_STATE_DRAGGING, "这一行没在拖")
            }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode inside Compose a sideways drag at the row start with a little vertical drift stays in the row`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (list, row, start) = tabletRow(moreRows = 3, inCompose = true)
            val offset = host.onMain { list.computeVerticalScrollOffset() }
            dragOnRow(start.first, start.second, stepX = 30f, stepY = -6f, steps = 10) {
                assertEquals(RecyclerView.SCROLL_STATE_DRAGGING, host.onMain { row.scrollState }, "手势归这一行")
                assertEquals(offset, host.onMain { list.computeVerticalScrollOffset() }, "整页没滚")
            }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a swipe just above the carousel dots switches the carousel and a swipe on the row does not`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (_, _, start) = tabletRow(moreRows = 3, inCompose = true)
            // 平板版画法的圆点在轮播区底边 (比电视版的高), 圆点上面一点照样是轮播区
            val (_, dotsY) = centerOf(find(TvNativeCarouselDotsView::class.java))
            swipe(width() * 0.7f, width() * 0.2f, dotsY - 24f)
            assertEquals(listOf(1), listener.switchCarousel)
            // 圆点下面的卡片行: 横滑归这一行, 不翻轮播
            val (x, y) = start
            swipe(x + 300f, x - 100f, y)
            assertEquals(listOf(1), listener.switchCarousel)
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    /** 有一张卡的左缘贴在行首停靠线上. 主线程上调 (host.waitUntil 的条件就在主线程上). */
    private fun TvNativeRowView.cardOnStartLine(): Boolean = (0 until childCount).any { getChildAt(it).left == paddingLeft }

    @Test
    fun `in tablet mode a fling on a row lands with a card on the row start line within a second`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (_, row, start) = tabletRow(moreRows = 3, inCompose = true)
            val (x, y) = start
            // 横着往左甩 (约 4000 px/s): 落点在行中间
            stroke((0..6).map { x + 300f - it * 64f to y }, stepMillis = 16, awaitIdle = false)
            val released = SystemClock.uptimeMillis()
            host.waitUntil("这一行在落位") { row.scrollState == RecyclerView.SCROLL_STATE_SETTLING }
            host.waitUntil("停稳", timeoutMillis = 3000) { row.scrollState == RecyclerView.SCROLL_STATE_IDLE }
            val took = SystemClock.uptimeMillis() - released
            assertTrue(took < 1200, "松手到停稳 $took ms")
            assertTrue(host.onMain { row.leftIndex() } > 0, "往后翻了")
            assertTrue(host.onMain { row.cardOnStartLine() },"停在一张卡贴着行首的位置")
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a vertical drag on a row that is still landing stays in the row`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (list, row, start) = tabletRow(moreRows = 3, inCompose = true)
            val (x, y) = start
            stroke((0..6).map { x + 300f - it * 64f to y }, stepMillis = 16, awaitIdle = false)
            host.waitUntil("这一行在落位") { row.scrollState == RecyclerView.SCROLL_STATE_SETTLING }
            val offset = host.onMain { list.computeVerticalScrollOffset() }
            // 行还在动时按下去: 整个手势归这一行, 竖着推整页也不动
            dragOnRow(x, y, stepX = 4f, stepY = -30f, steps = 10) {
                assertEquals(offset, host.onMain { list.computeVerticalScrollOffset() }, "整页没滚")
            }
            host.waitUntil("松手后落到卡片上", timeoutMillis = 3000) { row.scrollState == RecyclerView.SCROLL_STATE_IDLE && row.cardOnStartLine() }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a vertical drag on a row that is still bouncing stays in the row`() {
        TvNativeTouchScroll.enabled = true
        try {
            val (list, row, start) = tabletRow(moreRows = 3, inCompose = true)
            val (x, y) = start
            // 行首往右拉一截松手 (拉过头画在这一行的动画矩阵上): 弹回去的途中竖着推
            stroke((0..8).map { x + it * 30f to y }, stepMillis = 40, awaitIdle = false)
            host.waitUntil("这一行在弹") { row.animationMatrix != null }
            val offset = host.onMain { list.computeVerticalScrollOffset() }
            dragOnRow(x, y, stepX = 4f, stepY = -30f, steps = 10) {
                assertEquals(offset, host.onMain { list.computeVerticalScrollOffset() }, "整页没滚")
            }
            host.waitUntil("这一行弹回原位") { row.animationMatrix == null }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `without touch input the hero handles no touches`() {
        val (_, schedule) = heroButtons()
        tap(schedule)
        val (_, y) = centerOf(schedule)
        swipe(width() * 0.7f, width() * 0.2f, y)
        assertEquals(emptyList(), listener.heroButtonClicked)
        assertEquals(emptyList(), listener.switchCarousel)
    }

    private companion object {
        const val REC = "rec-row"
    }
}
