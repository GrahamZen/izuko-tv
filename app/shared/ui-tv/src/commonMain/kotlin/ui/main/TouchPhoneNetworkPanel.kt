/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_network_checking
import me.him188.ani.app.ui.lang.touch_phone_network_failed
import me.him188.ani.app.ui.lang.touch_phone_network_latency
import me.him188.ani.app.ui.lang.touch_phone_network_recheck
import me.him188.ani.app.ui.lang.touch_phone_network_settings
import org.jetbrains.compose.resources.stringResource

/** 网络那一页用的连通检测: 整个进程一份 (从头像面板进来几次都接着上次的结果)。 */
internal object TouchPhoneNetwork {
    val connectivity: TvServiceConnectivityState by lazy { TvServiceConnectivityState() }
}

/**
 * 头像面板里的「网络」那一页 (同「电视」那一页, 在头像面板里翻过来, 左上返回回到账户): 正在跑的后台任务 (下载新版本、搬缓存、导入收藏等, 没有时不画),
 * 下面一组各项服务, 每行名字与这一轮的延迟 (没通写「连不上」, 测着写「检测中…」); 行按下去有按下的样子, 点了不做什么。
 * 最下面一组: 重新检测 (测着时转圈、点不动)、网络设置 (设置里的代理与线路那一页, 先关掉面板)。翻到这一页时照规矩决定要不要自动测 ([TvServiceConnectivityState.maybeAutoRun])。
 */
@Composable
internal fun TouchPhoneNetworkPanelContent(navigator: AniNavigator, onDismiss: () -> Unit) {
    val state = TouchPhoneNetwork.connectivity
    LaunchedEffect(state) { state.maybeAutoRun() }
    val backgroundTasks = rememberTvBackgroundTasks(closePlayer = null)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (backgroundTasks.isNotEmpty()) {
            TvBackgroundTaskSlot(backgroundTasks, onFocused = { _, _ -> }, onFocusedRowGone = {}, bottomGap = 0.dp)
        }
        AccountGroup {
            state.probes.forEachIndexed { index, probe ->
                if (index > 0) AccountDivider()
                NetworkProbeRow(probe)
            }
        }
        AccountGroup {
            NetworkActionRow(
                title = stringResource(Lang.touch_phone_network_recheck),
                enabled = !state.running,
                onClick = { state.refresh() },
            ) {
                if (state.running) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, Modifier.size(20.dp))
                }
            }
            AccountDivider()
            NetworkActionRow(
                title = stringResource(Lang.touch_phone_network_settings),
                enabled = true,
                onClick = {
                    onDismiss()
                    navigator.navigateSettings(SettingsTab.PROXY)
                },
            ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, Modifier.size(20.dp))
            }
        }
    }
}

/** 一项服务: 左边状态 (通 / 没通 / 测着), 名字, 右边延迟或「连不上」「检测中…」。按下去有按下的样子, 点了不做什么。 */
@Composable
private fun NetworkProbeRow(item: TvServiceProbeState) {
    val colors = MaterialTheme.colorScheme
    val failedColor = when (item.probe.tier) {
        TvServiceTier.Required -> colors.error
        TvServiceTier.Degraded -> colors.tertiary
        TvServiceTier.Optional -> colors.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth()
            .clickable(remember { MutableInteractionSource() }, LocalIndication.current, onClick = {})
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
            when (item.result) {
                TvServiceProbeResult.Pending -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                TvServiceProbeResult.Ok -> Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = NETWORK_OK)
                TvServiceProbeResult.Failed -> Icon(Icons.Rounded.Error, contentDescription = null, tint = failedColor)
            }
        }
        Text(
            probeLabel(item.probe.id),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val latency = item.latency
        Text(
            when (item.result) {
                TvServiceProbeResult.Pending -> stringResource(Lang.touch_phone_network_checking)
                TvServiceProbeResult.Failed -> stringResource(Lang.touch_phone_network_failed)
                TvServiceProbeResult.Ok -> latency?.let { stringResource(Lang.touch_phone_network_latency, it.inWholeMilliseconds.toString()) }.orEmpty()
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (item.result == TvServiceProbeResult.Failed) failedColor else colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 下面那一组的一行: 左边图标, 名字 (强调色); 按不了时变淡。 */
@Composable
private fun NetworkActionRow(title: String, enabled: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val color = MaterialTheme.colorScheme.primary.let { if (enabled) it else it.copy(alpha = 0.5f) }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides color) { icon() }
        }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = color, maxLines = 1)
    }
}

/** 通的那颗勾用固定的绿 (同电视面板那一行, 主题色可换, 见 TvServiceConnectivityRow)。 */
private val NETWORK_OK = Color(0xFF43A047)
