/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import kotlin.test.Test

class TouchPhoneTabRowFollowTest {
    @Test
    fun selectionTracksTheCurrentOrderAfterRearrangingTabs() {
        val host = TvNativeTestHost()
        host.launch()
        try {
            val follow = TouchPhoneTabRowFollow()
            var tabs by mutableStateOf(listOf("A", "C", "D", "B"))
            var selected by mutableStateOf("D")
            host.onMain {
                val view = ComposeView(host.activity)
                // FrameLayout 的默认子视图占满屏幕，按用例的像素宽度提供约束。
                host.root.addView(view, 200, 44)
                view.setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f)) {
                        Row(Modifier.width(200.dp).onPlaced { follow.viewport = it }.horizontalScroll(follow.scroll)) {
                            tabs.forEach { type ->
                                Box(Modifier.size(100.dp, 44.dp).followSelectedTab(follow) { selected == type })
                            }
                        }
                    }
                }
            }
            fun waitAt(label: String, position: Int) {
                host.waitUntil(label) { follow.scroll.value == position && !follow.scroll.isScrollInProgress }
            }
            host.waitUntil("标签行可滚动范围为 200") { follow.scroll.maxValue == 200 }
            waitAt("首次定位到 D", 150)
            host.onMain { tabs = listOf("B", "C", "D", "A") }
            host.instrumentation.waitForIdleSync()
            host.onMain { selected = "B" }
            waitAt("B 在最左边", 0)
            host.onMain { selected = "A" }
            waitAt("A 在最右边", 200)
            host.onMain { tabs = listOf("A", "C", "D", "B") }
            waitAt("选中的 A 移至最左边", 0)
        } finally {
            host.close()
        }
    }
}
