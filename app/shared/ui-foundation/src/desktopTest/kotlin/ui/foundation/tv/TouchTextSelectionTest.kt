/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 触屏上的字长按能选中复制 ([AniSelectionContainer] / [TouchTextSelection]): 字本身能点时长按不算点它; 有选中时点一下只收掉选中,
 * 点别处 ([touchTextSelectionHost]) 也收掉、点到的东西照常响应, 滚动不收; 长按之后拖的是选区, 列表不滚. 遥控器上什么都不装.
 */
class TouchTextSelectionTest {
    private var clicks = 0
    private var outsideClicks = 0
    private var focus: FocusManager? = null
    private val scroll = ScrollState(0)

    private fun AniComposeUiTest.setPage(touch: Boolean = true) {
        setContent {
            CompositionLocalProvider(
                LocalTvTouchInputEnabled provides touch,
                LocalAniUiBehavior provides AniUiBehavior(focusDrivenNavigation = true),
            ) {
                focus = LocalFocusManager.current
                Column(Modifier.fillMaxSize().touchTextSelectionHost().verticalScroll(scroll)) {
                    AniSelectionContainer {
                        Text("Selectable", Modifier.testTag(TEXT).clickable { clicks++ })
                    }
                    Box(Modifier.fillMaxWidth().height(200.dp).testTag(OUTSIDE).clickable { outsideClicks++ })
                    Box(Modifier.fillMaxWidth().height(3000.dp).testTag(BLANK))
                }
            }
        }
    }

    /** 此刻选中的字, 没有选中为 null */
    private val selectedText: String?
        get() = TouchTextSelections.selected?.selectedTexts?.joinToString("\n")?.ifEmpty { null }

    @Test
    fun `long press selects the word and does not click the text`() = runAniComposeUiTest {
        setPage()
        onNodeWithTag(TEXT).performTouchInput { longClick() }
        waitForIdle()
        assertEquals("Selectable", selectedText)
        assertEquals(0, clicks)
    }

    @Test
    fun `tapping selected text only clears the selection`() = runAniComposeUiTest {
        setPage()
        onNodeWithTag(TEXT).performTouchInput { longClick() }
        waitForIdle()
        assertEquals("Selectable", selectedText)
        mainClock.advanceTimeBy(1000)
        onNodeWithTag(TEXT).performTouchInput { click() }
        waitForIdle()
        assertEquals(null, selectedText)
        assertEquals(0, clicks)
        // 没有选中了, 再点就是点它
        mainClock.advanceTimeBy(1000)
        onNodeWithTag(TEXT).performTouchInput { click() }
        waitForIdle()
        assertEquals(1, clicks)
    }

    @Test
    fun `tapping elsewhere clears the selection and still clicks`() = runAniComposeUiTest {
        setPage()
        onNodeWithTag(TEXT).performTouchInput { longClick() }
        waitForIdle()
        assertEquals("Selectable", selectedText)
        onNodeWithTag(OUTSIDE).performTouchInput { click() }
        waitForIdle()
        assertEquals(null, selectedText)
        assertEquals(1, outsideClicks)
        assertEquals(0, clicks)
    }

    @Test
    fun `scrolling elsewhere keeps the selection`() = runAniComposeUiTest {
        setPage()
        onNodeWithTag(TEXT).performTouchInput { longClick() }
        waitForIdle()
        assertEquals("Selectable", selectedText)
        onNodeWithTag(BLANK).performTouchInput { swipeUp(startY = 100f, endY = 40f) }
        waitForIdle()
        assertEquals("Selectable", selectedText)
        // 滚过以后点别处照样收
        onNodeWithTag(OUTSIDE).performTouchInput { click() }
        waitForIdle()
        assertEquals(null, selectedText)
    }

    @Test
    fun `dragging after a long press does not scroll the page`() = runAniComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalTvTouchInputEnabled provides true) {
                Column(Modifier.fillMaxSize().touchTextSelectionHost().verticalScroll(scroll)) {
                    // 自己不消费拖动的内容, 同 iOS 上的字 (桌面上的字自己会消费)
                    AniSelectionContainer { Box(Modifier.fillMaxWidth().height(200.dp).testTag(TEXT)) }
                    Box(Modifier.fillMaxWidth().height(3000.dp))
                }
            }
        }
        onNodeWithTag(TEXT).performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) { moveBy(Offset(0f, -10f)) }
            up()
        }
        waitForIdle()
        assertEquals(0, scroll.value)
        // 没长按、直接滑的照样滚
        onNodeWithTag(TEXT).performTouchInput { swipeUp(startY = 150f, endY = 50f) }
        waitForIdle()
        assertTrue(scroll.value > 0)
    }

    @Test
    fun `text is not a focus stop for the direction keys`() = runAniComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalTvTouchInputEnabled provides true) {
                focus = LocalFocusManager.current
                AniSelectionContainer { Text("Selectable") }
            }
        }
        runOnIdle { assertFalse(focus!!.moveFocus(FocusDirection.Next)) }
    }

    @Test
    fun `remote does not select text`() = runAniComposeUiTest {
        setPage(touch = false)
        onNodeWithTag(TEXT).performTouchInput { longClick() }
        waitForIdle()
        assertEquals(null, selectedText)
        // 遥控器形态上字只是普通的字: 长按抬起照 clickable 自己的规矩算一下
        assertTrue(clicks <= 1)
    }

    private companion object {
        const val TEXT = "text"
        const val OUTSIDE = "outside"
        const val BLANK = "blank"
    }
}
