/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.user

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.SubjectSearchKeywords
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.persistent.UserPreferencesStore
import me.him188.ani.app.data.persistent.database.dao.createMemoryPreferredWebMediaSourceDao
import me.him188.ani.app.data.persistent.removeAllOf
import me.him188.ani.app.data.repository.media.EpisodePreferencesRepositoryImpl
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.videoplayer.audio.AudioPassthroughMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** 设置在一个文件里按用户分开 (见 docs/contributing/code/user-profiles.md) */
class UserSettingsTest {
    private val store = MemoryDataStore<Preferences>(mutablePreferencesOf())
    private val first = PreferencesRepositoryImpl(store, UserProfile(1))
    private val second = PreferencesRepositoryImpl(store, UserProfile(2))

    @Test
    fun `each user changes only their own playback habits and preferences`() = runTest {
        first.defaultMediaPreference.update { copy(alliance = "A") }
        first.danmakuEnabled.set(false)
        val autoPlayNext = first.videoScaffoldConfig.flow.first().autoPlayNext
        second.defaultMediaPreference.update { copy(alliance = "B") }
        second.danmakuEnabled.set(true)
        second.videoScaffoldConfig.update { copy(autoPlayNext = !autoPlayNext) }
        assertEquals("A" to "B", first.defaultMediaPreference.flow.first().alliance to second.defaultMediaPreference.flow.first().alliance)
        assertEquals(false to true, first.danmakuEnabled.flow.first() to second.danmakuEnabled.flow.first())
        assertEquals(autoPlayNext, first.videoScaffoldConfig.flow.first().autoPlayNext)
        assertNotEquals(autoPlayNext, second.videoScaffoldConfig.flow.first().autoPlayNext)
    }

    @Test
    fun `player fields that belong to the device are the same for everyone`() = runTest {
        second.videoScaffoldConfig.update { copy(audioPassthrough = AudioPassthroughMode.entries.last(), displayModeId = 7) }
        val onSecond = second.videoScaffoldConfig.flow.first()
        val onFirst = first.videoScaffoldConfig.flow.first()
        assertEquals(onSecond.audioPassthrough to 7, onFirst.audioPassthrough to onFirst.displayModeId)
        first.mediaSelectorSettings.update { copy(searchConcurrency = searchConcurrency + 1) }
        assertEquals(first.mediaSelectorSettings.flow.first().searchConcurrency, second.mediaSelectorSettings.flow.first().searchConcurrency)
        first.videoScaffoldConfig.update { copy(displayModeId = 9) }
        assertEquals(9, second.videoScaffoldConfig.flow.first().displayModeId)
    }

    @Test
    fun `everything else is one copy for the device`() = runTest {
        second.uiSettings.update { copy() }
        second.mediaCacheSettings.set(second.mediaCacheSettings.flow.first())
        second.danmakuEnabled.set(true)
        second.defaultMediaPreference.update { copy(alliance = "B") }
        val own = store.data.first().asMap().keys.map { it.name }.filter { UserProfile.isPrefixedKey(it) }
        assertEquals(setOf("user2/danmaku_enabled", "user2/defaultMediaPreference"), own.toSet())
    }

    @Test
    fun `the store of one user hides and keeps the keys of the others`() = runTest {
        val key = stringPreferencesKey("100")
        store.edit {
            it[key] = "one"
            it[stringPreferencesKey("user22/100")] = "twenty two"
        }
        val own = UserPreferencesStore.of(store, UserProfile(2))
        assertEquals(emptyMap(), own.data.first().asMap())
        own.edit { it[key] = "two" }
        assertEquals("two", own.data.first()[key])
        own.edit { it.clear() }
        assertEquals(setOf("100", "user22/100"), store.data.first().asMap().keys.map { it.name }.toSet())
        own.edit { it[key] = "two" }
        store.edit { it.removeAllOf(UserProfile(2).keyPrefix) }
        assertEquals(listOf("one", "twenty two"), store.data.first().asMap().values.map { it.toString() }.sorted())
    }

    @Test
    fun `background search uses the names edited by every user`() = runTest {
        fun of(id: Int) = EpisodePreferencesRepositoryImpl(
            UserPreferencesStore.of(store, UserProfile(id)),
            createMemoryPreferredWebMediaSourceDao(),
            defaultMediaPreference = flowOf(MediaPreference.Empty),
            allUsers = store,
        )
        of(1).setSearchKeywords(100, SubjectSearchKeywords(listOf("one", "both")))
        of(2).setSearchKeywords(100, SubjectSearchKeywords(listOf("both", "two")))
        of(2).setSearchKeywords(200, SubjectSearchKeywords(listOf("other")))
        assertEquals(listOf("one", "both"), of(1).searchKeywordsFlow(100).first()?.names)
        assertEquals(listOf("both", "two"), of(2).searchKeywordsFlow(100).first()?.names)
        for (id in 1..3) assertEquals(listOf("one", "both", "two"), of(id).searchKeywordsOfAllUsers(100)?.names)
        assertNull(of(1).searchKeywordsOfAllUsers(300))
    }
}
