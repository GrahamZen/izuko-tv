/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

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
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.TvSyncFailure
import me.him188.ani.app.domain.tvremote.TvSyncStatus
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_phone_tv_sync
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_action
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_done
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_failed
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_idle
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_other_account
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_other_local
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_other_local_unnamed
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_outdated
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_running
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_signed_out
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_tv_signed_out
import me.him188.ani.app.ui.lang.touch_phone_tv_sync_unreachable
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/**
 * 「电视」面板里当前电视下面那一行「同步观看数据」(连上电视时同步, 见 docs/contributing/code/tv-remote.md): 同步到哪一步了、没同步的原因,
 * 右边「同步」马上来一次 (正在同步时按不了)。
 */
@Composable
internal fun TouchPhoneTvSyncRow() {
    val sync = remember { GlobalKoin.get<TvRemoteSync>() }
    val status by sync.status.collectAsState()
    val failed = status is TvSyncStatus.Failed
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Sync, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Lang.touch_phone_tv_sync), style = MaterialTheme.typography.bodyLarge)
            Text(
                tvSyncStatusText(status),
                style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = { sync.syncNow() }, enabled = status != TvSyncStatus.Running) {
            Text(stringResource(Lang.touch_phone_tv_sync_action))
        }
    }
}

@Composable
private fun tvSyncStatusText(status: TvSyncStatus): String = when (status) {
    TvSyncStatus.Idle -> stringResource(Lang.touch_phone_tv_sync_idle)
    TvSyncStatus.Running -> stringResource(Lang.touch_phone_tv_sync_running)
    is TvSyncStatus.Done -> stringResource(Lang.touch_phone_tv_sync_done, clockOf(status.atMillis))
    is TvSyncStatus.Failed -> when (status.reason) {
        TvSyncFailure.SIGNED_OUT -> stringResource(Lang.touch_phone_tv_sync_signed_out)
        TvSyncFailure.TV_SIGNED_OUT -> stringResource(Lang.touch_phone_tv_sync_tv_signed_out)
        TvSyncFailure.MISMATCH -> when {
            status.localName.isNotBlank() -> stringResource(Lang.touch_phone_tv_sync_other_local, status.localName.trim())
            status.local -> stringResource(Lang.touch_phone_tv_sync_other_local_unnamed)
            else -> stringResource(Lang.touch_phone_tv_sync_other_account)
        }
        TvSyncFailure.UNREACHABLE -> stringResource(Lang.touch_phone_tv_sync_unreachable)
        TvSyncFailure.OUTDATED -> stringResource(Lang.touch_phone_tv_sync_outdated)
        TvSyncFailure.ERROR -> stringResource(Lang.touch_phone_tv_sync_failed)
    }
}

/** 「12:30」(本地时间) */
private fun clockOf(millis: Long): String {
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}
