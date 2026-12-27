/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * @see SnackbarToaster
 */
class SnackbarToasterTest {
    private val systemTexts = mutableListOf<String>()
    private val shownTexts = mutableListOf<String>()
    private var visible = true
    private lateinit var toaster: SnackbarToaster

    private fun AniComposeUiTest.setToaster() {
        setContent {
            val scope = rememberCoroutineScope()
            toaster = remember {
                SnackbarToaster(
                    system = object : Toaster {
                        override fun toast(text: String) {
                            systemTexts += text
                        }
                    },
                    scope, visible = { visible }, onShow = { shownTexts += it },
                )
            }
            toaster.snackbars.forEach { key(it) { SnackbarHost(it.host) } }
        }
    }

    @Test
    fun `a toast with an action shows the message and runs the action from its button`() = runAniComposeUiTest {
        var clicks = 0
        setToaster()
        runOnIdle { toaster.toastWithAction("Open it", "Open", message = "Copied a link") { clicks++ } }
        onNodeWithText("Copied a link").assertIsDisplayed()
        onNodeWithText("Open it").assertDoesNotExist()
        onNodeWithText("Open").performClick()
        waitUntil { toaster.snackbars.isEmpty() }
        assertEquals(1, clicks)
        onNodeWithText("Copied a link").assertDoesNotExist()
    }

    @Test
    fun `a new toast replaces the one on screen`() = runAniComposeUiTest {
        var clicks = 0
        setToaster()
        runOnIdle { toaster.toastWithAction("first", "Open") { clicks++ } }
        onNodeWithText("first").assertIsDisplayed()
        runOnIdle { toaster.toast("second") }
        waitUntil { toaster.snackbars.size == 1 }
        onNodeWithText("second").assertIsDisplayed()
        onNodeWithText("first").assertDoesNotExist()
        assertEquals(0, clicks)
        assertEquals(listOf("first", "second"), shownTexts)
    }

    @Test
    fun `toasts go to the system while the app is not visible`() = runAniComposeUiTest {
        setToaster()
        visible = false
        runOnIdle {
            toaster.toast("saved")
            toaster.toastWithAction("Open it", "Open", message = "Copied a link") {}
        }
        waitUntil { systemTexts.size == 2 }
        assertEquals(listOf("saved", "Copied a link"), systemTexts)
        assertTrue(toaster.snackbars.isEmpty() && shownTexts.isEmpty())
    }

    @Test
    fun `actions and long messages stay longer`() {
        assertEquals(SnackbarDuration.Short, snackbarDuration("saved", hasAction = false))
        assertEquals(SnackbarDuration.Long, snackbarDuration("saved", hasAction = true))
        assertEquals(SnackbarDuration.Long, snackbarDuration("a".repeat(31), hasAction = false))
    }
}
