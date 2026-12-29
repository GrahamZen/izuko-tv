/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_storage_backup_op_export_file
import me.him188.ani.app.ui.lang.settings_storage_backup_op_export_file_description
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file_description
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file_invalid
import me.him188.ani.app.ui.settings.framework.components.SettingsScope
import me.him188.ani.app.ui.settings.framework.components.TextItem
import org.jetbrains.compose.resources.stringResource

/** 「设置备份」: 导出到文件、从文件导入、扫码从其他设备导入; 后两样都先列出内容勾选 ([SettingsBackupImportDialog]) */
@Composable
internal fun SettingsScope.SettingsBackupItems() {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var exporting by remember { mutableStateOf(false) }
    var incoming by remember { mutableStateOf<SettingsBackupToImport?>(null) }

    TextItem(
        onClick = { exporting = true },
        title = { Text(stringResource(Lang.settings_storage_backup_op_export_file)) },
        description = { Text(stringResource(Lang.settings_storage_backup_op_export_file_description)) },
    )
    TextItem(
        onClick = {
            scope.launch {
                try {
                    incoming = pickSettingsBackupFile() ?: return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    toaster.toast(getStringOffMain(Lang.settings_storage_backup_op_import_file_invalid))
                }
            }
        },
        title = { Text(stringResource(Lang.settings_storage_backup_op_import_file)) },
        description = { Text(stringResource(Lang.settings_storage_backup_op_import_file_description)) },
    )
    SettingsBackupScanItem(onFetched = { incoming = it })

    if (exporting) SettingsBackupExportDialog { exporting = false }
    incoming?.let { SettingsBackupImportDialog(it) { incoming = null } }
}
