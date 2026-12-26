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
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.downloads.TvSubscribeFlow
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_details_subscribed
import me.him188.ani.app.ui.lang.tv_subscribe_subscribe
import org.jetbrains.compose.resources.stringResource

/**
 * 一部作品订没订 ([subscribed]) 与点一下订上 / 取消 ([toggle]). 收藏菜单里的「订阅」与触屏上收藏旁边单独的那颗「订阅」都用它,
 * 见 [rememberSubscribeToggle].
 */
internal class SubscribeToggle(val subscribed: Boolean, val toggle: () -> Unit) {
    /** 铃铛, 订着时带响 */
    val icon: ImageVector get() = if (subscribed) Icons.Rounded.NotificationsActive else Icons.Rounded.Notifications

    /** 单独成一颗按钮时的字 (只有铃铛的按钮是读屏的名字): 「订阅」/「已订阅」 */
    @Composable
    fun label(): String = stringResource(if (subscribed) Lang.touch_subscribe_details_subscribed else Lang.tv_subscribe_subscribe)
}

/**
 * [subjectId] 的订阅开关:
 * - 有 [LocalTvSubscribeFlow] 的地方 (电视、安卓平板): 没订时走订阅弹窗 (「订阅方式」是「播出提醒」时直接订上), 订着时取消 (确认照设置);
 * - 没有的地方 (手机、iPad): 直接订上或取消, 连同系列的新作通知 (见 [TouchSubscriptions.setSubscribed]).
 *
 * 没有订阅可用、订没订还没读出来时是 null, 调用方不放这一项 (免得把订着的当成没订的再订一次). [title] 是番名, null 时从本地条目读.
 */
@Composable
internal fun rememberSubscribeToggle(subjectId: Int, title: String?): SubscribeToggle? {
    val toaster = LocalToaster.current
    val flow = LocalTvSubscribeFlow.current
    if (flow != null) {
        // 订阅文件里的条目变了都重看一次
        val entries by flow.model.subscriptions.collectAsState()
        val subscribed = remember(subjectId, entries) { flow.model.subscribedNow(subjectId) } ?: return null
        return SubscribeToggle(subscribed) {
            if (subscribed) flow.unsubscribe(subjectId, title.orEmpty(), toaster) else flow.subscribe(subjectId, title.orEmpty(), toaster)
        }
    }
    if (!touchBasicSubscriptionsAvailable) return null
    val reads = remember { GlobalKoin.getOrNull<SubscriptionReads>() } ?: return null
    val read by remember(reads, subjectId) { reads.subscribedFlow(subjectId) }.collectAsState(initial = reads.subscribedNow(subjectId))
    val subscribed = read ?: return null
    return SubscribeToggle(subscribed) { TouchSubscriptions.setSubscribed(subjectId, subscribe = !subscribed, toaster, name = title) }
}

/**
 * 订阅页的动态与「全部订阅」里取消一部 (作品、番名): 安卓平板 ([LocalTvSubscribeFlow]) 照设置「操作前确认 · 取消订阅」(见 [TvSubscribeFlow.unsubscribe]);
 * 手机与 iPad 直接取消, 电视上开着自动下载的先问一句 (见 [TouchSubscriptions.setSubscribed]).
 */
@Composable
internal fun rememberTouchUnsubscribe(): (subjectId: Int, title: String) -> Unit {
    val toaster = LocalToaster.current
    val flow = LocalTvSubscribeFlow.current
    return remember(toaster, flow) {
        { subjectId, title ->
            if (flow != null) flow.unsubscribe(subjectId, title, toaster) else TouchSubscriptions.setSubscribed(subjectId, subscribe = false, toaster, name = title)
        }
    }
}
