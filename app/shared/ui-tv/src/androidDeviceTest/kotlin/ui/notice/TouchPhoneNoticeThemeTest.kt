/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.notice

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeTestHost
import kotlin.test.Test

class TouchPhoneNoticeThemeTest {
    @Test
    fun titlesUseNoticeForegroundInDarkMode() {
        val host = TvNativeTestHost()
        host.launch()
        try {
            var color = Color.Unspecified
            val dark = darkColorScheme()
            host.onMain {
                val view = ComposeView(host.activity)
                host.root.addView(view)
                view.setContent {
                    MaterialTheme(colorScheme = dark) {
                        CompositionLocalProvider(LocalContentColor provides Color.Black) {
                            TouchPhoneNoticeTheme {
                                val foreground = LocalContentColor.current
                                SideEffect { color = foreground }
                            }
                        }
                    }
                }
            }
            host.waitUntil("通知标题采用深色主题的前景色") { color == dark.onSurface }
        } finally {
            host.close()
        }
    }
}
