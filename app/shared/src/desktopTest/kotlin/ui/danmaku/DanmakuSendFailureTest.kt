/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.danmaku

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.danmaku.api.DanmakuContent
import me.him188.ani.danmaku.api.DanmakuLocation
import kotlin.test.Test
import kotlin.test.assertEquals

/** 发送挂在播放页自己的协程作用域上: 失败要是取消了它, 整个应用的界面就停住不动 */
class DanmakuSendFailureTest {
    @Test
    fun `a failed send leaves the page responsive`() = runAniComposeUiTest {
        val failures = mutableStateListOf<String?>()
        lateinit var editor: DanmakuEditorState
        setContent {
            val pageScope = rememberCoroutineScope()
            editor = remember {
                DanmakuEditorState(onPost = { error("quota exceeded") }, onPostSuccess = {}, pageScope)
            }
            val inputScope = rememberCoroutineScope()
            var taps by remember { mutableIntStateOf(0) }
            Column {
                BasicText("send", Modifier.testTag("send").clickable {
                    inputScope.launch {
                        failures += editor.post(
                            DanmakuContent(playTimeMillis = 0, color = 0xFFFFFF, text = "hello", location = DanmakuLocation.NORMAL),
                        )?.message
                    }
                })
                BasicText("tapped $taps", Modifier.testTag("other").clickable { taps++ })
            }
        }

        repeat(2) { round ->
            onNodeWithTag("send").performClick()
            waitUntil { failures.size == round + 1 }
            onNodeWithTag("other").performClick()
            waitForIdle()
            onNodeWithTag("other").assertTextEquals("tapped ${round + 1}")
            assertEquals(false, editor.isSending.value)
            assertEquals("hello", editor.text)
        }
        assertEquals(listOf<String?>("quota exceeded", "quota exceeded"), failures.toList())
    }
}
