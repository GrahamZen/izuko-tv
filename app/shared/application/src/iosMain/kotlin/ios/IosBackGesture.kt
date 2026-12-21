/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ios

import androidx.compose.runtime.Composable
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import me.him188.ani.app.ui.foundation.navigation.PlatformBackGesture

/**
 * iOS 的左边缘右滑返回 (Compose 自带, 键盘 Esc 也走这条): 挂到 Compose 的返回事件分发器上, 与页面导航、弹窗的返回处理排在一起 (见 [PlatformBackGesture]).
 */
internal object IosBackGesture : PlatformBackGesture {
    @Composable
    override fun Handler(enabled: Boolean, onBack: () -> Unit) {
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = enabled,
            onBackCompleted = onBack,
        )
    }
}
