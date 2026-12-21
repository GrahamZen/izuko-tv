/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenu
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenuEntry
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_feed_more
import org.jetbrains.compose.resources.stringResource

/**
 * 订阅页一部作品的「⋯」(动态的每一条、全部订阅的每一行): 平台接了系统菜单时 (iPhone、iPad, 见 [TvWallCardSystemMenu.enabled]) 登记成
 * 这一部 ([subjectId]; 菜单顶上不出预览, [title] / [subtitle] / [cover] 只在分享时用) 的菜单按钮 —— 点了由系统弹这部的菜单 (同长按卡片的那份,
 * 按住可以滑着选), 这颗只画、收不到点按; 别处 (安卓) 点了 [onClick] (底部的操作面板)。[iconSize] 图标大小。
 */
@Composable
internal fun TouchSubjectMoreButton(
    subjectId: Int,
    title: String,
    subtitle: String,
    cover: String,
    obscured: Boolean,
    iconSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    if (TvWallCardSystemMenu.enabled) {
        TvWallCardSystemMenuEntry(
            CardPreview(CardPreviewTarget.Subject(subjectId), title, subtitle, cover, obscured),
            cover = { coordinates[0]?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero },
            cornerPx = 0f,
            onClick = {},
            menuButton = true,
        )
    }
    IconButton(onClick = onClick, modifier.onGloballyPositioned { coordinates[0] = it }) {
        Icon(
            Icons.Rounded.MoreHoriz,
            contentDescription = stringResource(Lang.touch_subscribe_feed_more),
            modifier = Modifier.size(iconSize),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
