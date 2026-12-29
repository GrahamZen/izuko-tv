/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.backup.OpenedSettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackupItem
import me.him188.ani.app.domain.backup.SettingsBackupPick
import me.him188.ani.app.domain.backup.SettingsBackupSource
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_backup_collapse
import me.him188.ani.app.ui.lang.settings_backup_expand
import me.him188.ani.app.ui.lang.settings_backup_export
import me.him188.ani.app.ui.lang.settings_backup_export_warning
import me.him188.ani.app.ui.lang.settings_backup_import
import me.him188.ani.app.ui.lang.settings_backup_import_warning
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.settings_backup_missing
import me.him188.ani.app.ui.lang.settings_backup_missing_folders
import me.him188.ani.app.ui.lang.settings_backup_sources_chosen
import me.him188.ani.app.ui.lang.settings_backup_sources_delete_others
import me.him188.ani.app.ui.lang.settings_backup_sources_deletes
import me.him188.ani.app.ui.lang.settings_backup_sources_others
import org.jetbrains.compose.resources.stringResource

/**
 * 导出或导入设置时勾选内容的那一页: 列 [opened] 里有的各项, 「数据源和弹幕服务器」能展开逐条勾。导入时照会发生什么分组 (合并 / 替换 / 登录信息)。
 *
 * @param origin 导入时写在最上面的来处; 导出时没有
 * @param busy 正在导出或导入, 都按不了
 */
@Composable
internal fun SettingsBackupPickContent(
    opened: OpenedSettingsBackup,
    pick: SettingsBackupPick,
    origin: String?,
    busy: Boolean,
    onPick: (SettingsBackupPick) -> Unit,
    onConfirm: () -> Unit,
) {
    val exporting = opened.origin == OpenedSettingsBackup.Origin.HERE
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            origin?.let { SmallText(it) }
            for (section in opened.sections()) {
                section.title?.let {
                    Text(
                        it.text(),
                        Modifier.padding(horizontal = 4.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) {
                    Column {
                        section.items.forEachIndexed { index, item ->
                            if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            if (item == SettingsBackupItem.MEDIA_SOURCES) SourcesRow(opened, pick, !busy, onPick) else ItemRow(opened, item, pick, !busy, onPick)
                        }
                    }
                }
            }
            if (opened.missingFolders.isNotEmpty()) {
                val folders = opened.missingFolders.map { sourceName(it) }.joinToString(stringResource(Lang.list_separator))
                SmallText(stringResource(Lang.settings_backup_missing_folders, folders))
            }
            val missing = opened.missingItems.map { it.title.text() }
            if (missing.isNotEmpty()) SmallText(stringResource(Lang.settings_backup_missing, missing.joinToString(stringResource(Lang.list_separator))))
        }
        Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!exporting) SmallText(stringResource(Lang.settings_backup_import_warning), MaterialTheme.colorScheme.error)
            else if (opened.hasLogin(pick)) SmallText(stringResource(Lang.settings_backup_export_warning), MaterialTheme.colorScheme.error)
            Button(onConfirm, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy && pick.items.any { it in opened.items }) {
                Text(stringResource(if (exporting) Lang.settings_backup_export else Lang.settings_backup_import))
            }
        }
    }
}

@Composable
private fun SmallText(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = color)
}

@Composable
private fun ItemRow(
    opened: OpenedSettingsBackup,
    item: SettingsBackupItem,
    pick: SettingsBackupPick,
    enabled: Boolean,
    onPick: (SettingsBackupPick) -> Unit,
) {
    val checked = item in pick.items
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, enabled, Role.Checkbox) { onPick(pick.copy(items = if (it) pick.items + item else pick.items - item)) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        ItemText(
            item.title.text(),
            opened.noteOf(item).text(),
            warning = opened.warningOf(item)?.text(),
        )
    }
}

@Composable
private fun ItemText(title: String, note: String?, modifier: Modifier = Modifier, warning: String? = null, titleColor: Color = Color.Unspecified) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        warning?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}

/** 「数据源和弹幕服务器」: 勾选框管全部 (只勾了一部分时是半勾), 右边展开逐条勾 */
@Composable
private fun SourcesRow(opened: OpenedSettingsBackup, pick: SettingsBackupPick, enabled: Boolean, onPick: (SettingsBackupPick) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val all = opened.sources.mapTo(LinkedHashSet()) { it.id }
    val chosen = if (SettingsBackupItem.MEDIA_SOURCES in pick.items) pick.sources ?: all else emptySet()
    fun choose(ids: Set<String>) = onPick(
        if (ids.isEmpty()) {
            pick.copy(items = pick.items - SettingsBackupItem.MEDIA_SOURCES, sources = null, deleteOtherSources = false)
        } else {
            pick.copy(items = pick.items + SettingsBackupItem.MEDIA_SOURCES, sources = ids.takeIf { it != all })
        },
    )

    val state = when (chosen.size) {
        0 -> ToggleableState.Off
        all.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .triStateToggleable(state, enabled, Role.Checkbox) { choose(if (chosen.size == all.size) emptySet() else all) }
                .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TriStateCheckbox(state, onClick = null, enabled = enabled)
            ItemText(
                SettingsBackupItem.MEDIA_SOURCES.title.text(),
                if (expanded || state == ToggleableState.Indeterminate) {
                    stringResource(Lang.settings_backup_sources_chosen, chosen.size, all.size)
                } else {
                    opened.noteOf(SettingsBackupItem.MEDIA_SOURCES).text()
                },
                warning = if (pick.deleteOtherSources) stringResource(Lang.settings_backup_sources_deletes, opened.othersHere.size) else null,
            )
        }
        val label = stringResource(if (expanded) Lang.settings_backup_collapse else Lang.settings_backup_expand)
        Row(
            Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { expanded = !expanded }.padding(start = 12.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
    if (!expanded) return
    Column(Modifier.padding(bottom = 8.dp)) {
        for ((title, sources) in opened.sourceSections()) {
            SourceSectionTitle(title.text())
            for (source in sources) {
                SourceRow(sourceName(source), source.note?.text(), source.id in chosen, enabled) { on ->
                    choose(if (on) chosen + source.id else chosen - source.id)
                }
            }
        }
        if (opened.othersHere.isNotEmpty()) {
            SourceSectionTitle(stringResource(Lang.settings_backup_sources_others))
            val separator = stringResource(Lang.list_separator)
            SourceRow(
                stringResource(Lang.settings_backup_sources_delete_others),
                opened.othersHere.map { sourceName(it) }.joinToString(separator),
                pick.deleteOtherSources,
                enabled && chosen.isNotEmpty(),
                titleColor = MaterialTheme.colorScheme.error,
            ) { onPick(pick.copy(deleteOtherSources = it)) }
        }
    }
}

@Composable
private fun SourceSectionTitle(text: String) {
    Text(
        text,
        Modifier.padding(start = SOURCE_INDENT, end = 16.dp, top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun SourceRow(name: String, note: String?, checked: Boolean, enabled: Boolean, titleColor: Color = Color.Unspecified, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox, onValueChange = onChange).heightIn(min = 40.dp).padding(start = SOURCE_INDENT, end = 16.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Column {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = titleColor)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun sourceName(source: SettingsBackupSource): String = source.fixedTitle?.text() ?: source.name

private val SOURCE_INDENT = 50.dp
