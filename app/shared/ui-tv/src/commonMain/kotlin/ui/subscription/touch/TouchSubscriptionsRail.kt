/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

/**
 * iPad 的侧边栏上有没有「订阅」: 有基础订阅而没有电视那套订阅界面的地方 (调用处判过) 一直有, 一部都没订也列 (点进去说怎么订, 同手机的底栏)。
 */
internal val touchSubscriptionsInRail: Boolean get() = touchBasicSubscriptionsAvailable

/** iPad 侧边栏「订阅」图标上的数字: 已播没看的集数 (同订阅页动态里的条数, 看过一集少一条) */
@Composable
internal fun rememberTouchSubscriptionsRailCount(): Int {
    if (!touchBasicSubscriptionsAvailable) return 0
    val state by TouchSubscriptions.state.collectAsState()
    return state?.feed?.size ?: 0
}
