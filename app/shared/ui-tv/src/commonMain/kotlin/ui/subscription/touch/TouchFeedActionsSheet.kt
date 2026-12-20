/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.touch_subscribe_feed_open_subject
import me.him188.ani.app.ui.lang.tv_subscribe_unsubscribe
import org.jetbrains.compose.resources.stringResource

/**
 * 订阅动态每一条右上、「全部订阅」每一行右边的 ⋯ 打开的操作面板 (同 B 站动态的 ⋯): 底部升起, 顶上一行 [title] (哪部, 动态里再写第几话), 下面「查看作品」([onOpenSubject])
 * 与「取消订阅」([onUnsubscribe]) 两行; 选了先收起面板再做.
 */
@Composable
internal fun TouchFeedActionsSheet(
    title: String,
    onOpenSubject: () -> Unit,
    onUnsubscribe: () -> Unit,
    onDismiss: () -> Unit,
) {
    AniCenteredPanelDialog(onDismissRequest = onDismiss, heightFraction = null) {
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Text(
                title,
                Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FeedSheetAction(Icons.Outlined.Info, stringResource(Lang.touch_subscribe_feed_open_subject)) {
                onDismiss()
                onOpenSubject()
            }
            FeedSheetAction(Icons.Outlined.NotificationsOff, stringResource(Lang.tv_subscribe_unsubscribe), MaterialTheme.colorScheme.error) {
                onDismiss()
                onUnsubscribe()
            }
        }
    }
}

@Composable
private fun FeedSheetAction(icon: ImageVector, label: String, color: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).clickable(onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}
