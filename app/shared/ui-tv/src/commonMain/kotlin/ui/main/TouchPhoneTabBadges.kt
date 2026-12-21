/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import me.him188.ani.app.ui.foundation.tv.TouchPhoneTab
import me.him188.ani.app.ui.subscription.touch.TouchSubscriptions
import me.him188.ani.app.ui.subscription.touch.touchBasicSubscriptionsAvailable

/**
 * 手机底栏各标签角上的数字 (没有的不在里面): 「订阅」那一格是已播没看的集数 (同订阅页动态里的条数, 看过一集少一条), 超过 99 写 99+。
 * 原生底栏 (iPhone) 照它设系统的角标, Compose 画的底栏 (安卓) 照它画红色角标。
 */
@Composable
internal fun rememberTouchPhoneTabBadges(): Map<TouchPhoneTab, String> {
    if (!touchBasicSubscriptionsAvailable) return emptyMap()
    val state by TouchSubscriptions.state.collectAsState()
    val unwatched = state?.feed?.size ?: 0
    return if (unwatched > 0) mapOf(TouchPhoneTab.Subscriptions to touchPhoneBadgeText(unwatched)) else emptyMap()
}

/** 角标上写的: 超过 99 写 99+ */
internal fun touchPhoneBadgeText(count: Int): String = if (count > 99) "99+" else count.toString()
