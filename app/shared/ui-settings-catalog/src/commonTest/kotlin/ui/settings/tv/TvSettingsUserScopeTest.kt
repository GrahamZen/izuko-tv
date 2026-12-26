/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import me.him188.ani.app.data.models.preference.LowRamDevice
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.models.preference.UISettings
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.navigation.SettingsTab
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 设备上有几个用户时写明每一类设置归谁 (见 [TvSettingsScope]) */
class TvSettingsUserScopeTest {
    private val resolver = TvTextResolver { it.key }

    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    private fun page(tab: SettingsTab, users: Int?, drill: List<String> = emptyList()): TvSettingsContent {
        val values = buildMap<TvSettingKey<*>, Any> {
            put(TvSettingKeys.ui, UISettings.Default)
            put(TvSettingKeys.player, VideoScaffoldConfig.Default)
            put(TvSettingKeys.touchPage, false)
            put(TvSourceSettingKeys.selector, MediaSelectorSettings.Default)
            put(TvSourceSettingKeys.preference, MediaPreference.Empty)
            users?.let { put(TvSettingKeys.userCount, it) }
        }
        return buildTvSettingsPage(TvSettingsCatalogEntries, TvSettingsValues(values), TvSettingsNav(tab.name, drill), resolver)
    }

    private fun TvSettingsContent.notes() = right.rows.filter { it.note }.map { it.title }

    @Test
    fun `a device with one user says nothing about who a setting belongs to`() {
        for (users in listOf(null, 1)) for (tab in listOf(SettingsTab.APPEARANCE, SettingsTab.PLAYER, SettingsTab.MEDIA_SELECTOR)) {
            val page = page(tab, users)
            assertEquals(emptyList(), page.notes())
            assertTrue(page.info.values.none { "tv_settings_scope_shared_item" in it.body })
        }
    }

    @Test
    fun `with several users every page starts with whose settings these are`() {
        assertEquals(listOf("tv_settings_scope_device"), page(SettingsTab.APPEARANCE, 2).notes())
        val player = page(SettingsTab.PLAYER, 2)
        assertEquals(listOf("tv_settings_scope_user"), player.notes())
        assertTrue(player.right.rows.first().note)
        assertFalse(player.right.rows.first().focusable)
        // 焦点照旧落在第一项上
        assertEquals(player.right.rows.first { it.focusable }.id, player.right.focusId)
        assertEquals(emptyList(), page(SettingsTab.ABOUT, 2).notes())
    }

    @Test
    fun `shared items on a page of the user are pointed out`() {
        fun shared(tab: SettingsTab) = page(tab, 2).let { page ->
            page.right.rows.filter { "tv_settings_scope_shared_item" in page.info[it.id]?.body.orEmpty() }.map { it.title }
        }
        assertEquals(listOf("settings_player_audio_time_stretch", "settings_player_disk_cache"), shared(SettingsTab.PLAYER))
        assertTrue("settings_media_search_concurrency" in shared(SettingsTab.MEDIA_SELECTOR))
        assertFalse("settings_media_resolution" in shared(SettingsTab.MEDIA_SELECTOR))
    }
}
