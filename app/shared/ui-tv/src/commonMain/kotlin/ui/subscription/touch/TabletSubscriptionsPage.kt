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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.platform.SystemNotifier
import me.him188.ani.app.ui.downloads.LocalTvSubscribeFlow
import me.him188.ani.app.ui.downloads.TvSubscribeFlow
import me.him188.ani.app.ui.downloads.basicSubscription

/** 安卓平板的订阅页用哪一套 */
internal enum class TabletSubscriptionsLayout {
    /** iPad 那一套: 左边订着的作品、右边动态 ([TouchSubscriptionsPadPage]) */
    Feed,

    /** 电视那一套: 海报墙与订阅详情 */
    Wall,
}

/** 照这台设备的「订阅方式」([config]) 用哪一套; 还没读出来 (null) 时哪一套都不画, 不先画错的再换 */
internal fun tabletSubscriptionsLayout(config: SubscriptionSettings?): TabletSubscriptionsLayout? = when {
    config == null -> null
    config.basicSubscription() -> TabletSubscriptionsLayout.Feed
    else -> TabletSubscriptionsLayout.Wall
}

/**
 * 安卓平板主页的「订阅」(产品设计 4a「安卓平板的播出提醒」): 「订阅方式」是「播出提醒」时用 iPad 那一套, 是「跟踪版本」时用电视那一套 ([wall]).
 * 两套读同一份订阅. 「全部订阅」([TouchSubscriptionListPage])、侧边栏的数字 (rememberTvSubscribeRailCount) 与它一起换.
 */
@Composable
fun TabletSubscriptionsPage(modifier: Modifier = Modifier, wall: @Composable (Modifier) -> Unit) {
    // 主页外壳在平板分屏成窄窗口时是手机的 (见 TouchPhoneShell), 不画这一页
    val flow = LocalTvSubscribeFlow.current ?: return
    val config by flow.model.config.collectAsState()
    when (tabletSubscriptionsLayout(config)) {
        null -> Unit
        TabletSubscriptionsLayout.Wall -> wall(modifier)
        TabletSubscriptionsLayout.Feed -> {
            TabletFeedEffects(flow)
            TouchSubscriptionsPadPage(modifier)
        }
    }
}

/**
 * 打开动态那一页时: 这个档没看过引导第 1 页的, 引导自己出现一次 (同电视的订阅页); 每次回到前台重读通知权限 (关着时动态顶上挂「通知已关闭」),
 * 对一次订着的作品所在的系列有没有新作 (只读本机的关系表)
 */
@Composable
private fun TabletFeedEffects(flow: TvSubscribeFlow) {
    val onboarded by flow.model.onboarded.collectAsState()
    val introduced by flow.model.introduced.collectAsState()
    LaunchedEffect(introduced, onboarded) {
        if (introduced == false && onboarded == false) flow.introOnFirstVisit()
    }
    val notifier = remember { GlobalKoin.getOrNull<SystemNotifier>() } ?: return
    val active by notifier.appActive.collectAsState()
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        TouchSubscriptions.refreshAuthorization()
        TouchSubscriptions.checkSeries()
    }
}
