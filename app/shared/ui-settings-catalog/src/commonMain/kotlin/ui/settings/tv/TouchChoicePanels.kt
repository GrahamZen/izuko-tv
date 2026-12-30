/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.models.preference.DarkMode
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.theme.appColorScheme
import me.him188.ani.app.ui.foundation.theme.rememberTouchSurfacePalette
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_theme_dark_background
import me.him188.ani.app.ui.lang.settings_theme_mode_auto
import me.him188.ani.app.ui.lang.settings_theme_mode_black
import me.him188.ani.app.ui.lang.settings_theme_mode_dark
import me.him188.ani.app.ui.lang.settings_theme_mode_light
import me.him188.ani.app.ui.lang.tv_settings_dark_mode
import me.him188.ani.app.ui.settings.tabs.theme.ColorButton
import me.him188.ani.app.ui.settings.tabs.theme.DiagonalMixedThemePreviewPanel
import me.him188.ani.app.ui.settings.tabs.theme.ThemePreviewPanel

/**
 * 单选在触屏页上直接画出全部选项 (点一下就选上), 不进下一层. 电视页不看这个, 照常进一层列出来.
 */
enum class TvChoicePanel {
    /** 深色模式: 每一档一张配色预览图 (选项照 [TOUCH_DARK_MODES] 的先后). */
    ThemePreviews,

    /** 标题右边一排分段按钮 (两三个短选项). */
    Segments,

    /** 组标题下面一片色块 (选项带 [TvSettingsRow.swatch]). */
    Swatches,
}

/** 触屏上深色模式的三档, 预览图照这个先后画. */
private val TOUCH_DARK_MODES = listOf(DarkMode.LIGHT, DarkMode.DARK, DarkMode.AUTO)

/**
 * 触屏版设置页的深色模式: 三张预览图; 会用到深色时 (「深色」与「自动」) 下面多一行「深色背景」, 选深色还是纯黑, 两种模式共用这一个选择.
 * 电视版是一项四档, 在清单里 (TvSettingsEntries 的 themeItems).
 */
internal fun TvSettingsItemsBuilder.touchDarkModeItems() {
    val theme = TvSettingKeys.theme
    val keys = listOf(theme, TvSettingKeys.touchPage)
    choiceOf(
        keys, Lang.tv_settings_dark_mode,
        options = { TOUCH_DARK_MODES },
        label = { mode ->
            tvText(
                when (mode) {
                    DarkMode.LIGHT -> Lang.settings_theme_mode_light
                    DarkMode.DARK -> Lang.settings_theme_mode_dark
                    DarkMode.AUTO -> Lang.settings_theme_mode_auto
                },
            )
        },
        read = { it[theme]?.darkMode },
        write = { mode -> listOf(TvSettingsEdit.Update(theme) { it.copy(darkMode = mode) }) },
        visible = { it[TvSettingKeys.touchPage] == true },
        panel = TvChoicePanel.ThemePreviews,
    )
    choiceOf(
        keys, Lang.settings_theme_dark_background,
        options = { listOf(false, true) },
        label = { black -> tvText(if (black) Lang.settings_theme_mode_black else Lang.settings_theme_mode_dark) },
        read = { it[theme]?.useBlackBackground },
        write = { black -> listOf(TvSettingsEdit.Update(theme) { it.copy(useBlackBackground = black) }) },
        visible = { it[TvSettingKeys.touchPage] == true && it[theme]?.darkMode != DarkMode.LIGHT },
        panel = TvChoicePanel.Segments,
    )
}

/** 就地画出 [row] 的全部选项 ([TvSettingsRow.options], 样子见 [TvChoicePanel]). [onSelect] 给选中的选项行的 id. */
@Composable
internal fun TouchChoicePanel(panel: TvChoicePanel, row: TvSettingsRow, onSelect: (optionId: String) -> Unit, modifier: Modifier = Modifier) {
    when (panel) {
        TvChoicePanel.ThemePreviews -> TouchThemePreviews(row, onSelect, modifier)
        TvChoicePanel.Segments -> TouchSegments(row, onSelect, modifier)
        TvChoicePanel.Swatches -> TouchSwatches(row, onSelect, modifier)
    }
}

/** 一排预览图, 窄屏上一起缩窄, 每一档总是都看得到. */
@Composable
private fun TouchThemePreviews(row: TvSettingsRow, onSelect: (String) -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
    ) {
        row.options.zip(TOUCH_DARK_MODES).forEach { (option, mode) ->
            TouchThemePreviewItem(option, mode, onClick = { onSelect(option.id) })
        }
    }
}

@Composable
private fun RowScope.TouchThemePreviewItem(option: TvSettingsRow, mode: DarkMode, onClick: () -> Unit) {
    Column(
        Modifier
            .weight(1f, fill = false)
            .widthIn(max = PREVIEW_MAX_WIDTH)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = option.checked, role = Role.RadioButton, onClick = onClick),
    ) {
        val panelModifier = Modifier.fillMaxWidth().height(PREVIEW_HEIGHT)
        val black = LocalThemeSettings.current.useBlackBackground
        when (mode) {
            DarkMode.LIGHT -> ThemePreviewPanel(touchPreviewScheme(dark = false), panelModifier)
            DarkMode.DARK -> ThemePreviewPanel(touchPreviewScheme(dark = true, black = black), panelModifier)
            DarkMode.AUTO -> DiagonalMixedThemePreviewPanel(
                leftTopColorScheme = touchPreviewScheme(dark = false),
                rightBottomColorScheme = touchPreviewScheme(dark = true, black = black),
                modifier = panelModifier,
            )
        }
        Row(
            Modifier.padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = option.checked, onClick = null)
            Text(
                option.title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 预览图的配色: 应用主题那一套, 页面底与小块换成选了它之后触屏上实际用的那几档 ([rememberTouchSurfacePalette]), 边框用按下那一档 (在页面上看得出边). */
@Composable
private fun touchPreviewScheme(dark: Boolean, black: Boolean = false): ColorScheme {
    val base = appColorScheme(useBlackBackground = black, isDark = dark)
    // 浅色那一份与纯不纯黑无关
    val palette = if (dark) rememberTouchSurfacePalette(blackBackground = black, dark = base) else AniSurfacePalette.Touch
    val tones = palette.tones(dark)
    return base.copy(
        background = tones.page ?: base.surfaceContainerLowest,
        surfaceContainer = tones.raised,
        surfaceVariant = tones.pressed,
    )
}

@Composable
private fun TouchSegments(row: TvSettingsRow, onSelect: (String) -> Unit, modifier: Modifier) {
    ListItem(
        headlineContent = { Text(row.title) },
        modifier = modifier,
        trailingContent = {
            SingleChoiceSegmentedButtonRow {
                row.options.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = option.checked,
                        onClick = { onSelect(option.id) },
                        shape = SegmentedButtonDefaults.itemShape(index, row.options.size),
                        icon = {},
                    ) { Text(option.title, maxLines = 1) }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** 一个都没选中 (正在用动态取色, 见 [ThemeSettings.useDynamicTheme]) 时整片变淡; 点一个就换成它. */
@Composable
private fun TouchSwatches(row: TvSettingsRow, onSelect: (String) -> Unit, modifier: Modifier) {
    Column(modifier) {
        TouchSettingsHeaderText(row.title)
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).selectableGroup().alpha(if (row.options.any { it.checked }) 1f else 0.5f),
            horizontalArrangement = Arrangement.Center,
        ) {
            for (option in row.options) {
                ColorButton(
                    onClick = { onSelect(option.id) },
                    baseColor = Color(option.swatch ?: continue),
                    selected = option.checked,
                    modifier = Modifier.padding(4.dp).semantics { contentDescription = option.title },
                    // 平板右栏的底是 surfaceContainerLow, 触屏上与默认的 surfaceContainer 同色, 深一档才看得出方块
                    cardColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            }
        }
    }
}

/** 预览图的最大宽 (窄屏上几张平分) 与高. */
private val PREVIEW_MAX_WIDTH = 96.dp
private val PREVIEW_HEIGHT = 146.dp
