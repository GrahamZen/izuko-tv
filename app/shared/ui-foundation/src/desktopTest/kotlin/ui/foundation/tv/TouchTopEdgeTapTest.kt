/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.interaction.clearFocusOnUnhandledTap
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 点屏幕最上面那一条滚回顶上 ([rememberTouchTopEdgeTap], [rememberTouchTopEdgeTapOverList]) */
class TouchTopEdgeTapTest {
    private lateinit var list: LazyListState
    private var cards = 0
    private var buttons = 0

    /** 一页卡片铺满, 右上角压着一颗按钮; [overList] = 列表抢在卡片前面认. 外面同应用的根一样, 点空白处收起键盘 */
    @Composable
    private fun Page(overList: Boolean) {
        list = rememberLazyListState(initialFirstVisibleItemIndex = 30)
        TouchPhoneStatusBarScrollToTop(list)
        Box(Modifier.size(400.dp, 600.dp).clearFocusOnUnhandledTap().testTag("page").then(rememberTouchTopEdgeTap(enabled = true))) {
            LazyColumn(
                Modifier.size(300.dp, 600.dp).then(rememberTouchTopEdgeTapOverList(enabled = overList)),
                state = list,
            ) {
                items(100) { Box(Modifier.fillMaxWidth().height(100.dp).clickable { cards++ }) }
            }
            Box(Modifier.offset(x = 200.dp).size(60.dp).clickable { buttons++ })
        }
    }

    private fun AniComposeUiTest.touch(block: TouchInjectionScope.() -> Unit) {
        onNodeWithTag("page").performTouchInput(block)
        waitForIdle()
    }

    private fun TouchInjectionScope.at(x: Int, y: Int) = Offset(x.dp.toPx(), y.dp.toPx())

    @Test
    fun `a tap on the empty top edge scrolls to the top`() = runAniComposeUiTest {
        setContent { Page(overList = false) }
        touch { click(at(350, 10)) }
        assertEquals(0, list.firstVisibleItemIndex)
    }

    @Test
    fun `a tap below the edge does nothing`() = runAniComposeUiTest {
        setContent { Page(overList = true) }
        touch { click(at(350, 40)) }
        assertEquals(30, list.firstVisibleItemIndex)
    }

    @Test
    fun `a button at the top still works`() = runAniComposeUiTest {
        setContent { Page(overList = true) }
        touch { click(at(230, 10)) }
        assertEquals(1, buttons)
        assertEquals(30, list.firstVisibleItemIndex)
    }

    @Test
    fun `a card scrolled under the edge does not open and the list goes to the top`() = runAniComposeUiTest {
        setContent { Page(overList = true) }
        touch { click(at(100, 10)) }
        assertEquals(0, cards)
        assertEquals(0, list.firstVisibleItemIndex)
        // 再往下一点就是点卡片
        touch { click(at(100, 40)) }
        assertEquals(1, cards)
    }

    @Test
    fun `swiping from the edge is not a tap`() = runAniComposeUiTest {
        setContent { Page(overList = true) }
        touch { swipe(at(350, 5), at(350, 200), durationMillis = 100) }
        assertEquals(30, list.firstVisibleItemIndex)
        touch { swipe(at(100, 5), at(100, 105), durationMillis = 100) }
        assertTrue(list.firstVisibleItemIndex > 20, "列表跟着手指走, 不跳到顶上")
        assertEquals(0, cards)
    }
}
