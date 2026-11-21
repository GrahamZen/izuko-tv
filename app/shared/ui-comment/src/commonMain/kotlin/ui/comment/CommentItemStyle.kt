/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.comment

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * 评论项里自己铺底的两样 —— 贴纸回应胶囊 ([CommentItemDefaults.StickerChip])、简要回复块 ([CommentItemDefaults.RepliesBlock]) —— 换一套画法.
 * 没提供 [LocalCommentItemStyle] 时是 M3 那套 (实底 / 描边). 评论铺在模糊封面底上的地方 (平板播放页的评论面板) 由那里提供:
 * 实底在模糊底上是一块板子, 描边与实底的选中态也跟周围只换字色的胶囊不是一套.
 *
 * @property repliesContainer 简要回复块的底
 * @property stickerShape 贴纸胶囊的形状
 * @property stickerContainer 贴纸胶囊的底, 已贴与未贴同一个, 不描边
 * @property stickerSelectedContent 已贴 (自己贴过) 的字色; 未贴是 onSurfaceVariant
 */
@Immutable
class CommentItemStyle(
    val repliesContainer: Color,
    val stickerShape: Shape,
    val stickerContainer: Color,
    val stickerSelectedContent: Color,
)

val LocalCommentItemStyle = staticCompositionLocalOf<CommentItemStyle?> { null }

/** 贴纸胶囊一态的样子. */
@Immutable
internal class StickerChipLook(
    val container: Color,
    val content: Color,
    val border: BorderStroke?,
    val shape: Shape,
)

/** 未贴: 透明底 + outlineVariant 描边; 已贴: secondaryContainer 实底无描边. 提供了 [LocalCommentItemStyle] 时照它. */
@Composable
internal fun stickerChipLook(selected: Boolean): StickerChipLook {
    val colors = MaterialTheme.colorScheme
    val style = LocalCommentItemStyle.current
    if (style != null) {
        return StickerChipLook(
            container = style.stickerContainer,
            content = if (selected) style.stickerSelectedContent else colors.onSurfaceVariant,
            border = null,
            shape = style.stickerShape,
        )
    }
    return StickerChipLook(
        container = if (selected) colors.secondaryContainer else Color.Transparent,
        content = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, colors.outlineVariant),
        shape = RoundedCornerShape(8.dp),
    )
}

/** 简要回复块的底: surfaceContainerHigh; 提供了 [LocalCommentItemStyle] 时照它. */
@Composable
internal fun commentRepliesContainerColor(): Color =
    LocalCommentItemStyle.current?.repliesContainer ?: MaterialTheme.colorScheme.surfaceContainerHigh
