/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled

/**
 * 铺满全屏的引导 (首次引导的登录层、订阅引导; 外框 [OnboardingSurface]) 的窗口: 点外面不关.
 * 触屏上窗口铺到系统栏与手势条下面 (不然底下漏出一条压暗的主页), 安全区由 [OnboardingSurface] 留;
 * 窗口里要接 `TvTouchDialogSystemBars` (对话框窗口不继承外壳的系统栏).
 */
@Composable
internal fun onboardingDialogProperties(): DialogProperties =
    if (LocalTvTouchInputEnabled.current) {
        PlatformDialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
            usePlatformInsets = false,
        )
    } else {
        DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    }
