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
 * 海报墙横滑行 ([TvNativeRowView], 详情页关联条目那样单独成行) 的导航: 按需挪、行首 / 行尾、跨导航恢复行首、确定与长按;
 * 触屏上手指拖完停在哪是哪 (不贴齐卡片列), 回收重绑时摆回原处; 平板模式下拉过头内容跟着挪, 松手弹回 (TvNativeTouchScroll).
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

    @Test
    fun `focus moves across fully visible cards without scrolling`() {
        pressRight(5)
        host.waitUntil("焦点到第 5 张") { focusedIndex() == 5 }
        assertEquals(0, host.onMain { row.leftIndex() })
    }

    @Test
    fun `reaching the partially visible card shifts the row by one`() {
        pressRight(6)
        host.waitUntil("焦点到第 6 张") { focusedIndex() == 6 }
        host.waitUntil("行首挪到第 1 张") { row.leftIndex() == 1 }
        // 往回在屏上几张之间走不挪, 走出左边才挪
        repeat(5) { host.press(KeyEvent.KEYCODE_DPAD_LEFT) }
        host.waitUntil("焦点回到第 1 张") { focusedIndex() == 1 }
        assertEquals(1, host.onMain { row.leftIndex() })
        host.press(KeyEvent.KEYCODE_DPAD_LEFT)
        host.waitUntil("行首挪回第 0 张") { focusedIndex() == 0 && row.leftIndex() == 0 }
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
        host.waitUntil("行首恢复到第 4 张") { restored.childCount > 0 && restored.leftIndex() == 4 }
        assertEquals(7, host.onMain { restored.selectedPosition })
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
        // 按住: 新按下挪到露一截的第 6 张, 之后照系统连发约 50ms 一发 (比行的上限 40ms 慢, 每一发都挪), 行一路平滑滚着、落后焦点两张多.
        // 每一发的目标卡都得已经排好、焦点当场过去; 没排出来就会走 leanback 的平滑选中, 焦点要等它滚到才给
        host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(6, host.onMain { focusedIndex() })
        for (i in 1..20) {
            SystemClock.sleep(50)
            host.keyDown(KeyEvent.KEYCODE_DPAD_RIGHT, repeatCount = i)
            assertEquals(6 + i, host.onMain { focusedIndex() }, "第 $i 发连发")
        }
        host.keyUp(KeyEvent.KEYCODE_DPAD_RIGHT)
        host.waitUntil("停稳时第 26 张贴在行尾") { row.scrollState == RecyclerView.SCROLL_STATE_IDLE && row.leftIndex() == 21 }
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

    /** 慢慢拖 [dx] (px, 负 = 往左拖, 行往后翻) 再停一会儿松手: 松手时速度为 0, 不甩. */
    private fun slowDrag(dx: Float) {
        val y = host.onMain { row.height / 2f }
        val x0 = 1200f
        val down = SystemClock.uptimeMillis()
        fun send(action: Int, at: Long, x: Float) = host.onMain {
            val event = MotionEvent.obtain(down, at, action, x, y, 0)
            row.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, down, x0)
        val steps = 20
        for (i in 1..steps) send(MotionEvent.ACTION_MOVE, down + i * 40L, x0 + dx * i / steps)
        send(MotionEvent.ACTION_MOVE, down + steps * 40L + 300L, x0 + dx)
        send(MotionEvent.ACTION_UP, down + steps * 40L + 300L, x0 + dx)
    }

    @Test
    fun `a touch drag that stops between two cards stays there`() {
        val step = host.onMain { row.getChildAt(1).left - row.getChildAt(0).left }
        slowDrag(-step * 1.4f)
        host.waitUntil("停稳") { row.scrollState == RecyclerView.SCROLL_STATE_IDLE }
        val offset = host.onMain { row.restingOffsetPx() }
        assertTrue(offset in 1 until step, "停在两张之间: 行首那张往右露出 $offset")
        Thread.sleep(300)
        assertEquals(offset, host.onMain { row.restingOffsetPx() }, "不贴齐卡片列")
    }

    @Test
    fun `a row left between two cards by touch is put back there when bound again`() {
        val step = host.onMain { row.getChildAt(1).left - row.getChildAt(0).left }
        val offset = step / 3
        // 回收重绑: 带着记下的行首与露出的那截
        host.onMain { row.bind(testCards(12, "新"), { it.toLong() }, leftIndex = 4, columns = 6, leftOffsetPx = offset) }
        host.waitUntil("行首恢复到第 4 张") { row.leftIndex() == 4 }
        assertEquals(offset, host.onMain { row.restingOffsetPx() })
        Thread.sleep(300)
        assertEquals(offset, host.onMain { row.restingOffsetPx() }, "上屏后不贴齐")
    }

    @Test
    fun `in tablet mode pulling past the row start shifts the cards and they spring back`() {
        TvNativeTouchScroll.enabled = true
        try {
            // 建行时才装上 (平板模式下打开拉过头): 换一行新的
            val touchRow = host.onMain {
                val style = testWallStyle()
                TvNativeRowView(host.activity, style, host.sketch, pool = null, startPx = 128, endPx = 48, fadeDistancePx = 128f, standalone = true).also {
                    host.root.removeView(row)
                    host.root.addView(it, FrameLayout.LayoutParams(1920, style.cardBlockHeightPx + style.rowSpacingPx))
                    it.bind(testCards(12), { i -> i.toLong() }, leftIndex = 0, columns = 6)
                }
            }
            host.waitUntil("卡片排出来") { touchRow.childCount > 0 }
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
            val touchRow = host.onMain {
                val style = testWallStyle()
                TvNativeRowView(host.activity, style, host.sketch, pool = null, startPx = 128, endPx = 48, fadeDistancePx = 128f, standalone = true).also {
                    host.root.removeView(row)
                    host.root.addView(it, FrameLayout.LayoutParams(1920, style.cardBlockHeightPx + style.rowSpacingPx))
                    it.bind(testCards(24), { i -> i.toLong() }, leftIndex = 8, columns = 6)
                }
            }
            host.waitUntil("行首在第 8 张") { touchRow.childCount > 0 && touchRow.leftIndex() == 8 }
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
