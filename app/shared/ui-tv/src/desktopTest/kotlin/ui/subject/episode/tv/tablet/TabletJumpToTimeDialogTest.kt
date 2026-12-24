/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_player_jump_go
import me.him188.ani.app.ui.lang.touch_player_jump_invalid
import me.him188.ani.app.ui.lang.touch_player_jump_too_long
import org.jetbrains.compose.resources.stringResource
import kotlin.test.Test
import kotlin.test.assertEquals

class TabletJumpToTimeDialogTest {
    @Test
    fun `typing replaces the current time and wrong input stays open with the reason`() = runAniComposeUiTest {
        val jumps = mutableListOf<Long>()
        var closed = 0
        var go = ""
        var invalid = ""
        var tooLong = ""
        setContent {
            ProvideCompositionLocalsForPreview {
                go = stringResource(Lang.touch_player_jump_go)
                invalid = stringResource(Lang.touch_player_jump_invalid)
                tooLong = stringResource(Lang.touch_player_jump_too_long, "24:00")
                // 手机与平板装的是电视包, 界面行为也是遥控器那套
                CompositionLocalProvider(LocalAniUiBehavior provides AniUiBehavior(focusDrivenNavigation = true)) {
                    TabletJumpToTimeDialog(
                        positionMillis = 43_000,
                        totalMillis = 24 * 60_000,
                        onJump = { jumps += it },
                        onDismiss = { closed++ },
                    )
                }
            }
        }
        waitForIdle()
        val field = onNode(hasSetTextAction())
        field.assertIsFocused()

        field.performTextReplacement("abc")
        onNodeWithText(go).performClick()
        waitForIdle()
        onNodeWithText(invalid).assertExists()

        field.performTextReplacement("30.00")
        onNodeWithText(invalid).assertDoesNotExist()
        onNodeWithText(go).performClick()
        waitForIdle()
        onNodeWithText(tooLong).assertExists()
        assertEquals(emptyList(), jumps)
        assertEquals(0, closed)

        field.performTextReplacement("")
        field.performTextInput("21.30")
        onNodeWithText(go).performClick()
        waitForIdle()
        assertEquals(listOf(21 * 60_000L + 30_000L), jumps)
        assertEquals(1, closed)
    }
}
