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
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.data.models.preference.UISettings
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 只对某些平台有意义的设置项按 [TvSettingsCapabilities] 显示, 见 [TvSettingsCatalogEntries]: 每关掉一项能力, 正好少列它管的那几项.
 * 行标题按文案的 key 取.
 */
class TvSettingsCapabilitiesTest {
    private val resolver = TvTextResolver { it.key }

    // 建目录时有几项向 Koin 要东西 (片库支不支持、内存小不小)
    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    private val all = TvSettingsCapabilities(
        torrent = true,
        appExit = true,
        audioOutput = true,
        holdFastForward = true,
        doubleTap = true,
        backgroundBehavior = true,
        retainPlaybackSession = true,
        posterConfirm = true,
        videoEnhancement = TvVideoEnhancementSupport.Safe,
    )

    private fun values(capabilities: TvSettingsCapabilities) = TvSettingsValues(
        mapOf(
            TvSettingKeys.ui to UISettings.Default,
            TvSettingKeys.theme to ThemeSettings.Default,
            TvSettingKeys.player to VideoScaffoldConfig.Default,
            TvSettingKeys.touchPage to true,
            TvSettingKeys.capabilities to capabilities,
        ),
    )

    /** 各分类最外一层列着的行标题, 加上左栏的分类名. */
    private fun listed(capabilities: TvSettingsCapabilities): Set<String> {
        val values = values(capabilities)
        val rail = buildTvSettingsPage(TvSettingsCatalogEntries, values, TvSettingsNav(), resolver).rail.map { it.title }
        val rows = TvSettingsCatalogEntries.filter { it.visible(values) }.flatMap { category ->
            buildTvSettingsPage(TvSettingsCatalogEntries, values, TvSettingsNav(category.id), resolver).right.rows.map { it.title }
        }
        return (rail + rows).toSet()
    }

    private fun assertRemoves(expected: Set<String>, without: TvSettingsCapabilities) {
        val full = listed(all)
        assertTrue(full.containsAll(expected), "都做得到时列着: ${expected - full}")
        assertEquals(expected, full - listed(without))
    }

    @Test
    fun `each capability hides exactly its own items`() {
        assertRemoves(setOf("settings_tab_bt"), all.copy(torrent = false))
        assertRemoves(setOf("settings_theme_tv_exit_behavior"), all.copy(appExit = false))
        assertRemoves(
            setOf("settings_player_audio_passthrough", "settings_player_tunneled_playback"),
            all.copy(audioOutput = false),
        )
        assertRemoves(setOf("settings_player_long_press_fast_forward_speed"), all.copy(holdFastForward = false))
        assertRemoves(setOf("settings_player_tablet_double_tap"), all.copy(doubleTap = false))
        assertRemoves(setOf("settings_player_background_behavior"), all.copy(backgroundBehavior = false))
        assertRemoves(setOf("settings_theme_tv_retain_playback_session"), all.copy(retainPlaybackSession = false))
        assertRemoves(setOf("settings_theme_tv_poster_confirm"), all.copy(posterConfirm = false))
        assertRemoves(setOf("settings_player_video_enhancement_default"), all.copy(videoEnhancement = TvVideoEnhancementSupport.None))
    }

    @Test
    fun `video enhancement asks first only where it can break playback`() {
        fun question(support: TvVideoEnhancementSupport): TvSettingsConfirm? {
            val values = values(all.copy(videoEnhancement = support))
            val item = TvSettingsCatalogEntries.flatMap { it.items }.filterIsInstance<TvSettingItem.Choice<*>>()
                .single { resolver.resolve(it.title) == "settings_player_video_enhancement_default" && it.visible(values) }
            return item.confirmFor(values, index = 0)
        }
        assertNotNull(question(TvVideoEnhancementSupport.Risky))
        assertNull(question(TvVideoEnhancementSupport.Safe))
    }

    @Test
    fun `items wait for the capabilities to load`() {
        val values = TvSettingsValues(mapOf(TvSettingKeys.ui to UISettings.Default))
        assertFalse(TvSettingsCatalogEntries.single { it.id == SettingsTab.BT.name }.visible(values))
    }
}
