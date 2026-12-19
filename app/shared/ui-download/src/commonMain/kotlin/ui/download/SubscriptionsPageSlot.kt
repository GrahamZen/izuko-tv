/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.download

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * 主页「订阅」那一页 (MainScreenPage.Subscriptions): 只有电视形态有, 应用入口给了页面才有内容 (电视: 订了的番的海报墙, 按更新分几个标签).
 */
fun interface SubscriptionsPage {
    @Composable
    fun Page(modifier: Modifier)
}

val LocalSubscriptionsPage = staticCompositionLocalOf<SubscriptionsPage?> { null }

/** 主页「订阅」标签: 应用入口没给页面时什么都不画 (别的形态不列出这一页). */
@Composable
fun SubscriptionsPageSlot(modifier: Modifier = Modifier) {
    LocalSubscriptionsPage.current?.Page(modifier)
}

/**
 * 一部作品的订阅详情那一页 (NavRoutes.SubscriptionDetail; 详情页收藏钮菜单里的「订阅详情」进它): 只有电视形态有, 应用入口给了页面才有内容.
 * [onBack] = 离开这一页.
 */
fun interface SubscriptionDetailPage {
    @Composable
    fun Page(subjectId: Int, onBack: () -> Unit, modifier: Modifier)
}

val LocalSubscriptionDetailPage = staticCompositionLocalOf<SubscriptionDetailPage?> { null }

/** 订阅详情那一页: 应用入口没给页面时 (别的形态, 恢复出的返回栈里留着它) 直接离开 */
@Composable
fun SubscriptionDetailPageSlot(subjectId: Int, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val page = LocalSubscriptionDetailPage.current
    if (page == null) LaunchedEffect(Unit) { onBack() } else page.Page(subjectId, onBack, modifier)
}
