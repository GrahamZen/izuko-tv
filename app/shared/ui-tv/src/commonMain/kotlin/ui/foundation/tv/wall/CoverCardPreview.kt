/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.toSize

/** 一张卡登记成长按预览后的样子: [imageModifier] 挂在卡片的图上 (预览从这块抬起), 点卡片用 [onClick] (等系统的结果, 见 [TvWallCardSystemMenu.deferClick]) */
internal class CoverCardPreview(val imageModifier: Modifier, val onClick: () -> Unit)

/**
 * 把一张卡登记成系统的长按预览 ([preview] 写什么, [shape] 是那块图的形状, 抬起时照它的圆角)。[onClick] 点卡片, [onOpen] 点预览 (平时同点卡片)。
 * 返回 null = 平台没接系统菜单 (安卓), 卡片照原样认点按与长按; 登记了的卡片自己不再认长按。
 */
@Composable
internal fun rememberCoverCardPreview(
    preview: CardPreview,
    shape: CornerBasedShape,
    onClick: () -> Unit,
    onOpen: () -> Unit = onClick,
): CoverCardPreview? {
    if (!TvWallCardSystemMenu.enabled) return null
    val image = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var cornerPx by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    TvWallCardSystemMenuEntry(
        preview,
        cover = { image[0]?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero },
        cornerPx = cornerPx,
        onClick = onOpen,
    )
    return CoverCardPreview(
        Modifier.onGloballyPositioned {
            image[0] = it
            cornerPx = shape.topStart.toPx(it.size.toSize(), density)
        },
        onClick = { TvWallCardSystemMenu.deferClick(onClick) },
    )
}
