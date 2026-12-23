/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import me.him188.ani.app.data.models.preference.DarkMode
import me.him188.ani.app.navigation.AniNavigator
import me.him188.ani.app.ui.foundation.playback.PlaybackSessionEntry
import me.him188.ani.app.platform.INTERFACE_STYLE_DARK
import me.him188.ani.app.platform.INTERFACE_STYLE_LIGHT
import me.him188.ani.app.platform.INTERFACE_STYLE_SYSTEM
import me.him188.ani.app.platform.platformCardMenu
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings

/**
 * 没有系统底栏时 (iPad、iOS 26 以前的 iPhone; iOS 14 起都有) 长按海报卡与首页轮播出系统的菜单, 同 iOS 26 起的 iPhone (卡片抬起成预览、下面系统的菜单; 轮播是横卡, 预览排成横的):
 * 平台接了 ([platformCardMenu]) 才挂, 安卓卡片照旧自己认长按。挂在 iPad 与 iPhone 共用的外壳根上 (见 TvTouchPageVariants)。
 * 卡片从哪问与 iPhone 同一份 ([TouchCardMenuSync]), 预览与菜单也是同一份 (Swift 的 PhoneCardMenuPresenter);
 * 应用的主题色 (预览上的评分) 与深浅色设置跟着推, 系统画的预览与菜单照应用的深浅色。
 */
@Composable
internal fun TouchPadCardMenuHost(navigator: AniNavigator, playback: PlaybackSessionEntry) {
    val host = platformCardMenu ?: return
    val accent = MaterialTheme.colorScheme.primary
    LaunchedEffect(host, accent) { host.setAccentColor(accent.toArgb()) }
    val darkMode = LocalThemeSettings.current.darkMode
    LaunchedEffect(host, darkMode) { host.setInterfaceStyle(platformInterfaceStyleOf(darkMode)) }
    TouchCardMenuSync(host, host::setCardMenuSource, navigator, playback, setLayerSource = host::setLayerCardMenuSource)
}

/** 应用的深浅色设置换成交给 iOS 的取值 (跟随系统时不改窗口; 见 PlatformPhoneTabBar.setInterfaceStyle、PlatformCardMenu.setInterfaceStyle) */
internal fun platformInterfaceStyleOf(darkMode: DarkMode): Int = when (darkMode) {
    DarkMode.AUTO -> INTERFACE_STYLE_SYSTEM
    DarkMode.LIGHT -> INTERFACE_STYLE_LIGHT
    DarkMode.DARK -> INTERFACE_STYLE_DARK
}
