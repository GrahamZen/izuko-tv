/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.navigation.MainScreenPage
import me.him188.ani.app.navigation.SettingsTab
import me.him188.ani.app.ui.foundation.session.TvNavigationSideRail
import me.him188.ani.app.ui.foundation.session.TvRailAvatarAction
import me.him188.ani.app.ui.foundation.session.TvShellSidebar
import me.him188.ani.app.ui.foundation.session.buildTvRailItems
import me.him188.ani.app.ui.foundation.session.tvShellRailInset
import me.him188.ani.app.ui.foundation.session.tvTouchSidebarEnabled
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.playback_history_title
import org.jetbrains.compose.resources.stringResource

/**
 * 从主页的 [page] 推进来、侧边栏原样留着的一页 (iPad 的「全部订阅」): 头像、条目、左上角展开 / 收起的按钮都同主页, 展开着就还展开着 (见 TvTouchSidebar),
 * [content] (系统画的一页, 有自己的导航栏与返回) 从侧边栏右边排起; 点条目同搜索页、详情页, 先退回主页再切过去. 没有这种侧边栏的设备 (手机) 上只有 [content].
 */
@Composable
internal fun TvMainSidebarPage(
    navigator: AniNavigator,
    page: MainScreenPage,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    if (!tvTouchSidebarEnabled()) {
        content(modifier)
        return
    }
    // 侧边栏底下的底同 [content] 与主页的卡片页, 连成一片
    Box(modifier.fillMaxSize().background(tvPosterWallBackground())) {
        content(Modifier.fillMaxSize().padding(start = tvShellRailInset()))
        TvNavigationSideRail(
            selfInfo = TvShellSidebar.selfInfo,
            onAvatarClick = { navigator.navigateSettings(SettingsTab.PROFILE) },
            items = buildTvRailItems(
                onSearch = { navigator.navigateSubjectSearch() },
                onNavigateToPage = { navigator.popBackOrNavigateToMain(it) },
                onSettings = { navigator.navigateSettings() },
                currentPage = page,
            ),
            avatarActions = tvMainAvatarActions(navigator),
            sidebarPinnable = true,
        )
    }
}

/**
 * 主页侧边栏的头像关联动作 (焦点在头像上时于其上方浮现): 只放常用的播放记录. 登录 / 退出登录、编辑资料、切换用户都低频, 在点头像进的设置账号页里.
 * 通知是侧边栏单独一项 (见 [buildTvRailItems])
 */
@Composable
internal fun tvMainAvatarActions(navigator: AniNavigator): List<TvRailAvatarAction> = listOf(
    TvRailAvatarAction(Icons.Outlined.History, stringResource(Lang.playback_history_title)) { navigator.navigatePlaybackHistory() },
)
