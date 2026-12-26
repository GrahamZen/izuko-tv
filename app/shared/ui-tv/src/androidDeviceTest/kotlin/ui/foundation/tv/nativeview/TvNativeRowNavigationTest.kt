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
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 海报墙横滑行 ([TvNativeRowView], 详情页关联条目那样单独成行) 的导航: 焦点居中 (平板按需挪)、行首 / 行尾、跨导航恢复行首、确定与长按;
 * 平板模式下 (TvNativeTouchScroll) 松手落到一张卡贴着行首的位置, 拉过头内容跟着挪、松手弹回, 甩到行首冲出去再弹回.
 * 1080p: 行首停靠线 128, 行尾留白 48, 一屏完整放得下 6 张.
 */
class TvNativeRowNavigationTest {
    private val host = TvNativeTestHost()
    private val listener = RecordingCardListener()
    private lateinit var row: TvNativeRowView

    @BeforeTest
    fun setUp() {
        host.launch()
        host.onMain {
            val style = testWallStyle()
            row = TvNativeRowView(host.activity, style, host.sketch, pool = null, startPx = 128, endPx = 48, fadeDistancePx = 128f, standalone = true)
            row.animatedScroll = false
            row.cards.listener = listener
            host.root.addView(row, FrameLayout.LayoutParams(1920, style.cardBlockHeightPx + style.rowSpacingPx))
            row.bind(testCards(12), { it.toLong() }, leftIndex = 0, columns = 6)
        }
        host.waitUntil("卡片排出来") { row.childCount > 0 }
        host.onMain { row.focusCardIfLaidOut(0) }
        host.waitUntil("第 0 张拿到焦点") { focusedIndex() == 0 }
    }

    @AfterTest
    fun tearDown() = host.close()

    private fun focusedIndex(): Int = row.focusedChild?.let { row.getChildAdapterPosition(it) } ?: -1

    private fun pressRight(times: Int) = repeat(times) { host.press(KeyEvent.KEYCODE_DPAD_RIGHT) }

    private fun dispatchDown(keyCode: Int, repeatCount: Int): Boolean =
        host.onMain { row.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, repeatCount)) }

    @Test
    fun `a jump requested while the parent is laying out still lays the row out`() {
        // 探索页的落点在列表的布局回调里送 (onItemsMoved), 而原生视图挂在 Compose 里, 由 Compose 在系统那一趟布局之外排: 那时父视图还标着
        // 要布局, 行的布局请求传不上去, 系统也不记 (不在 ViewRootImpl 的布局里), 父视图布局完就丢了. 这里照样在系统布局之外排一次父视图
        var laidOut = false
        host.onMain {
            host.root.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
                    v.removeOnLayoutChangeListener(this)
                    row.jumpToCard(11, columns = 6) { laidOut = true }
                }
            })
            val root = host.root
            root.forceLayout()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(root.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.EXACTLY),
            )
            root.layout(root.left, root.top, root.right, root.bottom)
        }
        host.waitUntil("跳过去的这一趟布局完成了", timeoutMillis = 2000) { laidOut }
        host.waitUntil("最后一张排出来了") { row.findViewHolderForAdapterPosition(11) != null }
    }

    /** 聚焦那张在屏上第几列, 顺带核对它的左缘正好在那一列上. */
    private fun focusedColumn(target: TvNativeRowView = row): Int = host.onMain {
        val x = target.focusedChild!!.left - target.paddingLeft
        val step = target.style.cardWidthPx + target.style.columnSpacingPx
        assertEquals(0, x % step, "停在列上")
        x / step
    }

    @Test
    fun `the focus stops on the middle column and the row glides under it until either end`() {
        // 12 张、屏上完整放得下 6 张: 正中那一列是第 3 列 (下标 2)
        val right = mutableListOf(focusedColumn())
        repeat(11) {
            pressRight(1)
            right += focusedColumn()
        }
        assertEquals(listOf(0, 1, 2, 2, 2, 2, 2, 2, 2, 3, 4, 5), right)
        assertEquals(6, host.onMain { row.leftIndex() })
        val left = mutableListOf(focusedColumn())
        repeat(11) {
            host.press(KeyEvent.KEYCODE_DPAD_LEFT)
            left += focusedColumn()
        }
        assertEquals(listOf(5, 4, 3, 2, 2, 2, 2, 2, 2, 2, 1, 0), left)
        assertEquals(0, host.onMain { row.leftIndex() })
    }

    @Test
    fun `a row that fits on the screen never moves`() {
        host.onMain { row.bind(testCards(4, "短"), { it.toLong() }, leftIndex = 0, columns = 6) }
        host.waitUntil("换数据后第 0 张拿回焦点") { focusedIndex() == 0 || row.focusCardIfLaidOut(0) }
        for (i in 1..3) {
            pressRight(1)
            assertEquals(i, focusedColumn())
        }
    }

    @Test
    fun `a row dragged by a mouse stays there and the next key centers the focus again`() {
        pressRight(4)
        host.waitUntil("焦点到第 4 张") { focusedIndex() == 4 }
        assertEquals(2, host.onMain { row.leftIndex() })
        drag(row, dx = -640f, steps = 10, stepMillis = 16, hold = 200)
        host.waitUntil("拖完停稳") { row.scrollState == RecyclerView.SCROLL_STATE_IDLE && row.leftIndex() > 2 }
        val dragged = host.onMain { row.leftIndex() }
        // 又排一次版 (如分页的新数据到了) 也不滚回去
        host.onMain { row.requestLayout() }
        host.instrumentation.waitForIdleSync()
        assertEquals(dragged, host.onMain { row.leftIndex() })
        pressRight(1)
        host.waitUntil("焦点到第 5 张") { focusedIndex() == 5 }
        assertEquals(2, focusedColumn())
    }

    @Test
    fun `in tablet mode the row only moves when the focus reaches a card that is not fully visible`() {
        TvNativeTouchScroll.enabled = true
        try {
            val tablet = tabletRow()
            fun focused() = tablet.focusedChild?.let { tablet.getChildAdapterPosition(it) } ?: -1
            host.onMain { tablet.animatedScroll = false }
            host.waitUntil("第 0 张拿到焦点") { focused() == 0 || tablet.focusCardIfLaidOut(0) }
            pressRight(5)
            host.waitUntil("焦点到第 5 张") { focused() == 5 }
            assertEquals(0, host.onMain { tablet.leftIndex() })
            pressRight(1)
            host.waitUntil("行首挪到第 1 张") { focused() == 6 && tablet.leftIndex() == 1 }
            // 往回在屏上几张之间走不挪, 走出左边才挪
            repeat(5) { host.press(KeyEvent.KEYCODE_DPAD_LEFT) }
            host.waitUntil("焦点回到第 1 张") { focused() == 1 }
            assertEquals(1, host.onMain { tablet.leftIndex() })
            host.press(KeyEvent.KEYCODE_DPAD_LEFT)
            host.waitUntil("行首挪回第 0 张") { focused() == 0 && tablet.leftIndex() == 0 }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `row start left is released on a fresh press and swallowed while held`() {
        assertFalse(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT, repeatCount = 0))
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_LEFT, repeatCount = 1))
        assertEquals(0, host.onMain { focusedIndex() })
    }

    @Test
    fun `row end right is swallowed`() {
        pressRight(11)
        host.waitUntil("焦点到最后一张") { focusedIndex() == 11 }
        assertTrue(dispatchDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = 0))
        assertEquals(11, host.onMain { focusedIndex() })
    }

    @Test
    fun `the first bind of a row restores the saved left index`() {
        // 行第一次绑定就带着记下的行首 (回收重绑 / 跨导航重建, 这时行还没有焦点)
        val restored = host.onMain {
            val style = testWallStyle()
            TvNativeRowView(host.activity, style, host.sketch, pool = null, startPx = 128, endPx = 48, fadeDistancePx = 128f, standalone = true).also {
                it.animatedScroll = false
                host.root.addView(it, FrameLayout.LayoutParams(1920, style.cardBlockHeightPx + style.rowSpacingPx))
                it.bind(testCards(12, "新"), { i -> i.toLong() }, leftIndex = 4, columns = 6, focusIndex = 7)
            }
        }
        // 停位由选中的那张定: 它停在正中那一列
        host.waitUntil("第 7 张停在正中那一列") { restored.childCount > 0 && restored.leftIndex() == 5 }
        assertEquals(7, host.onMain { restored.selectedPosition })
    }

    @Test
    fun `a recycled row bound without a selected card keeps the saved left index`() {
        // 探索页的行滚出屏回收、再滚回来: 只带着记下的行首
        for (left in listOf(0, 1, 4, 6)) {
            host.onMain { row.bind(testCards(12, "第 $left 轮"), { it.toLong() }, leftIndex = left, columns = 6) }
            host.waitUntil("行首在第 $left 张") { row.leftIndex() == left && row.getChildAt(0) != null }
        }
    }

    @Test
    fun `a focus request before the first layout lands on the restored card`() {
        // 详情页重建时关联条目这一行刚建出来、还没排过就被送焦 (跨导航恢复)
        lateinit var fresh: TvNativeRowView
        val took = host.onMain {
            val style = testWallStyle()
            fresh = TvNativeRowView(host.activity, style, host.sketch, pool = null, startPx = 128, endPx = 48, fadeDistancePx = 128f, standalone = true)
            fresh.animatedScroll = false
            host.root.addView(fresh, FrameLayout.LayoutParams(1920, style.cardBlockHeightPx + style.rowSpacingPx))
            fresh.bind(testCards(12, "新"), { i -> i.toLong() }, leftIndex = 4, columns = 6, focusIndex = 7)
            fresh.requestFocus()
        }
        assertTrue(took, "还没排过的行接住了焦点")
        host.waitUntil("排完落到恢复的第 7 张") { fresh.focusedChild?.let { fresh.getChildAdapterPosition(it) } == 7 }
        assertFalse(host.onMain { fresh.isFocusable }, "卡拿到焦点后行撤回不可聚焦")
    }

    @Test
    fun `holding right moves focus to the next card on every repeat while the row glides`() {
        host.onMain {
            row.animatedScroll = true
            row.bind(testCards(40), { it.toLong() }, leftIndex = 0, columns = 6)
        }
        host.waitUntil("换数据后第 0 张拿回焦点") { focusedIndex() == 0 || row.focusCardIfLaidOut(0) }
        pressRight(5)
        host.waitUntil("焦点到第 5 张") { focusedIndex() == 5 }
        // 按住: 新按下挪到第 6 张, 之后照系统连发约 50ms 一发 (比行的上限 40ms 慢, 每一发都挪), 行一路平滑滚着、落后焦点两张多.
        // 每一发的目标卡都得已经排好、焦点当场过去; 没排出来就会走 leanback 的平滑选中, 焦点要等它滚到才给
        host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(6, host.onMain { focusedIndex() })
        for (i in 1..20) {
            SystemClock.sleep(50)
            host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = i)
            assertEquals(6 + i, host.onMain { focusedIndex() }, "第 $i 发连发")
        }
        host.keyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("停稳时第 26 张在正中那一列") { row.scrollState == RecyclerView.SCROLL_STATE_IDLE && row.leftIndex() == 24 }
    }

    @Test
    fun `confirm clicks and holding it opens the menu instead`() {
        pressRight(2)
        host.waitUntil("焦点到第 2 张") { focusedIndex() == 2 }
        host.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(2), listener.clicked)

        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER)
        SystemClock.sleep(450)
        host.keyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)
        host.keyUp(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(2), listener.longPressed)
        // 长按那一下抬起不再算点击
        assertEquals(listOf(2), listener.clicked)
    }

    /** 平板模式下新建一行 ([count] 张, 行首第 [leftIndex] 张) 换掉 [row]: 建行时才装上触屏滚动. 调用方先打开 TvNativeTouchScroll.enabled. */
    private fun tabletRow(count: Int = 12, leftIndex: Int = 0): TvNativeRowView {
        val touchRow = host.onMain {
            val style = testWallStyle()
            TvNativeRowView(host.activity, style, host.sketch, pool = null, startPx = 128, endPx = 48, fadeDistancePx = 128f, standalone = true).also {
                host.root.removeView(row)
                host.root.addView(it, FrameLayout.LayoutParams(1920, style.cardBlockHeightPx + style.rowSpacingPx))
                it.bind(testCards(count), { i -> i.toLong() }, leftIndex = leftIndex, columns = 6)
            }
        }
        host.waitUntil("行首在第 $leftIndex 张") { touchRow.childCount > 0 && touchRow.leftIndex() == leftIndex }
        return touchRow
    }

    /** 在 [target] 上拖一笔: 每 [stepMillis] 挪一步, 共 [steps] 步挪 [dx] (px, 负 = 往左拖, 行往后翻); [hold] 毫秒不动再松手 (0 = 带着速度松手). */
    private fun drag(target: TvNativeRowView, dx: Float, steps: Int, stepMillis: Long, hold: Long) {
        val y = host.onMain { target.height / 2f }
        val x0 = 1200f
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, at: Long, x: Float) = host.onMain {
            val event = MotionEvent.obtain(down, at, action, x, y, 0)
            target.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, down, x0)
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, down + i * stepMillis, x0 + dx * i / steps)
        val end = down + steps * stepMillis + hold
        if (hold > 0) send(MotionEvent.ACTION_MOVE, end, x0 + dx)
        send(MotionEvent.ACTION_UP, end, x0 + dx)
    }

    /** 有一张卡的左缘贴在行首停靠线上. 主线程上调 (host.waitUntil 的条件就在主线程上). */
    private fun TvNativeRowView.cardOnStartLine(): Boolean = (0 until childCount).any { getChildAt(it).left == paddingLeft }

    @Test
    fun `in tablet mode a slow drag that stops between two cards settles on the nearer one`() {
        TvNativeTouchScroll.enabled = true
        try {
            val touchRow = tabletRow()
            val step = host.onMain { touchRow.getChildAt(1).left - touchRow.getChildAt(0).left }
            // 拖过 1.3 张停住松手 (不带速度): 落回贴着行首的第 1 张
            drag(touchRow, -step * 1.3f, steps = 20, stepMillis = 40, hold = 300)
            host.waitUntil("落到卡片上", timeoutMillis = 3000) {
                touchRow.scrollState == RecyclerView.SCROLL_STATE_IDLE && touchRow.cardOnStartLine()
            }
            assertEquals(1, host.onMain { touchRow.leftIndex() })
            // 拖过 1.7 张: 落到第 3 张 (更近的那张)
            drag(touchRow, -step * 1.7f, steps = 20, stepMillis = 40, hold = 300)
            host.waitUntil("落到卡片上", timeoutMillis = 3000) {
                touchRow.scrollState == RecyclerView.SCROLL_STATE_IDLE && touchRow.cardOnStartLine() && touchRow.leftIndex() != 1
            }
            assertEquals(3, host.onMain { touchRow.leftIndex() })
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a fling lands with a card on the row start line within a second`() {
        TvNativeTouchScroll.enabled = true
        try {
            val touchRow = tabletRow(count = 40, leftIndex = 4)
            // 往左甩 (约 3000 px/s): 落点在行中间, 不到两头
            drag(touchRow, -300f, steps = 5, stepMillis = 20, hold = 0)
            val released = SystemClock.uptimeMillis()
            host.waitUntil("停稳", timeoutMillis = 3000) { touchRow.scrollState == RecyclerView.SCROLL_STATE_IDLE }
            val took = SystemClock.uptimeMillis() - released
            assertTrue(took < 1200, "松手到停稳 $took ms")
            assertTrue(host.onMain { touchRow.leftIndex() } > 4, "往后翻了")
            assertTrue(host.onMain { touchRow.cardOnStartLine() },"停在一张卡贴着行首的位置")
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode pulling past the row start shifts the cards and they spring back`() {
        TvNativeTouchScroll.enabled = true
        try {
            val touchRow = tabletRow()
            val y = host.onMain { touchRow.height / 2f }
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, at: Long, x: Float) = host.onMain {
                val event = MotionEvent.obtain(down, at, action, x, y, 0)
                touchRow.dispatchTouchEvent(event)
                event.recycle()
            }
            send(MotionEvent.ACTION_DOWN, down, 400f)
            for (i in 1..10) send(MotionEvent.ACTION_MOVE, down + i * 30L, 400f + i * 40f)
            val shifted = host.onMain { touchRow.animationMatrix?.let { m -> FloatArray(9).also(m::getValues)[2] } ?: 0f }
            assertTrue(shifted > 0f && shifted < 400f, "拉过头内容往右挪, 比手指少: $shifted")
            send(MotionEvent.ACTION_MOVE, down + 600L, 800f)
            send(MotionEvent.ACTION_UP, down + 600L, 800f)
            host.waitUntil("松手弹回", timeoutMillis = 3000) { touchRow.animationMatrix == null }
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }

    @Test
    fun `in tablet mode a fling into the row start bounces past it and comes back`() {
        TvNativeTouchScroll.enabled = true
        try {
            // 行首第 6 张: 甩回行首的落点预估 (速度 × 0.3 秒) 远过行首, 照常甩出去冲过头
            val touchRow = tabletRow(count = 24, leftIndex = 6)
            val y = host.onMain { touchRow.height / 2f }
            val down = SystemClock.uptimeMillis()
            fun send(action: Int, at: Long, x: Float) = host.onMain {
                val event = MotionEvent.obtain(down, at, action, x, y, 0)
                touchRow.dispatchTouchEvent(event)
                event.recycle()
            }
            // 往右快甩 (约 8000 px/s): 甩回行首还有余速
            send(MotionEvent.ACTION_DOWN, down, 400f)
            for (i in 1..5) send(MotionEvent.ACTION_MOVE, down + i * 10L, 400f + i * 80f)
            send(MotionEvent.ACTION_UP, down + 50L, 800f)
            var peak = 0f
            val until = SystemClock.uptimeMillis() + 4000L
            while (SystemClock.uptimeMillis() < until) {
                val shift = host.onMain { touchRow.animationMatrix?.let { m -> FloatArray(9).also(m::getValues)[2] } ?: 0f }
                peak = maxOf(peak, shift)
                if (peak > 0f && shift == 0f) break
                Thread.sleep(8)
            }
            assertTrue(peak > 0f, "甩到行首冲过头, 内容往右挪过: $peak")
            host.waitUntil("弹回", timeoutMillis = 3000) { touchRow.animationMatrix == null }
            assertEquals(0, host.onMain { touchRow.leftIndex() }, "停在行首")
        } finally {
            TvNativeTouchScroll.enabled = false
        }
    }
}
