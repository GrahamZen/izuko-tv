/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.him188.ani.app.data.models.preference.CloudDrivePlaybackMode
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.TouchSwitch
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_app_fallback
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_cookie_failed
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_expired
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_login_cookie
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_login_cookie_description
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_login_qr
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_logout
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_transcode
import me.him188.ani.app.ui.lang.settings_media_cloud_drive_transcode_description
import me.him188.ani.app.ui.lang.settings_media_source_cancel
import me.him188.ani.app.ui.lang.source_manage_drive_logged_in
import me.him188.ani.app.ui.lang.source_manage_drive_scan_again
import me.him188.ani.app.ui.lang.source_manage_drives_none
import me.him188.ani.app.ui.lang.tv_settings_drive_not_logged_in
import me.him188.ani.app.ui.lang.webdav_manage_login
import me.him188.ani.app.ui.settings.tabs.media.CloudDriveGroupState
import me.him188.ani.app.ui.settings.tabs.media.CloudDrivePasswordLoginDialog
import me.him188.ani.app.ui.settings.tabs.media.CloudDriveQrLoginDialog
import org.jetbrains.compose.resources.stringResource

/** 「网盘」: 每个网盘一张卡片. 自己加的 WebDAV 与本地文件夹在「本地」([LocalSourcesTab]). */
@Composable
internal fun DrivesTab(drives: List<CloudDriveGroupState>, contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    TouchPhoneStatusBarScrollToTop(listState)
    LazyColumn(modifier.fillMaxSize(), listState, contentPadding = contentPadding, flingBehavior = tvTouchFlingBehavior()) {
        if (drives.isEmpty()) item(key = "empty") {
            Text(
                stringResource(Lang.source_manage_drives_none),
                Modifier.padding(horizontal = SourceManageEdge, vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(drives, key = { it.driveId }) { DriveCard(it) }
    }
}

/** 一个网盘: 登录的账号与档位、转码播放、退出登录; 没登录或登录失效时扫码、填 Cookie (或账号密码) */
@Composable
private fun DriveCard(state: CloudDriveGroupState) {
    val account by state.account.collectAsStateWithLifecycle()
    val expired by state.loginExpired.collectAsStateWithLifecycle()
    val qrLogin by state.qrLogin.collectAsStateWithLifecycle()
    val cookieError by state.cookieError.collectAsStateWithLifecycle()
    val protocol = state.protocol
    val language = Locale.current.toLanguageTag()
    val name = protocol.displayName(language)
    val appName = protocol.login.qr?.appName?.ifBlank { null } ?: stringResource(Lang.settings_media_cloud_drive_app_fallback, name)
    var cookieDialog by remember { mutableStateOf(false) }
    var passwordDialog by remember { mutableStateOf(false) }

    LaunchedEffect(account.isLoggedIn) { if (account.isLoggedIn) state.refreshAccount() }

    val tier = protocol.tierOf(account.tier)?.displayLabel(language)
    SourceManageCard(
        Icons.Rounded.Cloud,
        name,
        status = when {
            !account.isLoggedIn -> stringResource(Lang.tv_settings_drive_not_logged_in)
            expired -> stringResource(Lang.settings_media_cloud_drive_expired)
            else -> listOfNotNull(stringResource(Lang.source_manage_drive_logged_in), account.nickname.ifBlank { null }, tier?.ifBlank { null }).joinToString(" · ")
        },
        statusColor = when {
            !account.isLoggedIn -> MaterialTheme.colorScheme.onSurfaceVariant
            expired -> MaterialTheme.colorScheme.error
            else -> sourceManageOkColor()
        },
    ) {
        if (account.isLoggedIn && protocol.supportsTranscoded) {
            val transcoded = account.playbackMode == CloudDrivePlaybackMode.TRANSCODED
            SourceManageRow(
                stringResource(Lang.settings_media_cloud_drive_transcode),
                subtitle = stringResource(Lang.settings_media_cloud_drive_transcode_description),
                onClick = { state.setTranscoded(!transcoded) },
                trailing = { TouchSwitch(transcoded, state::setTranscoded) },
            )
        }
        SourceManageCardButtons {
            if (!account.isLoggedIn || expired) {
                if (protocol.supportsPasswordLogin) {
                    SourceManageCardButton(stringResource(Lang.webdav_manage_login), { passwordDialog = true })
                } else {
                    if (protocol.login.qr != null) SourceManageCardButton(stringResource(if (expired) Lang.source_manage_drive_scan_again else Lang.settings_media_cloud_drive_login_qr), state::startQrLogin)
                    SourceManageCardButton(stringResource(Lang.settings_media_cloud_drive_login_cookie), { cookieDialog = true })
                }
            }
            if (account.isLoggedIn) SourceManageCardButton(stringResource(Lang.settings_media_cloud_drive_logout), state::logout, destructive = true)
        }
        cookieError?.takeIf { !account.isLoggedIn || expired }?.let {
            Text(
                stringResource(Lang.settings_media_cloud_drive_cookie_failed, it),
                Modifier.padding(horizontal = SourceManageEdge).padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    if (cookieDialog) DriveCookieDialog(
        description = protocol.login.cookieHint.ifBlank { null } ?: stringResource(Lang.settings_media_cloud_drive_login_cookie_description, name),
        onConfirm = {
            cookieDialog = false
            state.loginWithCookie(it)
        },
        onDismissRequest = { cookieDialog = false },
    )
    if (passwordDialog) CloudDrivePasswordLoginDialog(state.service, onDismissRequest = { passwordDialog = false })
    qrLogin?.let { login ->
        CloudDriveQrLoginDialog(
            state = login,
            driveName = name,
            appName = appName,
            mobileOpen = protocol.login.qr?.mobileOpen,
            onRefresh = state::startQrLogin,
            onDismiss = state::dismissQrLogin,
        )
    }
}

@Composable
private fun DriveCookieDialog(description: String, onConfirm: (String) -> Unit, onDismissRequest: () -> Unit) {
    var cookie by remember { mutableStateOf("") }
    AniAlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(Lang.settings_media_cloud_drive_login_cookie)) },
        text = {
            OutlinedTextField(
                cookie,
                { cookie = it },
                Modifier.fillMaxWidth(),
                supportingText = { Text(description) },
                textStyle = MaterialTheme.typography.bodySmall,
                minLines = 3,
                maxLines = 6,
            )
        },
        confirmButton = {
            AniTextButton(onClick = { onConfirm(cookie.trim()) }, enabled = cookie.isNotBlank()) { Text(stringResource(Lang.webdav_manage_login)) }
        },
        dismissButton = { AniTextButton(onClick = onDismissRequest) { Text(stringResource(Lang.settings_media_source_cancel)) } },
    )
}
