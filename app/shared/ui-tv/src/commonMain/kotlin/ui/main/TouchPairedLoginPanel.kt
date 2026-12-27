/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.him188.ani.app.domain.tvremote.TvLoginProgress
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.TvSyncFailure
import me.him188.ani.app.domain.tvremote.TvSyncStatus
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.LocalAniPanelBottomPadding
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.login_paired_device_connect
import me.him188.ani.app.ui.lang.login_paired_device_title
import me.him188.ani.app.ui.lang.login_paired_device_unavailable
import me.him188.ani.app.ui.lang.login_sign_in
import me.him188.ani.app.ui.lang.touch_phone_remote_checking
import me.him188.ani.app.ui.lang.touch_tv_sync_login_failed
import me.him188.ani.app.ui.lang.touch_tv_sync_login_from
import me.him188.ani.app.ui.lang.touch_tv_sync_login_working
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import org.jetbrains.compose.resources.stringResource

/**
 * 手机与平板登录页的「用已登录的设备登录」(见 PairedDeviceLogin): 最上面一张卡写着能用哪台设备的账号, 「登录」当场登;
 * 下面是「电视」面板里连接设备的那几段 ([TouchPhoneKnownDevices]、附近的设备、扫码添加). 只登录, 不改「与其他设备同步」的勾选.
 *
 * 与「电视」面板分开: 首次引导时还没有页面可去, 面板里打开控制台、看通知那几行用不了.
 */
@Composable
internal fun TouchPairedLoginPanel(onDismiss: () -> Unit) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val sync = remember { GlobalKoin.get<TvRemoteSync>() }
    // 每台都再问一次能不能帮 (同步时因为这台没登录停下来就会问, 见 TvSyncLogins.check)
    LaunchedEffect(sync) {
        sync.logins.clearFailure()
        sync.syncNow()
    }
    val known by link.known.collectAsState()
    val target by link.target.collectAsState()
    val overview = rememberTvSyncOverview()
    val option = rememberTvSyncLoginOption()?.takeIf { option -> option.offers.none { it.toPeer } }
    TvDetailsTheme {
        TouchPhoneGroupedTheme {
            AniCenteredPanelDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(Lang.login_paired_device_title)) },
                phoneCoversPage = true,
                phoneContentToEdge = true,
            ) {
                Column(
                    Modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = LocalAniPanelBottomPadding.current),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TouchPairedLoginCard(option, overview, connected = target != null) { option?.let { sync.signIn(it.offers) } }
                    TouchPhoneKnownDevices(link, known, target?.root)
                    TouchPhoneNearbyTvs(link, known)
                    TouchPhoneAddDevice(link)
                }
            }
        }
    }
}

/**
 * 能用哪台的账号登录与「登录」按钮; 还不能时写该做什么.
 *
 * @param option 帮得上的那台, 帮不上时为 null
 * @param connected 连着一台设备
 */
@Composable
internal fun TouchPairedLoginCard(option: TvSyncLoginOption?, overview: TvSyncOverview, connected: Boolean, onSignIn: () -> Unit) {
    val device = overview.device
    val status = overview.status
    val reason = (status as? TvSyncStatus.Failed)?.reason
    val unavailable = option == null && device != null && (status is TvSyncStatus.Done || reason != null)
    Group {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                when {
                    option != null -> stringResource(Lang.touch_tv_sync_login_from, option.devices.first(), option.offers.first().account)
                    device == null || !connected && status == TvSyncStatus.Idle -> stringResource(Lang.login_paired_device_connect)
                    // 这台没登录时先停在「没登录」, 分不出对方是没登录、没开着还是版本太旧
                    !unavailable -> stringResource(Lang.touch_phone_remote_checking, device)
                    reason == TvSyncFailure.UNREACHABLE -> tvSyncOverviewText(overview)
                    else -> stringResource(Lang.login_paired_device_unavailable, device)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (option == null) return@Column
            if (option.progress == TvLoginProgress.FAILED) {
                Text(
                    stringResource(Lang.touch_tv_sync_login_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(onClick = onSignIn, Modifier.fillMaxWidth(), enabled = !option.busy) {
                if (option.busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(if (option.busy) Lang.touch_tv_sync_login_working else Lang.login_sign_in))
            }
        }
    }
}
