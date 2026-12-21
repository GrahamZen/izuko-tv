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
import androidx.compose.ui.Modifier
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.navigation.LocalPlatformBackGesture
import me.him188.ani.app.ui.foundation.navigation.rememberContentSwipeBack

/**
 * 页面导航外面挂的整页右滑返回 (手势本身见 [rememberContentSwipeBack]): 只在平台的返回手势走 Compose 返回事件分发器的平台上
 * (即提供了 [LocalPlatformBackGesture] 的 iOS; 安卓有系统自己的边缘返回, 整页右滑不是安卓的习惯)。
 * 栈顶是哪一页决定接不接, 见 [contentSwipeBackAllowed]。
 */
@Composable
internal fun rememberAniContentSwipeBack(backStack: List<NavRoutes>): Modifier {
    if (LocalPlatformBackGesture.current == null) return Modifier
    return rememberContentSwipeBack { contentSwipeBackAllowed(backStack.lastOrNull()) }
}

/**
 * 栈顶是这一页时接不接整页右滑: 主界面 (首页、追番、我的几个标签页, 没有上一页可回)、首次引导不接;
 * 播放页不接 (横拖是拖进度, 全屏时整屏都是画面)。别的页面都接。
 */
internal fun contentSwipeBackAllowed(top: NavRoutes?): Boolean = when (top) {
    null, is NavRoutes.Main, is NavRoutes.EpisodeDetail, NavRoutes.TvOnboarding -> false
    else -> true
}
