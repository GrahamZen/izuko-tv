/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.download.subject

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import me.him188.ani.app.ui.download.rejectionText
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_subject_cancel
import me.him188.ani.app.ui.lang.downloads_create_failed
import me.him188.ani.app.ui.lang.downloads_create_failed_cause
import me.him188.ani.app.ui.lang.downloads_operation_failed
import me.him188.ani.app.ui.lang.subject_episode_video_loading_cause_unsupported_media
import me.him188.ani.utils.httpdownloader.DownloadRejection
import org.jetbrains.compose.resources.stringResource

/** 下载没建成: 视频地址那边明确拒绝的写原因 ([rejection]), 是因为放不了这种文件的写那一句 ([unsupported]). */
@Composable
fun DownloadCreateFailedDialog(rejection: DownloadRejection?, unsupported: Boolean, onDismiss: () -> Unit) {
    AniAlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column {
                Text(stringResource(Lang.downloads_create_failed))
                val cause = rejection?.let { rejectionText(it) }
                    ?: Lang.subject_episode_video_loading_cause_unsupported_media.takeIf { unsupported }
                cause?.let { Text(stringResource(Lang.downloads_create_failed_cause, stringResource(it))) }
            }
        },
        confirmButton = {
            AniTextButton(onClick = onDismiss) { Text(stringResource(Lang.cache_subject_cancel)) }
        },
    )
}

/** 暂停、继续、删除里有 [count] 个没做成. */
@Composable
fun DownloadOperationsFailedDialog(count: Int, onDismiss: () -> Unit) {
    AniAlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(stringResource(Lang.downloads_operation_failed, count)) },
        confirmButton = { AniTextButton(onClick = onDismiss) { Text(stringResource(Lang.cache_subject_cancel)) } },
    )
}
