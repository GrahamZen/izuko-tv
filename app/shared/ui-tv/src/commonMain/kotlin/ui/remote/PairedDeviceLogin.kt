/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.session.SessionState
import me.him188.ani.app.domain.session.SessionStateProvider
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.focus.tvWindowInitialFocus
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniFocusActionButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.login_paired_device_step_connect
import me.him188.ani.app.ui.lang.login_paired_device_step_open
import me.him188.ani.app.ui.lang.login_paired_device_step_tick
import me.him188.ani.app.ui.lang.login_paired_device_title
import me.him188.ani.app.ui.lang.tv_remote_control_close
import me.him188.ani.app.ui.main.TouchPairedLoginPanel
import org.jetbrains.compose.resources.stringResource

/**
 * 「用已登录的设备登录」点开的那一层 (登录页与首次引导的登录那一步): 手机和平板上在这里连接另一台设备并登录 ([TouchPairedLoginPanel]),
 * 电视上要在手机或平板上操作, 给出控制台的码与步骤 ([TvPairedLoginDialog]). 这台设备登录了 (不管是怎么登上的) 就自己收起.
 */
@Composable
fun PairedDeviceLogin(onDismiss: () -> Unit) {
    val session = remember { GlobalKoin.get<SessionStateProvider>() }
    val dismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(session) {
        session.stateFlow.first { it is SessionState.Valid }
        dismiss()
    }
    if (LocalTvTouchInputEnabled.current) TouchPairedLoginPanel(onDismiss) else TvPairedLoginDialog(onDismiss)
}

/** 版式同启动时的「Web 控制台」弹窗 ([TvRemoteControlDialog]): 左边码, 右边步骤 */
@Composable
private fun TvPairedLoginDialog(onDismissRequest: () -> Unit) {
    val url by TvRemoteControl.url.collectAsState()
    val hostChanged by TvRemoteControl.hostChanged.collectAsState()
    val phoneConnected by TvRemoteControl.phoneConnected.collectAsState()
    LaunchedEffect(Unit) { TvRemoteControl.refreshAddress() }
    AniCenteredPanelDialog(onDismissRequest = onDismissRequest, heightFraction = null, maxWidth = LAUNCH_DIALOG_WIDTH) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteQrCode(url, LAUNCH_QR_SIZE, LAUNCH_QR_QUIET_ZONE)
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(Lang.login_paired_device_title), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                RemoteConnectionStatus(url, hostChanged, phoneConnected, MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val steps = listOf(Lang.login_paired_device_step_open, Lang.login_paired_device_step_connect, Lang.login_paired_device_step_tick)
                    steps.forEachIndexed { index, step ->
                        Row {
                            Text("${index + 1}.", Modifier.width(20.dp), style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(step), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                AniFocusActionButton(onDismissRequest, Modifier.tvWindowInitialFocus()) {
                    Text(stringResource(Lang.tv_remote_control_close), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
