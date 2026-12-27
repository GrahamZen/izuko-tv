/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.oauth

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.tv.LocalPairedDeviceLogin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.login_paired_device_title
import org.jetbrains.compose.resources.stringResource

/**
 * 登录页的「用已登录的设备登录」: 另一台设备上的 Izuko 已登录时用它登录 (docs/contributing/code/tv-sync.md「帮对方登录」).
 * 没有「电视」面板的端 (桌面版) 不画. 经第三方镜像时多半帮不上, 调用处不放.
 */
@Composable
internal fun PairedDeviceLoginButton(modifier: Modifier = Modifier) {
    val login = LocalPairedDeviceLogin.current ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier) {
        Icon(Icons.Rounded.Devices, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(Lang.login_paired_device_title))
    }
    if (open) login { open = false }
}
