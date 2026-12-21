/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.rememberCoverCardPreview
import me.him188.ani.app.ui.subject.person.PeopleCardPreview
import me.him188.ani.app.ui.subject.person.PeopleCardPreviewHost
import me.him188.ani.app.ui.subject.person.PeopleCardPreviewed

/*
 * 人物页 / 角色页 (上游的 PeopleDetailsPage) 那几排卡片与「查看全部」画廊 (ViewAllGalleries 的 Compose 版) 里每一格的长按预览: 同详情页的海报卡与角色那一排, 用同一个系统预览 (见 CardPreview)。
 * 番的卡片出番的预览 (收藏、播放、下载、分享), 角色与人物出它们的预览 (只有分享)。由触屏外壳的根提供 (LocalPeopleCardPreviewHost),
 * 平台没接系统菜单时 (安卓) 卡片照常点。iPhone 的「查看全部」是底部面板 (ViewAllSheet), 不登记。
 */
internal object TouchPeopleCardPreviewHost : PeopleCardPreviewHost {
    @Composable
    override fun register(preview: PeopleCardPreview, shape: CornerBasedShape, onClick: () -> Unit): PeopleCardPreviewed {
        val previewed = rememberCoverCardPreview(remember(preview) { preview.toCardPreview() }, shape, onClick)
            ?: return PeopleCardPreviewed(Modifier, onClick)
        return PeopleCardPreviewed(previewed.imageModifier, previewed.onClick)
    }
}

/** 番的卡片: 打码的不给原图 (预览只用那一块的快照, 同海报卡, 见 [CardPreview.obscured]); 角色与人物: 先放中图、补简介时换原图. */
internal fun PeopleCardPreview.toCardPreview(): CardPreview = when (this) {
    is PeopleCardPreview.Subject -> CardPreview(
        CardPreviewTarget.Subject(subjectId),
        title = title,
        subtitle = subtitle,
        imageUrl = imageUrl.takeIf { !obscured },
        obscured = obscured,
    )

    is PeopleCardPreview.People -> CardPreview(
        CardPreviewTarget.People(target, originalName, largeImageUrl),
        title = title,
        subtitle = subtitle,
        imageUrl = imageUrl,
    )
}
