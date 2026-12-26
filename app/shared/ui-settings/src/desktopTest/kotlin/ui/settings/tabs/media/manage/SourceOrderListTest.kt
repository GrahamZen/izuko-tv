/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.datasources.api.source.MediaSourceInfo
import kotlin.math.absoluteValue
import kotlin.math.sign
import kotlin.test.Test
import kotlin.test.assertEquals

/** 每下走几个像素: 快的第一下就过了列表滚动的门槛 (测试里 18 像素) */
private const val SLOW = 3
private const val FAST = 20

class SourceOrderListTest {
    private val sources = mutableStateOf(
        List(30) { ManagedSource("s$it", MediaSourceInfo("s$it"), ManagedSourceType.ONLINE, true, null, null) },
    )
    private val state = SourceListState().apply { order = sources.value.map { it.id } }

    private fun test(block: AniComposeUiTest.() -> Unit) = runAniComposeUiTest {
        setContent {
            ProvideCompositionLocalsForPreview {
                SourceOrderList(sources.value, state, restoredBySubscriptions = false, Color.White, PaddingValues())
            }
        }
        block()
    }

    private fun AniComposeUiTest.handle(id: String): Rect =
        onNodeWithTag(SourceListTestTags.handle(id), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** 按住 [id] 的把手, 每下走 [step] 像素, 拖过 [to] 的位置一点点再松手 */
    private fun AniComposeUiTest.drag(id: String, to: String, step: Int) {
        val from = handle(id).center
        val distance = (handle(to).center.y - from.y).toInt()
        val moves = (distance.absoluteValue + 8 + step - 1) / step
        // 从根上按: 把手跟着手指走, 照它自己的坐标算会错开
        onRoot().performTouchInput { down(from) }
        waitForIdle()
        for (move in 1..moves) {
            onRoot().performTouchInput { moveTo(Offset(from.x, from.y + distance.sign * step * move)) }
            waitForIdle()
        }
        onRoot().performTouchInput { up() }
        waitForIdle()
    }

    private fun order() = state.order.orEmpty().take(5)

    @Test
    fun `dragging the handle slowly moves the row`() = test {
        drag("s3", to = "s1", step = SLOW)
        runOnIdle { assertEquals(listOf("s0", "s3", "s1", "s2", "s4"), order()) }
    }

    @Test
    fun `dragging the handle in big steps moves the row instead of scrolling the list`() = test {
        val top = handle("s0").top
        drag("s1", to = "s3", step = FAST)
        runOnIdle { assertEquals(listOf("s0", "s2", "s3", "s1", "s4"), order()) }
        assertEquals(top, handle("s0").top)
    }

    @Test
    fun `a row dragged to the top stays on the screen`() = test {
        val top = handle("s0").top
        drag("s2", to = "s0", step = FAST)
        runOnIdle { assertEquals(listOf("s2", "s0", "s1", "s3", "s4"), order()) }
        assertEquals(top, handle("s2").top)
    }

    @Test
    fun `a source deleted meanwhile does not shift the others`() = test {
        runOnIdle { sources.value = sources.value.filterNot { it.id == "s1" } }
        drag("s4", to = "s2", step = FAST)
        runOnIdle { assertEquals(listOf("s0", "s4", "s2", "s3", "s5"), order()) }
    }
}
