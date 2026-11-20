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
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.RecyclerView
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.LocalSketch
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.subject.person.PeopleRowItem
import me.him188.ani.app.ui.subject.person.TvPeoplePreviewRows
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 平板模式下原生横滑行放在 Compose 竖着滚的一列里 (详情页的角色行、人物页的圆头像行): 从行上竖着滑滚的是外面那一列, 横着滑归这一行
 * (见 TvNativeTouchScroll 的方向锁). 触摸经 Instrumentation.sendPointerSync 走窗口的输入派发, 先过 Compose 再转给原生行.
 */
class TvNativeStripInComposeTouchTest {
    private val host = TvNativeTestHost()
    private lateinit var scroll: ScrollState

    @BeforeTest
    fun setUp() {
        TvNativeTouchScroll.enabled = true
        host.launch()
        host.onMain {
            val compose = ComposeView(host.activity)
            host.root.addView(compose, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            compose.setContent {
                CompositionLocalProvider(
                    LocalSketch provides host.sketch,
                    LocalThemeSettings provides ThemeSettings.Default,
                ) {
                    scroll = rememberScrollState()
                    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                        Box(Modifier.height(120.dp))
                        TvPeoplePreviewRows.PeopleRow(
                            List(30) { PeopleRowItem(imageUrl = null, name = "人物 $it", subtitle = "") },
                            onClick = {},
                            onBind = {},
                            contentPadding = 16.dp,
                            modifier = Modifier,
                        )
                        Box(Modifier.height(3000.dp))
                    }
                }
            }
        }
        host.waitUntil("行排好") { strip()?.isLaidOut == true }
    }

    @AfterTest
    fun tearDown() {
        TvNativeTouchScroll.enabled = false
        host.close()
    }

    private fun strip(): TvNativeStripView? {
        fun walk(v: View): TvNativeStripView? {
            if (v is TvNativeStripView) return v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
            return null
        }
        return walk(host.root)
    }

    /** 行的中线上、偏左一点的屏幕坐标. */
    private fun rowPoint(): Pair<Float, Float> = host.onMain {
        val row = strip()!!
        val location = IntArray(2)
        row.getLocationOnScreen(location)
        location[0] + row.width * 0.3f to location[1] + row.height / 2f
    }

    /** 从 [from] 起每 40ms 挪 ([stepX], [stepY]), 共 [steps] 步, 手指还按着时 [check], 再松手. */
    private fun drag(from: Pair<Float, Float>, stepX: Float, stepY: Float, steps: Int, check: () -> Unit) {
        val down = SystemClock.uptimeMillis() - steps * 40L
        fun send(action: Int, at: Long, i: Int) {
            val event = MotionEvent.obtain(down, at, action, from.first + i * stepX, from.second + i * stepY, 0)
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

    @Test
    fun `in tablet mode a vertical drag starting on a native row scrolls the Compose column`() {
        drag(rowPoint(), stepX = 4f, stepY = -30f, steps = 10) {
            assertTrue(host.onMain { scroll.value } > 0, "外面那一列跟着手指滚")
            assertTrue(host.onMain { strip()!!.scrollState } != RecyclerView.SCROLL_STATE_DRAGGING, "这一行没在拖")
        }
    }

    @Test
    fun `in tablet mode a sideways drag with a little vertical drift on a native row stays in the row`() {
        drag(rowPoint(), stepX = -30f, stepY = -6f, steps = 10) {
            assertEquals(RecyclerView.SCROLL_STATE_DRAGGING, host.onMain { strip()!!.scrollState }, "手势归这一行")
            assertEquals(0, host.onMain { scroll.value }, "外面那一列没滚")
        }
    }
}
