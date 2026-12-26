/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveService
import me.him188.ani.app.domain.mediasource.clouddrive.WebDavSources
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniPanelCloseButton
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_media_source_add_button
import me.him188.ani.app.ui.lang.touch_settings_drive_logged_in
import me.him188.ani.app.ui.lang.touch_settings_drive_login_failed
import me.him188.ani.app.ui.lang.touch_settings_drive_password
import me.him188.ani.app.ui.lang.touch_settings_drive_username
import me.him188.ani.app.ui.lang.touch_settings_webdav_added
import me.him188.ani.app.ui.lang.touch_settings_webdav_default_name
import me.him188.ani.app.ui.lang.touch_settings_webdav_failed
import me.him188.ani.app.ui.lang.touch_settings_webdav_name
import me.him188.ani.app.ui.lang.touch_settings_webdav_name_description
import me.him188.ani.app.ui.lang.touch_settings_webdav_url
import me.him188.ani.app.ui.lang.touch_settings_webdav_url_description
import me.him188.ani.app.ui.lang.touch_settings_webdav_url_invalid
import me.him188.ani.app.ui.lang.tv_settings_drive_webdav_add
import me.him188.ani.app.ui.lang.webdav_manage_login
import org.jetbrains.compose.resources.stringResource
import kotlin.coroutines.cancellation.CancellationException

/*
 * 网盘账号的两个表单 (触屏的数据源管理用; 电视上在手机控制台里填): 加一台 WebDAV 服务器、用账号密码登录网盘.
 */

internal object DriveAccountFormTestTags {
    const val CONFIRM = "drive_account_confirm"
    fun field(index: Int) = "drive_account_field_$index"
}

/**
 * 加一台 WebDAV 服务器 (NAS): 名字、地址、账号密码. 添加时用填的账号密码列一次根目录核对 (同控制台);
 * 地址不对、连不上或账号密码不对时不留下数据源, 提示原因, 表单不关. 媒体文件夹不选时按整个服务器找.
 */
@Composable
fun WebDavServerAddDialog(onDismissRequest: () -> Unit) {
    val toaster = LocalToaster.current
    DriveAccountFormDialog(
        title = stringResource(Lang.tv_settings_drive_webdav_add),
        fields = listOf(
            DriveAccountField(stringResource(Lang.touch_settings_webdav_name), stringResource(Lang.touch_settings_webdav_name_description), required = false),
            DriveAccountField(stringResource(Lang.touch_settings_webdav_url), stringResource(Lang.touch_settings_webdav_url_description), KeyboardType.Uri),
            DriveAccountField(stringResource(Lang.touch_settings_drive_username), type = KeyboardType.Ascii),
            DriveAccountField(stringResource(Lang.touch_settings_drive_password), type = KeyboardType.Password),
        ),
        confirmText = stringResource(Lang.settings_media_source_add_button),
        onConfirm = { (name, url, username, password) -> addWebDavServer(name, url, username, password, toast = { toaster.toast(it) }) },
        onDismissRequest = onDismissRequest,
    )
}

/** 用账号密码登录网盘 [service] (如 WebDAV 服务器); 登录失败时提示原因, 表单不关. */
@Composable
fun CloudDrivePasswordLoginDialog(service: CloudDriveService, onDismissRequest: () -> Unit) {
    val toaster = LocalToaster.current
    val title = service.protocol.displayName(Locale.current.toLanguageTag())
    DriveAccountFormDialog(
        title = title,
        fields = listOf(
            DriveAccountField(stringResource(Lang.touch_settings_drive_username), type = KeyboardType.Ascii),
            DriveAccountField(stringResource(Lang.touch_settings_drive_password), type = KeyboardType.Password),
        ),
        confirmText = stringResource(Lang.webdav_manage_login),
        onConfirm = { (username, password) ->
            try {
                service.loginWithPassword(username.trim(), password)
                toaster.toast(getStringOffMain(Lang.touch_settings_drive_logged_in, title))
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toaster.toast(getStringOffMain(Lang.touch_settings_drive_login_failed, e.message ?: e::class.simpleName.orEmpty()))
                false
            }
        },
        onDismissRequest = onDismissRequest,
    )
}

/** 表单的一格: 标题、下面的说明, [required] 的没填时按不了确认. 密码打码 (有的服务器允许密码为空, 不强求). */
internal class DriveAccountField(
    val label: String,
    val hint: String? = null,
    val type: KeyboardType = KeyboardType.Text,
    val required: Boolean = type != KeyboardType.Password,
)

/** 填账号的面板. 有输入框, 点外面不关; 点确认时 [onConfirm] 按 [fields] 的先后拿到填的字 (在后台跑), 它返回 true 才关. */
@Composable
internal fun DriveAccountFormDialog(
    title: String,
    fields: List<DriveAccountField>,
    confirmText: String,
    onConfirm: suspend (values: List<String>) -> Boolean,
    onDismissRequest: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val values = remember { mutableStateListOf<String>().apply { fields.forEach { _ -> add("") } } }
    var confirming by remember { mutableStateOf(false) }
    AniCenteredPanelDialog(
        onDismissRequest,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f))
                AniPanelCloseButton(onDismissRequest, Modifier.padding(start = 12.dp))
            }
        },
        heightFraction = null,
        maxWidth = 560.dp,
        dismissOnClickOutside = false,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            fields.forEachIndexed { index, field ->
                OutlinedTextField(
                    values[index],
                    { values[index] = it },
                    Modifier.fillMaxWidth().testTag(DriveAccountFormTestTags.field(index)),
                    label = { Text(field.label) },
                    supportingText = field.hint?.let { { Text(it) } },
                    singleLine = true,
                    visualTransformation = if (field.type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = field.type,
                        autoCorrectEnabled = field.type == KeyboardType.Text,
                        imeAction = if (index == fields.lastIndex) ImeAction.Done else ImeAction.Next,
                    ),
                )
            }
            FilledTonalButton(
                onClick = {
                    scope.launch {
                        confirming = true
                        try {
                            if (withContext(Dispatchers.Default) { onConfirm(values.toList()) }) onDismissRequest()
                        } finally {
                            confirming = false
                        }
                    }
                },
                Modifier.fillMaxWidth().testTag(DriveAccountFormTestTags.CONFIRM),
                enabled = !confirming && fields.withIndex().all { (index, field) -> !field.required || values[index].isNotBlank() },
            ) {
                if (confirming) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(confirmText)
            }
        }
    }
}

private suspend fun addWebDavServer(name: String, url: String, username: String, password: String, toast: (String) -> Unit): Boolean {
    val protocol = try {
        WebDavSources.newProtocol(name.trim().ifEmpty { getStringOffMain(Lang.touch_settings_webdav_default_name) }, url)
    } catch (_: IllegalArgumentException) {
        toast(getStringOffMain(Lang.touch_settings_webdav_url_invalid))
        return false
    }
    val manager = GlobalKoin.get<MediaSourceManager>()
    try {
        WebDavSources.add(manager, protocol)
        try {
            GlobalKoin.get<CloudDriveRegistry>().serviceFor(protocol).loginWithPassword(username.trim(), password)
        } catch (e: Throwable) {
            withContext(NonCancellable) { WebDavSources.remove(manager, protocol.id) }
            throw e
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        toast(getStringOffMain(Lang.touch_settings_webdav_failed, e.message ?: e::class.simpleName.orEmpty()))
        return false
    }
    toast(getStringOffMain(Lang.touch_settings_webdav_added, protocol.name))
    return true
}
