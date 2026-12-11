/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.him188.ani.app.domain.tvremote.KnownTv
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.setClipEntryText
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_remote_checking
import me.him188.ani.app.ui.lang.touch_phone_remote_connected
import me.him188.ani.app.ui.lang.touch_phone_remote_disconnect
import me.him188.ani.app.ui.lang.touch_phone_remote_not_connected
import me.him188.ani.app.ui.lang.touch_phone_remote_title
import me.him188.ani.app.ui.lang.touch_phone_remote_tv_outdated
import me.him188.ani.app.ui.lang.touch_phone_remote_unreachable_short
import me.him188.ani.app.ui.lang.touch_phone_tv_add
import me.him188.ani.app.ui.lang.touch_phone_tv_current
import me.him188.ani.app.ui.lang.touch_phone_tv_forget
import me.him188.ani.app.ui.lang.touch_phone_tv_in_use
import me.him188.ani.app.ui.lang.touch_phone_tv_known
import me.him188.ani.app.ui.lang.touch_phone_tv_title
import me.him188.ani.app.ui.lang.tv_remote_address_copied
import me.him188.ani.app.ui.remote.CONNECTED_GREEN_DARK
import me.him188.ani.app.ui.remote.CONNECTED_GREEN_LIGHT
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Language
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.lang.touch_phone_web_console
import me.him188.ani.app.ui.lang.touch_phone_web_console_summary

/**
 * 「我的」顶上那一排的「电视」: 连着电视、开着「播放到电视」时右下角一个绿点; 点了开「电视」面板 ([TouchPhoneTvPage]).
 */
@Composable
internal fun TouchPhoneTvIconButton() {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    var open by remember { mutableStateOf(false) }
    if (open) TouchPhoneTvPage(onDismiss = { open = false })
    TouchPhoneMeIcon(onClick = { open = true }) {
        Box {
            Icon(Icons.Rounded.Tv, contentDescription = stringResource(Lang.touch_phone_tv_title))
            if (target?.enabled == true) {
                val scheme = MaterialTheme.colorScheme
                Box(
                    Modifier.align(Alignment.BottomEnd).offset(x = 3.dp, y = 3.dp).size(10.dp)
                        // 一圈页底色把点与图标分开
                        .border(2.dp, scheme.background, CircleShape).padding(2.dp)
                        .background(if (scheme.background.luminance() < 0.5f) CONNECTED_GREEN_DARK else CONNECTED_GREEN_LIGHT, CircleShape),
                )
            }
        }
    }
}

/**
 * 手机「我的」顶上那一排的「电视」打开的面板 (从底下升起; 动作面板里「播放到电视」那一行点文字也开它), 见 docs/contributing/code/tv-remote.md「连接」:
 * - 当前电视: 电视报的名字 (旧版电视写 `IP:端口`)、这会儿连不连得上 (打开面板、换了电视时读一次), 名字右边「打开 Izuko」
 *   (电视上没在显示 Izuko 时切过去, 三态同网页控制台; 在显示时变灰); 「播放到电视」开关 (打开时顺手开电视上的「从手机打开 Izuko」,
 *   见 TvRemoteLink.followFront); 电视上的二维码弹窗开着时这台手机怎么办 (每次询问 / 自动关闭 / 保持显示, 见 TouchPhoneLaunchQrBanner); 断开;
 * - 绑定过的电视 ([TvRemoteLink.known], 最近用过的在前): 点一台换过去, 垃圾桶删掉;
 * - 「扫码添加电视」: 同动作面板里的连接页 (扫码或输入控制台地址), 连上的那台排到最前并成为当前电视.
 *
 * 长按当前电视那张卡或绑定过的一台, 复制它的控制台地址 (完整的 `http://IP:端口/token/`, 能直接在浏览器里打开或贴进连接页).
 */
@Composable
internal fun TouchPhoneTvPage(onDismiss: () -> Unit) {
    // 配色同「我的」页 (浅色下是海报墙那套灰阶): 从「我的」、动作面板、播放器哪一处打开都是同一个样子
    TvDetailsTheme { TouchPhoneTvPanel(onDismiss) }
}

@Composable
private fun TouchPhoneTvPanel(onDismiss: () -> Unit) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val target by link.target.collectAsState()
    val known by link.known.collectAsState()
    val scope = rememberCoroutineScope()
    val navigator = LocalNavigator.current
    var adding by remember { mutableStateOf(false) }
    // 当前这台连不连得上: null = 正在读
    var reachable by remember { mutableStateOf<Boolean?>(null) }
    // 连得上但电视上的 Izuko 太旧 (完整的播放状态里没有设备名, 遥控用的接口是同一版加的)
    var outdated by remember { mutableStateOf(false) }
    val copyAddress = rememberCopyConsoleAddress()
    val appState = rememberTvAppState()
    val front = rememberTouchPhoneTvFront()
    val currentRoot = target?.root
    LaunchedEffect(currentRoot) {
        reachable = null
        outdated = false
        val root = currentRoot ?: return@LaunchedEffect
        val snapshot = link.console(root).player(previous = null)
        reachable = snapshot != null
        outdated = snapshot != null && snapshot.content["device"] == null
        // 顺手记上电视报的名字 (绑定的时候是旧版电视、后来升级了的那种)
        (snapshot?.content?.get("device") as? JsonPrimitive)?.contentOrNull?.let { link.updateName(root, it) }
    }

    // 从底下升起的面板 (手机上 AniCenteredPanelDialog 画成底部面板), 同常见的投屏面板
    AniCenteredPanelDialog(onDismissRequest = onDismiss, title = { Text(stringResource(Lang.touch_phone_tv_title)) }) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionLabel(stringResource(Lang.touch_phone_tv_current))
            val t = target
            val current = known.firstOrNull { it.root == t?.root }
            Group {
                if (t == null) {
                    Text(
                        stringResource(Lang.touch_phone_remote_not_connected),
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val host = current?.host ?: t.root
                    Row(
                        Modifier.fillMaxWidth()
                            .pointerInput(t.root) { detectTapGestures(onLongPress = { copyAddress(t.root) }) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                current?.name?.ifBlank { null } ?: host,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                when {
                                    reachable == null -> stringResource(Lang.touch_phone_remote_checking, host)
                                    reachable == false -> stringResource(Lang.touch_phone_remote_unreachable_short, host)
                                    outdated -> stringResource(Lang.touch_phone_remote_tv_outdated)
                                    else -> stringResource(Lang.touch_phone_remote_connected, host)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (reachable == false || outdated) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // 电视上没在显示 Izuko 时点了切过去 (三态同网页控制台), 在显示时变灰
                        if (reachable == true && !outdated) TouchPhoneTvFrontButton(appState, front)
                    }
                    // 电视上没在显示 Izuko: 那句说明 (同动作面板那一行)
                    if (appState?.away == true) {
                        Text(
                            tvAwayText(appState),
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Divider()
                    // 在应用里打开这台电视的 Web 控制台 (见 TouchPhoneWebConsolePage)
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                onDismiss()
                                navigator.navigate(NavRoutes.TvWebConsole)
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(Lang.touch_phone_web_console), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(Lang.touch_phone_web_console_summary),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Divider()
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(Lang.touch_phone_remote_title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Switch(checked = t.enabled, onCheckedChange = { enabled -> scope.launch { link.setEnabled(enabled) } })
                    }
                    Divider()
                    TextButton(onClick = { scope.launch { link.disconnect() } }, Modifier.padding(horizontal = 4.dp)) {
                        Text(stringResource(Lang.touch_phone_remote_disconnect), color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (known.isNotEmpty()) {
                SectionLabel(stringResource(Lang.touch_phone_tv_known))
                Group {
                    known.forEachIndexed { index, tv ->
                        if (index > 0) Divider()
                        KnownTvRow(
                            tv,
                            inUse = tv.root == t?.root,
                            onClick = { if (tv.root != t?.root) scope.launch { link.switchTo(tv.root) } },
                            onForget = { scope.launch { link.forget(tv.root) } },
                            onLongClick = { copyAddress(tv.root) },
                        )
                    }
                }
            }

            FilledTonalButton(onClick = { adding = true }, Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, Modifier.padding(end = 8.dp))
                Text(stringResource(Lang.touch_phone_tv_add))
            }
        }
    }
    if (adding) TouchPhoneRemoteConnectDialog(link, onDismiss = { adding = false })
}

/** 绑定过的一台: 名字 (没报名字的写地址) 与地址, 正在用的那台带勾; 点了换过去, 长按复制控制台地址, 垃圾桶删掉. */
@Composable
private fun KnownTvRow(tv: KnownTv, inUse: Boolean, onClick: () -> Unit, onForget: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(tv.name.ifBlank { tv.host }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 第二行: 有名字时写地址 (没名字时第一行就是地址, 不重复), 正在用的那台再写「正在使用」
            val detail = listOfNotNull(
                tv.host.takeIf { tv.name.isNotBlank() },
                if (inUse) stringResource(Lang.touch_phone_tv_in_use) else null,
            ).joinToString(" · ")
            if (detail.isNotEmpty()) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (inUse) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (inUse) Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        IconButton(onClick = onForget) {
            Icon(Icons.Rounded.Delete, contentDescription = stringResource(Lang.touch_phone_tv_forget))
        }
    }
}

/** 复制控制台地址 (长按时): 震一下, 写进剪贴板, 提示「已复制 Web 控制台地址」(同动作面板里点地址). */
@Composable
private fun rememberCopyConsoleAddress(): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val toaster = LocalToaster.current
    val haptic = LocalHapticFeedback.current
    val copied = stringResource(Lang.tv_remote_address_copied)
    val scope = rememberCoroutineScope()
    return { root ->
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch {
            clipboard.setClipEntryText(root)
            toaster.toast(copied)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 4.dp, top = 8.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column { content() }
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}
