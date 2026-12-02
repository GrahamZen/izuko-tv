/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.dialogs

import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** 弹窗换弹窗 ([AniDialogSwitch]): 换的时候旧的留到新的画出来, 只有换的那一次不播窗口动画 */
@OptIn(ExperimentalTestApi::class)
class AniDialogSwitchTest {
    /** 此刻在组合里的各个 (键 → 它拿到的角色) */
    private val roles = linkedMapOf<String, DialogSwitchRole>()

    private fun ComposeUiTest.frame() {
        mainClock.advanceTimeByFrame()
        waitForIdle()
    }

    @Test
    fun `a switch keeps the old window until the new one is shown and opening or closing is normal`() = runAniComposeUiTest {
        mainClock.autoAdvance = false
        var current by mutableStateOf<String?>(null)
        setContent {
            AniDialogSwitch(current) { key ->
                val role = LocalDialogSwitchRole.current
                SideEffect { roles[key] = role }
                DisposableEffect(key) { onDispose { roles.remove(key) } }
            }
        }
        // 第一次打开: 照常
        current = "a"
        frame()
        assertEquals(mapOf("a" to DialogSwitchRole.Normal), roles.toMap())
        // 换: 旧的留着 (撤时不播动画), 新的不播进场动画
        current = "b"
        frame()
        val leaving = assertIs<DialogSwitchRole.Leaving>(roles["a"])
        val entering = assertIs<DialogSwitchRole.Entering>(roles["b"])
        assertEquals(leaving.handoff, entering.handoff, "同一次换")
        // 新的画出来了: 撤掉旧的, 新的之后照常 (最后关掉有动画)
        entering.onShown()
        frame()
        assertEquals(mapOf("b" to DialogSwitchRole.Normal), roles.toMap())
        // 返回 (换回原来那一个) 同样是一次换; 新的迟迟画不出来时等够了也撤掉旧的
        current = "a"
        frame()
        assertIs<DialogSwitchRole.Leaving>(roles["b"])
        assertIs<DialogSwitchRole.Entering>(roles["a"])
        mainClock.advanceTimeBy(DIALOG_SWITCH_TIMEOUT.inWholeMilliseconds + 100)
        waitForIdle()
        assertEquals(mapOf("a" to DialogSwitchRole.Normal), roles.toMap())
        // 最后关掉: 照常; 再开也照常
        current = null
        frame()
        assertEquals(emptyMap(), roles.toMap())
        current = "b"
        frame()
        assertEquals(mapOf("b" to DialogSwitchRole.Normal), roles.toMap())
    }

    @Test
    fun `a stale shown report does not drop the window of a later switch`() = runAniComposeUiTest {
        mainClock.autoAdvance = false
        var current by mutableStateOf<String?>("a")
        setContent {
            AniDialogSwitch(current) { key ->
                val role = LocalDialogSwitchRole.current
                SideEffect { roles[key] = role }
                DisposableEffect(key) { onDispose { roles.remove(key) } }
            }
        }
        frame()
        current = "b"
        frame()
        val first = assertIs<DialogSwitchRole.Entering>(roles["b"])
        // 还没画出来又换了一次: 前一次的报告不算
        current = "c"
        frame()
        first.onShown()
        frame()
        assertIs<DialogSwitchRole.Leaving>(roles["b"])
        assertIs<DialogSwitchRole.Entering>(roles["c"])
    }

    @Test
    fun `a nested switch passes the outer role to the window it shows`() = runAniComposeUiTest {
        mainClock.autoAdvance = false
        var outer by mutableStateOf<String?>("a")
        setContent {
            AniDialogSwitch(outer) { key ->
                // b 里面自己又有一层换 (只开着 b1)
                AniDialogSwitch(if (key == "b") "b1" else key) { inner ->
                    val role = LocalDialogSwitchRole.current
                    SideEffect { roles[inner] = role }
                    DisposableEffect(inner) { onDispose { roles.remove(inner) } }
                }
            }
        }
        frame()
        assertEquals(mapOf("a" to DialogSwitchRole.Normal), roles.toMap())
        outer = "b"
        frame()
        assertIs<DialogSwitchRole.Leaving>(roles["a"])
        val entering = assertIs<DialogSwitchRole.Entering>(roles["b1"], "里面那一层没在换: 照外面给的")
        entering.onShown()
        frame()
        assertEquals(mapOf("b1" to DialogSwitchRole.Normal), roles.toMap())
    }

    @Test
    fun `a nested switch before its first window shows still finishes the outer one`() = runAniComposeUiTest {
        mainClock.autoAdvance = false
        var outer by mutableStateOf("a")
        var inner by mutableStateOf("b1")
        setContent {
            AniDialogSwitch(outer) { key ->
                AniDialogSwitch(if (key == "b") inner else key) { item ->
                    val role = LocalDialogSwitchRole.current
                    SideEffect { roles[item] = role }
                    DisposableEffect(item) { onDispose { roles.remove(item) } }
                }
            }
        }
        frame()
        outer = "b"
        frame()
        assertIs<DialogSwitchRole.Leaving>(roles["a"])
        assertIs<DialogSwitchRole.Entering>(roles["b1"])
        // b1 还没画出来, 里面就换成了 b2: b2 画出来时外面那一次一起办完, 不等超时
        inner = "b2"
        frame()
        assertIs<DialogSwitchRole.Leaving>(roles["b1"])
        val entering = assertIs<DialogSwitchRole.Entering>(roles["b2"])
        entering.onShown()
        frame()
        assertEquals(mapOf("b2" to DialogSwitchRole.Normal), roles.toMap())
    }

    @Test
    fun `dialog windows hand over once the new one has drawn a frame`() = runAniComposeUiTest {
        mainClock.autoAdvance = false
        var current by mutableStateOf<String?>("a")
        setContent {
            AniDialogSwitch(current) { key ->
                AniDialog(onDismissRequest = {}) { Text(key, Modifier.testTag(key)) }
            }
        }
        frame()
        assertEquals(1, onAllNodesWithTag("a").fetchSemanticsNodes().size)
        current = "b"
        frame()
        // 换的那一帧两个都在
        assertEquals(1, onAllNodesWithTag("a").fetchSemanticsNodes().size)
        assertEquals(1, onAllNodesWithTag("b").fetchSemanticsNodes().size)
        // 新的画过一帧: 旧的撤掉, 不用等超时
        repeat(3) { frame() }
        assertEquals(0, onAllNodesWithTag("a").fetchSemanticsNodes().size)
        assertEquals(1, onAllNodesWithTag("b").fetchSemanticsNodes().size)
    }
}
