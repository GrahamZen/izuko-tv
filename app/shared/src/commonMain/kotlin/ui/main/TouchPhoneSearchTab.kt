/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import me.him188.ani.app.domain.search.SubjectSearchQuery
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneSearchTab
import me.him188.ani.app.ui.foundation.tv.LocalTouchPhoneSearchTabRoot
import me.him188.ani.app.ui.search.SearchScreen

/**
 * 给手机外壳底栏「搜索」那一标签的页面 ([LocalTouchPhoneSearchTab]): 同搜索页 (SubjectSearch 那一页) 的画法, 标成标签的最上面一页
 * ([LocalTouchPhoneSearchTabRoot], 没有返回)。在主页的条目里调用: ViewModel 挂在主页上, 切走再切回来搜过的词、结果、筛选都在。
 */
@Composable
fun ProvideTouchPhoneSearchTab(navigator: AniNavigator, windowInsets: WindowInsets, content: @Composable () -> Unit) {
    val currentInsets by rememberUpdatedState(windowInsets)
    val page: @Composable (Modifier) -> Unit = remember(navigator) {
        { modifier ->
            val vm = viewModel(key = TOUCH_PHONE_SEARCH_TAB_VM_KEY) { SearchViewModel(SubjectSearchQuery(keywords = "")) }
            CompositionLocalProvider(LocalTouchPhoneSearchTabRoot provides true) {
                SearchScreen(
                    vm,
                    onNavigateBack = {},
                    onNavigateToSubjectDetails = { subjectId, placeholder -> navigator.navigateSubjectDetails(subjectId, placeholder) },
                    onNavigateToEpisodeDetails = { subjectId, episodeId -> navigator.navigateEpisodeDetails(subjectId, episodeId) },
                    modifier = modifier,
                    windowInsets = currentInsets,
                )
            }
        }
    }
    CompositionLocalProvider(LocalTouchPhoneSearchTab provides page, content = content)
}

private const val TOUCH_PHONE_SEARCH_TAB_VM_KEY = "touch-phone-search-tab"
