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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import me.him188.ani.app.ui.adaptive.LocalAniTopAppBarExpandedHeight
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.AniSurfaceTones
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.theme.rememberTouchSurfacePalette
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.tvPosterWallColorScheme

/**
 * 触屏 (手机与平板) 的配色层: 整个应用 (页面、底栏、根上挂的弹窗 —— 一起看、更新提示、反馈等) 换成触屏那几档 ([rememberTouchSurfacePalette]:
 * 浅色与「纯黑」是 iOS 系统色, 主题选「深色」时照 Material 3 由主题色生成), 里面再用到这几档的地方 ([LocalAniSurfacePalette]: 海报墙、详情页、外壳、
 * 面板) 都跟着取这一套; 分组列表那一类页面与面板再套 [TouchGroupedTheme]。平板的侧边栏没有自己的底, 浮在页面上。电视照原样。
 * 窗口在手机与平板宽度之间变时配色不变, 只换手机才有的顶栏高与点按效果, 不换组合的结构 (里面的状态不丢)。
 */
@Composable
fun TouchTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val touch = LocalTvTouchInputEnabled.current
    val phone = isTouchPhone()
    val palette = when {
        !touch -> LocalAniSurfacePalette.current
        // 此刻就是深色时直接用这一套配色, 不另生成一份
        base.surface.luminance() < 0.5f -> rememberTouchSurfacePalette(LocalThemeSettings.current.useBlackBackground, dark = base)
        else -> rememberTouchSurfacePalette(LocalThemeSettings.current.useBlackBackground)
    }
    // 配色对象按底色方案记住: 配色是静态的 CompositionLocal, 每次重组换新实例会让整个应用重组
    val scheme = remember(base, touch, palette) { if (touch) tvPosterWallColorScheme(base, palette) else base }
    // 手机上点按照 iOS (不画水波纹, 列表行按下垫灰, 见 TouchPhonePressStyle); 上游页面顶栏 (AniTopAppBar) 的高同首页顶上那一行,
    // 标题与系统画的顶栏按钮、玻璃圆钮同一条中线 (见 LocalAniTopAppBarExpandedHeight). 不是手机时只换值、不换结构
    val topBarHeight = if (phone) TOUCH_PHONE_HEADER_ITEM + TOUCH_PHONE_HEADER_VERTICAL_PADDING * 2 else TopAppBarDefaults.TopAppBarExpandedHeight
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalAniTopAppBarExpandedHeight provides topBarHeight,
            LocalAniSurfacePalette provides palette,
        ) { TouchPhonePressStyle(content) }
    }
}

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
internal fun touchGroupedColorScheme(base: ColorScheme, palette: AniSurfacePalette): ColorScheme =
    tvPosterWallColorScheme(base, palette.grouped())

/**
 * 触屏上分组列表那一类页面与面板 (订阅、账号面板、通知、电视、网页控制台、标签排序、搜索筛选这些; 设置页是平铺的行, 不套) 的配色层, 同 iOS 设置:
 * 浅色底 systemGroupedBackground (#F2F2F7)、分组与行白色; 深色底同页面、行比底亮一档, 面板也比页面亮一档 (各档见 [AniSurfacePalette])。
 * 里面再开的面板与弹窗同一套。电视原样。
 */
@Composable
internal fun TouchGroupedTheme(content: @Composable () -> Unit) {
    if (!LocalTvTouchInputEnabled.current) return content()
    val base = MaterialTheme.colorScheme
    val palette = LocalAniSurfacePalette.current
    val grouped = remember(palette) { palette.grouped() }
    // 配色对象按底色方案记住: 配色是静态的 CompositionLocal, 每次重组换新实例会让里面整个重组
    val scheme = remember(base, grouped) { tvPosterWallColorScheme(base, grouped) }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalAniSurfacePalette provides grouped) { TouchPhonePressStyle(content) }
    }
}
