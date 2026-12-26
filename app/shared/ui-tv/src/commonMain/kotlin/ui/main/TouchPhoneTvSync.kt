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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.TvSyncFailure
import me.him188.ani.app.domain.tvremote.TvSyncStatus
import me.him188.ani.app.domain.tvremote.sync.TvSyncItems
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_filter_separator
import me.him188.ani.app.ui.lang.touch_phone_tv_sync
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_action
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_done
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_done_only
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_failed
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_idle
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_not_open
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_other_account
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_other_local
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_other_local_unnamed
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_outdated
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_running
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_signed_out
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_tv_signed_out
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_unreachable
import me.him188.ani.app.ui.lang.touch_tv_sync_conflicts
import me.him188.ani.app.ui.lang.touch_tv_sync_device_status
import me.him188.ani.app.ui.lang.touch_tv_sync_more
import me.him188.ani.app.ui.lang.touch_tv_sync_none
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/**
 * 同步那一行与那一页写的是哪台的什么状态.
 *
 * @property connects 这台连过别的设备, 能自己去同步; false = 只有别的设备来连它
 * @property syncOnly [status] 说的是只能同步的 iPhone 或 iPad
 * @property device [status] 说的那台的名字; 只有别的设备来连它时为 null
 */
internal class TvSyncOverview(val status: TvSyncStatus, val connects: Boolean, val syncOnly: Boolean, val device: String?)

/** 连着的那台 (没连着时是配对过的第一台) 的; 这台没连过别的设备时是最近一次有设备来同步的时刻 */
@Composable
internal fun rememberTvSyncOverview(): TvSyncOverview {
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val known by link.known.collectAsState()
    val target by link.target.collectAsState()
    val ours by remember { GlobalKoin.get<TvRemoteSync>().status }.collectAsState()
    val answeredAt by remember { GlobalKoin.get<TvSyncItems>().answeredAt }.collectAsState()
    return if (known.isNotEmpty() || target != null) {
        TvSyncOverview(ours, connects = true, syncOnly = target == null && known.first().syncOnly, device = link.nameOf(target?.root ?: known.first().root))
    } else {
        TvSyncOverview(answeredAt?.let { TvSyncStatus.Done(it) } ?: TvSyncStatus.Idle, connects = false, syncOnly = false, device = null)
    }
}

/**
 * 「电视」面板里的「与其他设备同步」那一行 (连上时同步, 见 docs/contributing/code/tv-sync.md): 跟哪台同步到哪一步了、没同步的原因,
 * 右边「同步」马上来一次 (正在同步时按不了)。点这一行选同步哪几项 ([TouchTvSyncPage]); 这台设备还没选过、两边有不一样的要选时多写一句。
 * 这台自己没连过别的设备、只是别的设备来连它的 (平板、iPhone、iPad): 写最近一次来同步的时刻, 没有「同步」。
 */
@Composable
internal fun TouchPhoneTvSyncRow(onOpen: () -> Unit) {
    val sync = remember { GlobalKoin.get<TvRemoteSync>() }
    val syncItems = remember { GlobalKoin.get<TvSyncItems>() }
    val link = remember { GlobalKoin.get<TvRemoteLink>() }
    val overview = rememberTvSyncOverview()
    val status = overview.status
    val items by sync.itemsState.collectAsState()
    val chosen by syncItems.chosen.collectAsState()
    val nothing = chosen?.isEmpty() == true
    val conflicts = items.conflicts.size
    val more = when {
        conflicts > 0 -> stringResource(Lang.touch_tv_sync_conflicts, conflicts, link.nameOf(items.conflictsWith.orEmpty()))
        chosen == null -> stringResource(Lang.touch_tv_sync_more)
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Sync, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Lang.touch_phone_tv_sync), style = MaterialTheme.typography.bodyLarge)
            Text(
                if (nothing) stringResource(Lang.touch_tv_sync_none) else tvSyncOverviewText(overview),
                style = MaterialTheme.typography.bodySmall,
                color = if (tvSyncFailed(status, overview.syncOnly)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            more?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
        if (overview.connects) TextButton(onClick = { sync.syncNow() }, enabled = status != TvSyncStatus.Running && !nothing) {
            Text(stringResource(Lang.touch_phone_tv_sync_action))
        }
    }
}

/** 是不是有要用户管的 (没同步成、那台上的 Izuko 版本过旧); 只能同步的 iPhone、iPad 应用没开着时本来就连不上, 不算 */
internal fun tvSyncFailed(status: TvSyncStatus, syncOnly: Boolean): Boolean = when (status) {
    is TvSyncStatus.Failed -> !(syncOnly && status.reason == TvSyncFailure.UNREACHABLE)
    is TvSyncStatus.Done -> status.only != null
    TvSyncStatus.Idle, TvSyncStatus.Running -> false
}

/** 「客厅电视：已同步 · 12:30」; 与哪台无关的 (还没开始、这台没登录) 不写名字 */
@Composable
private fun tvSyncOverviewText(overview: TvSyncOverview): String {
    val status = overview.status
    val text = tvSyncStatusText(status, overview.syncOnly)
    val device = overview.device
    val general = status == TvSyncStatus.Idle || (status as? TvSyncStatus.Failed)?.reason == TvSyncFailure.SIGNED_OUT
    return if (device == null || general) text else stringResource(Lang.touch_tv_sync_device_status, device, text)
}

/** 写在那台设备的名字后面或下面. @param syncOnly 说的是只能同步的 iPhone 或 iPad */
@Composable
internal fun tvSyncStatusText(status: TvSyncStatus, syncOnly: Boolean): String = when (status) {
    TvSyncStatus.Idle -> stringResource(Lang.touch_phone_tv_sync_idle)
    TvSyncStatus.Running -> stringResource(Lang.touch_phone_tv_sync_running)
    is TvSyncStatus.Done -> {
        val only = status.only
        if (only == null) stringResource(Lang.touch_phone_tv_sync_done, clockOf(status.atMillis))
        else {
            val names = only.sorted().map { stringResource(it.title) }.joinToString(stringResource(Lang.touch_phone_filter_separator))
            stringResource(Lang.touch_phone_tv_sync_done_only, names, clockOf(status.atMillis))
        }
    }
    is TvSyncStatus.Failed -> when (status.reason) {
        TvSyncFailure.SIGNED_OUT -> stringResource(Lang.touch_phone_tv_sync_signed_out)
        TvSyncFailure.TV_SIGNED_OUT -> stringResource(Lang.touch_phone_tv_sync_tv_signed_out)
        TvSyncFailure.MISMATCH -> when {
            status.localName.isNotBlank() -> stringResource(Lang.touch_phone_tv_sync_other_local, status.localName.trim())
            status.local -> stringResource(Lang.touch_phone_tv_sync_other_local_unnamed)
            else -> stringResource(Lang.touch_phone_tv_sync_other_account)
        }
        TvSyncFailure.UNREACHABLE ->
            stringResource(if (syncOnly) Lang.touch_phone_tv_sync_not_open else Lang.touch_phone_tv_sync_unreachable)
        TvSyncFailure.OUTDATED -> stringResource(Lang.touch_phone_tv_sync_outdated)
        TvSyncFailure.ERROR -> stringResource(Lang.touch_phone_tv_sync_failed)
    }
}

/** 「12:30」(本地时间) */
private fun clockOf(millis: Long): String {
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}
