/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.readBytes
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.domain.backup.OpenedSettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackup
import me.him188.ani.app.domain.backup.SettingsBackupPick
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.tools.formatDateTime
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniPanelCloseButton
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.list_separator
import me.him188.ani.app.ui.lang.settings_backup_origin_device
import me.him188.ani.app.ui.lang.settings_backup_origin_file
import me.him188.ani.app.ui.lang.settings_storage_backup_op_backup_error
import me.him188.ani.app.ui.lang.settings_storage_backup_op_export_file
import me.him188.ani.app.ui.lang.settings_storage_backup_op_export_file_done
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file_invalid
import me.him188.ani.app.ui.lang.settings_storage_backup_op_scan_device
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/*
 * 设置备份 (docs/contributing/code/settings-backup.md) 的两个弹窗: 导出、导入。勾选的内容见 [SettingsBackupPickContent]。
 */

private val logger = logger("SettingsBackupDialogs")

/** 要导入的一份: 内容 [text], 从哪来 [name] (文件名, 或设备的地址) */
class SettingsBackupToImport(val text: String, val name: String, val fromOtherDevice: Boolean)

/** 勾选要保存的内容, 点「导出」选个地方存成文件 */
@Composable
fun SettingsBackupExportDialog(onDismissRequest: () -> Unit) {
    val backup = remember { GlobalKoin.get<SettingsBackup>() }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var here by remember { mutableStateOf<OpenedSettingsBackup?>(null) }
    var pick by remember { mutableStateOf(SettingsBackupPick(emptySet())) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(backup) {
        here = withContext(Dispatchers.Default) { backup.read() }.also { pick = SettingsBackupPick(it.defaultItems) }
    }
    BackupDialog(stringResource(Lang.settings_storage_backup_op_export_file), onDismissRequest) {
        val opened = here ?: return@BackupDialog Loading()
        SettingsBackupPickContent(
            opened, pick, origin = null, busy,
            onPick = { pick = it },
            onConfirm = {
                busy = true
                scope.launch {
                    val saved = try {
                        saveSettingsBackupFile(withContext(Dispatchers.Default) { backup.export(opened, pick) })
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.warn(e) { "Failed to export settings" }
                        toaster.toast(getStringOffMain(Lang.settings_storage_backup_op_backup_error))
                        false
                    }
                    busy = false
                    if (saved) {
                        toaster.toast(getStringOffMain(Lang.settings_storage_backup_op_export_file_done))
                        onDismissRequest()
                    }
                }
            },
        )
    }
}

/** 列 [incoming] 里有的内容, 勾选后点「导入」写进来; 不是设置备份时说一声就关掉 */
@Composable
fun SettingsBackupImportDialog(incoming: SettingsBackupToImport, onDismissRequest: () -> Unit) {
    val backup = remember { GlobalKoin.get<SettingsBackup>() }
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var file by remember { mutableStateOf<OpenedSettingsBackup?>(null) }
    var pick by remember { mutableStateOf(SettingsBackupPick(emptySet())) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(incoming) {
        file = try {
            withContext(Dispatchers.Default) { backup.open(incoming.text, incoming.fromOtherDevice) }.also { pick = SettingsBackupPick(it.defaultItems) }
        } catch (_: IllegalArgumentException) {
            // 异常信息里会带一段原文 (可能有登录信息), 不进日志
            toaster.toast(getStringOffMain(Lang.settings_storage_backup_op_import_file_invalid))
            return@LaunchedEffect onDismissRequest()
        }
    }
    val title = if (incoming.fromOtherDevice) Lang.settings_storage_backup_op_scan_device else Lang.settings_storage_backup_op_import_file
    BackupDialog(stringResource(title), onDismissRequest = { if (!busy) onDismissRequest() }) {
        val opened = file ?: return@BackupDialog Loading()
        SettingsBackupPickContent(
            opened, pick, originText(opened, incoming), busy,
            onPick = { pick = it },
            onConfirm = {
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.Default) { backup.import(opened, pick) }
                    busy = false
                    val failedTitles = result.failed.map { it.title.load() }.joinToString(getStringOffMain(Lang.list_separator))
                    toaster.toast(result.message(failedTitles).load())
                    onDismissRequest()
                }
            },
        )
    }
}

/** 文件名与「从哪台设备、什么时候导出」, 1.0 导出的文件只有文件名; 从别的设备取来的只写那台设备 */
@Composable
private fun originText(opened: OpenedSettingsBackup, incoming: SettingsBackupToImport): String {
    if (incoming.fromOtherDevice) return stringResource(Lang.settings_backup_origin_device, opened.device.ifEmpty { incoming.name })
    val time = opened.exportedAtMillis?.let { formatDateTime(it, showTime = true) } ?: return incoming.name
    return incoming.name + "\n" + stringResource(Lang.settings_backup_origin_file, time, opened.device)
}

@Composable
private fun BackupDialog(title: String, onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    AniCenteredPanelDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f))
                AniPanelCloseButton(onDismissRequest, Modifier.padding(start = 12.dp))
            }
        },
        maxWidth = 560.dp,
        dismissOnClickOutside = false,
        content = content,
    )
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), Alignment.Center) { CircularProgressIndicator() }
}

/**
 * 让用户选个地方把设置备份 [data] 存成文件 (`izuko-settings-日期.json`): 存好返回 true, 取消返回 false; 写不成抛异常.
 */
private suspend fun saveSettingsBackupFile(data: String): Boolean {
    val date = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    val target = FileKit.openFileSaver(suggestedName = "izuko-settings-" + date.toString().replace("-", ""), extension = "json") ?: return false
    withContext(Dispatchers.IO_) { target.write(data.encodeToByteArray()) }
    return true
}

/** 让用户选一个设置备份文件 (json / txt) 读出来; 取消返回 null, 读不出来抛异常. */
suspend fun pickSettingsBackupFile(): SettingsBackupToImport? {
    val file = FileKit.openFilePicker(type = FileKitType.File("json", "txt")) ?: return null
    return SettingsBackupToImport(withContext(Dispatchers.IO_) { file.readBytes().decodeToString() }, file.name, fromOtherDevice = false)
}
