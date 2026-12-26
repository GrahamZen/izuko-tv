/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import me.him188.ani.app.data.repository.user.SettingsBackupFromDevice
import me.him188.ani.app.domain.tvremote.KnownTv
import me.him188.ani.app.domain.tvremote.NearbyTv
import me.him188.ani.app.domain.tvremote.TvPairingOutcome
import me.him188.ani.app.domain.tvremote.TvPairingProgress
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteNearby
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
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
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_asking
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_away
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_busy
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_cancelled
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_enter_code
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_expired
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_outdated
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_title
import me.him188.ani.app.ui.lang.touch_phone_tv_pair_wrong
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_connected
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_only
import me.him188.ani.app.ui.remote.SyncOnlyDiscoverable
import me.him188.ani.app.ui.remote.SyncOnlyServer
import me.him188.ani.app.ui.remote.TvRemoteControl
import org.jetbrains.compose.resources.stringResource


/**
 * 「电视」面板里的「附近的设备」(设计见 tv-remote.md「附近的设备」): 局域网广播里找到的、还没绑定的 Izuko ([TvRemoteNearby]),
 * 面板开着时一直在找; 点一台它就显示配对码, 在这台上输对了 ([TouchPhoneTvPairingDialog]) 同扫码连上。iPhone 与 iPad 写着「只能同步」, 连上后只同步。
 * 反过来, 这台是 iPhone 或 iPad 时, 面板开着别的设备就找得到它 ([SyncOnlyDiscoverable])。
 * 这台设备自己 (安卓手机也开着控制台、也在广播) 与绑定过的 ([known], 按设备编号或地址) 不列。
 * 还没找完第一轮写「正在查找」, 找不到写要同一个 Wi-Fi、对方设备上开着 Izuko (iPhone、iPad 要开着这一页)、电视可以扫码; 「本地网络」权限被拒时 (iPhone、安卓 17 起) 说去设置里打开。
 */
@Composable
internal fun TouchPhoneNearbyTvs(link: TvRemoteLink, known: List<KnownTv>) {
    val nearby = remember { GlobalKoin.get<TvRemoteNearby>() }
    val scan by remember(nearby) { nearby.scan() }.collectAsState(initial = null)
    val selfUrl by TvRemoteControl.url.collectAsState()
    val selfHost = selfUrl?.let(SettingsBackupFromDevice::hostOf)
    SyncOnlyDiscoverable()
    val tvs = scan?.tvs.orEmpty().filter { tv ->
        tv.hostPort != selfHost && tv.id != SyncOnlyServer.current?.id && known.none { k -> (k.tvId.isNotEmpty() && k.tvId == tv.id) || k.host == tv.hostPort }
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

            // 正在查找时照没找到那段话的高占位: 面板贴着底边, 找完再变高会把上面的「播放到电视」开关顶走, 正要点的那一下落到「断开连接」上
            else -> Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    stringResource(Lang.touch_phone_tv_nearby_none),
                    if (s == null) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (s == null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(
                        stringResource(Lang.touch_phone_tv_nearby_searching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
            val detail = if (tv.syncOnly) stringResource(Lang.touch_phone_tv_sync_only) else tv.hostPort.takeIf { tv.name.isNotBlank() }
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(stringResource(Lang.touch_phone_tv_nearby_connect), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/**
 * 连 [tv] (见 [TvRemoteNearby.pair]): 先转圈等电视显示配对码, 之后是 4 格的配对码输入 (数字键盘, 打开就弹出), 输满 4 位自动交;
 * 上面一句说输入电视上显示的配对码, 电视上的 Izuko 不在前台时说先打开它; 交的时候转圈, 不对清空重输并写一句「配对码不正确」。「取消」撤回请求。
 * 有结果就关掉: 配上了记下并打开「播放到电视」(同扫码连上, [TvRemoteLink.connect]; 只能同步的只记下, [TvRemoteLink.addSyncOnly]), 其余提示一句为什么没连上。
 */
@Composable
private fun TouchPhoneTvPairingDialog(tv: NearbyTv, link: TvRemoteLink, onDismiss: () -> Unit) {
    val nearby = remember { GlobalKoin.get<TvRemoteNearby>() }
    val toaster = LocalToaster.current
    // 手机上配上了不提示: 「电视」页当场就写着连着这台; 没连上的照样说为什么
    val quietConnected = isTouchPhone()
    val deviceName = rememberThisDeviceName()
    val name = tv.name.ifBlank { tv.ip }
    val codes = remember(tv) { Channel<String>(Channel.CONFLATED) }
    var asking by remember(tv) { mutableStateOf(true) }
    var away by remember(tv) { mutableStateOf(false) }
    var code by remember(tv) { mutableStateOf("") }
    var checking by remember(tv) { mutableStateOf(false) }
    var wrong by remember(tv) { mutableStateOf(false) }
    LaunchedEffect(tv) {
        val outcome = nearby.pair(tv, deviceName, codes) { progress ->
            when (progress) {
                is TvPairingProgress.Waiting -> {
                    asking = false
                    away = progress.away
                }

                TvPairingProgress.WrongCode -> {
                    checking = false
                    wrong = true
                    code = ""
                }
            }
        }
        if (outcome is TvPairingOutcome.Allowed) {
            if (tv.syncOnly) link.addSyncOnly(outcome.root, tv.name, tv.id) else link.connect(outcome.root, name = tv.name)
        }
        val message = when (outcome) {
            is TvPairingOutcome.Allowed -> when {
                tv.syncOnly -> getStringOffMain(Lang.touch_phone_tv_sync_connected, name)
                quietConnected -> null
                else -> getStringOffMain(Lang.touch_phone_remote_connected_toast, name)
            }
            TvPairingOutcome.Cancelled -> getStringOffMain(Lang.touch_phone_tv_pair_cancelled)
            TvPairingOutcome.Expired -> getStringOffMain(Lang.touch_phone_tv_pair_expired)
            TvPairingOutcome.Busy -> getStringOffMain(Lang.touch_phone_tv_pair_busy)
            TvPairingOutcome.Unreachable -> getStringOffMain(Lang.touch_phone_remote_unreachable_short, name)
            TvPairingOutcome.Outdated -> getStringOffMain(Lang.touch_phone_tv_pair_outdated)
        }
        message?.let(toaster::toast)
        onDismiss()
    }
    AniAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Lang.touch_phone_tv_pair_title, name)) },
        text = {
            if (asking) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text(stringResource(Lang.touch_phone_tv_pair_asking))
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(stringResource(if (away) Lang.touch_phone_tv_pair_away else Lang.touch_phone_tv_pair_enter_code))
                    PairingCodeField(
                        code,
                        enabled = !checking,
                        onCodeChange = { typed ->
                            code = typed
                            wrong = false
                            if (typed.length == PAIRING_CODE_LENGTH) {
                                checking = true
                                codes.trySend(typed)
                            }
                        },
                        Modifier.align(Alignment.CenterHorizontally),
                    )
                    Box(Modifier.fillMaxWidth().heightIn(min = 20.dp), contentAlignment = Alignment.Center) {
                        when {
                            checking -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            wrong -> Text(
                                stringResource(Lang.touch_phone_tv_pair_wrong),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { AniTextButton(onClick = onDismiss) { Text(stringResource(Lang.touch_phone_sheet_cancel)) } },
    )
}

/** 4 格的配对码输入: 只收数字, 数字键盘, 出来就拿焦点 (键盘弹出); 下一个要输的那格描主题色。 */
@Composable
private fun PairingCodeField(code: String, enabled: Boolean, onCodeChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val scheme = MaterialTheme.colorScheme
    BasicTextField(
        code,
        onValueChange = { typed -> onCodeChange(typed.filter { it in '0'..'9' }.take(PAIRING_CODE_LENGTH)) },
        modifier.focusRequester(focus),
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        decorationBox = { innerTextField ->
            Box(contentAlignment = Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(PAIRING_CODE_LENGTH) { index ->
                        val next = enabled && index == code.length
                        Box(
                            Modifier.size(width = 48.dp, height = 58.dp)
                                .border(if (next) 2.dp else 1.dp, if (next) scheme.primary else scheme.outline, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(code.getOrNull(index)?.toString().orEmpty(), style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                }
                // 输入法与光标挂在真的输入框上, 看不见, 显示的是上面四格
                Box(Modifier.matchParentSize().alpha(0f)) { innerTextField() }
            }
        },
    )
}

private const val PAIRING_CODE_LENGTH = 4

/** 这台设备的名字, 发起连接时报给电视写在弹窗上: 安卓是系统设置里的设备名 (没有就是型号), iPhone 是系统给的名字。 */
@Composable
internal expect fun rememberThisDeviceName(): String
