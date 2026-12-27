/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.domain.tvremote.TvLoginOffer
import me.him188.ani.app.domain.tvremote.TvLoginProgress
import me.him188.ani.app.domain.tvremote.TvSyncFailure
import me.him188.ani.app.domain.tvremote.TvSyncStatus
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.login_paired_device_connect
import me.him188.ani.app.ui.lang.login_paired_device_unavailable
import me.him188.ani.app.ui.lang.login_sign_in
import me.him188.ani.app.ui.lang.touch_phone_remote_checking
import me.him188.ani.app.ui.lang.touch_tv_sync_login_failed
import me.him188.ani.app.ui.lang.touch_tv_sync_login_from
import me.him188.ani.app.ui.lang.touch_tv_sync_login_working
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals

/** 「用已登录的设备登录」最上面那张卡 ([TouchPairedLoginCard]) */
class TouchPairedLoginCardUiTest {
    private var option by mutableStateOf<TvSyncLoginOption?>(null)
    private var status by mutableStateOf<TvSyncStatus>(TvSyncStatus.Idle)
    private var device by mutableStateOf<String?>(null)
    private var connected by mutableStateOf(false)
    private var signIns = 0

    private val offer = TvLoginOffer("http://tv/a/", toPeer = false, account = "Alice")

    private fun text(resource: StringResource, vararg args: Any) = runBlocking { getString(resource, *args) }

    @Test
    fun `it says what to do until a signed in device is connected`() = runAniComposeUiTest {
        setContent {
            TouchPairedLoginCard(option, TvSyncOverview(status, connects = device != null, syncOnly = false, device = device), connected) { signIns++ }
        }
        val signIn = hasText(text(Lang.login_sign_in)) and hasClickAction()
        onNodeWithText(text(Lang.login_paired_device_connect)).assertIsDisplayed()
        onNode(signIn).assertDoesNotExist()

        // 配对过, 但没连着
        device = "Living room"
        waitForIdle()
        onNodeWithText(text(Lang.login_paired_device_connect)).assertIsDisplayed()

        connected = true
        status = TvSyncStatus.Running
        waitForIdle()
        onNodeWithText(text(Lang.touch_phone_remote_checking, "Living room")).assertIsDisplayed()

        // 对方也没登录 (或没开着、版本太旧)
        status = TvSyncStatus.Failed(TvSyncFailure.SIGNED_OUT)
        waitForIdle()
        onNodeWithText(text(Lang.login_paired_device_unavailable, "Living room")).assertIsDisplayed()
        onNode(signIn).assertDoesNotExist()

        status = TvSyncStatus.Failed(TvSyncFailure.CAN_SIGN_IN)
        option = TvSyncLoginOption(listOf(offer), listOf("Living room"))
        waitForIdle()
        onNodeWithText(text(Lang.touch_tv_sync_login_from, "Living room", "Alice")).assertIsDisplayed()
        onNode(signIn).assertIsEnabled().performClick()
        runOnIdle { assertEquals(1, signIns) }
    }

    @Test
    fun `the button waits while signing in and a failure can be retried`() = runAniComposeUiTest {
        device = "Living room"
        connected = true
        option = TvSyncLoginOption(listOf(offer), listOf("Living room"), TvLoginProgress.WORKING)
        setContent {
            TouchPairedLoginCard(option, TvSyncOverview(status, connects = true, syncOnly = false, device = device), connected) { signIns++ }
        }
        onNode(hasText(text(Lang.touch_tv_sync_login_working)) and hasClickAction()).assertIsNotEnabled()
        option = option?.copy(progress = TvLoginProgress.FAILED)
        waitForIdle()
        onNodeWithText(text(Lang.touch_tv_sync_login_failed)).assertIsDisplayed()
        onNode(hasText(text(Lang.login_sign_in)) and hasClickAction()).assertIsEnabled()
    }
}
