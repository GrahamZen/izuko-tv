/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_BACKGROUND_DARK
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_BACKGROUND_LIGHT
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_GRAY3
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_GRAY4
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_GRAY6_LIGHT
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_PLATTER
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_PLATTER_HIGH
import me.him188.ani.app.ui.foundation.tv.TV_POSTER_WALL_PLATTER_LIGHT
import me.him188.ani.app.ui.foundation.tv.tvPageBackgroundColorScheme
import me.him188.ani.app.ui.foundation.tv.tvPosterWallColorScheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 触屏 (手机与平板) 那套 (iOS 系统色) 与电视那套的取值 (见 AniSurfacePalette) */
class TouchSurfaceColorsTest {
    @Test
    fun `touch light wall pages are white with systemGray6 platters and a systemGray5 pressed tone`() {
        val scheme = tvPosterWallColorScheme(lightColorScheme(), AniSurfacePalette.Touch)
        assertEquals(Color.White, scheme.background)
        assertEquals(Color.White, scheme.surface)
        assertEquals(Color.White, scheme.surfaceContainerLowest)
        assertEquals(SYSTEM_GRAY6, scheme.surfaceContainerLow)
        assertEquals(SYSTEM_GRAY6, scheme.surfaceContainer)
        assertEquals(SYSTEM_GRAY6, scheme.surfaceVariant)
        assertEquals(SYSTEM_GRAY5, scheme.surfaceContainerHigh)
        assertEquals(SYSTEM_GRAY5, scheme.surfaceContainerHighest)
    }

    @Test
    fun `touch light grouped lists sit on systemGroupedBackground with white groups and rows`() {
        val scheme = touchGroupedColorScheme(lightColorScheme(), AniSurfacePalette.Touch)
        assertEquals(SYSTEM_GRAY6, scheme.background)
        assertEquals(SYSTEM_GRAY6, scheme.surfaceContainerLowest)
        assertEquals(Color.White, scheme.surfaceContainerLow)
        assertEquals(Color.White, scheme.surfaceContainer)
        assertEquals(SYSTEM_GRAY5, scheme.surfaceContainerHigh)
        // 分组列表那一类面板: #F2F2F7 底, 里面白行
        val grouped = AniSurfacePalette.Touch.grouped().light
        assertEquals(SYSTEM_GRAY6, grouped.panel)
        assertEquals(Color.White, grouped.panelBlock)
        // 别的面板白底, 里面的块 systemGray6
        assertEquals(Color.White, AniSurfacePalette.Touch.light.panel)
        assertEquals(SYSTEM_GRAY6, AniSurfacePalette.Touch.light.panelBlock)
    }

    @Test
    fun `touch dark wall pages follow the shell with 1C1C1E platters and a 2C2C2E pressed tone`() {
        val base = darkColorScheme(surfaceContainerLowest = Color.Black)
        val scheme = tvPosterWallColorScheme(base, AniSurfacePalette.Touch)
        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.Black, scheme.surfaceContainerLowest)
        assertEquals(DARK_SECONDARY, scheme.surfaceContainerLow)
        assertEquals(DARK_SECONDARY, scheme.surfaceContainer)
        assertEquals(DARK_SECONDARY, scheme.surfaceVariant)
        assertEquals(DARK_TERTIARY, scheme.surfaceContainerHigh)
        assertEquals(DARK_TERTIARY, scheme.surfaceContainerHighest)
        // 外壳关了高对比度时页面底跟着外壳那一档, 不是电视那档 #2C2C2E
        val soft = tvPosterWallColorScheme(darkColorScheme(surfaceContainerLowest = Color(0xFF101114)), AniSurfacePalette.Touch)
        assertEquals(Color(0xFF101114), soft.background)
    }

    @Test
    fun `touch dark grouped lists follow the shell with 1C1C1E rows and panels lift rows to 2C2C2E`() {
        val scheme = touchGroupedColorScheme(darkColorScheme(surfaceContainerLowest = Color.Black), AniSurfacePalette.Touch)
        assertEquals(Color.Black, scheme.background)
        assertEquals(DARK_SECONDARY, scheme.surfaceContainerLow)
        assertEquals(DARK_SECONDARY, scheme.surfaceContainer)
        val dark = AniSurfacePalette.Touch.dark
        assertEquals(DARK_SECONDARY, dark.panel)
        assertEquals(DARK_TERTIARY, dark.panelBlock)
        val grouped = AniSurfacePalette.Touch.grouped().dark
        assertEquals(DARK_SECONDARY, grouped.panel)
        assertEquals(DARK_TERTIARY, grouped.panelBlock)
    }

    @Test
    fun `touch dark panels lift pressed rows to 3A3A3C and light panels press to systemGray5`() {
        assertEquals(Color(0xFF3A3A3C), AniSurfacePalette.Touch.dark.panelPressed)
        assertEquals(Color(0xFF3A3A3C), AniSurfacePalette.Touch.grouped().dark.panelPressed)
        assertEquals(SYSTEM_GRAY5, AniSurfacePalette.Touch.light.panelPressed)
        assertEquals(null, AniSurfacePalette.Tv.dark.panelPressed)
        assertEquals(null, AniSurfacePalette.Tv.light.panelPressed)
    }

    @Test
    fun `touch dark without the black background takes the material roles of the app theme`() {
        for (base in listOf(darkColorScheme(), darkColorScheme(surface = Color(0xFF101418), surfaceContainer = Color(0xFF1C2024)))) {
            val palette = AniSurfacePalette.touchMaterial(base)
            val wall = tvPosterWallColorScheme(base, palette)
            assertEquals(base.surface, wall.background)
            assertEquals(base.surface, wall.surfaceContainerLowest)
            assertEquals(base.surfaceContainer, wall.surfaceContainerLow)
            assertEquals(base.surfaceContainer, wall.surfaceContainer)
            assertEquals(base.surfaceContainerHigh, wall.surfaceContainerHigh)
            val grouped = touchGroupedColorScheme(base, palette)
            assertEquals(base.surface, grouped.background)
            assertEquals(base.surfaceContainer, grouped.surfaceContainerLow)
            assertEquals(base.surfaceContainerHigh, palette.dark.panel)
            assertEquals(base.surfaceContainerHighest, palette.dark.panelBlock)
        }
        assertEquals(AniSurfacePalette.Touch.light, AniSurfacePalette.touchMaterial(darkColorScheme()).light)
    }

    @Test
    fun `touch material dark gets brighter with every layer`() {
        val dark = AniSurfacePalette.touchMaterial(darkColorScheme()).dark
        val layers = listOfNotNull(dark.page, dark.groupedRow, dark.panel, dark.panelBlock, dark.panelPressed).map { it.luminance() }
        assertEquals(5, layers.size)
        assertTrue(layers.zipWithNext().all { (below, above) -> above > below }, "$layers")
    }

    @Test
    fun `touch black never uses the tv dark grays outside the pressed tone in panels`() {
        val tvGrays = setOf(TV_POSTER_WALL_GRAY4, TV_POSTER_WALL_PLATTER, TV_POSTER_WALL_GRAY3, TV_POSTER_WALL_PLATTER_HIGH)
        for (palette in listOf(AniSurfacePalette.Touch, AniSurfacePalette.Touch.grouped())) {
            val d = palette.dark
            // 面板里的按下 (panelPressed) 用 #3A3A3C (12-21 用户定), 别处都不许
            val used = listOfNotNull(d.page, d.platter, d.raised, d.bright, d.pressed, d.sunken, d.groupedPage, d.groupedRow, d.panel, d.panelBlock, d.groupedPanel, d.groupedPanelRow)
            assertTrue(used.none { it in tvGrays }, "$used")
            // #2C2C2E 只当按下与面板里的行, 不当页面底
            assertTrue(d.page == null && d.groupedPage == null)
        }
    }

    @Test
    fun `touch page background roles are white in light`() {
        val scheme = tvPageBackgroundColorScheme(lightColorScheme(), AniSurfacePalette.Touch)
        assertEquals(Color.White, scheme.background)
        assertEquals(Color.White, scheme.surfaceContainerLowest)
    }

    @Test
    fun `tv light values stay the same`() {
        val scheme = tvPosterWallColorScheme(lightColorScheme())
        assertEquals(Color(0xFFBFC4C7), TV_POSTER_WALL_BACKGROUND_LIGHT)
        assertEquals(TV_POSTER_WALL_BACKGROUND_LIGHT, scheme.background)
        assertEquals(TV_POSTER_WALL_PLATTER_LIGHT, scheme.surfaceContainerLow)
        assertEquals(Color(0xFFC5CACD), scheme.surfaceContainerLow)
        assertEquals(TV_POSTER_WALL_GRAY6_LIGHT, scheme.surfaceContainer)
        assertEquals(Color(0xFFCCD0D2), scheme.surfaceContainer)
        assertEquals(Color(0xFFC2C7CA), scheme.surfaceContainerHigh)
        assertEquals(Color(0xFFB9BEC1), scheme.surfaceContainerHighest)
        assertEquals(Color(0xFFCCD0D2), scheme.surfaceBright)
        assertEquals(Color(0xFFC5CACD), scheme.surfaceVariant)
        assertEquals(Color(0xFFC8C7CA), AniSurfacePalette.Tv.light.panel)
    }

    @Test
    fun `tv dark values stay the same`() {
        val scheme = tvPosterWallColorScheme(darkColorScheme())
        assertEquals(Color(0xFF2C2C2E), TV_POSTER_WALL_BACKGROUND_DARK)
        assertEquals(TV_POSTER_WALL_BACKGROUND_DARK, scheme.background)
        assertEquals(TV_POSTER_WALL_BACKGROUND_DARK, scheme.surfaceContainerLowest)
        assertEquals(Color(0xFF3A3A3C), scheme.surfaceContainerLow)
        assertEquals(Color(0xFF414143), scheme.surfaceContainer)
        assertEquals(Color(0xFF48484A), scheme.surfaceContainerHigh)
        assertEquals(Color(0xFF565658), scheme.surfaceContainerHighest)
        assertEquals(Color(0xFF48484A), scheme.surfaceBright)
        assertEquals(Color(0xFF3A3A3C), scheme.surfaceVariant)
        assertEquals(Color(0xFF19191A), AniSurfacePalette.Tv.dark.panel)
        // 电视深色只换海报墙页, 面板里不另换
        assertEquals(null, AniSurfacePalette.Tv.dark.panelBlock)
        assertEquals(false, AniSurfacePalette.Tv.darkEverywhere)
        // 电视的面板略透; 触屏的面板实底 (同 iOS)
        assertEquals(false, AniSurfacePalette.Tv.solidPanels)
        assertEquals(true, AniSurfacePalette.Touch.solidPanels)
        assertEquals(true, AniSurfacePalette.Touch.grouped().solidPanels)
    }

    private companion object {
        val SYSTEM_GRAY6 = Color(0xFFF2F2F7)
        val SYSTEM_GRAY5 = Color(0xFFE5E5EA)
        val DARK_SECONDARY = Color(0xFF1C1C1E)
        val DARK_TERTIARY = Color(0xFF2C2C2E)
    }
}
