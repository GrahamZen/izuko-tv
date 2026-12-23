/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.AniSurfaceTones
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.tvPosterWallColorScheme

/**
 * 分组列表那一类页面与面板的那几档 (同 iOS 设置): 页面的底是 [AniSurfaceTones.groupedPage], 分组与行 (platter、raised) 是 [AniSurfaceTones.groupedRow];
 * 面板的底是 [AniSurfaceTones.groupedPanel], 面板里的行是 [AniSurfaceTones.groupedPanelRow]。按下、再深一档照原样。
 */
internal fun AniSurfaceTones.grouped(): AniSurfaceTones = AniSurfaceTones(
    page = groupedPage,
    platter = groupedRow,
    raised = groupedRow,
    bright = groupedRow,
    pressed = pressed,
    sunken = sunken,
    groupedPage = groupedPage,
    groupedRow = groupedRow,
    panel = groupedPanel,
    panelBlock = groupedPanelRow,
    panelPressed = panelPressed,
    groupedPanel = groupedPanel,
    groupedPanelRow = groupedPanelRow,
)

/** 深浅两组都换成分组列表那一类 (见 [AniSurfaceTones.grouped]) */
internal fun AniSurfacePalette.grouped(): AniSurfacePalette = AniSurfacePalette(light.grouped(), dark.grouped(), darkEverywhere, solidPanels)

/** 分组列表那一类的配色 (见 [grouped]): 页面底换成分组列表的底, surfaceContainerLow / surfaceContainer (分组与行) 换成行色 */
internal fun touchPhoneGroupedColorScheme(base: ColorScheme, palette: AniSurfacePalette): ColorScheme =
    tvPosterWallColorScheme(base, palette.grouped())

/**
 * 手机上分组列表那一类页面与面板 (账号面板、通知、电视、网页控制台、标签排序、搜索筛选这些; 设置页是平铺的行, 不套) 的配色层, 同 iOS 设置:
 * 浅色底 systemGroupedBackground (#F2F2F7)、分组与行白色; 深色底跟外壳、行 #1C1C1E; 面板深色 #1C1C1E 底、行 #2C2C2E (见 [AniSurfacePalette.Phone])。
 * 里面再开的面板与弹窗同一套。不是手机时原样。
 */
@Composable
internal fun TouchPhoneGroupedTheme(content: @Composable () -> Unit) {
    if (!isTouchPhone()) return content()
    val base = MaterialTheme.colorScheme
    val palette = LocalAniSurfacePalette.current
    val grouped = remember(palette) { palette.grouped() }
    // 配色对象按底色方案记住: 配色是静态的 CompositionLocal, 每次重组换新实例会让里面整个重组
    val scheme = remember(base, grouped) { tvPosterWallColorScheme(base, grouped) }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalAniSurfacePalette provides grouped) { TouchPhonePressStyle(content) }
    }
}
