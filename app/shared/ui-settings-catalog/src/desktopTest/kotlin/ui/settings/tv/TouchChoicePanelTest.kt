/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.DarkMode
import me.him188.ani.app.data.models.preference.LowRamDevice
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 触屏设置页「主题与色彩」里就地画出选项的几项 ([TouchChoicePanel]): 深色模式的三张预览图、「深色背景」的深色 / 纯黑、调色板的色块.
 * 行从真的清单里建, 点了按清单的写法写回; 标题按文案的 key 取.
 */
class TouchChoicePanelTest {
    private var theme by mutableStateOf(ThemeSettings.Default)

    @BeforeTest
    fun startKoinBeforeTest() {
        startKoin { modules(module { single { LowRamDevice(false) } }) }
    }

    @AfterTest
    fun stopKoinAfterTest() = stopKoin()

    private fun values() = TvSettingsValues(mapOf(TvSettingKeys.theme to theme, TvSettingKeys.touchPage to true))

    private fun panelRows() = buildTvSettingsPage(
        TvSettingsCatalogEntries, values(), TvSettingsNav(SettingsTab.THEME.name), TvTextResolver { it.key },
    ).right.rows.filter { it.panel != null }

    /** 照 [TvSettingsState.onRowClicked] 点选项那一段, 写回 [theme]. */
    private fun select(optionId: String) {
        val (itemId, index) = checkNotNull(TvSettingsRowIds.parseOption(optionId))
        val item = findTvSettingItem(TvSettingsCatalogEntries, itemId) as TvSettingItem.Choice<*>
        for (edit in item.edits(values(), index)) {
            @Suppress("UNCHECKED_CAST")
            theme = (edit as TvSettingsEdit.Update<ThemeSettings>).transform(theme)
        }
    }

    private fun AniComposeUiTest.showPanels(width: Int) {
        setContent {
            ProvideCompositionLocalsForPreview {
                Column(Modifier.width(width.dp)) {
                    for (row in panelRows()) TouchChoicePanel(checkNotNull(row.panel), row, ::select)
                }
            }
        }
    }

    /** 三张预览图里的一张; 「深色」这两个字下面「深色背景」里也有, 预览图排在前面. */
    private fun AniComposeUiTest.preview(mode: String) = onAllNodes(hasText("settings_theme_mode_$mode") and isSelectable())[0]

    /** 「深色背景」那一行的一段: 深色的与预览图同名, 排在它后面. */
    private fun AniComposeUiTest.background(look: String) =
        onAllNodes(hasText("settings_theme_mode_$look") and isSelectable())[if (look == "dark") 1 else 0]

    @Test
    fun `choosing a preview keeps the dark background and the row below changes it`() = runAniComposeUiTest {
        theme = ThemeSettings.Default.copy(darkMode = DarkMode.DARK, useBlackBackground = true)
        showPanels(width = 600)
        preview("dark").assertIsSelected()
        background("black").assertIsSelected()

        preview("light").performClick()
        runOnIdle { assertEquals(DarkMode.LIGHT, theme.darkMode) }
        preview("light").assertIsSelected()
        onNode(hasText("settings_theme_dark_background")).assertDoesNotExist()

        preview("auto").performClick()
        onNode(hasText("settings_theme_dark_background")).assertExists()
        background("dark").assertIsNotSelected()
        background("dark").performClick()
        runOnIdle {
            assertEquals(DarkMode.AUTO, theme.darkMode)
            assertEquals(false, theme.useBlackBackground)
        }
        background("dark").assertIsSelected()

        preview("dark").performClick()
        runOnIdle {
            assertEquals(DarkMode.DARK, theme.darkMode)
            assertEquals(false, theme.useBlackBackground)
        }
    }

    @Test
    fun `all previews fit a narrow phone`() = runAniComposeUiTest {
        showPanels(width = 320)
        val bounds = listOf("light", "dark", "auto").map { preview(it).getUnclippedBoundsInRoot() }
        assertTrue(bounds.zipWithNext().all { (a, b) -> a.right <= b.left }, "一排排开: $bounds")
        assertTrue(bounds.first().left >= 0.dp && bounds.last().right <= 320.dp, "都在屏内: $bounds")
        preview("auto").assertIsDisplayed()
        background("black").assertIsDisplayed()
        assertTrue(background("black").getUnclippedBoundsInRoot().right <= 320.dp)
    }

    @Test
    fun `choosing a color turns off dynamic colors`() = runAniComposeUiTest {
        theme = ThemeSettings.Default.copy(useDynamicTheme = true)
        showPanels(width = 600)
        val colors = onAllNodes(hasContentDescription("tv_settings_palette_color"))
        colors[0].assertIsNotSelected()
        colors[0].performClick()
        colors[0].assertIsSelected()
        runOnIdle { assertEquals(false, theme.useDynamicTheme) }
    }
}
