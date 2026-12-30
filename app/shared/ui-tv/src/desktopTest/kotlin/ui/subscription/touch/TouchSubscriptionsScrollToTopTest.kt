/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBar
import me.him188.ani.app.ui.foundation.tv.TouchSidebarReselect
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 「订阅」页的动态滚回顶上 ([TouchSubscriptionsScrollToTopEffect]): 侧边栏再点一下, 在顶上时才刷新 */
class TouchSubscriptionsScrollToTopTest {
    @Test
    fun `the sidebar item scrolls first and refreshes once at the top`() = runAniComposeUiTest {
        lateinit var list: LazyListState
        var refreshes = 0
        setContent {
            list = rememberLazyListState(initialFirstVisibleItemIndex = 20)
            TouchSubscriptionsScrollToTopEffect(list) { refreshes++ }
            LazyColumn(Modifier.fillMaxWidth().height(300.dp), state = list) {
                items(50) { Box(Modifier.fillMaxWidth().height(80.dp)) }
            }
        }
        waitForIdle()

        TouchSidebarReselect.reselect()
        waitForIdle()
        assertEquals(0, list.firstVisibleItemIndex)
        assertEquals(0, refreshes)

        // 点状态栏只滚, 已在顶上也不刷新
        TouchPhoneStatusBar.tap()
        waitForIdle()
        assertEquals(0, refreshes)

        TouchSidebarReselect.reselect()
        waitForIdle()
        assertEquals(1, refreshes)
    }
}
