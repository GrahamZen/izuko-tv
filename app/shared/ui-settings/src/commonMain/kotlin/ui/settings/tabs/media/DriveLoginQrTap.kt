/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import me.him188.ani.app.domain.mediasource.clouddrive.DriveMobileOpen
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_qr_open_app_failed
import org.jetbrains.compose.resources.stringResource

/**
 * 点网盘登录码 ([qrContent]) 做的事, 交给 `QrCodeImage(onTap = ...)`: 触屏上 (平板模式) 依次试着唤起这台设备上的网盘 App
 * ([DriveMobileOpen.androidLinks]), 在 App 里确认登录; 一个都唤不起 (没装) 时提示用手机扫. 码的内容本身是普通网页地址,
 * 直接打开会被浏览器接走, 登不上.
 *
 * 不在触屏上、或协议没给唤起链接时为 null: 码只给手机扫.
 */
@Composable
fun rememberDriveLoginQrTap(qrContent: String, mobileOpen: DriveMobileOpen?, appName: String): (() -> Unit)? {
    val links = if (LocalTvTouchInputEnabled.current) mobileOpen?.androidLinks(qrContent).orEmpty() else emptyList()
    val uriHandler = LocalUriHandler.current
    val toaster = LocalToaster.current
    val openFailed = stringResource(Lang.settings_media_cloud_drive_qr_open_app_failed, appName)
    return remember(links, uriHandler, toaster, openFailed) {
        if (links.isEmpty()) {
            null
        } else {
            {
                val opened = links.any { link -> runCatching { uriHandler.openUri(link) }.isSuccess }
                if (!opened) toaster.toast(openFailed)
            }
        }
    }
}
