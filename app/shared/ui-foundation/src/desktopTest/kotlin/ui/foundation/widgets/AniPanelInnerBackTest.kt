/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import me.him188.ani.app.ui.foundation.navigation.LocalPlatformBackGesture
import me.him188.ani.app.ui.foundation.navigation.PlatformBackGesture
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 面板里往里翻了一页时右滑先退那一页 ([AniPanelInnerBackHandler]), 面板不关; 停在第一页时右滑什么都不做. */
class AniPanelInnerBackTest {
    /** 翻到第几层, 0 = 面板第一页 */
    private var depth by mutableIntStateOf(0)
    private var dismissed = 0

    /** 同 iOS 的那一份: 挂到返回事件分发器上 */
    private object Gesture : PlatformBackGesture {
        @Composable
        override fun Handler(enabled: Boolean, onBack: () -> Unit) {
            NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = enabled, onBackCompleted = onBack)
        }
    }

    private fun AniComposeUiTest.show(gesture: PlatformBackGesture? = Gesture) {
        setContent {
            CompositionLocalProvider(LocalPlatformBackGesture provides gesture, LocalTvTouchInputEnabled provides true) {
                AniCenteredPanelDialog(onDismissRequest = { dismissed++ }) {
                    AniPanelInnerBackHandler(enabled = depth > 0) { depth-- }
                    Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).testTag(PAGE)) {
                        repeat(40) { Box(Modifier.fillMaxWidth().height(48.dp).clickable {}) }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun AniComposeUiTest.drag(by: Offset) {
        onNodeWithTag(PAGE).performTouchInput { swipe(center, center + by, durationMillis = 200) }
        waitForIdle()
    }

    @Test
    fun `swiping right steps back one page at a time and never closes the panel`() = runAniComposeUiTest {
        depth = 2
        show()
        drag(Offset(200f, 0f))
        assertEquals(1, depth)
        drag(Offset(200f, 0f))
        assertEquals(0, depth)
        drag(Offset(200f, 0f))
        assertEquals(0, depth)
        assertEquals(0, dismissed)
    }

    @Test
    fun `scrolling the page is not a way back`() = runAniComposeUiTest {
        depth = 1
        show()
        drag(Offset(30f, -200f))
        assertEquals(1, depth)
    }

    @Test
    fun `no swipe where the platform has its own back gesture`() = runAniComposeUiTest {
        depth = 1
        show(gesture = null)
        drag(Offset(200f, 0f))
        assertEquals(1, depth)
        assertEquals(0, dismissed)
    }

    private companion object {
        const val PAGE = "page"
    }
}
