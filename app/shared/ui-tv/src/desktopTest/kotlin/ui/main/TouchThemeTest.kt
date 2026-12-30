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
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.ui.foundation.theme.AniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.theme.LocalAniSurfacePalette
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.foundation.tv.TvGlassColors
import me.him188.ani.app.ui.foundation.tv.TvPageBackgroundTheme
import me.him188.ani.app.ui.foundation.tv.tvGlassColors
import me.him188.ani.app.ui.foundation.tv.tvPosterWallBackground
import me.him188.ani.app.ui.foundation.widgets.centeredPanelColor
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import me.him188.ani.app.ui.subject.details.layout.TvDetailsTheme
import me.him188.ani.app.ui.subscription.touch.PadTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** 装配根上换的配色 ([TouchTheme]): 触屏上各页的底是 iOS 系统色, 电视上还是海报墙那套 */
class TouchThemeTest {
    private class Seen(
        val palette: AniSurfacePalette,
        /** 外壳 */
        val shell: Color,
        /** 设置这类照应用主题的页 */
        val page: Color,
        val block: Color,
        /** 海报墙页 */
        val wall: Color,
        /** 详情页 */
        val details: Color,
        /** 平板的两栏订阅页与它的卡片 */
        val feed: Color,
        val feedCard: Color,
        /** 分组列表那一类面板与里面的行 */
        val panel: Color,
        val panelRow: Color,
        /** 顶栏的标签胶囊 */
        val tabs: TvGlassColors,
        /** 筛选这类居中弹窗的底, 与里面没选中的选项 */
        val dialog: Color,
        val dialogOption: Color,
    )

    @Composable
    private fun Probe(onSeen: (Seen) -> Unit) {
        val palette = LocalAniSurfacePalette.current
        val shell = AniThemeDefaults.shellBackgroundColor
        val scheme = MaterialTheme.colorScheme
        val wall = tvPosterWallBackground()
        val tabs = tvGlassColors()
        val dialog = centeredPanelColor
        TvDetailsTheme {
            val details = MaterialTheme.colorScheme.surface
            PadTheme {
                val feed = tvPosterWallBackground()
                val card = MaterialTheme.colorScheme.surfaceContainerLow
                val (panel, row) = touchGroupedPanelTones()
                SideEffect {
                    onSeen(
                        Seen(
                            palette, shell, scheme.background, scheme.surfaceContainerLow, wall, details, feed, card, panel, row, tabs,
                            dialog, scheme.surfaceContainerHighest,
                        ),
                    )
                }
            }
        }
    }

    @Composable
    private fun touchGroupedPanelTones(): Pair<Color, Color> {
        val tones = LocalAniSurfacePalette.current.light
        return tones.groupedPanel to tones.groupedPanelRow
    }

    /** 同安卓包的装配: 外面先套电视的页面底, 里面按是不是触屏换 */
    private fun seen(base: ColorScheme, touch: Boolean, blackBackground: Boolean = true): Seen {
        var result: Seen? = null
        runAniComposeUiTest {
            setContent {
                MaterialTheme(colorScheme = base) {
                    TvPageBackgroundTheme {
                        CompositionLocalProvider(
                            LocalTvTouchInputEnabled provides touch,
                            LocalThemeSettings provides ThemeSettings.Default.copy(useBlackBackground = blackBackground),
                        ) {
                            TouchTheme { Probe { result = it } }
                        }
                    }
                }
            }
            waitForIdle()
        }
        return checkNotNull(result)
    }

    @Test
    fun `touch light pages are white and grouped pages are systemGray6 with white cards`() {
        val seen = seen(lightColorScheme(), touch = true)
        assertEquals(AniSurfacePalette.Touch, seen.palette)
        for (page in listOf(seen.shell, seen.page, seen.wall, seen.details)) assertEquals(Color.White, page)
        assertEquals(Color(0xFFF2F2F7), seen.block)
        assertEquals(Color(0xFFF2F2F7), seen.feed)
        assertEquals(Color.White, seen.feedCard)
        assertEquals(Color(0xFFF2F2F7), seen.panel)
        assertEquals(Color.White, seen.panelRow)
    }

    @Test
    fun `touch dark pages all share the shell background so switching pages does not jump`() {
        val seen = seen(darkColorScheme(surfaceContainerLowest = Color.Black), touch = true)
        for (page in listOf(seen.shell, seen.page, seen.wall, seen.details, seen.feed)) assertEquals(Color.Black, page)
        assertEquals(Color(0xFF1C1C1E), seen.block)
        assertEquals(Color(0xFF1C1C1E), seen.feedCard)
    }

    @Test
    fun `touch dark without the black background shares the material surface on every page`() {
        val base = darkColorScheme()
        val seen = seen(base, touch = true, blackBackground = false)
        for (page in listOf(seen.shell, seen.page, seen.wall, seen.details, seen.feed)) assertEquals(base.surface, page)
        assertEquals(base.surfaceContainer, seen.block)
        assertEquals(base.surfaceContainer, seen.feedCard)
        // 电视不看这个
        val tv = seen(base, touch = false, blackBackground = false)
        assertEquals(AniSurfacePalette.Tv, tv.palette)
        assertEquals(base.surfaceContainerLowest, tv.shell)
    }

    /** 播放器在浅色的应用里也强制深色, 面板取这一套里的深色那几档 */
    @Test
    fun `touch light theme still carries dark tones that follow the black background choice`() {
        val black = seen(lightColorScheme(), touch = true, blackBackground = true).palette
        assertEquals(AniSurfacePalette.Touch, black)
        val gray = seen(lightColorScheme(), touch = true, blackBackground = false).palette
        assertEquals(AniSurfacePalette.Touch.light, gray.light)
        val page = checkNotNull(gray.dark.page)
        assertTrue(page != Color.Black && page.luminance() < 0.05f, "$page")
        assertTrue(checkNotNull(gray.dark.panel).luminance() > page.luminance())
    }

    @Test
    fun `touch light tabs are light gray pills with a black selected one`() {
        val touch = seen(lightColorScheme(), touch = true).tabs
        val tv = seen(lightColorScheme(), touch = false).tabs
        // 盖在白页上的实际颜色
        assertTrue(touch.fill.compositeOver(Color.White).luminance() > 0.75f)
        assertEquals(Color.Black, touch.selectedPlatter)
        assertEquals(Color.White, touch.selectedContent)
        assertEquals(Color(0xFF828282).copy(alpha = 0.5f), tv.fill)
        val dark = darkColorScheme(surfaceContainerLowest = Color.Black)
        assertSame(seen(dark, touch = false).tabs, seen(dark, touch = true).tabs)
    }

    @Test
    fun `touch centered dialogs use the solid panel color so their options stand out`() {
        val light = seen(lightColorScheme(), touch = true)
        assertEquals(Color.White, light.dialog)
        assertNotEquals(light.dialog, light.dialogOption)
        val black = seen(darkColorScheme(surfaceContainerLowest = Color.Black), touch = true)
        assertEquals(Color(0xFF1C1C1E), black.dialog)
        assertNotEquals(black.dialog, black.dialogOption)
        val base = darkColorScheme()
        val gray = seen(base, touch = true, blackBackground = false)
        assertEquals(base.surfaceContainerHigh, gray.dialog)
        assertNotEquals(gray.dialog, gray.dialogOption)
        // 电视照应用主题, 略透
        assertEquals(base.surfaceContainerHigh.copy(alpha = 0.95f), seen(base, touch = false).dialog)
    }

    @Test
    fun `tv keeps the poster wall grays`() {
        val light = seen(lightColorScheme(), touch = false)
        assertEquals(AniSurfacePalette.Tv, light.palette)
        for (page in listOf(light.shell, light.page, light.wall, light.details)) assertEquals(Color(0xFFBFC4C7), page)
        val base = darkColorScheme(surfaceContainerLowest = Color.Black)
        val dark = seen(base, touch = false)
        assertEquals(Color.Black, dark.shell)
        assertEquals(base.background, dark.page)
        assertEquals(base.surfaceContainerLow, dark.block)
        assertEquals(Color(0xFF2C2C2E), dark.wall)
        assertEquals(base.surface, dark.details)
    }
}
