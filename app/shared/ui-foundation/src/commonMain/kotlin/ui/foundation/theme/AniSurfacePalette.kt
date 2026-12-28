/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/**
 * 一种深浅下页面、底板与面板的那几档底色 (见 [AniSurfacePalette])。三类地方各一组:
 * - 卡片墙页 (首页、追番、订阅动态、下载、搜索): [page] 底, 上面的小块 [platter] 等;
 * - 分组列表页 (我的、设置、通知这类): [groupedPage] 底加 [groupedRow] 的分组与行;
 * - 面板 (底部面板、弹窗、菜单): [panel] 底, 里面的小块与行 [panelBlock]; 分组列表那一类面板 [groupedPanel] 底加 [groupedPanelRow] 的行。
 */
@Immutable
class AniSurfaceTones(
    /** 卡片墙页与外壳的底; null = 跟外壳 (应用主题的页面底 [AniThemeDefaults.pageContentBackgroundColor], 主题选「纯黑」时是纯黑) */
    val page: Color?,
    /** 页面上的小块: 封面占位、筛选胶囊、按钮底板 (Material 的 surfaceContainerLow / surfaceVariant) */
    val platter: Color,
    /** 底板里再起一层的块 (surfaceContainer) */
    val raised: Color,
    /** surfaceBright */
    val bright: Color,
    /** 聚焦 / 按下时换上的底 (surfaceContainerHigh) */
    val pressed: Color,
    /** 离页面底最远的一档 (surfaceContainerHighest) */
    val sunken: Color,
    /** 分组列表页的底; null = 跟外壳 (同 [page]) */
    val groupedPage: Color?,
    /** 分组列表页上的分组与行 */
    val groupedRow: Color,
    /** 面板的底, 半透明时按它的不透明度叠 (见 aniGlassPanelColor) */
    val panel: Color,
    /** 面板里的小块与行 (surfaceContainerLow / surfaceContainer); null = 照页面那几档, 面板里不另换 */
    val panelBlock: Color?,
    /** 面板里聚焦 / 按下时换上的底 (surfaceContainerHigh), 比 [panelBlock] 再亮 (深色) / 深 (浅色) 一档; null = 面板里不另换 */
    val panelPressed: Color?,
    /** 分组列表那一类面板的底 */
    val groupedPanel: Color,
    /** 分组列表那一类面板里的分组与行 */
    val groupedPanelRow: Color,
)

/**
 * 页面与底板的那几档底色, 深浅两组 ([light] / [dark]), 按设备各一套:
 * - 电视 ([Tv]): 照 Apple TV App 的电视版 —— 浅色是关掉透明效果时的实色 (页面 #BFC4C7, 底板是白 / 黑按比例叠在页面上的几档;
 *   不用白底: 电视上大片亮底刺眼), 深色页面 #2C2C2E、底板是白 10% / 20% 叠上去的几档。深色只有海报墙页换, 别的页照应用主题。
 * - 手机与平板: 照 iOS 的系统色。浅色: 卡片墙页白底, 小块 systemGray6 (#F2F2F7), 按下 systemGray5 (#E5E5EA);
 *   分组列表页 systemGroupedBackground (#F2F2F7) 底加白色行; 面板白底, 分组列表那一类面板 #F2F2F7 底加白行。深色按主题选的是「纯黑」还是「深色」
 *   ([rememberTouchSurfacePalette]) 两份: 纯黑 ([Touch]) 是 iOS 深色的样子 —— 卡片墙页与分组列表页的底跟外壳 (纯黑), 小块与分组的行 #1C1C1E, 按下 #2C2C2E;
 *   面板是浮起的一层, #1C1C1E 底、里面的行 #2C2C2E、按下 #3A3A3C (iOS 的深色只有这一种). 深色 ([touchMaterial]) 照安卓的 Material 3, 由主题色生成。
 * 根上按设备提供 ([LocalAniSurfacePalette]: 默认 [Tv], 触屏的外壳换成 [rememberTouchSurfacePalette] 那一套), 用到这几档的地方都从这里取, 不各自写死。
 */
@Immutable
class AniSurfacePalette(
    val light: AniSurfaceTones,
    val dark: AniSurfaceTones,
    /** 深色主题下整个应用都换成 [dark] 这几档 (手机与平板); false = 深色只有海报墙页换, 别的页照应用主题 (电视) */
    val darkEverywhere: Boolean,
    /** 面板 (底部面板、弹窗) 是实底 (手机与平板, 同 iOS); false = 略透 (电视, 见 aniGlassPanelColor) */
    val solidPanels: Boolean,
) {
    /** [dark] 主题下的那一组 */
    fun tones(dark: Boolean): AniSurfaceTones = if (dark) this.dark else light

    companion object {
        /** 电视浅色的页面底 (191, 196, 199), 也是浅色外壳的底 */
        val TvLightPage: Color = Color(0xFFBFC4C7)

        /** 电视深色海报墙页面的底 (44, 44, 46): Apple TV App 的页面底色, 同 Apple 深色系统灰 Gray 5 */
        val TvDarkPage: Color = Color(0xFF2C2C2E)

        /** 电视 (见类说明) */
        val Tv: AniSurfacePalette = AniSurfacePalette(
            light = AniSurfaceTones(
                page = TvLightPage,
                // 白 10% 叠在页面上
                platter = Color(0xFFC5CACD),
                // 白 20% 叠在页面上: Apple 浅色按钮底板
                raised = Color(0xFFCCD0D2),
                bright = Color(0xFFCCD0D2),
                // 白 5% 叠在页面上: 聚焦时换上的底, 只比页面亮一丝 (见 tvPosterWallColorScheme)
                pressed = Color(0xFFC2C7CA),
                // 黑 3% 叠在页面上
                sunken = Color(0xFFB9BEC1),
                groupedPage = TvLightPage,
                groupedRow = Color(0xFFC5CACD),
                panel = Color(0xFFC8C7CA),
                panelBlock = null,
                panelPressed = null,
                groupedPanel = Color(0xFFC8C7CA),
                groupedPanelRow = Color(0xFFC5CACD),
            ),
            dark = AniSurfaceTones(
                page = TvDarkPage,
                // SystemGray4 (58, 58, 60)
                platter = Color(0xFF3A3A3C),
                // 白 10% 叠在页面上: Apple 按钮 / 卡片底板未聚焦的那一档
                raised = Color(0xFF414143),
                // SystemGray3 (72, 72, 74)
                bright = Color(0xFF48484A),
                pressed = Color(0xFF48484A),
                // 白 20% 叠在页面上: Apple 底板聚焦那一档
                sunken = Color(0xFF565658),
                groupedPage = TvDarkPage,
                groupedRow = Color(0xFF3A3A3C),
                panel = Color(0xFF19191A),
                panelBlock = null,
                panelPressed = null,
                groupedPanel = Color(0xFF19191A),
                groupedPanelRow = Color(0xFF3A3A3C),
            ),
            darkEverywhere = false,
            solidPanels = false,
        )

        /** 手机与平板 (见类说明): iOS 的系统色, 深色是主题选「纯黑」时的那一份 */
        val Touch: AniSurfacePalette = AniSurfacePalette(
            light = AniSurfaceTones(
                page = Color.White,
                // systemGray6
                platter = Color(0xFFF2F2F7),
                raised = Color(0xFFF2F2F7),
                bright = Color(0xFFF2F2F7),
                // systemGray5
                pressed = Color(0xFFE5E5EA),
                sunken = Color(0xFFE5E5EA),
                // systemGroupedBackground 与 secondarySystemGroupedBackground
                groupedPage = Color(0xFFF2F2F7),
                groupedRow = Color.White,
                panel = Color.White,
                panelBlock = Color(0xFFF2F2F7),
                panelPressed = Color(0xFFE5E5EA),
                groupedPanel = Color(0xFFF2F2F7),
                groupedPanelRow = Color.White,
            ),
            dark = AniSurfaceTones(
                page = null,
                // secondarySystemBackground
                platter = Color(0xFF1C1C1E),
                raised = Color(0xFF1C1C1E),
                bright = Color(0xFF1C1C1E),
                // tertiarySystemBackground
                pressed = Color(0xFF2C2C2E),
                sunken = Color(0xFF2C2C2E),
                groupedPage = null,
                groupedRow = Color(0xFF1C1C1E),
                panel = Color(0xFF1C1C1E),
                panelBlock = Color(0xFF2C2C2E),
                // systemGray4: 面板里的行已经是 #2C2C2E, 按下要再亮一档才看得出
                panelPressed = Color(0xFF3A3A3C),
                groupedPanel = Color(0xFF1C1C1E),
                groupedPanelRow = Color(0xFF2C2C2E),
            ),
            darkEverywhere = true,
            solidPanels = true,
        )

        /**
         * 手机与平板上主题选「深色」时的那一份 (见类说明): 浅色同 [Touch], 深色照 Material 3, 各处用 [dark] (应用主题的深色配色, 不带纯黑背景) 里规定给它的那一档 ——
         * 页面 surface, 卡片与小块 surfaceContainer, 弹窗与面板 surfaceContainerHigh. 灰的深浅固定, 色调随主题色.
         */
        fun touchMaterial(dark: ColorScheme): AniSurfacePalette = AniSurfacePalette(
            light = Touch.light,
            dark = AniSurfaceTones(
                page = dark.surface,
                platter = dark.surfaceContainer,
                raised = dark.surfaceContainer,
                bright = dark.surfaceBright,
                pressed = dark.surfaceContainerHigh,
                sunken = dark.surfaceContainerHighest,
                groupedPage = dark.surface,
                groupedRow = dark.surfaceContainer,
                panel = dark.surfaceContainerHigh,
                panelBlock = dark.surfaceContainerHighest,
                // 面板里的行已经是最高一档, 按下照 Material 的按下态叠一层字色
                panelPressed = dark.onSurface.copy(alpha = PRESSED_STATE_LAYER_ALPHA).compositeOver(dark.surfaceContainerHighest),
                groupedPanel = dark.surfaceContainerHigh,
                groupedPanelRow = dark.surfaceContainerHighest,
            ),
            darkEverywhere = true,
            solidPanels = true,
        )

        /** Material 3 按下态那一层的不透明度. */
        private const val PRESSED_STATE_LAYER_ALPHA = 0.1f
    }
}

/**
 * 手机与平板的那一套: 「深色背景」选「纯黑」 ([blackBackground], ThemeSettings.useBlackBackground) 是 [AniSurfacePalette.Touch], 选「深色」是
 * [AniSurfacePalette.touchMaterial]. [dark] 是应用主题的深色配色 (不带纯黑背景), 手上有就给, 不然现生成一份:
 * 应用是浅色时也要, 里面有强制深色的地方 (播放器).
 */
@Composable
fun rememberTouchSurfacePalette(blackBackground: Boolean, dark: ColorScheme? = null): AniSurfacePalette {
    if (blackBackground) return AniSurfacePalette.Touch
    val scheme = dark ?: appColorScheme(useBlackBackground = false, isDark = true)
    return remember(scheme) { AniSurfacePalette.touchMaterial(scheme) }
}

/** 这一处用的页面与底板的那几档 (见 [AniSurfacePalette]); 触屏的外壳 (TouchTheme) 提供 [rememberTouchSurfacePalette] 那一套, 别处是 [AniSurfacePalette.Tv]。 */
val LocalAniSurfacePalette: ProvidableCompositionLocal<AniSurfacePalette> = staticCompositionLocalOf { AniSurfacePalette.Tv }

/**
 * 面板里的配色 (面板弹窗的内容外面套它): 这一处的那几档给了面板里的小块与行 ([AniSurfaceTones.panelBlock], 手机与平板) 时, surfaceContainerLow /
 * surfaceContainer / surfaceVariant 换成它 —— 深色下比面板底亮一档 (同 iOS 浮起的一层), 浅色下同页面那几档 (分组列表那一类面板是白行);
 * surfaceContainerHigh (聚焦 / 按下) 换成 [AniSurfaceTones.panelPressed], 比行再亮 / 深一档。别处原样。
 * 换配色时接着用外面的点按效果 (每套一层 MaterialTheme 都会换回水波纹, 手机上外面是按下垫灰的那种)。
 */
@Composable
fun ProvidePanelSurfaces(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tones = LocalAniSurfacePalette.current.tones(dark = scheme.surface.luminance() < 0.5f)
    val block = tones.panelBlock ?: return content()
    val pressed = tones.panelPressed ?: scheme.surfaceContainerHigh
    val indication = LocalIndication.current
    val panelScheme = remember(scheme, block, pressed) {
        scheme.copy(surfaceContainerLow = block, surfaceContainer = block, surfaceVariant = block, surfaceContainerHigh = pressed)
    }
    MaterialTheme(colorScheme = panelScheme) {
        CompositionLocalProvider(LocalIndication provides indication, content = content)
    }
}
