/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.ui.foundation.tv.tvWebConsoleAvailable
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_remote_control_title
import me.him188.ani.app.ui.lang.tv_remote_qr_hint
import me.him188.ani.app.ui.lang.tv_remote_qr_ip_changed_hint
import me.him188.ani.app.ui.remote.RemoteAddressText
import me.him188.ani.app.ui.remote.RemoteConnectionStatus
import me.him188.ani.app.ui.remote.RemoteQrCode
import me.him188.ani.app.ui.remote.RemoteTroubleshootHint
import me.him188.ani.app.ui.remote.TvRemoteControl
import org.jetbrains.compose.resources.stringResource

/**
 * 手机上 (isTouchPhone) 的动作面板 (按住常驻条打开, 电视与平板的那一版见 TvMainScreenLayout 的 TvActionPanelDialog): 从常驻条长出来的面板 (见 [TouchPhoneMorphPanel]),
 * 从上往下几块, 都是状态, 不写标题. 与电视面板共有的几块用的是同一份 (焦点不接):
 * - 后台任务 ([TvBackgroundTaskSlot]: 下载新版本、搬缓存、放入片库等, 同电视面板顶上那一格; 没有任务时不画)。
 * - 播放到电视: 连没连电视、开没开遥控模式; 电视上没在显示 Izuko 时上面多一行提示与「打开 Izuko」(见 [TouchPhonePanelRemote])。
 * - 播放卡片 ([TvActionPanelPlaybackCard], 三态同电视面板): 正在播放 / 接下来播放 / 空; 点了进播放页, 右端 ✕ 关掉会话或 ▶ 在后台准备。
 * - 网络 ([TvServiceConnectivityRow], 同电视面板那一行, 占满宽度、放不下时横滑)。
 * - Web 控制台: 横排, 码在左 (点码在本机打开控制台), 右边标题与连接状态、说明、地址 (各部分同电视面板那张码卡); iOS 上没有控制台, 不画。
 * 关掉会话、在后台准备、重新检测改的是面板自己显示的东西, 不关面板; 进播放页先关面板, 面板里开的东西跳了页 (导航栈顶换了) 面板也收起。
 */
@Composable
fun TouchPhoneActionPanel(
    navigator: AniNavigator,
    playback: PlaybackSessionEntry,
    onDismissRequest: () -> Unit,
) {
    val connectivity = viewModel { TvServiceConnectivityState() }
    // 「继续」(搬缓存等停播时) 关的就是这里的会话, 同电视面板
    val backgroundTasks = rememberTvBackgroundTasks(closePlayer = if (playback.session != null) ({ playback.close() }) else null)
    val refreshFocus = remember { FocusRequester() }
    // 从常驻条长出来 (长按它开的), 别处叫出来的从常驻条的位置长出来, 见 TouchPhoneMorphPanel
    TouchPhoneMorphPanel(onDismissRequest = onDismissRequest) { dismiss ->
        // 面板里开的东西跳了页 (如「电视」页里点了 Web 控制台): 面板跟着收起, 不留在新的那一页上面
        LaunchedEffect(navigator) {
            snapshotFlow { runCatching { navigator.backStack.lastOrNull() }.getOrNull() }.drop(1).collect { dismiss() }
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(TOUCH_PHONE_PANEL_PADDING),
            verticalArrangement = Arrangement.spacedBy(TOUCH_PHONE_PANEL_SECTION_GAP),
        ) {
            // 后台任务那一格 (没有任务时什么都不画, 不占这一段的间距)
            TvBackgroundTaskSlot(backgroundTasks, onFocused = { _, _ -> }, onFocusedRowGone = {}, bottomGap = 0.dp)
            // 播放到电视在卡片上面 (电视上没在显示 Izuko 时它上面还有一行提示)
            TouchPhonePanelRemote()
            TvActionPanelPlaybackCard(navigator, playback, dismiss)
            TvServiceConnectivityRow(
                state = connectivity,
                onFocused = {},
                onOpenProxySettings = {
                    dismiss()
                    navigator.navigateSettings(SettingsTab.PROXY)
                },
                refreshFocusRequester = refreshFocus,
                refreshFocusProperties = {},
                fillWidth = true,
            )
            if (tvWebConsoleAvailable) TouchPhonePanelConsole()
        }
    }
}

/**
 * Web 控制台那一块, 横排: 码在左 (点码在本机打开控制台, 同电视面板的码卡), 右边标题与连接状态、说明 (连不上时多一句排查)、地址。
 * 不画底板, 码自带浅底。
 */
@Composable
private fun TouchPhonePanelConsole() {
    val url by TvRemoteControl.url.collectAsState()
    val hostChanged by TvRemoteControl.hostChanged.collectAsState()
    val phoneConnected by TvRemoteControl.phoneConnected.collectAsState()
    LaunchedEffect(Unit) { TvRemoteControl.refreshAddress() }
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        RemoteQrCode(url, TOUCH_PHONE_PANEL_QR_SIZE, TOUCH_PHONE_PANEL_QR_QUIET_ZONE)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Lang.tv_remote_control_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                RemoteConnectionStatus(url, hostChanged, phoneConnected, MaterialTheme.typography.labelMedium)
            }
            Text(
                stringResource(if (hostChanged) Lang.tv_remote_qr_ip_changed_hint else Lang.tv_remote_qr_hint),
                style = MaterialTheme.typography.bodySmall,
                color = if (hostChanged) colors.error else colors.onSurfaceVariant,
            )
            if (url != null && !phoneConnected && !hostChanged) {
                RemoteTroubleshootHint(MaterialTheme.typography.labelSmall)
            }
            url?.let { RemoteAddressText(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurface) }
        }
    }
}

private val TOUCH_PHONE_PANEL_SECTION_GAP = 18.dp

/** 面板里内容离卡片边的距离 (同原来底部面板的左右留白). */
private val TOUCH_PHONE_PANEL_PADDING = 20.dp

/** 控制台码的边长与四周留白 (码自带的浅底)。 */
private val TOUCH_PHONE_PANEL_QR_SIZE = 112.dp
private val TOUCH_PHONE_PANEL_QR_QUIET_ZONE = 10.dp
