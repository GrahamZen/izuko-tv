/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.NavRoutes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 手机底栏每个标签各记一叠页面 (见 [TouchPhoneTabStacks]); 它是进程级的单例, 每个用例先回到首页标签的最上面。 */
class TouchPhoneTabStacksTest {
    private val main = NavRoutes.Main(MainScreenPage.Exploration)

    private fun navigator(vararg above: NavRoutes): AniNavigator = AniNavigator().apply {
        setBackStack(mutableStateListOf<NavRoutes>(main))
        // 每个用例从首页标签起
        TouchPhoneTabStacks.showRoot(TouchPhoneTab.Home, this)
        above.forEach { navigate(it) }
    }

    @Test
    fun `continue without history opens the home root even when a detail was saved`() {
        val nav = navigator(NavRoutes.SubjectDetail(1))
        TouchPhoneTabStacks.select(TouchPhoneTab.Search, nav)
        TouchPhoneTabStacks.selectRoot(TouchPhoneTab.Home, nav)
        assertEquals(TouchPhoneTab.Home, TouchPhoneTabStacks.current)
        assertEquals(listOf<NavRoutes>(main), nav.backStack)
    }

    @Test
    fun `switching tabs keeps the pages of each tab`() {
        val nav = navigator(NavRoutes.SubjectDetail(1))
        TouchPhoneTabStacks.select(TouchPhoneTab.Collection, nav)
        assertEquals(listOf<NavRoutes>(main), nav.backStack)
        nav.navigate(NavRoutes.SubjectDetail(2))
        TouchPhoneTabStacks.select(TouchPhoneTab.Home, nav)
        assertEquals(listOf(main, NavRoutes.SubjectDetail(1)), nav.backStack)
        TouchPhoneTabStacks.select(TouchPhoneTab.Collection, nav)
        assertEquals(listOf(main, NavRoutes.SubjectDetail(2)), nav.backStack)
        TouchPhoneTabStacks.select(TouchPhoneTab.Home, nav)
    }

    @Test
    fun `asking for a tab from outside opens its root instead of its kept pages`() {
        val nav = navigator()
        TouchPhoneTabStacks.select(TouchPhoneTab.Search, nav)
        nav.navigate(NavRoutes.SubjectDetail(1))
        TouchPhoneTabStacks.select(TouchPhoneTab.Home, nav)
        // 桌面快捷操作的「搜索」: 到搜索那一叠的最上面, 不回到收着的详情页
        TouchPhoneTabStacks.selectRoot(TouchPhoneTab.Search, nav)
        assertEquals(TouchPhoneTab.Search, TouchPhoneTabStacks.current)
        assertEquals(listOf<NavRoutes>(main), nav.backStack)
        // 已经在搜索、上面压着详情页时也回到最上面
        nav.navigate(NavRoutes.SubjectDetail(2))
        TouchPhoneTabStacks.selectRoot(TouchPhoneTab.Search, nav)
        assertEquals(listOf<NavRoutes>(main), nav.backStack)
        TouchPhoneTabStacks.select(TouchPhoneTab.Home, nav)
    }

    @Test
    fun `reselecting a tab with pages goes back to its root without scrolling`() = runTest {
        val nav = navigator(NavRoutes.SubjectDetail(1), NavRoutes.SubjectDetail(2))
        val request = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(100) { TouchPhoneTabStacks.scrollToTop.first() }
        }
        TouchPhoneTabStacks.select(TouchPhoneTab.Home, nav)
        assertEquals(listOf<NavRoutes>(main), nav.backStack)
        assertNull(request.await())
    }

    @Test
    fun `reselecting a tab at its root asks its page to scroll to top`() = runTest {
        val nav = navigator()
        val request = async(start = CoroutineStart.UNDISPATCHED) { TouchPhoneTabStacks.scrollToTop.first() }
        TouchPhoneTabStacks.select(TouchPhoneTab.Home, nav)
        assertEquals(TouchPhoneTab.Home, request.await())
        assertEquals(listOf<NavRoutes>(main), nav.backStack)
    }
}
