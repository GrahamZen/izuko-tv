/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android

import android.app.Activity
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.annotation.StyleRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.models.preference.DarkMode
import me.him188.ani.app.platform.isPhoneDevice
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.TvInterfaceModeGate

/**
 * 手机、平板上的系统开屏 (安卓 12 起): 点开图标到进程起来之间由系统画的那一屏, 与应用自己的启动页 (TvStartupLogo) 接成同一张画面.
 *
 * 系统画它时应用还没起来, 只能按主题资源画: 清单主题 (`Theme.Izuko`) 的窗口底色是固定的纯黑. 所以每次启动照当前主题的外壳底色挑一套
 * `Theme.Izuko.Launch.*` 告诉系统 ([SyncEffect]), 系统记着, 下次启动按它画; 图标的大小、位置在那几套主题里同启动页.
 * 应用画出第一帧时直接撤掉系统开屏 ([handOff]).
 *
 * 首次安装后第一次打开、安卓 11 及以下按清单主题的纯黑画. 电视与平板的电视模式不用它.
 */
internal object LaunchSplash {
    /**
     * 应用的第一帧画出来时, 系统开屏当场撤掉: 底下就是同一张画面. 默认的退场会先把图标淡没再露出下面那张, 看着是图标闪一下.
     * 在 Activity 的 onCreate 里调.
     */
    fun handOff(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !TvInterfaceModeGate.isTabletMode(activity)) return
        activity.splashScreen.setOnExitAnimationListener { it.remove() }
    }

    /** 下次启动的系统开屏用与 [background] (启动页的底色, 见 tvStartupLogoColors) 相同的一套; 应用主题跟随系统 ([followsSystem]) 时用深浅各一份的那套, 由系统照当时的深浅挑. */
    private suspend fun follow(activity: Activity, background: Color, followsSystem: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !TvInterfaceModeGate.isTabletMode(activity)) return
        val splash = activity.splashScreen
        // 要跨进程告诉系统
        withContext(Dispatchers.IO) { splash.setSplashScreenTheme(themeFor(background, followsSystem)) }
    }

    /** 当前主题变了就告诉系统 (见 [follow]). 在启动页取色的那一层调. */
    @Composable
    fun SyncEffect(background: Color) {
        val activity = LocalActivity.current ?: return
        val followsSystem = LocalThemeSettings.current.darkMode == DarkMode.AUTO
        LaunchedEffect(activity, background, followsSystem) { follow(activity, background, followsSystem) }
    }

    /** 深色主题都用纯黑那一套 (默认的高对比度深色就是纯黑). */
    @StyleRes
    private fun themeFor(background: Color, followsSystem: Boolean): Int = when {
        followsSystem -> if (isPhoneDevice()) R.style.Theme_Izuko_Launch_PhoneSystem else R.style.Theme_Izuko_Launch_TabletSystem
        background.luminance() < 0.5f -> R.style.Theme_Izuko_Launch_Dark
        background == AniSurfacePalette.TvLightPage -> R.style.Theme_Izuko_Launch_TabletLight
        else -> R.style.Theme_Izuko_Launch_PhoneLight
    }
}
