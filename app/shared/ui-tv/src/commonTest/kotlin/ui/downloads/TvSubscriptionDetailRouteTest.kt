/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import androidx.compose.runtime.mutableStateListOf
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 进订阅详情 ([openSubscriptionDetail]): 这一部的订阅详情已在返回栈里时回到它, 不再压一份 (两份同一个路由共用一份页面, 回到前台可能整页空白).
 */
class TvSubscriptionDetailRouteTest {
    private val main = NavRoutes.Main(MainScreenPage.Exploration)

    private fun navigatorOf(vararg routes: NavRoutes): AniNavigator = AniNavigator().apply { setBackStack(mutableStateListOf(*routes)) }

    @Test
    fun `opening the subscription detail already in the back stack goes back to it`() {
        // 订阅详情 →「作品详情」→ 收藏钮菜单「订阅详情」: 回到那一页, 栈里只有一份
        val navigator = navigatorOf(main, NavRoutes.SubscriptionDetail(1), NavRoutes.SubjectDetail(1))
        navigator.openSubscriptionDetail(1)
        assertEquals(listOf(main, NavRoutes.SubscriptionDetail(1)), navigator.backStack.toList())
    }

    @Test
    fun `a subscription detail not in the back stack is pushed`() {
        val navigator = navigatorOf(main, NavRoutes.SubjectDetail(1))
        navigator.openSubscriptionDetail(1)
        assertEquals(listOf(main, NavRoutes.SubjectDetail(1), NavRoutes.SubscriptionDetail(1)), navigator.backStack.toList())
        // 别的作品的订阅详情照常压
        navigator.openSubscriptionDetail(2)
        assertEquals(NavRoutes.SubscriptionDetail(2), navigator.backStack.last())
        assertEquals(1, navigator.backStack.count { it == NavRoutes.SubscriptionDetail(1) })
    }
}
