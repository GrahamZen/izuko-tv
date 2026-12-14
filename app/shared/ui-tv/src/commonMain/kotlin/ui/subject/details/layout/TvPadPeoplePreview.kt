/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import me.him188.ani.app.data.models.subject.RelatedCharacterInfo
import me.him188.ani.app.data.models.subject.RelatedPersonInfo
import me.him188.ani.app.data.models.subject.nameCn
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenu
import me.him188.ani.app.ui.foundation.tv.wall.TvWallCardSystemMenuEntry
import me.him188.ani.app.ui.subject.person.PeoplePreviewTarget

/*
 * iPad 与 iPhone 详情页的角色 / 制作人员那一格 (GalleryPeopleCell, 见 TvPadPeopleSection) 长按出系统的预览 —— 同海报卡那一个公共的预览
 * (见 CardPreview): 图、名字、标题下那行 (角色「主角 · CV 某某」, 制作人员写职位), 原名那一格上就有, 简介查了补上; 菜单只有分享, 拖出去是链接;
 * 点预览同点那一格 (进角色 / 人物页)。电视的详情页不经这里。
 * 图先给中图 (同那一格的头像; Bangumi 的中图是原图缩到 400 宽, 构图一样), 补简介时换原图 ([CardPreviewTarget.People.largeImageUrl]), 换上只是变清楚。
 */

/** 角色那一格的预览; [voiceActorLabel] = 「CV」那几个字 */
internal fun characterCardPreview(info: RelatedCharacterInfo, voiceActorLabel: String): CardPreview {
    val character = info.character
    val name = character.displayName
    val actor = character.actors.firstOrNull()?.displayName
    return CardPreview(
        CardPreviewTarget.People(PeoplePreviewTarget.Character(character.id), originalName(character.name, name), character.imageLarge),
        title = name,
        subtitle = listOfNotNull(info.role.nameCn.takeIf { it.isNotBlank() }, actor?.let { "$voiceActorLabel $it" }).joinToString(" · "),
        imageUrl = character.imageMedium.ifBlank { character.imageLarge },
    )
}

/** 制作人员那一格的预览 */
internal fun staffCardPreview(info: RelatedPersonInfo): CardPreview {
    val person = info.personInfo
    val name = person.displayName
    return CardPreview(
        CardPreviewTarget.People(PeoplePreviewTarget.Person(person.id), originalName(person.name, name), person.imageLarge),
        title = name,
        subtitle = info.position.nameCn.orEmpty(),
        imageUrl = person.imageMedium.ifBlank { person.imageLarge },
    )
}

/** 预览上的原名: [original] 跟显示名 [displayName] 一样 (没有中文名) 或是空的就不写 */
private fun originalName(original: String, displayName: String): String =
    original.takeIf { it.isNotBlank() && it != displayName }.orEmpty()

/** 一格登记成系统预览后的样子: [modifier] 挂在那一格上 (记下它的位置), 点那一格用 [onClick] (等系统的结果, 见 TvWallCardSystemMenu.deferClick) */
internal class PeopleCellPreview(val modifier: Modifier, val onClick: () -> Unit)

/**
 * 把一格登记成系统的预览 ([preview] 为 null 或平台没接系统菜单时不登记, 照原样点): 预览从格子顶上居中、直径 [circleSize] 的那个圆抬起
 * (同 GalleryPeopleCell 的排法), 框在长按时现取。[onClick] = 点那一格 (点预览同它)。登记了的那一格不该再认长按 (调用方给 GalleryPeopleCell 的长按是 null)。
 */
@Composable
internal fun rememberPeopleCellPreview(preview: CardPreview?, circleSize: Dp, onClick: () -> Unit): PeopleCellPreview {
    val shown = preview?.takeIf { TvWallCardSystemMenu.enabled } ?: return PeopleCellPreview(Modifier, onClick)
    val cell = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val circlePx = with(LocalDensity.current) { circleSize.toPx() }
    TvWallCardSystemMenuEntry(
        shown,
        cover = {
            cell[0]?.takeIf { it.isAttached }?.boundsInWindow()?.let { bounds ->
                val left = bounds.left + (bounds.width - circlePx) / 2
                Rect(left, bounds.top, left + circlePx, bounds.top + circlePx)
            } ?: Rect.Zero
        },
        cornerPx = circlePx / 2,
        onClick = onClick,
    )
    return PeopleCellPreview(
        Modifier.onGloballyPositioned { cell[0] = it },
        onClick = { TvWallCardSystemMenu.deferClick(onClick) },
    )
}
