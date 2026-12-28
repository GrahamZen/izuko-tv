/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import me.him188.ani.app.domain.tvremote.TvLoginOffer
import me.him188.ani.app.domain.tvremote.TvLoginProgress
import me.him188.ani.app.domain.tvremote.TvSyncFailure
import me.him188.ani.app.domain.tvremote.TvSyncItemsState
import me.him188.ani.app.domain.tvremote.TvSyncStatus
import me.him188.ani.app.domain.tvremote.sync.TvSyncConflict
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncSide
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_not_open
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_not_synced
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_tv_signed_out
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_unreachable
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_outdated
import me.him188.ani.app.ui.lang.touch_tv_sync_all_here
import me.him188.ani.app.ui.lang.touch_tv_sync_conflicts
import me.him188.ani.app.ui.lang.touch_tv_sync_danmaku
import me.him188.ani.app.ui.lang.touch_tv_sync_declined
import me.him188.ani.app.ui.lang.touch_tv_sync_drives
import me.him188.ani.app.ui.lang.touch_tv_sync_here_value
import me.him188.ani.app.ui.lang.touch_tv_sync_history
import me.him188.ani.app.ui.lang.touch_tv_sync_login
import me.him188.ani.app.ui.lang.touch_tv_sync_login_failed
import me.him188.ani.app.ui.lang.touch_tv_sync_login_from
import me.him188.ani.app.ui.lang.touch_tv_sync_login_to
import me.him188.ani.app.ui.lang.touch_tv_sync_login_working
import me.him188.ani.app.ui.lang.touch_tv_sync_other_owner
import me.him188.ani.app.ui.lang.touch_tv_sync_save
import me.him188.ani.app.ui.lang.touch_tv_sync_subscriptions_download
import me.him188.ani.app.ui.lang.touch_tv_sync_tv_value
import me.him188.ani.app.ui.lang.touch_tv_sync_unsaved
import me.him188.ani.app.ui.lang.tv_settings_off
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals

/** 「与其他设备同步」那一页 ([TouchTvSyncContent]): 勾选、保存, 与它的下一页 ([TouchTvSyncConflictsContent]): 两边不一样的选用哪边的 */
class TouchTvSyncPageUiTest {
    private var chosen by mutableStateOf(TvSyncItem.defaults)
    private var status by mutableStateOf<TvSyncStatus>(TvSyncStatus.Idle)
    private var state by mutableStateOf(TvSyncItemsState())
    private var savedItems by mutableStateOf<Set<TvSyncItem>?>(null)
    private var devices by mutableStateOf(emptyList<TvSyncDevice>())
    private var declinedBy by mutableStateOf(emptyMap<TvSyncItem, List<String>>())
    private var downloadsHere by mutableStateOf(false)
    private var login by mutableStateOf<TvSyncLoginOption?>(null)
    private var loginTicked by mutableStateOf(false)
    private var saved = 0
    private var opened = 0
    private var resolved: Map<TvSyncConflict, TvSyncSide>? = null

    private val alliance = conflict("alliance", """{"alliancePatterns":["A"]}""", """{"alliancePatterns":["B"]}""")
    private val subtitle = conflict("withoutSubtitle", """{"showWithoutSubtitle":true}""", """{"showWithoutSubtitle":false}""")

    private fun conflict(key: String, phone: String, tv: String) =
        TvSyncConflict(TvSyncItem.MEDIA_PREFERENCE, key, Json.parseToJsonElement(phone), Json.parseToJsonElement(tv))

    private fun text(resource: StringResource, vararg args: Any) = runBlocking { getString(resource, *args) }

    @Test
    fun `ticking a row only stages it and the button stays in view`() = runAniComposeUiTest {
        setContent { Page() }
        val drives = onNode(hasText(text(Lang.touch_tv_sync_drives)) and isToggleable())
        drives.assertIsOff()
        onNode(hasText(text(Lang.touch_tv_sync_danmaku)) and isToggleable()).assertIsOn()
        drives.performScrollTo().performClick()
        drives.assertIsOn()
        runOnIdle { assertEquals(0, saved) }
        onNodeWithText(text(Lang.touch_tv_sync_unsaved)).assertIsDisplayed()
        val save = onNode(hasText(text(Lang.touch_tv_sync_save)) and hasClickAction())
        save.assertIsDisplayed().assertIsEnabled().performClick()
        runOnIdle { assertEquals(1, saved) }
        savedItems = chosen
        waitForIdle()
        onNodeWithText(text(Lang.touch_tv_sync_unsaved)).assertDoesNotExist()
        status = TvSyncStatus.Running
        waitForIdle()
        save.assertIsNotEnabled()
    }

    @Test
    fun `differences open their own page`() = runAniComposeUiTest {
        state = TvSyncItemsState(conflicts = listOf(alliance, subtitle))
        setContent { Page() }
        onNode(hasText(text(Lang.touch_tv_sync_conflicts, 2, "Living room")) and hasClickAction()).assertIsDisplayed().performClick()
        runOnIdle { assertEquals(1, opened) }
        state = TvSyncItemsState()
        waitForIdle()
        onNodeWithText(text(Lang.touch_tv_sync_conflicts, 2, "Living room")).assertDoesNotExist()
    }

    @Test
    fun `every paired TV shows its own state`() = runAniComposeUiTest {
        devices = listOf(TvSyncDevice("Living room", TvSyncStatus.Running), TvSyncDevice("Bedroom", TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE)))
        setContent { Page() }
        onNodeWithText("Living room").performScrollTo().assertIsDisplayed()
        onNodeWithText("Bedroom").performScrollTo().assertIsDisplayed()
        onNodeWithText(text(Lang.touch_phone_tv_sync_unreachable)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `an outdated device says so on its own row`() = runAniComposeUiTest {
        devices = listOf(TvSyncDevice("Bedroom", TvSyncStatus.Done(0)), TvSyncDevice("Study", TvSyncStatus.Failed(TvSyncFailure.OUTDATED)))
        setContent { Page() }
        onAllNodesWithText(text(Lang.touch_phone_tv_sync_outdated)).assertCountEquals(1)
    }

    @Test
    fun `an iPhone or iPad that is not open is not an error`() = runAniComposeUiTest {
        devices = listOf(TvSyncDevice("iPad", TvSyncStatus.Failed(TvSyncFailure.UNREACHABLE), syncOnly = true))
        setContent { Page() }
        onNodeWithText(text(Lang.touch_phone_tv_sync_not_open)).performScrollTo().assertIsDisplayed()
        onNodeWithText(text(Lang.touch_phone_tv_sync_unreachable)).assertDoesNotExist()
    }

    @Test
    fun `signing the other device in is one more row that is not ticked at first`() = runAniComposeUiTest {
        devices = listOf(TvSyncDevice("Bedroom", TvSyncStatus.Failed(TvSyncFailure.CAN_SIGN_IN)))
        login = TvSyncLoginOption(listOf(TvLoginOffer("a", toPeer = true, "Tester")), listOf("Bedroom"))
        savedItems = chosen
        setContent { Page() }
        onNodeWithText(text(Lang.touch_phone_tv_sync_not_synced)).assertExists()
        onNodeWithText(text(Lang.touch_phone_tv_sync_tv_signed_out)).assertDoesNotExist()
        val row = onNode(hasText(text(Lang.touch_tv_sync_login)) and isToggleable())
        row.performScrollTo().assertIsOff()
        onNodeWithText(text(Lang.touch_tv_sync_login_to, "Bedroom", "Tester"), substring = true).assertExists()
        onNodeWithText(text(Lang.touch_tv_sync_unsaved)).assertDoesNotExist()
        row.performClick()
        row.assertIsOn()
        onNodeWithText(text(Lang.touch_tv_sync_unsaved)).assertIsDisplayed()
        // 登上以后这一行没有了
        login = null
        waitForIdle()
        onNode(hasText(text(Lang.touch_tv_sync_login)) and isToggleable()).assertDoesNotExist()
    }

    @Test
    fun `signing in with the other account shows progress and says when it failed`() = runAniComposeUiTest {
        val option = TvSyncLoginOption(listOf(TvLoginOffer("a", toPeer = false, "Tester")), listOf("Bedroom"))
        login = option.copy(progress = TvLoginProgress.WORKING)
        loginTicked = true
        setContent { Page() }
        onNodeWithText(text(Lang.touch_tv_sync_login_from, "Bedroom", "Tester"), substring = true).assertExists()
        onNodeWithText(text(Lang.touch_tv_sync_login_working), substring = true).assertExists()
        val save = onNode(hasText(text(Lang.touch_tv_sync_save)) and hasClickAction())
        save.assertIsNotEnabled()
        login = option.copy(progress = TvLoginProgress.FAILED)
        waitForIdle()
        onNodeWithText(text(Lang.touch_tv_sync_login_failed), substring = true).assertExists()
        save.assertIsEnabled()
    }

    @Test
    fun `a device that has not ticked an item is named and downloading here is said`() = runAniComposeUiTest {
        val declined = text(Lang.touch_tv_sync_declined, "iPad")
        declinedBy = mapOf(TvSyncItem.SUBSCRIPTIONS to listOf("iPad"))
        setContent { Page() }
        onNodeWithText(declined, substring = true).assertExists()
        onNodeWithText(text(Lang.touch_tv_sync_subscriptions_download), substring = true).assertDoesNotExist()
        downloadsHere = true
        chosen = chosen - TvSyncItem.SUBSCRIPTIONS
        waitForIdle()
        // 没勾选时也写着: 勾之前就要知道
        onNodeWithText(text(Lang.touch_tv_sync_subscriptions_download), substring = true).assertExists()
        onNodeWithText(declined, substring = true).assertDoesNotExist()
    }

    @Test
    fun `an item following another user is explained while the rest sync`() = runAniComposeUiTest {
        savedItems = chosen
        state = TvSyncItemsState(others = setOf(TvSyncItem.MEDIA_SOURCES))
        setContent { Page() }
        onAllNodesWithText(text(Lang.touch_tv_sync_other_owner), substring = true).assertCountEquals(1)
    }

    @Test
    fun `each difference is chosen on its own and the rest stay open`() = runAniComposeUiTest {
        setContent { Conflicts(listOf(alliance, subtitle)) }
        val save = onNode(hasText(text(Lang.touch_tv_sync_save)) and hasClickAction())
        save.assertIsNotEnabled()
        val tvAlliance = onNodeWithText(text(Lang.touch_tv_sync_tv_value, "B"))
        tvAlliance.assertIsNotSelected().performClick()
        tvAlliance.assertIsSelected()
        onNodeWithText(text(Lang.touch_tv_sync_here_value, "A")).assertIsNotSelected()
        // 存的是「显示」, 名字是「隐藏」: 开关反过来写
        onNodeWithText(text(Lang.touch_tv_sync_here_value, text(Lang.tv_settings_off))).assertIsNotSelected()
        save.assertIsEnabled().performClick()
        runOnIdle { assertEquals(mapOf(alliance to TvSyncSide.TV), resolved) }
    }

    @Test
    fun `one side can be chosen for all`() = runAniComposeUiTest {
        setContent { Conflicts(listOf(alliance, subtitle)) }
        onNodeWithText(text(Lang.touch_tv_sync_all_here)).performClick()
        onNode(hasText(text(Lang.touch_tv_sync_save)) and hasClickAction()).performClick()
        runOnIdle { assertEquals(mapOf(alliance to TvSyncSide.PHONE, subtitle to TvSyncSide.PHONE), resolved) }
    }

    @Composable
    private fun Conflicts(conflicts: List<TvSyncConflict>) {
        Box(Modifier.size(342.dp, 700.dp)) { TouchTvSyncConflictsContent(conflicts, bottomPadding = 16.dp) { resolved = it } }
    }

    @Composable
    private fun Page() {
        Box(Modifier.size(342.dp, 600.dp)) {
            TouchTvSyncContent(
                chosen = chosen,
                saved = savedItems,
                status = status,
                state = state,
                devices = devices,
                declinedBy = declinedBy,
                conflictsWith = "Living room",
                downloadsHere = downloadsHere,
                login = login,
                loginTicked = loginTicked,
                bottomPadding = 16.dp,
                onToggleLogin = { loginTicked = !loginTicked },
                onToggle = { chosen = if (it in chosen) chosen - it else chosen + it },
                onConflicts = { opened++ },
                onSave = { saved++ },
            )
        }
    }
}
