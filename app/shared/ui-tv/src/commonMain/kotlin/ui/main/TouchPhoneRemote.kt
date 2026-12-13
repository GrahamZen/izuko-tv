/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import me.him188.ani.app.ui.foundation.tv.TouchSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.lan.QrCodeScanner
import me.him188.ani.app.ui.foundation.lan.isQrCodeScannerSupported
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.windowSizeCap
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_danmaku_cancel
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_camera_allow
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_camera_denied
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_not_console
import me.him188.ani.app.ui.lang.settings_storage_backup_scan_unreachable
import me.him188.ani.app.ui.lang.touch_phone_local_network_denied
import me.him188.ani.app.ui.lang.touch_phone_remote_address_connect
import me.him188.ani.app.ui.lang.touch_phone_remote_address_label
import me.him188.ani.app.ui.lang.touch_phone_remote_checking
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_outdated
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_outdated_hint
import me.him188.ani.app.ui.lang.touch_phone_remote_connected
import me.him188.ani.app.ui.lang.touch_phone_remote_connected_toast
import me.him188.ani.app.ui.lang.touch_phone_remote_disconnect
import me.him188.ani.app.ui.lang.touch_phone_remote_not_connected
import me.him188.ani.app.ui.lang.touch_phone_remote_scan
import me.him188.ani.app.ui.lang.touch_phone_remote_scan_hint
import me.him188.ani.app.ui.lang.touch_phone_remote_scan_title
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import org.jetbrains.compose.resources.stringResource

/**
 * 手机动作面板最上面「播放到电视」那一行 (见 docs/contributing/code/tv-remote.md); 开着「播放到电视」而电视上没在显示 Izuko 时它上面多一行提示与「打开 Izuko」
 * ([TouchPhoneTvAwayRow], 同网页控制台页顶那一条):
 * - 没连电视: 一句说明 + 「扫码」, 开 [TouchPhoneRemoteConnectDialog];
 * - 连着: 「已连接 IP:端口」+ 开关 (开着时打开播放页就让电视播, 播放页接电视; 关着照常在手机上播). 点文字那块打开「电视」页
 *   (当前电视、绑定过的电视、扫码添加, 见 [TouchPhoneTvPage], 「我的」里也有).
 * 开着播放页切换时这一页按新模式重建, 进度交过去 (见 TvRemoteHandoff).
 */
@Composable
internal fun TouchPhonePanelRemote() {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    val scope = rememberCoroutineScope()
    var connecting by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val appState = rememberTvAppState()
    val front = rememberTouchPhoneTvFront()
    // 关着「播放到电视」时电视在不在前台与手机无关, 不提
    if (target?.enabled == true && appState?.away == true) TouchPhoneTvAwayRow(appState, front)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Tv, contentDescription = null, tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f).clickable { managing = true }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Lang.touch_phone_remote_title), style = MaterialTheme.typography.titleSmall)
            val t = target
            Text(
                if (t == null) {
                    stringResource(Lang.touch_phone_remote_not_connected)
                } else {
                    stringResource(Lang.touch_phone_remote_connected, SettingsBackupFromDevice.hostOf(t.root))
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val t = target
        if (t == null) {
            FilledTonalButton(onClick = { connecting = true }) { Text(stringResource(Lang.touch_phone_remote_scan)) }
        } else {
            TouchSwitch(checked = t.enabled, onCheckedChange = { enabled -> scope.launch { link.setEnabled(enabled) } })
        }
    }
    if (connecting) TouchPhoneRemoteConnectDialog(link, onDismiss = { connecting = false })
    if (managing) TouchPhoneTvPage(onDismiss = { managing = false })
}

/** 连接那一步的状态 */
private sealed interface ConnectStep {
    data object Scanning : ConnectStep
    class Checking(val host: String) : ConnectStep
    /** 连不上; [localNetworkDenied] = 系统拦着连局域网 (iPhone「本地网络」权限被拒, 见 TvRemoteLink.checkLocalNetwork) */
    class Failed(val host: String, val localNetworkDenied: Boolean) : ConnectStep

    /** 连得上, 但电视上的 Izuko 太旧 (完整的播放状态里没有设备名: 遥控用的接口是同一版加的), 不连 */
    data object Outdated : ConnectStep
}

/**
 * 连电视: 全屏相机认电视上控制台的码 (同设置里扫码导入, 只认 Web 控制台的地址), 也可以在下面输入控制台地址 (没有相机、码不好扫时);
 * 认到后先读一次播放状态确认连得上 (电视上的 Izuko 太旧、没有遥控用的接口时说要先更新, 不连), 连上就记下并打开「播放到电视」. 已连着时下面多一颗「断开连接」.
 */
@Composable
internal fun TouchPhoneRemoteConnectDialog(link: TvRemoteLink, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val target by link.target.collectAsState()
    var step by remember { mutableStateOf<ConnectStep>(ConnectStep.Scanning) }
    var notConsole by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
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
    fun tryConnect(text: String) {
        if (step is ConnectStep.Checking) return
        val root = SettingsBackupFromDevice.consoleRootOf(text.trim().let { if ("://" in it) it else "http://$it" })
        if (root == null) {
            notConsole = true
            return
        }
        val host = SettingsBackupFromDevice.hostOf(root)
        step = ConnectStep.Checking(host)
        job = scope.launch {
            val snapshot = link.console(root).player(previous = null)
            if (snapshot == null) {
                step = ConnectStep.Failed(host, localNetworkDenied = link.checkLocalNetwork(root))
                return@launch
            }
            // 电视报的名字, 「电视」页的列表按它写; 不报名字的是遥控用的接口还没加的旧版电视
            val device = (snapshot.content["device"] as? JsonPrimitive)?.contentOrNull
            if (device == null) {
                step = ConnectStep.Outdated
                return@launch
            }
            link.connect(root, name = device)
            toaster.toast(getStringOffMain(Lang.touch_phone_remote_connected_toast, host))
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = dismiss,
        properties = PlatformDialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, usePlatformInsets = false),
    ) {
        Surface(Modifier.windowSizeCap().fillMaxSize(), color = Color.Black, contentColor = Color.White) {
            Box(Modifier.fillMaxSize()) {
                if (isQrCodeScannerSupported) {
                    QrCodeScanner(
                        onScanned = { text -> if (step is ConnectStep.Scanning) tryConnect(text) },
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
                }
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
                    Row(Modifier.align(Alignment.TopStart).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = dismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = stringResource(Lang.settings_danmaku_cancel))
                        }
                        Text(stringResource(Lang.touch_phone_remote_scan_title), style = MaterialTheme.typography.titleMedium)
                    }
                    Surface(
                        Modifier.align(Alignment.BottomCenter).padding(16.dp).widthIn(max = 480.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.6f),
                        contentColor = Color.White,
                    ) {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            when (val s = step) {
                                ConnectStep.Scanning -> {
                                    Text(stringResource(Lang.touch_phone_remote_scan_hint), style = MaterialTheme.typography.bodyMedium)
                                }

                                is ConnectStep.Checking -> Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                                    Text(stringResource(Lang.touch_phone_remote_checking, s.host), style = MaterialTheme.typography.bodyMedium)
                                }

                                is ConnectStep.Failed -> if (s.localNetworkDenied) {
                                    Text(stringResource(Lang.touch_phone_local_network_denied), style = MaterialTheme.typography.bodyMedium)
                                    LocalNetworkSettingsButton()
                                } else {
                                    Text(
                                        stringResource(Lang.settings_storage_backup_scan_unreachable, s.host),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }

                                ConnectStep.Outdated -> {
                                    Text(stringResource(Lang.touch_phone_remote_tv_outdated), style = MaterialTheme.typography.bodyMedium)
                                    Text(stringResource(Lang.touch_phone_remote_tv_outdated_hint), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (notConsole) {
                                Text(
                                    stringResource(Lang.settings_storage_backup_scan_not_console),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = address,
                                    onValueChange = {
                                        address = it
                                        if (step is ConnectStep.Failed || step == ConnectStep.Outdated) step = ConnectStep.Scanning
                                    },
                                    modifier = Modifier.weight(1f),
                                    label = { Text(stringResource(Lang.touch_phone_remote_address_label)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(onGo = { tryConnect(address) }),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedLabelColor = Color.White,
                                        unfocusedLabelColor = Color.White.copy(alpha = 0.7f),
                                        focusedBorderColor = Color.White,
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.5f),
                                        cursorColor = Color.White,
                                    ),
                                )
                                FilledTonalButton(onClick = { tryConnect(address) }, enabled = address.isNotBlank()) {
                                    Text(stringResource(Lang.touch_phone_remote_address_connect))
                                }
                            }
                            if (target != null) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            link.disconnect()
                                            onDismiss()
                                        }
                                    },
                                    modifier = Modifier.align(Alignment.End),
                                ) {
                                    Text(stringResource(Lang.touch_phone_remote_disconnect), color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
