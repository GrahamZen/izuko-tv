/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.NavRoutes

/**
 * 进 [subjectId] 的订阅详情 (单独一页, 见 `TvSubscriptionDetailPage`): 返回栈里已经有这一部的 (订阅详情 →「作品详情」→ 收藏钮菜单「订阅详情」)
 * 直接回到那一页 (回到它上次离开时的样子), 不再压一份 —— 两份同一个路由在栈里共用一份页面 (页面状态按路由记), 压上去的那份用的是下面那份的组合,
 * 补落点可能落空, 整页空白、按键也没反应. 栈里没有的照常压一份; 别的作品的订阅详情照常压.
 */
internal fun AniNavigator.openSubscriptionDetail(subjectId: Int) {
    val route = NavRoutes.SubscriptionDetail(subjectId)
    if (route in backStack) popBackStack(route, inclusive = false) else navigate(route)
}
