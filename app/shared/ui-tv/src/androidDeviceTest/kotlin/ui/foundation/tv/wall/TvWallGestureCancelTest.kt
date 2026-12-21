/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TvWallGestureCancelTest {
    @Test
    fun cancelDoesNotOpenOrAdvanceAndOneTapOpensOnce() {
        val host = TvNativeTestHost()
        host.launch()
        try {
            var clicks = 0
            var swipes = 0
            var drag: Float? = null
            val page = host.onMain {
                val view = ComposeView(host.activity)
                host.root.addView(view)
                view.setContent {
                    val click: () -> Unit = { clicks++ }
                    Box(
                        Modifier.fillMaxSize()
                            .tvWallHorizontalSwipe(true, { true }, { swipes += it }, { drag = it })
                            .tvTapThroughSlowScroll(rememberUpdatedState({ true }), rememberUpdatedState(click))
                            .combinedClickable(onClick = click, onLongClick = {}),
                    )
                }
                view
            }
            host.waitUntil("海报卡片布局") { page.width > 0 && page.height > 0 }
            host.onMain {
                fun gesture(slide: Boolean, cancel: Boolean) {
                    val start = SystemClock.uptimeMillis()
                    fun send(action: Int, time: Long, x: Float) {
                        val finger = MotionEvent.PointerProperties().apply {
                            id = 0
                            toolType = MotionEvent.TOOL_TYPE_FINGER
                        }
                        val point = MotionEvent.PointerCoords().apply {
                            this.x = x
                            y = page.height / 2f
                        }
                        val event = MotionEvent.obtain(
                            start, start + time, action, 1, arrayOf(finger), arrayOf(point),
                            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
                        )
                        try {
                            page.dispatchTouchEvent(event)
                        } finally {
                            event.recycle()
                        }
                    }
                    send(MotionEvent.ACTION_DOWN, 0, page.width * 0.8f)
                    if (slide) send(MotionEvent.ACTION_MOVE, 40, page.width * 0.2f)
                    send(if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP, 80, page.width * if (slide) 0.2f else 0.8f)
                }
                gesture(slide = false, cancel = true)
                gesture(slide = true, cancel = true)
                assertEquals(0, clicks)
                assertEquals(0, swipes)
                assertNull(drag)
                gesture(slide = false, cancel = false)
                assertEquals(1, clicks)
                gesture(slide = true, cancel = false)
                assertEquals(1, swipes)
                assertEquals(1, clicks)
            }
        } finally {
            host.close()
        }
    }
}
