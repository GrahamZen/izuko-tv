/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.foundation.tv.wall

import androidx.compose.runtime.Immutable
import me.him188.ani.app.platform.PhoneCardDetails
import me.him188.ani.app.ui.foundation.tv.nativeview.TvNativeCard
import me.him188.ani.app.ui.richtext.parseBBCodeSummary
import me.him188.ani.app.ui.subject.person.PeoplePreviewTarget

/**
 * 长按抬起后的系统预览写什么 (iPhone 与 iPad; 登记见 [TvWallCardSystemMenuEntry])。预览是平台那边的一个公共组件 (Swift 的 PhoneCardPreviewController):
 * 图、标题、原名、一行信息、评分、简介, 海报卡、轮播、角色与制作人员都是它。[title] / [subtitle] (标题下那行) / [imageUrl] 一开始就写 (那一块上就有的),
 * 其余预览出来后按 [target] 查了补上。
 * [obscured] = 封面要打码 (NSFW 设成模糊的卡): 不给原图地址 ([imageUrl] 为 null), 预览只用那一块的快照 (本来就是糊的),
 * 补信息时也不换成条目的大图 (见 TvWallCardSystemMenu 的 details)。
 */
@Immutable
internal data class CardPreview(
    val target: CardPreviewTarget,
    val title: String,
    val subtitle: String,
    val imageUrl: String?,
    val obscured: Boolean = false,
)

/**
 * 预览的是哪一样, 决定预览出来后补什么、有没有菜单:
 * - [Subject]: 一部番 (海报卡、轮播): 查条目补上原名、季度与连载、评分、简介 (见 cardDetails); 有菜单 (收藏、播放、下载、分享),
 *   拖得出去 (这部的链接; 拖到常驻条或 iPad 的侧边栏上后台播)。
 * - [Episode]: 一集 (订阅动态里的剧照): 预览只是那张剧照, 菜单是播放与图片那几项 (分享、保存、拷贝), 拖出去是这一集的链接, 拖到常驻条或侧边栏上后台播这一集。
 * - [People]: 角色 / 制作人员 (iPad 与 iPhone 详情页那两排): 原名 [People.originalName] 那一格上就有, 查简介补上并换原图 (见 [peopleDetails]); 菜单只有分享, 拖出去是它在 Bangumi 上的链接 (常驻条与侧边栏不接, 没有可播的)。
 * 点预览都同点那一块。
 */
internal sealed interface CardPreviewTarget {
    data class Subject(val subjectId: Int) : CardPreviewTarget

    /**
     * 点那一块就是播这一集, 菜单里的「播放」同它。[originalImageUrl] = 剧照的原图 (图片那几项用它; 预览用小一档的 [CardPreview.imageUrl]);
     * 没有剧照或要打码时为 null, 菜单不列图片那几项, 换成分享这一集的链接。
     */
    data class Episode(val subjectId: Int, val episodeId: Int, val originalImageUrl: String?) : CardPreviewTarget

    /**
     * [originalName] = 原名, 同标题时为空。[largeImageUrl] = 原图: 预览先放中图 ([CardPreview.imageUrl], 同那一格的头像),
     * 补信息时换它 (中图是它缩小的, 构图一样)。
     */
    data class People(val target: PeoplePreviewTarget, val originalName: String, val largeImageUrl: String) : CardPreviewTarget
}

/** 海报卡 (有条目的) 的预览: 写卡片上的标题、那行小字与封面 (打码的卡不给原图, 见 [CardPreview.obscured]) */
internal fun TvNativeCard.cardPreview(subjectId: Int): CardPreview =
    CardPreview(CardPreviewTarget.Subject(subjectId), title, subtitle.orEmpty(), imageUrl.takeIf { !obscure }, obscured = obscure)

/** 角色 / 制作人员预览上补的: 原名、简介 ([summary] 查不到为 null, 不写; 剧透遮罩盖着的几段不写原文) 与原图; 标题下那行 (角色与声优、职位) 一开始就写了, 不换 */
internal fun peopleDetails(people: CardPreviewTarget.People, summary: String?): PhoneCardDetails = PhoneCardDetails(
    originalTitle = people.originalName,
    meta = "",
    score = "",
    ratingSummary = "",
    coverUrl = people.largeImageUrl,
    summary = cardSummary(parseBBCodeSummary(summary.orEmpty()).textWithMasksCovered()),
)
