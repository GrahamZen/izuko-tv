/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * **抬起式示焦**的取值: 聚焦的卡片封面放大 [TV_FOCUS_LIFT_SCALE] 并抬起一大片软影 ([TV_FOCUS_LIFT_ELEVATION]), 不画描边.
 *
 * 海报墙的卡片聚焦就是这个样子; 安卓平板上「查看全部」画廊 (原生版) 的作品卡就是海报墙卡, 人物圆头像按同一高度投影, 都不画电视的描边 / 细环.
 * Compose 画的卡片在触屏上不画聚焦.
 */
const val TV_FOCUS_LIFT_SCALE = 1.12f

/** 抬起的高度: 系统阴影的一大片软影 (Apple TV App 聚焦阴影下移 40 pt、模糊 50 pt; 系统阴影 20 dp 时模糊约 28 dp、下移约 10 dp). */
val TV_FOCUS_LIFT_ELEVATION = 20.dp

/** 浅色档的阴影色: 浅底上投影显得重, 透明度减半 (Apple 浅色表里文字阴影也比深色轻一半以上). 深色档是纯黑. */
val TV_FOCUS_LIFT_SHADOW_LIGHT = Color.Black.copy(alpha = 0.5f)

/** 当前配色下抬起的阴影色 (浅色底用 [TV_FOCUS_LIFT_SHADOW_LIGHT]). */
@Composable
@ReadOnlyComposable
fun tvFocusLiftShadowColor(): Color =
    if (MaterialTheme.colorScheme.surface.luminance() >= 0.5f) TV_FOCUS_LIFT_SHADOW_LIGHT else Color.Black
