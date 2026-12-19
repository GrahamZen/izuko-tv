/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test

/**
 * @see AniScrollableTextDialog
 */
class AniScrollableTextDialogTopActionTest {
    @Test
    fun `up and down move between the two buttons`() = runAniComposeUiTest {
        setContent {
            AniScrollableTextDialog(
                title = "title",
                text = "body",
                onDismissRequest = {},
                topAction = { modifier ->
                    AniFocusActionButton(onClick = {}, modifier = modifier.testTag("top")) { Text("top") }
                },
                action = { modifier ->
                    AniFocusActionButton(onClick = {}, modifier = modifier.testTag("action")) { Text("action") }
                },
            )
        }
        // 弹窗是单独一个窗口 (两个根节点), 按键送给当前聚焦的那颗按钮
        onNodeWithTag("action").requestFocus()
        onNodeWithTag("action").performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithTag("top").assertIsFocused()
        // 已在上面那颗: 再按上留在原地 (滚正文)
        onNodeWithTag("top").performKeyInput { pressKey(Key.DirectionUp) }
        onNodeWithTag("top").assertIsFocused()
        onNodeWithTag("top").performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithTag("action").assertIsFocused()
        // 已在底部那颗: 再按下留在原地 (滚正文)
        onNodeWithTag("action").performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithTag("action").assertIsFocused()
    }
}
