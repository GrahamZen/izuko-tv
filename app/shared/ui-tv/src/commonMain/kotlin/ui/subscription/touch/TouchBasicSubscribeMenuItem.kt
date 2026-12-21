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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.foundation.widgets.AniDropdownMenuItem
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.checkedSemantics
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.tv_subscribe_subscribe
import org.jetbrains.compose.resources.stringResource

/**
 * 收藏菜单 (长按海报、详情页的追番钮) 最前面的「订阅」, 没有电视那套订阅界面的地方用 (手机、iPad; 见 TvSubscribeMenuItem): 样子同电视那一项
 * (铃铛, 订着时打勾), 点了直接订上或取消 (见 [TouchSubscriptions.setSubscribed]), 不弹订阅弹窗. 订没订还没读出来时不出 (免得订着的又订一次).
 * [title] 是番名: 订上时连同它所在系列的新作通知一起开, 系列关系表还认不出时当系列名 (见 [TouchSubscriptions.setSubscribed]).
 */
@Composable
internal fun TouchBasicSubscribeMenuItem(subjectId: Int, title: String?, onDismissRequest: () -> Unit) {
    if (!touchBasicSubscriptionsAvailable) return
    val reads = remember { GlobalKoin.getOrNull<SubscriptionReads>() } ?: return
    val subscribed by remember(reads, subjectId) { reads.subscribedFlow(subjectId) }.collectAsState(initial = reads.subscribedNow(subjectId))
    val current = subscribed ?: return
    val toaster = LocalToaster.current
    AniDropdownMenuItem(
        text = { Text(stringResource(Lang.tv_subscribe_subscribe)) },
        leadingIcon = { Icon(if (current) Icons.Rounded.NotificationsActive else Icons.Rounded.Notifications, null) },
        selected = current,
        onClick = {
            TouchSubscriptions.setSubscribed(subjectId, subscribe = !current, toaster, name = title)
            onDismissRequest()
        },
        modifier = Modifier.checkedSemantics(current),
    )
}
