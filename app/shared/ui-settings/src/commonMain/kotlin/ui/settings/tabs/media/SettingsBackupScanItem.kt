/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.lan.QrCodeScanner
import me.him188.ani.app.ui.foundation.lan.isQrCodeScannerSupported
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.windowSizeCap
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_danmaku_cancel
import me.him188.ani.app.ui.lang.settings_danmaku_confirm
import me.him188.ani.app.ui.lang.settings_storage_backup_op_import_file_invalid
import me.him188.ani.app.ui.lang.settings_storage_backup_op_restore_succees
import me.him188.ani.app.ui.lang.settings_storage_backup_op_restore_warning
import me.him188.ani.app.ui.lang.settings_storage_backup_op_scan_device
import me.him188.ani.app.ui.lang.settings_storage_backup_op_scan_device_description
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_camera_allow
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_camera_denied
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_confirm_title
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_hint
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_not_console
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_reading
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_rejected
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_retry
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_unreachable
import me.him188.ani.app.ui.settings.framework.components.SettingsScope
import me.him188.ani.app.ui.settings.framework.components.TextItem
import org.jetbrains.compose.resources.stringResource

/**
 * 设置备份的「扫码从其他设备导入」(接在「从文件导入」后面, 见 [SettingsBackupFileItems]): 扫电视等设备上 Web 控制台的二维码,
 * 从那台设备取一份设置备份 ([SettingsBackupFromDevice]), 说明从哪台设备来、确认后整份覆盖 (同从文件导入).
 * 只在能用相机扫码的设备上有 ([isQrCodeScannerSupported]: iPad、带相机的安卓平板).
 */
@Composable
internal fun SettingsScope.SettingsBackupScanItem(state: CacheDirectoryGroupState) {
    if (!isQrCodeScannerSupported) return
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    var scanning by remember { mutableStateOf(false) }
    // 取到了, 等确认: 从哪台设备 (IP:端口) 与备份内容
    var fetched by remember { mutableStateOf<Pair<String, String>?>(null) }

    TextItem(
        onClick = { scanning = true },
        title = { Text(stringResource(Lang.settings_storage_backup_op_scan_device)) },
        description = { Text(stringResource(Lang.settings_storage_backup_op_scan_device_description)) },
    )

    if (scanning) {
        SettingsBackupScanDialog(
            onDismiss = { scanning = false },
            onFetched = { host, content ->
                scanning = false
                fetched = host to content
            },
        )
    }

    fetched?.let { (host, content) ->
        AniAlertDialog(
            { fetched = null },
            icon = { Icon(Icons.Rounded.QrCodeScanner, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(Lang.settings_storage_backup_scan_confirm_title, host)) },
            text = { Text(stringResource(Lang.settings_storage_backup_op_restore_warning)) },
            confirmButton = {
                AniTextButton({
                    fetched = null
                    scope.launch {
                        val restored = state.onRestoreSettings(content)
                        toaster.toast(
                            getStringOffMain(
                                if (restored) Lang.settings_storage_backup_op_restore_succees else Lang.settings_storage_backup_op_import_file_invalid,
                            ),
                        )
                    }
                }) {
                    Text(stringResource(Lang.settings_danmaku_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                AniTextButton({ fetched = null }) { Text(stringResource(Lang.settings_danmaku_cancel)) }
            },
        )
    }
}

/** 扫码那一步的状态 */
private sealed interface ScanStep {
    data object Scanning : ScanStep
    class Reading(val host: String) : ScanStep
    /** [rejected]: 连上了但没给备份; 否则是连不上 */
    class Failed(val host: String, val rejected: Boolean) : ScanStep
}

/**
 * 全屏的相机预览: 认到控制台的码就去取备份 (这期间不再认别的码), 取到了交给 [onFetched]; 取不到写原因, 可以重新扫.
 * 认到的不是控制台的码时在下面提示几秒, 接着扫.
 */
@Composable
private fun SettingsBackupScanDialog(onDismiss: () -> Unit, onFetched: (host: String, content: String) -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<ScanStep>(ScanStep.Scanning) }
    var notConsole by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(notConsole) {
        if (notConsole) {
            delay(3000)
            notConsole = false
        }
    }
    val dismiss = {
        job?.cancel()
        onDismiss()
    }

    Dialog(
        onDismissRequest = dismiss,
        properties = PlatformDialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, usePlatformInsets = false),
    ) {
        Surface(Modifier.windowSizeCap().fillMaxSize(), color = Color.Black, contentColor = Color.White) {
            Box(Modifier.fillMaxSize()) {
                QrCodeScanner(
                    onScanned = { text ->
                        if (step !is ScanStep.Scanning) return@QrCodeScanner
                        val root = SettingsBackupFromDevice.consoleRootOf(text)
                        if (root == null) {
                            notConsole = true
                            return@QrCodeScanner
                        }
                        val host = SettingsBackupFromDevice.hostOf(root)
                        step = ScanStep.Reading(host)
                        job = scope.launch {
                            step = when (val result = SettingsBackupFromDevice.fetch(root)) {
                                is SettingsBackupFromDevice.Result.Success -> {
                                    onFetched(host, result.content)
                                    return@launch
                                }

                                SettingsBackupFromDevice.Result.Unreachable -> ScanStep.Failed(host, rejected = false)
                                SettingsBackupFromDevice.Result.Rejected -> ScanStep.Failed(host, rejected = true)
                            }
                        }
                    },
                    permissionDeniedContent = { requestPermission ->
                        Column(
                            Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Text(stringResource(Lang.settings_storage_backup_scan_camera_denied), textAlign = TextAlign.Center)
                            FilledTonalButton(onClick = requestPermission) {
                                Text(stringResource(Lang.settings_storage_backup_scan_camera_allow))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                    IconButton(onClick = dismiss, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(Lang.settings_danmaku_cancel))
                    }
                    ScanStatusCard(
                        step = step,
                        notConsole = notConsole,
                        onRetry = { step = ScanStep.Scanning },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                    )
                }
            }
        }
    }
}

/** 下面那张说明: 扫的时候是提示 (认错码时加一行), 取的时候转圈, 取不到写原因与「重新扫描」 */
@Composable
private fun ScanStatusCard(step: ScanStep, notConsole: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier.widthIn(max = 480.dp),
        shape = RoundedCornerShape(16.dp),
        color = Color.Black.copy(alpha = 0.6f),
        contentColor = Color.White,
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (step) {
                ScanStep.Scanning -> {
                    Text(stringResource(Lang.settings_storage_backup_scan_hint), style = MaterialTheme.typography.bodyMedium)
                    if (notConsole) {
                        Text(
                            stringResource(Lang.settings_storage_backup_scan_not_console),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.errorContainer,
                        )
                    }
                }

                is ScanStep.Reading -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    Text(stringResource(Lang.settings_storage_backup_scan_reading, step.host), style = MaterialTheme.typography.bodyMedium)
                }

                is ScanStep.Failed -> {
                    Text(
                        if (step.rejected) {
                            stringResource(Lang.settings_storage_backup_scan_rejected)
                        } else {
                            stringResource(Lang.settings_storage_backup_scan_unreachable, step.host)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FilledTonalButton(onClick = onRetry, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(Lang.settings_storage_backup_scan_retry))
                    }
                }
            }
        }
    }
}
