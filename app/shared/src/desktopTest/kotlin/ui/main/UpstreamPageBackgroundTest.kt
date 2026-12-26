/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import me.him188.ani.app.data.models.preference.DarkMode
import me.him188.ani.app.data.models.preference.ThemeSettings
import me.him188.ani.app.navigation.NavRoutes
import me.him188.ani.app.ui.foundation.AniUiBehavior
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.theme.AniTheme
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.theme.LocalThemeSettings
import me.him188.ani.app.ui.foundation.tv.LocalTvTouchInputEnabled
import me.him188.ani.app.ui.framework.AniComposeUiTest
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** 单独打开的下载页自己的底是透明的: 沉浸式外壳里它底下要有外壳底色, 不露黑色的根底色. */
class UpstreamPageBackgroundTest {
    private var shell = Color.Unspecified

    /** 黑色的根底色上打开一个透明的下载页, 返回页面中间的颜色. */
    private fun AniComposeUiTest.openDownloads(
        darkMode: DarkMode,
        behavior: AniUiBehavior = AniUiBehavior(focusDrivenNavigation = true, immersiveShell = true),
        touch: Boolean = false,
    ): Color {
        val backStack = listOf<NavRoutes>(NavRoutes.Caches)
        setContent {
            ProvideCompositionLocalsForPreview {
                CompositionLocalProvider(
                    LocalAniUiBehavior provides behavior,
                    LocalTvTouchInputEnabled provides touch,
                    // 深色主题不用纯黑底: 纯黑时外壳底色与根底色一样, 看不出垫没垫
                    LocalThemeSettings provides ThemeSettings.Default.copy(useBlackBackground = false),
                ) {
                    AniTheme(darkMode) {
                        shell = AniThemeDefaults.shellBackgroundColor
                        Box(Modifier.size(200.dp).background(Color.Black).testTag(TAG)) {
                            NavDisplay(
                                backStack = backStack,
                                onBack = {},
                                entryDecorators = listOf(rememberTouchUpstreamPageNavEntryDecorator(backStack)),
                                entryProvider = entryProvider {
                                    entry<NavRoutes.Caches> { Box(Modifier.fillMaxSize()) }
                                },
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        val pixels = onNodeWithTag(TAG).captureToImage().toPixelMap()
        return pixels[pixels.width / 2, pixels.height / 2]
    }

    @Test
    fun `tv downloads page opened on its own sits on the light shell color`() = runAniComposeUiTest {
        val color = openDownloads(DarkMode.LIGHT)
        assertNotEquals(Color.Black, shell)
        assertEquals(shell, color)
    }

    @Test
    fun `tv downloads page opened on its own sits on the dark shell color`() = runAniComposeUiTest {
        val color = openDownloads(DarkMode.DARK)
        assertNotEquals(Color.Black, shell)
        assertEquals(shell, color)
    }

    @Test
    fun `touch downloads page opened on its own sits on the shell color`() = runAniComposeUiTest {
        val color = openDownloads(DarkMode.LIGHT, AniUiBehavior(immersiveShell = true), touch = true)
        assertEquals(shell, color)
    }

    @Test
    fun `outside the immersive shell the page paints its own background`() = runAniComposeUiTest {
        assertEquals(Color.Black, openDownloads(DarkMode.LIGHT, AniUiBehavior.Default))
    }

    private companion object {
        const val TAG = "root"
    }
}
