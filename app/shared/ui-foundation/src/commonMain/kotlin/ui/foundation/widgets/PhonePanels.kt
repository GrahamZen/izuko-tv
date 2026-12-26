/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * 手机上此刻开着的底部面板 ([AniPhoneBottomPanel]). iPhone 上系统画的那一层 (顶上那排玻璃按钮、底栏) 照它让开:
 * 玻璃按钮自己感应手指, 上面盖着面板时手指落在面板上, 它们照样跟着放大.
 */
object PhonePanels {
    private var openCount by mutableIntStateOf(0)
    private var coveringCount by mutableIntStateOf(0)

    /** 开着面板 */
    val open: Boolean get() = openCount > 0

    /** 有一块面板停在最上面, 把整页 (状态栏以下) 盖严了; 正在滑进滑出、往下拖着时不算 */
    val coveringPage: Boolean get() = coveringCount > 0

    /** 面板开着期间记着它; [covering] = 此刻把整页盖严了 */
    @Composable
    internal fun Track(covering: Boolean) {
        DisposableEffect(Unit) {
            openCount++
            onDispose { openCount-- }
        }
        if (covering) DisposableEffect(Unit) {
            coveringCount++
            onDispose { coveringCount-- }
        }
    }
}
