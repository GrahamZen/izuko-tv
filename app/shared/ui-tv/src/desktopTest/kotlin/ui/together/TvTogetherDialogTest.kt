/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.together

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.onNodeWithText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.him188.ani.app.data.models.preference.TogetherRecentRoom
import me.him188.ani.app.domain.together.TogetherRoomId
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_together_for_tv
import org.jetbrains.compose.resources.stringResource
import kotlin.test.Test

class TvTogetherDialogTest {
    @Test
    fun `the dialog names the TV whose room it controls`() = runAniComposeUiTest {
        var label = ""
        setContent {
            label = stringResource(Lang.tv_together_for_tv, "Living room")
            TestDialog(tvName = "Living room")
        }
        waitForIdle()
        onNodeWithText(label).assertExists()
    }

    @Test
    fun `the dialog for this device names no device`() = runAniComposeUiTest {
        var prefix = ""
        setContent {
            prefix = stringResource(Lang.tv_together_for_tv, "|").substringBefore('|')
            TestDialog(tvName = null)
        }
        waitForIdle()
        onNodeWithText(prefix, substring = true).assertDoesNotExist()
    }

    @Composable
    private fun TestDialog(tvName: String?) = ProvideCompositionLocalsForPreview {
        CompositionLocalProvider(LocalAniUiBehavior provides AniUiBehavior(focusDrivenNavigation = true)) {
            TvTogetherDialog(FakeControl(tvName), onDismissRequest = {})
        }
    }

    private class FakeControl(override val tvName: String?) : TogetherRoomControl {
        override val initialState: TogetherRoomUiState = TogetherRoomUiState.Outside()
        override val state: Flow<TogetherRoomUiState> = MutableStateFlow(initialState)
        override val recentRooms: StateFlow<List<TogetherRecentRoom>> = MutableStateFlow(emptyList())
        override suspend fun ownNumber(): String? = null
        override suspend fun create(): Result<String> = Result.success("")
        override suspend fun join(room: TogetherRoomId): Result<Boolean> = Result.success(false)
        override suspend fun joinRecent(room: TogetherRecentRoom): Result<Boolean> = Result.success(false)
        override suspend fun changePassword(): Result<Unit> = Result.success(Unit)
        override suspend fun leave() {}
        override suspend fun transferHost(memberId: String) {}
        override suspend fun setFollowing(following: Boolean) {}
    }
}
