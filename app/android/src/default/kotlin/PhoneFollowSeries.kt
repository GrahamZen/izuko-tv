/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android

import android.content.Context
import android.content.res.Configuration
import me.him188.ani.app.domain.subscription.SubscriptionFollowSeries

/**
 * 手机上订阅就是连同它所在的系列一起跟 (见 [SubscriptionFollowSeries.enabled]; 电视与平板在订阅弹窗里勾, 不设).
 * 数据层建好就定下来, 不等界面: 连着电视时应用一起来就同步, 从电视同步来的订阅要照这个办.
 */
internal fun SubscriptionFollowSeries.enableOnPhone(context: Context) {
    val configuration = context.resources.configuration
    val television = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
    if (!television && configuration.smallestScreenWidthDp < PHONE_MAX_WIDTH_DP) enabled = true
}

/** 最短边窄于它的是手机 (同 isTouchPhone 的中等宽度) */
private const val PHONE_MAX_WIDTH_DP = 600
