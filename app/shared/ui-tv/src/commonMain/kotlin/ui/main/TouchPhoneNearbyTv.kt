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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.domain.tvremote.KnownTv
import me.him188.ani.app.domain.tvremote.NearbyTv
import me.him188.ani.app.domain.tvremote.TvPairingOutcome
import me.him188.ani.app.domain.tvremote.TvPairingProgress
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNearby
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_local_network_denied
import me.him188.ani.app.ui.lang.touch_phone_remote_connected_toast
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import me.him188.ani.app.ui.lang.touch_phone_sheet_cancel
import me.him188.ani.app.ui.lang.touch_phone_tv_nearby
import me.him188.ani.app.ui.lang.touch_phone_tv_nearby_connect
import me.him188.ani.app.ui.lang.touch_phone_tv_nearby_none
import me.him188.ani.app.ui.lang.touch_phone_tv_nearby_searching
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_away
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_busy
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_denied
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_expired
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_outdated
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_title
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_waiting
import me.him188.ani.app.ui.remote.TvRemoteControl

import org.jetbrains.compose.resources.stringResource

/**
 * 「电视」面板里的「附近的电视」(设计见 tv-remote.md「附近的电视」): 局域网广播里找到的、还没绑定的 Izuko ([TvRemoteNearby]),
 * 面板开着时一直在找; 点一台请电视上允许 ([TouchPhoneTvPairingDialog]), 允许了同扫码连上。
 * 这台设备自己 (安卓手机也开着控制台、也在广播) 与绑定过的 ([known], 按设备编号或地址) 不列。
 * 还没找完第一轮写「正在查找」, 找不到写要同一个 Wi-Fi、电视上开着 Izuko、仍找不到就扫码; iPhone 的「本地网络」权限被拒时说去设置里打开。
 */
@Composable
internal fun TouchPhoneNearbyTvs(link: TvRemoteLink, known: List<KnownTv>) {
    val nearby = remember { GlobalKoin.get<TvRemoteNearby>() }
    val scan by remember(nearby) { nearby.scan() }.collectAsState(initial = null)
    val selfUrl by TvRemoteControl.url.collectAsState()
    val selfHost = selfUrl?.let(SettingsBackupFromDevice::hostOf)
    val tvs = scan?.tvs.orEmpty().filter { tv ->
        tv.hostPort != selfHost && known.none { k -> (k.tvId.isNotEmpty() && k.tvId == tv.id) || k.host == tv.hostPort }
    }
    var pairing by remember { mutableStateOf<NearbyTv?>(null) }

    SectionLabel(stringResource(Lang.touch_phone_tv_nearby))
    Group {
        val s = scan
        when {
            tvs.isNotEmpty() -> tvs.forEachIndexed { index, tv ->
                if (index > 0) Divider()
                NearbyTvRow(tv, onClick = { pairing = tv })
            }

            s?.localNetworkDenied == true -> Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Lang.touch_phone_local_network_denied),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                LocalNetworkSettingsButton()
            }

            else -> Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (s == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(
                    stringResource(if (s == null) Lang.touch_phone_tv_nearby_searching else Lang.touch_phone_tv_nearby_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    pairing?.let { tv -> TouchPhoneTvPairingDialog(tv, link, onDismiss = { pairing = null }) }
}

/** 附近的一台: 名字 (没报名字的写地址) 与地址, 右边「连接」; 点整行就开始连. */
@Composable
private fun NearbyTvRow(tv: NearbyTv, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tv.name.ifBlank { tv.ip }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tv.name.isNotBlank()) {
                Text(tv.hostPort, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(stringResource(Lang.touch_phone_tv_nearby_connect), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * 请 [tv] 上允许这台手机连接 (见 [TvRemoteNearby.pair]): 等的时候转圈, 说「在电视上选择允许」, 电视上的 Izuko 不在前台时说先打开它; 「取消」撤回请求。
 * 有结果就关掉: 允许了记下并打开「播放到电视」(同扫码连上, [TvRemoteLink.connect]), 其余提示一句为什么没连上。
 */
@Composable
private fun TouchPhoneTvPairingDialog(tv: NearbyTv, link: TvRemoteLink, onDismiss: () -> Unit) {
    val nearby = remember { GlobalKoin.get<TvRemoteNearby>() }
    val toaster = LocalToaster.current
    val deviceName = rememberThisDeviceName()
    val name = tv.name.ifBlank { tv.ip }
    var progress by remember(tv) { mutableStateOf<TvPairingProgress>(TvPairingProgress.Asking) }
    LaunchedEffect(tv) {
        val outcome = nearby.pair(tv, deviceName) { progress = it }
        if (outcome is TvPairingOutcome.Allowed) link.connect(outcome.root, name = tv.name)
        toaster.toast(
            when (outcome) {
                is TvPairingOutcome.Allowed -> getStringOffMain(Lang.touch_phone_remote_connected_toast, name)
                TvPairingOutcome.Denied -> getStringOffMain(Lang.touch_phone_tv_pair_denied)
                TvPairingOutcome.Expired -> getStringOffMain(Lang.touch_phone_tv_pair_expired)
                TvPairingOutcome.Busy -> getStringOffMain(Lang.touch_phone_tv_pair_busy)
                TvPairingOutcome.Unreachable -> getStringOffMain(Lang.touch_phone_remote_unreachable_short, name)
                TvPairingOutcome.Outdated -> getStringOffMain(Lang.touch_phone_tv_pair_outdated)
            },
        )
        onDismiss()
    }
    AniAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Lang.touch_phone_tv_pair_title, name)) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                Text(
                    stringResource(
                        if ((progress as? TvPairingProgress.Waiting)?.away == true) Lang.touch_phone_tv_pair_away else Lang.touch_phone_tv_pair_waiting,
                    ),
                )
            }
        },
        confirmButton = { AniTextButton(onClick = onDismiss) { Text(stringResource(Lang.touch_phone_sheet_cancel)) } },
    )
}

/** 这台设备的名字, 发起连接时报给电视写在弹窗上: 安卓是系统设置里的设备名 (没有就是型号), iPhone 是系统给的名字。 */
@Composable
internal expect fun rememberThisDeviceName(): String
