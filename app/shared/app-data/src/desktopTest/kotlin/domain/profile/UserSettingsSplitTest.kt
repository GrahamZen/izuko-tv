/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.profile

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import me.him188.ani.app.data.repository.realTimeTest
import me.him188.ani.app.data.repository.user.UserSettingKeys
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 设置整机一份的版本升级上来, 给每个用户复制一份 */
class UserSettingsSplitTest {
    private val dir = createTempDirectory("user-settings-split").toFile()
    private val preferences = File(dir, "preferences.preferences_pb")
    private val subjects = File(dir, "preferredAlliances.preferences_pb")

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun registry(vararg ids: Int): UserProfileRegistry {
        val file = File(dir, UserProfileRegistry.FILE_NAME)
        if (!file.exists()) file.writeText("""{"profiles":[${ids.joinToString { """{"id":$it}""" }}],"currentId":1,"nextId":9}""")
        return UserProfileRegistry.load(file.toKtPath().inSystem)
    }

    private fun split(registry: UserProfileRegistry) = UserSettingsSplit(
        registry, preferences.toKtPath().inSystem, subjects.toKtPath().inSystem, { File(dir, it).toKtPath().inSystem }, dir.toKtPath().inSystem,
    )

    /** 开着存储做 [block], 做完关掉: 应用里拆分在存储打开之前做 */
    private suspend fun <R> withStore(file: File, block: suspend (DataStore<Preferences>) -> R): R {
        val job = Job()
        return try {
            block(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file })
        } finally {
            job.cancelAndJoin()
        }
    }

    private suspend fun write(file: File, vararg entries: Pair<String, String>) = withStore(file) { store ->
        store.edit { for ((key, value) in entries) it[stringPreferencesKey(key)] = value }
    }

    private suspend fun read(file: File): Map<String, String> =
        withStore(file) { store -> store.data.first().asMap().map { (key, value) -> key.name to value.toString() }.toMap() }

    @Test
    fun `every user gets a copy once and later changes stay apart`() = realTimeTest {
        write(preferences, UserSettingKeys.DANMAKU_CONFIG to "style", "uiSettings" to "ui")
        write(subjects, "search_keywords:100" to "names")
        File(dir, "danmakuFilter").writeText("filters")
        File(dir, "subject_sources.json").writeText("table")
        val registry = registry(1, 2, 5)
        assertTrue(split(registry).needed)
        split(registry).apply()

        assertEquals(
            mapOf(UserSettingKeys.DANMAKU_CONFIG to "style", "uiSettings" to "ui", "user2/danmaku_config" to "style", "user5/danmaku_config" to "style"),
            read(preferences),
        )
        assertEquals(setOf("search_keywords:100", "user2/search_keywords:100", "user5/search_keywords:100"), read(subjects).keys)
        for (id in listOf(2, 5)) {
            assertEquals("filters", File(dir, UserProfile(id).scopedFileName("danmakuFilter")).readText())
            assertEquals("table", File(dir, UserProfile(id).scopedFileName("subject_sources.json")).readText())
        }

        // 重启后不再复制
        write(preferences, UserSettingKeys.DANMAKU_CONFIG to "changed")
        assertFalse(split(registry()).needed)
    }

    @Test
    fun `a user who already has their own copy keeps it when the split is repeated`() = realTimeTest {
        write(preferences, UserSettingKeys.DANMAKU_CONFIG to "style", "user2/danmaku_config" to "own")
        split(registry(1, 2, 3)).apply()
        assertEquals("own", read(preferences)["user2/danmaku_config"])
        assertEquals("style", read(preferences)["user3/danmaku_config"])
    }

    @Test
    fun `nothing to split with one user or for users added later`() = realTimeTest {
        val registry = registry(1)
        assertFalse(split(registry).needed)
        registry.add("new", UserProfileKind.LOCAL)
        assertFalse(split(registry).needed)
        assertFalse(split(registry()).needed)
    }
}
