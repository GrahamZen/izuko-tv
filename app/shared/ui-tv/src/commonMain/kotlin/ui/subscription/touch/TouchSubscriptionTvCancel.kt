/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException
import me.him188.ani.app.domain.tvremote.TvRemoteSync
import me.him188.ani.app.domain.tvremote.TvSyncStatus
import me.him188.ani.app.domain.tvremote.TvSyncStore
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.foundation.widgets.Toaster
import me.him188.ani.app.ui.foundation.widgets.dismissDialogButton
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_subject_cancel
import me.him188.ani.app.ui.lang.touch_subscribe_list_unsubscribe_body
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_tv
import me.him188.ani.app.ui.lang.touch_subscribe_unsubscribe_tv_some
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe_title_many
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.jetbrains.compose.resources.stringResource

/*
 * 在手机与 iPad 上取消订阅, 而电视上开着这一部的自动下载 (连上电视时同步订阅, 见 docs/contributing/code/tv-sync.md「订阅」): 下次同步时电视也会取消,
 * 没下完的停下删掉. 单独取消一部时先问一句 (电视上没开自动下载的照旧直接取消), 多选取消本来就问, 说明里加上这一句.
 * 安卓平板上取消订阅是电视那套确认 (TvUnsubscribeConfirmDialog), 那里也写这一句.
 */

/** 单独取消 [subjectId] (番名 [name]) 前要问的一句, 由根上的宿主出 ([TouchSubscriptionTvCancelDialog]) */
internal class TouchTvCancelAsk(val subjectId: Int, val name: String, val toaster: Toaster)

/** 上次同步时, 连过的电视上开着自动下载的订阅 (作品); 没连过电视、读不出来时为空 */
internal suspend fun subscriptionsDownloadingOnTv(): Set<Int> = try {
    GlobalKoin.getOrNull<TvSyncStore>()?.downloadingOnTv().orEmpty()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    logger.warn(e) { "Failed to read which subscriptions the TV is downloading" }
    emptySet()
}

/** 界面上用的 [subscriptionsDownloadingOnTv]: 每同步完一次重读; 第一次还没读出来时为 null */
@Composable
internal fun rememberSubscriptionsDownloadingOnTv(): Set<Int>? {
    val sync = remember { GlobalKoin.getOrNull<TvRemoteSync>() } ?: return emptySet()
    val subjects by produceState<Set<Int>?>(null, sync) {
        // 正在同步时也先给出上一次的, 不等它做完
        value = subscriptionsDownloadingOnTv()
        sync.status.collect { if (it != TvSyncStatus.Running) value = subscriptionsDownloadingOnTv() }
    }
    return subjects
}

/** 根上的宿主放一份: 要问时 ([TouchSubscriptions.tvCancelAsk]) 出这一句, 「取消订阅」才真的取消 */
@Composable
internal fun TouchSubscriptionTvCancelDialog() {
    val ask by TouchSubscriptions.tvCancelAsk.collectAsState()
    val current = ask ?: return
    TouchUnsubscribeDialog(
        title = unsubscribeTitle(listOf(current.name)),
        body = stringResource(Lang.touch_subscribe_unsubscribe_tv),
        onConfirm = {
            TouchSubscriptions.tvCancelAsk.value = null
            TouchSubscriptions.unsubscribeAll(listOf(current.subjectId), current.toaster)
        },
        onDismiss = { TouchSubscriptions.tvCancelAsk.value = null },
    )
}

/**
 * 多选取消订阅前问一句 (所选的番名 [titles], 其中 [downloadingOnTv] 部在电视上开着自动下载): 一部时「取消订阅「番名」？」,
 * 几部时「取消订阅这 N 部作品？」, 确定才取消
 */
@Composable
internal fun TouchUnsubscribeSelectedDialog(titles: List<String>, downloadingOnTv: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val body = stringResource(Lang.touch_subscribe_list_unsubscribe_body)
    val onTv = when {
        downloadingOnTv == 0 -> null
        titles.size == 1 -> stringResource(Lang.touch_subscribe_unsubscribe_tv)
        else -> stringResource(Lang.touch_subscribe_unsubscribe_tv_some, downloadingOnTv)
    }
    TouchUnsubscribeDialog(unsubscribeTitle(titles), listOfNotNull(body, onTv).joinToString("\n\n"), onConfirm, onDismiss)
}

@Composable
private fun unsubscribeTitle(titles: List<String>): String =
    titles.singleOrNull()?.let { stringResource(Lang.tv_subscribe_unsubscribe_title, it) }
        ?: stringResource(Lang.tv_subscribe_unsubscribe_title_many, titles.size)

@Composable
private fun TouchUnsubscribeDialog(title: String, body: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AniAlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.NotificationsOff, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            AniTextButton(onConfirm) {
                Text(stringResource(Lang.tv_subscribe_unsubscribe), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = dismissDialogButton(stringResource(Lang.cache_subject_cancel), onDismiss),
    )
}

private val logger = logger("TouchSubscriptionTvCancel")
