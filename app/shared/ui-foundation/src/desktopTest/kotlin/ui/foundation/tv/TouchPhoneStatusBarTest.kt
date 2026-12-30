/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.navigation.LocalPageIsForeground
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TouchPhoneStatusBarTest {
    @Test
    fun `status bar tap reaches only the foreground page`() = runAniComposeUiTest {
        var front = 0
        var back = 0
        val backForeground = mutableStateOf(false)
        setContent {
            TouchPhoneStatusBarScrollToTop { front++ }
            CompositionLocalProvider(LocalPageIsForeground provides backForeground) {
                TouchPhoneStatusBarScrollToTop { back++ }
            }
        }
        waitForIdle()

        TouchPhoneStatusBar.tap()
        waitForIdle()
        assertEquals(1, front)
        assertEquals(0, back)

        backForeground.value = true
        TouchPhoneStatusBar.tap()
        waitForIdle()
        assertEquals(2, front)
        assertEquals(1, back)
    }

    @Test
    fun `tapping the current sidebar item scrolls unless the page handles it`() = runAniComposeUiTest {
        var plain = 0
        var handled = 0
        var scrolled = 0
        setContent {
            TouchPhoneStatusBarScrollToTop { plain++ }
            TouchPhoneStatusBarScrollToTop(onReselect = { handled++ }) { scrolled++ }
        }
        waitForIdle()

        TouchSidebarReselect.reselect()
        waitForIdle()
        assertEquals(listOf(1, 1, 0), listOf(plain, handled, scrolled))

        TouchPhoneStatusBar.tap()
        waitForIdle()
        assertEquals(listOf(2, 1, 1), listOf(plain, handled, scrolled))
    }

    @Test
    fun `status bar tap scrolls the list back to the first item`() = runAniComposeUiTest {
        lateinit var state: LazyListState
        setContent {
            state = rememberLazyListState(initialFirstVisibleItemIndex = 30)
            TouchPhoneStatusBarScrollToTop(state)
            Column {
                LazyColumn(Modifier.fillMaxWidth().height(200.dp), state = state) {
                    items(100) { Text("Row $it", Modifier.height(40.dp)) }
                }
            }
        }
        waitForIdle()
        assertEquals(30, state.firstVisibleItemIndex)

        TouchPhoneStatusBar.tap()
        waitForIdle()
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(0, state.firstVisibleItemScrollOffset)
    }
}
