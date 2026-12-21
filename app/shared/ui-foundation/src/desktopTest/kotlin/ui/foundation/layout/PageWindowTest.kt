/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.layout

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.framework.runAniComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [pageWindow]: 大小照页面那一层的像素, 折成 dp 照当前这一层的 density。iPad 上页面按界面缩放过的 density (如 2.4) 排, 弹窗那一层是系统原样的 (2.0),
 * 窄窗口里弹窗按窗口定的宽要照 2.0 折才铺得满。
 */
class PageWindowTest {
    @Test
    fun `in a layer with its own density the page pixels are converted with that density`() = runAniComposeUiTest {
        var width = Dp.Unspecified
        var height = Dp.Unspecified
        var widthPx = 0
        setContent {
            CompositionLocalProvider(
                LocalPageWindow provides PageWindow(IntSize(750, 2048), Density(2.4f)),
                LocalDensity provides Density(2f),
            ) {
                val window = pageWindow()
                width = window.width
                height = window.height
                widthPx = window.containerSize.width
            }
        }
        waitForIdle()
        assertEquals(750, widthPx)
        assertEquals(375.dp, width)
        assertEquals(1024.dp, height)
    }

    @Test
    fun `in the page layer it is the page window`() = runAniComposeUiTest {
        val page = PageWindow(IntSize(750, 2048), Density(2.4f))
        var window: PageWindow? = null
        setContent {
            CompositionLocalProvider(LocalPageWindow provides page, LocalDensity provides page.density) {
                window = pageWindow()
            }
        }
        waitForIdle()
        assertEquals(page, window)
    }
}
