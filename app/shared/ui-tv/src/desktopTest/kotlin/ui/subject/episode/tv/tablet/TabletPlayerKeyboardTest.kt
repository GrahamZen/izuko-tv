/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */
package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.test.assertTrue
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_episode_close
import me.him188.ani.app.ui.lang.touch_shortcut_help
import me.him188.ani.app.videoplayer.ui.BindPlayerKeys
import me.him188.ani.app.videoplayer.ui.ControllerVisibility
import me.him188.ani.app.videoplayer.ui.PlayerControllerState
import me.him188.ani.app.videoplayer.ui.PlayerKeyboardScope
import me.him188.ani.app.videoplayer.ui.playerKeyFocusHost
import org.jetbrains.compose.resources.stringResource
import kotlin.test.Test
import kotlin.test.assertEquals

class TabletPlayerKeyboardTest {
    @Test
    fun `keys go to the picture on entering and again after typing ends`() = runAniComposeUiTest {
        val controller = PlayerControllerState(ControllerVisibility.Invisible)
        val performed = mutableListOf<TabletShortcut>()
        lateinit var focusManager: FocusManager
        setContent {
            ProvideCompositionLocalsForPreview {
                focusManager = LocalFocusManager.current
                PlayerKeyboardScope(controller, Modifier.fillMaxSize()) {
                    val shortcuts = remember { TabletPlayerShortcuts(PerformOnly(performed::add)) }
                    BindPlayerKeys(controller, shortcuts::onKey, shortcuts::cancel)
                    Column {
                        Box(Modifier.testTag("picture").size(200.dp).background(Color.Black).playerKeyFocusHost(controller).focusable())
                        var text by remember { mutableStateOf("") }
                        BasicTextField(text, { text = it }, Modifier.testTag("input").size(200.dp, 40.dp))
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("picture").assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.D) }
        assertEquals(listOf(TabletShortcut.DANMAKU), performed)

        onNodeWithTag("input").performClick()
        waitForIdle()
        onNodeWithTag("picture").assertIsNotFocused()
        onNodeWithTag("input").performTextInput("d")
        onRoot().performKeyInput { pressKey(Key.D) }
        assertEquals(listOf(TabletShortcut.DANMAKU), performed)

        runOnIdle { focusManager.clearFocus() }
        waitForIdle()
        onNodeWithTag("picture").assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.Spacebar) }
        assertEquals(listOf(TabletShortcut.DANMAKU, TabletShortcut.PLAY_PAUSE), performed)
    }

    @Test
    fun `the list scrolls to the last shortcut and closes`() = runAniComposeUiTest {
        var closed = 0
        var help = ""
        var close = ""
        setContent {
            ProvideCompositionLocalsForPreview {
                help = stringResource(Lang.touch_shortcut_help)
                close = stringResource(Lang.subject_episode_close)
                TabletShortcutsDialog(skipSeconds = 85, holdSpeed = 2.5f, screenshot = true, onDismiss = { closed++ })
            }
        }
        waitForIdle()
        onNodeWithText("Shift + →").assertExists()
        onNodeWithText(help).performScrollTo().assertIsDisplayed()
        onNodeWithText(close).performClick()
        waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun `a wide window lists the shortcuts in two columns`() = runAniComposeUiTest {
        var window by mutableStateOf(IntSize(1100, 700))
        setContent {
            ProvideCompositionLocalsForPreview {
                val info = LocalWindowInfo.current
                CompositionLocalProvider(LocalWindowInfo provides object : WindowInfo by info { override val containerSize = window }) {
                    TabletShortcutsDialog(skipSeconds = 85, holdSpeed = 2.5f, screenshot = true, onDismiss = {})
                }
            }
        }
        fun top(key: String) = onNodeWithText(key).getUnclippedBoundsInRoot().top
        waitForIdle()
        assertEquals(top("K"), top("S"), "第十行排在右边第一个")
        runOnIdle { window = IntSize(700, 1100) }
        waitForIdle()
        assertTrue(top("S") > top("K"))
    }

    private class PerformOnly(private val onPerform: (TabletShortcut) -> Unit) : TabletShortcutActions {
        override fun perform(shortcut: TabletShortcut) = onPerform(shortcut)
        override fun seek(deltaMillis: Long) = Unit
        override fun beginHold() = Unit
        override fun endHold() = false
        override fun changeVolume(up: Boolean, fine: Boolean) = Unit
        override fun pictureFocused() = true
    }
}
