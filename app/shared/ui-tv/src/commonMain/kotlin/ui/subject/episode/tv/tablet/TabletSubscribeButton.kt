/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.widgets.checkedSemantics
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subscription.touch.rememberSubscribeToggle

/**
 * 收藏 ([TabletCollectionButton]) 旁边的「订阅」, 同高同底色的一个铃铛: 点了订上或取消 (见 [rememberSubscribeToggle]),
 * 订着时铃铛带响、是主题色. 订没订还没读出来时不出.
 */
@Composable
internal fun TabletSubscribeButton(vm: EpisodeViewModel) {
    val subscribe = rememberSubscribeToggle(vm.subjectId, title = null) ?: return
    Box(
        Modifier
            .checkedSemantics(subscribe.subscribed)
            .size(32.dp)
            .clip(CircleShape)
            .background(glassContainerColor())
            .clickable(onClick = subscribe.toggle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            subscribe.icon,
            contentDescription = subscribe.label(),
            Modifier.size(18.dp),
            tint = if (subscribe.subscribed) tabletAccent else MaterialTheme.colorScheme.onSurface,
        )
    }
}
