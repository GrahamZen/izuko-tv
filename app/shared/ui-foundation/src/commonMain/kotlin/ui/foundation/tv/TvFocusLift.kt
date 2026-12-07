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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * **抬起式示焦**的取值: 聚焦的卡片封面放大 [TV_FOCUS_LIFT_SCALE] 并抬起一大片软影 ([TV_FOCUS_LIFT_ELEVATION]), 不画描边.
 *
 * 海报墙的卡片 (电视与平板一样) 聚焦就是这个样子. 平板 (触屏) 上别处的卡片聚焦也照这一套, 不画电视的描边 / 细环:
 * 「查看全部」画廊的作品卡 (Compose 版用 [tvFocusLift], 原生版就是海报墙卡) 与人物圆头像 (原生版按同一高度投影).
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

/**
 * 按聚焦程度 [progress] (0..1, 只在绘制阶段读) 把这一块放大并抬起: 挂在封面上 (定尺寸之后), 按 [shape] 裁剪并投影.
 * 只动图层属性, 不占布局, 邻居不动; 封面下面的字要让开放大多伸出的那截 (封面高 × ([scale] − 1) / 2), 由卡片自己挪.
 */
fun Modifier.tvFocusLift(
    progress: () -> Float,
    shape: Shape,
    shadowColor: Color,
    scale: Float = TV_FOCUS_LIFT_SCALE,
): Modifier = graphicsLayer {
    val p = progress()
    val s = 1f + (scale - 1f) * p
    scaleX = s
    scaleY = s
    this.shape = shape
    clip = true
    shadowElevation = TV_FOCUS_LIFT_ELEVATION.toPx() * p
    ambientShadowColor = shadowColor
    spotShadowColor = shadowColor
}
