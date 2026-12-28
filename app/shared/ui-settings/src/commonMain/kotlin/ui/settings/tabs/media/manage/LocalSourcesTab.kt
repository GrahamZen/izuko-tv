/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.settings.tabs.media.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveService
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderAccess
import me.him188.ani.app.domain.mediasource.clouddrive.LocalFolderDrive
import me.him188.ani.app.domain.mediasource.clouddrive.WebDav
import me.him188.ani.app.domain.mediasource.clouddrive.WebDavSources
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tv.TouchSwitch
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniPanelCloseButton
import me.him188.ani.app.ui.foundation.widgets.AniPanelInnerBackHandler
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.platformBackIcon
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.settings_account_logout
import me.him188.ani.app.ui.lang.settings_media_source_delete_confirm
import me.him188.ani.app.ui.lang.source_manage_depth_value
import me.him188.ani.app.ui.lang.source_manage_disabled
import me.him188.ani.app.ui.lang.source_manage_enable_source
import me.him188.ani.app.ui.lang.source_manage_local_connected
import me.him188.ani.app.ui.lang.source_manage_local_edit
import me.him188.ani.app.ui.lang.source_manage_local_folder
import me.him188.ani.app.ui.lang.source_manage_local_folder_delete
import me.him188.ani.app.ui.lang.source_manage_local_folder_delete_button
import me.him188.ani.app.ui.lang.source_manage_local_folder_delete_confirm
import me.him188.ani.app.ui.lang.source_manage_local_folders_empty
import me.him188.ani.app.ui.lang.source_manage_local_grant
import me.him188.ani.app.ui.lang.source_manage_local_grant_adb
import me.him188.ani.app.ui.lang.source_manage_local_granted
import me.him188.ani.app.ui.lang.source_manage_local_intro
import me.him188.ani.app.ui.lang.source_manage_local_need_all_files
import me.him188.ani.app.ui.lang.source_manage_local_need_storage
import me.him188.ani.app.ui.lang.source_manage_local_none
import me.him188.ani.app.ui.lang.source_manage_local_none_webdav
import me.him188.ani.app.ui.lang.source_manage_local_not_granted
import me.him188.ani.app.ui.lang.touch_settings_webdav_name
import me.him188.ani.app.ui.lang.touch_settings_webdav_url
import me.him188.ani.app.ui.lang.tv_settings_drive_not_logged_in
import me.him188.ani.app.ui.lang.webdav_manage_account
import me.him188.ani.app.ui.lang.webdav_manage_delete
import me.him188.ani.app.ui.lang.webdav_manage_delete_confirm
import me.him188.ani.app.ui.lang.webdav_manage_depth
import me.him188.ani.app.ui.lang.webdav_manage_depth_hint
import me.him188.ani.app.ui.lang.webdav_manage_folder_choose
import me.him188.ani.app.ui.lang.webdav_manage_folder_pick_title
import me.him188.ani.app.ui.lang.webdav_manage_folder_up
import me.him188.ani.app.ui.lang.webdav_manage_folders
import me.him188.ani.app.ui.lang.webdav_manage_folders_add
import me.him188.ani.app.ui.lang.webdav_manage_folders_empty
import me.him188.ani.app.ui.lang.webdav_manage_folders_remove
import me.him188.ani.app.ui.lang.webdav_manage_login
import me.him188.ani.app.ui.lang.webdav_manage_save
import me.him188.ani.app.ui.lang.webdav_manage_save_hint
import me.him188.ani.app.ui.settings.tabs.media.CloudDrivePasswordLoginDialog
import me.him188.ani.app.ui.settings.tabs.media.DriveBrowserList
import me.him188.ani.app.ui.settings.tabs.media.rememberDriveBrowserState
import org.jetbrains.compose.resources.stringResource

/**
 * 「本地」: 自己加的本地文件夹 (安卓才有, 见 [LocalFolderAccess]) 与 WebDAV 服务器, 一个一张卡片.
 *
 * @param scope 改它们用的, 离开页面也做完
 * @param isEnabled 它的数据源开着没有
 */
@Composable
internal fun LocalSourcesTab(
    drives: List<CloudDriveService>,
    access: LocalFolderAccess?,
    manager: MediaSourceManager,
    registry: CloudDriveRegistry,
    scope: CoroutineScope,
    isEnabled: (CloudDriveService) -> Boolean,
    onSetEnabled: (CloudDriveService, Boolean) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    // 去系统设置给了权限回来: 重新看一次
    var granted by remember(access) { mutableStateOf(access?.isGranted() == true) }
    LifecycleResumeEffect(access) {
        granted = access?.isGranted() == true
        onPauseOrDispose {}
    }
    val listState = rememberLazyListState()
    TouchPhoneStatusBarScrollToTop(listState)
    LazyColumn(modifier.fillMaxSize(), listState, contentPadding = contentPadding, flingBehavior = tvTouchFlingBehavior()) {
        item(key = "intro") {
            Text(
                stringResource(
                    when {
                        drives.isNotEmpty() -> Lang.source_manage_local_intro
                        access != null -> Lang.source_manage_local_none
                        else -> Lang.source_manage_local_none_webdav
                    },
                ),
                Modifier.padding(horizontal = SourceManageEdge).padding(bottom = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(drives, key = { it.driveId }) { service ->
            LocalDriveCard(service, access, granted, manager, registry, scope, isEnabled(service), { onSetEnabled(service, it) })
        }
    }
}

@Composable
private fun LocalDriveCard(
    service: CloudDriveService,
    access: LocalFolderAccess?,
    granted: Boolean,
    manager: MediaSourceManager,
    registry: CloudDriveRegistry,
    scope: CoroutineScope,
    enabled: Boolean,
    onSetEnabled: (Boolean) -> Unit,
) {
    val toaster = LocalToaster.current
    val editor = remember(service) { LocalDriveEditor(service, manager, registry, scope, toaster::toast) }
    val account by service.account.collectAsState(null)
    var editing by remember { mutableStateOf(false) }
    var loggingIn by remember { mutableStateOf(false) }
    var pickingFolder by remember { mutableStateOf(false) }
    var grantFailed by remember { mutableStateOf(false) }

    val protocol = editor.protocol
    val local = protocol.isLocalFolder
    val usable = if (local) granted else account?.isLoggedIn == true
    val name = protocol.name
    SourceManageCard(
        if (local) Icons.Rounded.Folder else Icons.Rounded.Dns,
        name,
        status = stringResource(
            when {
                !enabled -> Lang.source_manage_disabled
                local -> if (granted) Lang.source_manage_local_granted else Lang.source_manage_local_not_granted
                usable -> Lang.source_manage_local_connected
                else -> Lang.tv_settings_drive_not_logged_in
            },
        ),
        statusColor = if (enabled && usable) sourceManageOkColor() else MaterialTheme.colorScheme.onSurfaceVariant,
        trailing = {
            val label = stringResource(Lang.source_manage_enable_source, name)
            TouchSwitch(enabled, onSetEnabled, Modifier.semantics { contentDescription = label })
        },
    ) {
        if (local && !granted) {
            CardNote(stringResource(if (access?.allFiles != false) Lang.source_manage_local_need_all_files else Lang.source_manage_local_need_storage))
            if (grantFailed) CardNote(stringResource(Lang.source_manage_local_grant_adb, access?.adbGrantCommand.orEmpty()), error = true)
        }
        CardLabel(stringResource(Lang.webdav_manage_folders))
        if (protocol.library.folders.isEmpty()) {
            CardNote(stringResource(if (local) Lang.source_manage_local_folders_empty else Lang.webdav_manage_folders_empty))
        }
        for (fid in protocol.library.folders) {
            Row(Modifier.fillMaxWidth().padding(start = SourceManageEdge, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    editor.folderPath(fid),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { editor.removeFolder(fid) }, enabled = !editor.busy) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(Lang.webdav_manage_folders_remove),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        var pickingDepth by remember { mutableStateOf(false) }
        SourceManageRow(
            stringResource(Lang.webdav_manage_depth),
            subtitle = stringResource(Lang.webdav_manage_depth_hint),
            onClick = { pickingDepth = true },
            trailing = {
                Box {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Lang.source_manage_depth_value, protocol.library.depth), color = MaterialTheme.colorScheme.primary)
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    DropdownMenu(pickingDepth, onDismissRequest = { pickingDepth = false }) {
                        for (depth in 1..3) DropdownMenuItem(
                            text = { Text(stringResource(Lang.source_manage_depth_value, depth)) },
                            onClick = {
                                pickingDepth = false
                                editor.setDepth(depth)
                            },
                        )
                    }
                }
            },
        )
        SourceManageCardButtons {
            when {
                usable -> SourceManageCardButton(stringResource(Lang.webdav_manage_folders_add), { pickingFolder = true }, enabled = !editor.busy)
                local -> SourceManageCardButton(stringResource(Lang.source_manage_local_grant), { grantFailed = access?.openGrant() != true })
                else -> SourceManageCardButton(stringResource(Lang.webdav_manage_login), { loggingIn = true })
            }
            SourceManageCardButton(stringResource(Lang.source_manage_local_edit), { editing = true })
        }
    }

    if (editing) LocalDriveEditDialog(
        editor,
        accountName = account?.takeIf { it.isLoggedIn && !local }?.let { it.nickname.ifBlank { it.username } },
        onDismissRequest = { editing = false },
    )
    if (loggingIn) CloudDrivePasswordLoginDialog(service, onDismissRequest = { loggingIn = false })
    if (pickingFolder) DriveFolderPickDialog(
        service,
        onPick = {
            pickingFolder = false
            editor.addFolder(it)
        },
        onDismissRequest = { pickingFolder = false },
    )
}

@Composable
private fun CardLabel(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = SourceManageEdge).padding(top = 4.dp, bottom = 2.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CardNote(text: String, error: Boolean = false) {
    Text(
        text,
        Modifier.padding(horizontal = SourceManageEdge, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 改名字与地址 (本地文件夹没有地址)、退出登录、删除. 有输入框, 点外面不关. [accountName] 为 null = 没登录或不用登录. */
@Composable
private fun LocalDriveEditDialog(editor: LocalDriveEditor, accountName: String?, onDismissRequest: () -> Unit) {
    val protocol = editor.protocol
    val local = protocol.isLocalFolder
    val server = if (local) "" else WebDav.serverUrl(protocol)?.toString().orEmpty()
    var name by remember { mutableStateOf(protocol.name) }
    var url by remember { mutableStateOf(server) }
    var confirmingDelete by remember { mutableStateOf(false) }
    AniCenteredPanelDialog(
        onDismissRequest,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Lang.source_manage_local_edit), Modifier.weight(1f))
                AniPanelCloseButton(onDismissRequest, Modifier.padding(start = 12.dp))
            }
        },
        heightFraction = null,
        maxWidth = 560.dp,
        dismissOnClickOutside = false,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Lang.touch_settings_webdav_name)) }, singleLine = true)
            if (!local) OutlinedTextField(
                url,
                { url = it },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(Lang.touch_settings_webdav_url)) },
                supportingText = { Text(stringResource(Lang.webdav_manage_save_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            )
            FilledTonalButton(
                onClick = { editor.save(name, url.takeIf { !local }, onSaved = onDismissRequest) },
                Modifier.fillMaxWidth(),
                enabled = !editor.busy && (name.trim() != protocol.name || url.trim() != server),
            ) { Text(stringResource(Lang.webdav_manage_save)) }
            if (accountName != null) SourceManageRow(
                stringResource(Lang.settings_account_logout),
                edge = 0.dp,
                subtitle = stringResource(Lang.webdav_manage_account, accountName),
                onClick = editor::logout,
            )
            SourceManageRow(
                stringResource(if (local) Lang.source_manage_local_folder_delete else Lang.webdav_manage_delete),
                edge = 0.dp,
                color = MaterialTheme.colorScheme.error,
                onClick = { confirmingDelete = true },
            )
        }
    }
    if (confirmingDelete) SourceManageDeleteDialog(
        text = stringResource(if (local) Lang.source_manage_local_folder_delete_confirm else Lang.webdav_manage_delete_confirm, protocol.name),
        confirmText = stringResource(if (local) Lang.source_manage_local_folder_delete_button else Lang.settings_media_source_delete_confirm),
        onConfirm = {
            onDismissRequest()
            editor.delete()
        },
        onDismissRequest = { confirmingDelete = false },
    )
}

/** 一层层点进文件夹, 「选这个文件夹」把这一层当媒体文件夹. 本地文件夹的根是各块盘, 要点进一块盘才能选; WebDAV 的根能选 (按整个服务器找). */
@Composable
private fun DriveFolderPickDialog(service: CloudDriveService, onPick: (String) -> Unit, onDismissRequest: () -> Unit) {
    val state = rememberDriveBrowserState(service)
    AniCenteredPanelDialog(
        onDismissRequest,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.canGoUp) IconButton(onClick = state::up) {
                    Icon(platformBackIcon(Icons.AutoMirrored.Rounded.ArrowBack), contentDescription = stringResource(Lang.webdav_manage_folder_up))
                }
                Text(stringResource(Lang.webdav_manage_folder_pick_title), Modifier.weight(1f))
                AniPanelCloseButton(onDismissRequest, Modifier.padding(start = 12.dp))
            }
        },
        heightFraction = 0.85f,
        maxWidth = 680.dp,
        dismissOnClickOutside = false,
    ) {
        AniPanelInnerBackHandler(enabled = state.canGoUp, onBack = state::up)
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.path,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (state.canGoUp || !service.protocol.isLocalFolder) FilledTonalButton(onClick = { onPick(state.current.fid) }) {
                    Text(stringResource(Lang.webdav_manage_folder_choose))
                }
            }
            DriveBrowserList(state, Modifier.weight(1f, fill = false), shown = { false })
        }
    }
}

/** 加一个本地文件夹: 名字用「本地文件夹」, 重名时编号; 媒体文件夹与权限在卡片上弄. */
internal suspend fun addLocalFolder(manager: MediaSourceManager, registry: CloudDriveRegistry) {
    val taken = registry.drives.value.orEmpty().map { it.protocol.name }
    WebDavSources.add(manager, LocalFolderDrive.newProtocol(unusedName(getStringOffMain(Lang.source_manage_local_folder), taken)))
}

/** 没被 [taken] 用过就用 [base], 用过了往后编号: 「本地文件夹 2」「本地文件夹 3」… */
internal fun unusedName(base: String, taken: Collection<String>): String =
    if (base !in taken) base else generateSequence(2) { it + 1 }.map { "$base $it" }.first { it !in taken }
