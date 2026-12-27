/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.subscription.SubscriptionSync
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.TvSyncItemsState
import me.him188.ani.app.domain.tvremote.TvSyncStatus
import me.him188.ani.app.domain.tvremote.sync.TvSyncItem
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_tv_sync_conflicts
import me.him188.ani.app.ui.lang.touch_tv_sync_danmaku
import me.him188.ani.app.ui.lang.touch_tv_sync_danmaku_note
import me.him188.ani.app.ui.lang.touch_tv_sync_declined
import me.him188.ani.app.ui.lang.touch_tv_sync_drives
import me.him188.ani.app.ui.lang.touch_tv_sync_drives_note
import me.him188.ani.app.ui.lang.touch_tv_sync_history
import me.him188.ani.app.ui.lang.touch_tv_sync_history_note
import me.him188.ani.app.ui.lang.touch_tv_sync_none
import me.him188.ani.app.ui.lang.touch_tv_sync_note
import me.him188.ani.app.ui.lang.touch_tv_sync_other_owner
import me.him188.ani.app.ui.lang.touch_tv_sync_playback
import me.him188.ani.app.ui.lang.touch_tv_sync_playback_note
import me.him188.ani.app.ui.lang.touch_tv_sync_preference
import me.him188.ani.app.ui.lang.touch_tv_sync_preference_note
import me.him188.ani.app.ui.lang.touch_tv_sync_save
import me.him188.ani.app.ui.lang.touch_tv_sync_sources
import me.him188.ani.app.ui.lang.touch_tv_sync_sources_note
import me.him188.ani.app.ui.lang.touch_tv_sync_subjects
import me.him188.ani.app.ui.lang.touch_tv_sync_subjects_note
import me.him188.ani.app.ui.lang.touch_tv_sync_subscriptions
import me.him188.ani.app.ui.lang.touch_tv_sync_subscriptions_download
import me.him188.ani.app.ui.lang.touch_tv_sync_subscriptions_note
import me.him188.ani.app.ui.lang.touch_tv_sync_unsaved
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * 「电视」面板里「与其他设备同步」那一页 (见 docs/contributing/code/tv-sync.md「勾选」): 勾选这台设备同步哪几项, 点「保存并同步」才生效,
 * 对配对过的每台设备都一样。两边都改过又不一样的在最上面一行, 点开选用哪边的 ([TouchTvSyncConflictsPage]);
 * 然后是配对过的每台同步到哪一步了, 再是勾选; 一方没登录而帮得上时, 勾选的头一行是「Bangumi 登录」([TvSyncLoginRow])。
 *
 * @param chosen 此刻勾着的 (没保存的也算), 由面板拿着: 翻去选用哪边的再翻回来还在; null = 还没读出来
 */
@Composable
internal fun TouchTvSyncPage(chosen: Set<TvSyncItem>?, onChange: (Set<TvSyncItem>) -> Unit, bottomPadding: Dp, onConflicts: () -> Unit) {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val syncItems = remember { GlobalKoin.get<TvSyncItems>() }
    val sync = remember { GlobalKoin.get<TvRemoteSync>() }
    val overview = rememberTvSyncOverview()
    val state by sync.itemsState.collectAsState()
    val saved by syncItems.chosen.collectAsState()
    val declinedBy by remember(sync) { sync.declinedBy }.collectAsState(emptyMap())
    val downloadsHere by remember { GlobalKoin.get<SubscriptionSync>().downloadsHere }.collectAsState(false)
    val known by link.known.collectAsState()
    val statuses by sync.devices.collectAsState()
    val scope = rememberCoroutineScope()
    val login = rememberTvSyncLoginOption()
    var loginTicked by remember { mutableStateOf(false) }
    // 登上了、帮不上了: 下次再有这一行时是没勾的
    if (login == null) loginTicked = false
    if (chosen == null) return
    TouchTvSyncContent(
        chosen = chosen,
        saved = saved,
        status = overview.status,
        state = state,
        devices = known.map {
            TvSyncDevice(link.nameOf(it.root), statuses[it.root] ?: TvSyncStatus.Idle, it.syncOnly)
        },
        declinedBy = declinedBy.mapValues { (_, roots) -> roots.map(link::nameOf) },
        conflictsWith = state.conflictsWith?.let(link::nameOf).orEmpty(),
        downloadsHere = downloadsHere,
        login = login,
        loginTicked = loginTicked || login?.busy == true,
        bottomPadding = bottomPadding,
        onToggleLogin = { loginTicked = !loginTicked },
        onToggle = { item -> onChange(if (item in chosen) chosen - item else chosen + item) },
        onConflicts = onConflicts,
        onSave = { if (login != null && loginTicked) sync.chooseAndSignIn(chosen, login.offers) else scope.launch { sync.choose(chosen) } },
    )
}

/** 列出来的一台设备; [syncOnly] = 只能同步的 iPhone 或 iPad */
internal data class TvSyncDevice(val name: String, val status: TvSyncStatus, val syncOnly: Boolean = false)

/**
 * @param saved 存下的勾选 (眼下照它同步), null = 还没选过; 与 [chosen] 不同时写明要保存
 * @param status 连着的那台, 正在同步时「保存并同步」按不了; [devices] 空着时也写在按钮上面 (见 [TvSyncOverview])
 * @param devices 配对过的每台同步到哪一步了; 空 = 只有别的设备来同步这台
 * @param declinedBy 勾选了、但哪几台设备 (名字) 自己没勾选
 * @param conflictsWith [TvSyncItemsState.conflicts] 是跟哪台设备 (名字) 的
 * @param login 一方没登录、能帮忙登录时最上面多一行 ([TvSyncLoginRow]), [loginTicked] = 勾上了
 * @param downloadsHere 这台设备会自动下载订阅的作品: 「订阅」下面写明同步来的也会下载
 */
@Composable
internal fun TouchTvSyncContent(
    chosen: Set<TvSyncItem>,
    saved: Set<TvSyncItem>?,
    status: TvSyncStatus,
    state: TvSyncItemsState,
    devices: List<TvSyncDevice>,
    declinedBy: Map<TvSyncItem, List<String>>,
    conflictsWith: String,
    downloadsHere: Boolean,
    login: TvSyncLoginOption?,
    loginTicked: Boolean,
    bottomPadding: Dp,
    onToggleLogin: () -> Unit,
    onToggle: (TvSyncItem) -> Unit,
    onConflicts: () -> Unit,
    onSave: () -> Unit,
) {
    Column(Modifier.fillMaxHeight()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.conflicts.isNotEmpty()) ConflictsRow(state.conflicts.size, conflictsWith, onConflicts)
            if (devices.isNotEmpty()) Group {
                devices.forEachIndexed { index, device ->
                    if (index > 0) Divider()
                    DeviceRow(device)
                }
            }
            Group {
                login?.let { TvSyncLoginRow(it, loginTicked, onToggleLogin) }
                TvSyncItem.entries.forEachIndexed { index, item ->
                    if (index > 0 || login != null) Divider()
                    val checked = item in chosen
                    ItemRow(
                        item,
                        checked,
                        remarks = listOfNotNull(
                            if (item == TvSyncItem.SUBSCRIPTIONS && downloadsHere) stringResource(Lang.touch_tv_sync_subscriptions_download) else null,
                            if (checked && item in state.others) stringResource(Lang.touch_tv_sync_other_owner) else null,
                            declinedBy[item]?.takeIf { checked }?.let { stringResource(Lang.touch_tv_sync_declined, it.joinToString()) },
                        ),
                    ) { onToggle(item) }
                }
            }
            Text(
                stringResource(Lang.touch_tv_sync_note),
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = bottomPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val line = when {
                login?.busy == true -> null
                (chosen != saved || loginTicked) && status != TvSyncStatus.Running -> stringResource(Lang.touch_tv_sync_unsaved)
                saved?.isEmpty() == true -> stringResource(Lang.touch_tv_sync_none)
                devices.isEmpty() -> tvSyncStatusText(status, syncOnly = false)
                else -> null
            }
            line?.let {
                Text(
                    it,
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onSave, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = status != TvSyncStatus.Running && login?.busy != true) {
                Text(stringResource(Lang.touch_tv_sync_save))
            }
        }
    }
}

/** 「有 N 处与「客厅电视」不一致」, 点了去选 */
@Composable
private fun ConflictsRow(count: Int, with: String, onClick: () -> Unit) = Group {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Lang.touch_tv_sync_conflicts, count, with),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 一台设备: 名字、同步到哪一步了 */
@Composable
private fun DeviceRow(device: TvSyncDevice) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(device.name, style = MaterialTheme.typography.bodyLarge)
        Text(
            tvSyncStatusText(device.status, device.syncOnly),
            style = MaterialTheme.typography.bodySmall,
            color = if (tvSyncFailed(device.status, device.syncOnly)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 一项: 勾选框、名字、里面是哪些; [remarks] = 另外要写明的 (会下载、勾了但没同步的原因) */
@Composable
private fun ItemRow(item: TvSyncItem, checked: Boolean, remarks: List<String>, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) { onToggle() }.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(item.title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(item.note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            remarks.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

internal val TvSyncItem.title: StringResource
    get() = when (this) {
        TvSyncItem.HISTORY -> Lang.touch_tv_sync_history
        TvSyncItem.SUBSCRIPTIONS -> Lang.touch_tv_sync_subscriptions
        TvSyncItem.DANMAKU -> Lang.touch_tv_sync_danmaku
        TvSyncItem.MEDIA_SOURCES -> Lang.touch_tv_sync_sources
        TvSyncItem.MEDIA_PREFERENCE -> Lang.touch_tv_sync_preference
        TvSyncItem.SUBJECT_CHOICES -> Lang.touch_tv_sync_subjects
        TvSyncItem.PLAYBACK -> Lang.touch_tv_sync_playback
        TvSyncItem.DRIVE_ACCOUNTS -> Lang.touch_tv_sync_drives
    }

private val TvSyncItem.note: StringResource
    get() = when (this) {
        TvSyncItem.HISTORY -> Lang.touch_tv_sync_history_note
        TvSyncItem.SUBSCRIPTIONS -> Lang.touch_tv_sync_subscriptions_note
        TvSyncItem.DANMAKU -> Lang.touch_tv_sync_danmaku_note
        TvSyncItem.MEDIA_SOURCES -> Lang.touch_tv_sync_sources_note
        TvSyncItem.MEDIA_PREFERENCE -> Lang.touch_tv_sync_preference_note
        TvSyncItem.SUBJECT_CHOICES -> Lang.touch_tv_sync_subjects_note
        TvSyncItem.PLAYBACK -> Lang.touch_tv_sync_playback_note
        TvSyncItem.DRIVE_ACCOUNTS -> Lang.touch_tv_sync_drives_note
    }
