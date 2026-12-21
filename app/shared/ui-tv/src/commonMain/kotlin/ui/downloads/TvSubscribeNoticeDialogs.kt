/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.subscription.touch.TouchSubscriptions
import me.him188.ani.app.ui.subscription.touch.touchBasicSubscriptionsAvailable
import me.him188.ani.utils.platform.currentTimeMillis

/*
 * 通知里的操作开的订阅详情里的弹窗 (产品设计「通知」: 去的就是用户自己去点会到的那个地方): 要处理的事的弹窗同订阅详情里那几个
 * ([TvSubscribeHeroDialogs]), 挂在主界面这一层的订阅流程上 ([TvSubscribeFlow]); 关了回到通知列表. 主界面的订阅流程不在时 (界面还没起来) 直接回列表.
 */

/**
 * 通知右栏里「订阅要处理」的一个操作开的弹窗: [subjectId] 的订阅详情里的 [dialog] (版本列表、这一集的资源列表、版本偏好), 里面再开的
 * (版本偏好、版本详情) 同订阅详情里一样走. 都关了 (或打开时已经不再订阅了、开着的时候别处取消了订阅) 交给 [onDismiss], 回到通知列表.
 */
@Composable
internal fun TvSubscribeDialogFromNotice(subjectId: Int, title: String, dialog: TvSubscribeHeroDialog, onDismiss: () -> Unit) {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val flow = LocalTvSubscribeFlow.current
    if (flow == null) {
        LaunchedEffect(Unit) { currentOnDismiss() }
        return
    }
    val model = flow.model
    val snapshot by model.snapshot.collectAsState()
    // 这部番的下载: 带速度的那一份刚开始收、还没出值时先用常开着的不带速度那一份此刻的值 (同订阅详情), 弹窗不等它
    val downloadsFlow = remember(subjectId) { model.downloadsOf(subjectId) }
    val steadyFlow = remember(subjectId) { model.steadyDownloadsOf(subjectId) }
    val liveDownloads by downloadsFlow.collectAsState()
    val steadyDownloads by steadyFlow.collectAsState()
    val downloads = liveDownloads ?: steadyDownloads
    val now = remember { currentTimeMillis() }
    val zone = remember { TimeZone.currentSystemDefault() }
    val subscribed = snapshot?.of(subjectId)?.takeIf { it.follow }
    val input = subscribed?.let { work -> downloads?.let { TvSubscribeHeroInput(work, it, now, zone) } }
    val name = title.ifEmpty { snapshot?.subjects?.get(subjectId)?.title.orEmpty() }

    var shown by remember { mutableStateOf<TvSubscribeHeroDialog?>(dialog) }
    // 读出来了已经不订阅了, 弹窗都关了, 或开着的时候这部不再订阅了 (别处取消的): 回列表
    val gone = snapshot != null && subscribed == null
    LaunchedEffect(gone, shown == null) {
        if (gone || shown == null) currentOnDismiss()
    }
    if (input != null) {
        TvSubscribeHeroDialogs(
            shown, { shown = it }, subjectId, name, input.subscription, model, flow.scope,
            downloads = input.autoDownload,
            episodes = input,
            // 通知里到不了一集的详情: 用不上列表的先后与播放
            episodeOrder = emptyList(),
            onPlay = {},
        )
    }
}

/**
 * 通知右栏里「订阅「B」」(新作通知): 主界面这一层的订阅流程开 [subjectId] (名字 [title]) 的订阅弹窗 ([TvSubscribeFlow.subscribe]: 先读再弹,
 * 已经订阅着的不开), 通知弹窗收起; 这一次弹出来的几层 (连同同系列另一部叠上来的) 都关了交给 [onDismiss], 回到通知列表.
 * 读的时候按了返回、没弹出来的当场回去; 主界面的订阅流程不在时 (手机与 iPad) 直接订上 ([TouchSubscriptions.setSubscribed]) 再回列表.
 */
@Composable
internal fun TvSubscribeFromNotice(subjectId: Int, title: String, onDismiss: () -> Unit) {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val flow = LocalTvSubscribeFlow.current
    val toaster = LocalToaster.current
    LaunchedEffect(subjectId) {
        if (flow != null) {
            val before = flow.requests.mapTo(HashSet()) { it.id }
            flow.subscribe(subjectId, title, toaster).join()
            snapshotFlow { flow.loading != null || flow.requests.any { it.id !in before } }.first { open -> !open }
        } else if (touchBasicSubscriptionsAvailable) {
            // 手机与 iPad 没有订阅弹窗: 直接订上 (连同系列的新作通知, 见 TouchSubscriptions.setSubscribed)
            TouchSubscriptions.setSubscribed(subjectId, subscribe = true, toaster, name = title)
        }
        currentOnDismiss()
    }
}
