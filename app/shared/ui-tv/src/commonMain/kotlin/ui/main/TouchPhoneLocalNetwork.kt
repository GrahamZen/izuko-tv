/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import me.him188.ani.app.platform.platformLocalNetworkAccess
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_local_network_open_settings
import org.jetbrains.compose.resources.stringResource

/**
 * 系统拦着这台手机连局域网 (iPhone 的「本地网络」权限被拒, 见 TvRemoteLink.localNetworkDenied) 时, 「无法连接」那几处 (「电视」面板、
 * 播放页视频框、连电视那一页) 放的「打开设置」: 开系统设置里本应用那一页, 「本地网络」开关在那里。
 */
@Composable
internal fun LocalNetworkSettingsButton() {
    FilledTonalButton(onClick = { platformLocalNetworkAccess?.openSettings() }) {
        Text(stringResource(Lang.touch_phone_local_network_open_settings))
    }
}
