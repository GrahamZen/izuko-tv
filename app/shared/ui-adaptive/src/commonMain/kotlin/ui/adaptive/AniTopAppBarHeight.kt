/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.adaptive

import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp

/**
 * [AniTopAppBar] 默认的高 (标题、左右按钮都在这一截的正中). 手机的触屏外壳改成首页顶上那一行的高 (见 ui-tv 的 TouchPhoneTheme):
 * 系统画的顶栏按钮 (iOS 26 起) 与玻璃圆钮都在那一行的正中, 标题跟它们同一条中线. 别处是 Material 默认的 64dp.
 */
val LocalAniTopAppBarExpandedHeight: ProvidableCompositionLocal<Dp> =
    staticCompositionLocalOf { TopAppBarDefaults.TopAppBarExpandedHeight }
