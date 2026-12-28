/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ios

import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.platform.Context
import me.him188.ani.app.ui.onboarding.TvOnboardingGate
import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPad

/**
 * iPad 首次引导还没走完、界面缩放还是 100% (没手动调过) 时定成 [PAD_INITIAL_UI_SCALE], 设置里照实显示. 要在界面出来之前写好.
 *
 * 页面沿用电视的字号 (正文 14, 按 960 宽的画布定的), iPad 应用的正文是 17、横屏宽 1100 以上, 100% 下字比别的应用小一圈;
 * 120% 时 11 寸横屏约 995 宽, 与设计画布相当. iPhone 的页面另按手机的字号排, 不动. 安卓的盒子见 AutoUiScale.
 */
internal suspend fun applyInitialPadUiScale(context: Context, settings: SettingsRepository) {
    if (UIDevice.currentDevice.userInterfaceIdiom != UIUserInterfaceIdiomPad || !TvOnboardingGate.isPending(context)) return
    settings.themeSettings.update { if (uiScale == 1f) copy(uiScale = PAD_INITIAL_UI_SCALE) else this }
}

private const val PAD_INITIAL_UI_SCALE = 1.2f
