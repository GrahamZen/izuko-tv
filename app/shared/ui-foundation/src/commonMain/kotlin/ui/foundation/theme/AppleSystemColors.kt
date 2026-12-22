/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** iOS 的系统色 (浅色 / 深色两档): 触屏界面上照系统控件画的几处用 (开关、标签角标、左右滑露出的底、面板里图标垫的方块). */
@Immutable
class AppleSystemColor internal constructor(val light: Color, val dark: Color) {
    /** 照此刻的主题深浅 */
    val current: Color
        @Composable get() = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) dark else light

    companion object {
        val Red = AppleSystemColor(light = Color(0xFFFF3B30), dark = Color(0xFFFF453A))
        val Blue = AppleSystemColor(light = Color(0xFF007AFF), dark = Color(0xFF0A84FF))
        val Green = AppleSystemColor(light = Color(0xFF34C759), dark = Color(0xFF30D158))
    }
}
