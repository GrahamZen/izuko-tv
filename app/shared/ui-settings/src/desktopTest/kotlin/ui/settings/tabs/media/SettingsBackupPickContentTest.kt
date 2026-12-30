/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.mutablePreferencesOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionsSaveData
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepositoryImpl
import me.him188.ani.app.data.repository.user.PreferencesRepositoryImpl
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.data.repository.user.TokenSave
import me.him188.ani.app.domain.backup.OpenedSettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackupItem
import me.him188.ani.app.domain.backup.SettingsBackupPick
import me.him188.ani.app.domain.backup.SettingsBackupUser
import me.him188.ani.app.domain.backup.SettingsBackupWatching
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderRoots
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.subscription.SyncedSubscriptions
import me.him188.ani.app.domain.tvremote.sync.TvSyncEntry
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.tvremote.sync.TvSyncItemsFiles
import me.him188.ani.app.domain.tvremote.sync.TvSyncLocal
import me.him188.ani.app.domain.tvremote.sync.TvSyncPart
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.resolve
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 导出、导入设置时勾选内容的那一页 */
class SettingsBackupPickContentTest {
    private val dir = SystemPaths.createTempDirectory("settings-backup-ui-test")
    private var pick by mutableStateOf(SettingsBackupPick(emptySet()))
    private var confirmed = 0

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    @Test
    fun `the sign-in warning shows only when the export contains sign-in details`() = test(here = true) {
        row("Playback habits").assertIsOn()
        onNodeWithText(LOGIN_WARNING).assertDoesNotExist()
        // 自己加的数据源里填着密码
        row("Media sources and danmaku servers").performClick()
        waitForIdle()
        onNodeWithText(LOGIN_WARNING).assertExists()
        onNodeWithText("This can’t be undone. Anything you leave unticked stays as it is.").assertDoesNotExist()
        onNodeWithText("Export").performClick()
        runOnIdle { assertEquals(1, confirmed) }
    }

    @Test
    fun `sources are chosen one by one`() = test {
        row("Media sources and danmaku servers").assertIsOn()
        onNodeWithText("Mine").assertDoesNotExist()
        onNodeWithText("Expand").performClick()
        onNodeWithText("3 of 3 selected").assertExists()
        toggle("Mine")
        runOnIdle { assertEquals(setOf(LIST, SERVER), pick.sources) }
        row("Media sources and danmaku servers").assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
        // 收起来以后也看得出只勾了一部分
        onNodeWithText("Collapse").performClick()
        onNodeWithText("2 of 3 selected").assertExists()
        onNodeWithText("Expand").performClick()
        toggle("My server")
        toggle("Public list")
        runOnIdle { assertEquals(false, SettingsBackupItem.MEDIA_SOURCES in pick.items) }
        // 一条都没勾时单勾一条, 这一项就只有那一条
        toggle("Mine")
        runOnIdle {
            assertEquals(setOf(OWN), pick.sources)
            assertEquals(true, SettingsBackupItem.MEDIA_SOURCES in pick.items)
        }
    }

    @Test
    fun `deleting other sources is off until ticked and shows how many go`() = test {
        onNodeWithText("Expand").performScrollTo().performClick()
        row("Delete other sources").performScrollTo().assertIsOff()
        onNodeWithText("Will delete 1 others on this device").assertDoesNotExist()
        toggle("Delete other sources")
        onNodeWithText("Collapse").performScrollTo().performClick()
        onNodeWithText("Will delete 1 others on this device").assertExists()
        runOnIdle { assertEquals(true, pick.deleteOtherSources) }
        // 整项不导入就不删
        row("Media sources and danmaku servers").performClick()
        onNodeWithText("Will delete 1 others on this device").assertDoesNotExist()
        onNodeWithText("Expand").performClick()
        row("Delete other sources").performScrollTo().assertIsNotEnabled()
        runOnIdle { assertEquals(false, pick.deleteOtherSources) }
    }

    @Test
    fun `an import says what is missing and whose history it is`() = test {
        onNodeWithText("Not in this file: Subscriptions, ", substring = true).assertExists()
        onNodeWithText("Belongs to another user, “Someone”").assertExists()
        row("Playback history").assertIsOff()
        row("Bangumi sign-in").performScrollTo().assertIsOff()
        onNodeWithText("Merged with what’s here").assertExists()
        onNodeWithText("Replaces what’s here").assertExists()
    }

    @Test
    fun `nothing can be imported while nothing is ticked`() = test {
        onNodeWithText("Import").assertIsEnabled()
        runOnIdle { pick = SettingsBackupPick(emptySet()) }
        onNodeWithText("Import").assertIsNotEnabled()
        runOnIdle { assertEquals(0, confirmed) }
    }

    private fun AniComposeUiTest.row(title: String): SemanticsNodeInteraction = onNode(isToggleable() and hasText(title))
    private fun AniComposeUiTest.toggle(title: String) {
        row(title).performScrollTo().performClick()
        waitForIdle()
    }

    private fun test(here: Boolean = false, block: AniComposeUiTest.() -> Unit) = runAniComposeUiTest {
        val opened: OpenedSettingsBackup = runBlocking { backup().run { if (here) read() else open(FILE) } }
        pick = SettingsBackupPick(if (here) setOf(SettingsBackupItem.PLAYBACK) else opened.defaultItems)
        setContent {
            ProvideCompositionLocalsForPreview {
                Surface(Modifier.height(900.dp)) {
                    SettingsBackupPickContent(opened, pick, origin = null, busy = false, onPick = { pick = it }, onConfirm = { confirmed++ })
                }
            }
        }
        block()
    }

    private fun backup() = SettingsBackup(
        PreferencesRepositoryImpl(MemoryDataStore(mutablePreferencesOf()), UserProfile(1)),
        DanmakuRegexFilterRepositoryImpl(MemoryDataStore(emptyList())),
        TokenRepository(MemoryDataStore(TokenSave.Initial)),
        TvSyncItems(files("own"), files("device"), createParts = { listOf(OneSource) }, scope = CoroutineScope(Dispatchers.Default)),
        NoWatching,
        MediaSourceSubscriptionRepository(MemoryDataStore(MediaSourceSubscriptionsSaveData.Default.copy(list = emptyList()))),
        currentUser = { SettingsBackupUser(local = false, bangumiId = 2, name = "Me") },
        deviceName = { "This device" },
        localFolders = LocalFolderRoots.None,
        signIn = { true },
    )

    private fun files(name: String) = TvSyncItemsFiles(dir.resolve("$name.json"), dir.resolve("$name-shelf.json"))

    /** 这台设备上有一个填着密码的数据源 */
    private object OneSource : TvSyncPart {
        override val item get() = TvSyncItem.MEDIA_SOURCES
        override val changes: Flow<Unit> get() = emptyFlow()
        override suspend fun read() = mapOf("own:web-dav|here" to TvSyncLocal(JsonObject(mapOf("password" to JsonPrimitive("p")))))
        override suspend fun write(entries: Map<String, TvSyncEntry>) = Unit
        override suspend fun names() = mapOf("own:web-dav|here" to "Here")
    }

    private object NoWatching : SettingsBackupWatching {
        override suspend fun switchAccount(bangumiId: Int) = true
        override suspend fun readHistory() = emptyList<EpisodeHistory>()
        override suspend fun mergeHistory(incoming: List<EpisodeHistory>) = Unit
        override suspend fun readSubscriptions() = SyncedSubscriptions()
        override suspend fun addSubscriptions(incoming: SyncedSubscriptions) = true
    }

    private companion object {
        const val LOGIN_WARNING = "The file contains sign-in details. Don’t share it."
        const val LIST = "sub:https://example.com/list.json"
        const val OWN = "own:web-dav|mine"
        const val SERVER = "server:https://danmaku.example.com"
        const val FILE = """{"format":"izuko-settings-backup","exportedAt":1798000000000,"device":"Old device",
            "user":{"local":false,"bangumiId":1,"name":"Someone"},
            "items":["history","sources","settings","playback","bangumi"],
            "sources":{"$LIST":{"value":{}},"$OWN":{"value":{}},"$SERVER":{"value":{"name":"My server"}}},
            "sourceNames":{"$LIST":"Public list","$OWN":"Mine"},
            "history":[{"episodeId":1,"positionMillis":1000}],
            "bangumi":{"refreshToken":"r"}}"""
    }
}
