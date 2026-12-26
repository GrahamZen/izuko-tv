/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import me.him188.ani.app.ui.danmaku.DanmakuSendStyle
import me.him188.ani.app.ui.danmaku.TAG_DANMAKU_STYLE_BUTTON
import me.him188.ani.app.ui.danmaku.TAG_DANMAKU_STYLE_PANEL
import me.him188.ani.app.ui.danmaku.danmakuColorSwatchTag
import me.him188.ani.app.ui.danmaku.danmakuLocationTileTag
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.danmaku.api.DanmakuLocation
import kotlin.test.Test
import kotlin.test.assertEquals

class TabletDanmakuStyleTest {
    @Test
    fun `button opens the panel and picks apply at once while it stays open`() = runAniComposeUiTest {
        var style by mutableStateOf(DanmakuSendStyle.Default)
        var open by mutableStateOf(false)
        setContent {
            ProvideCompositionLocalsForPreview {
                CompositionLocalProvider(LocalTvTouchInputEnabled provides true) {
                    TabletDanmakuStylePicker(style, { style = it }, open, { open = it }, contentColor = Color.White)
                }
            }
        }
        onNodeWithTag(TAG_DANMAKU_STYLE_PANEL).assertDoesNotExist()
        onNodeWithTag(TAG_DANMAKU_STYLE_BUTTON).performClick()
        waitForIdle()
        onNodeWithTag(danmakuLocationTileTag(DanmakuLocation.NORMAL)).assertIsSelected()

        onNodeWithTag(danmakuColorSwatchTag(0x5AB4FF)).performClick()
        onNodeWithTag(danmakuLocationTileTag(DanmakuLocation.BOTTOM)).performClick()
        waitForIdle()
        assertEquals(DanmakuSendStyle(0x5AB4FF, DanmakuLocation.BOTTOM), style)
        onNodeWithTag(TAG_DANMAKU_STYLE_PANEL).assertExists()
    }

    @Test
    fun `hidden keyboard collapses the input except while the style panel has it`() = runAniComposeUiTest {
        val ime = mutableStateOf(false)
        var styleOpen by mutableStateOf(false)
        var collapsed = 0
        setContent {
            ProvideCompositionLocalsForPreview {
                val focus = remember { FocusRequester() }
                Column {
                    BasicTextField("", {}, Modifier.testTag("input").focusRequester(focus))
                    TabletDanmakuKeyboardEffect(styleOpen, ime, focus) { collapsed++ }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("input").assertIsFocused()
        ime.value = true
        waitForIdle()

        // 点开样式面板: 键盘让给面板, 输入框留着
        styleOpen = true
        waitForIdle()
        ime.value = false
        waitForIdle()
        assertEquals(0, collapsed)

        // 面板关掉, 键盘弹回来; 之后再收起键盘才收回胶囊
        styleOpen = false
        waitForIdle()
        onNodeWithTag("input").assertIsFocused()
        assertEquals(0, collapsed)
        ime.value = true
        waitForIdle()
        assertEquals(0, collapsed)
        ime.value = false
        waitForIdle()
        assertEquals(1, collapsed)
    }
}
