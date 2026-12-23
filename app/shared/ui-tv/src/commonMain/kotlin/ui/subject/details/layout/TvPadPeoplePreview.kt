/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import me.him188.ani.app.data.models.subject.RelatedCharacterInfo
import me.him188.ani.app.data.models.subject.RelatedPersonInfo
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.subject.person.cardPreview

/*
 * iPad 与 iPhone 详情页的角色 / 制作人员那一格 (GalleryPeopleCell, 见 TvPadPeopleSection) 长按出系统的预览 —— 同海报卡那一个公共的预览
 * (见 CardPreview): 图、名字、标题下那行 (角色「主角 · CV 某某」, 制作人员写职位), 原名那一格上就有, 简介查了补上; 菜单只有分享, 拖出去是链接;
 * 点预览同点那一格 (进角色 / 人物页)。电视的详情页不经这里。
 * 图先给中图 (同那一格的头像; Bangumi 的中图是原图缩到 400 宽, 构图一样), 补简介时换原图 ([CardPreviewTarget.People.largeImageUrl]), 换上只是变清楚。
 */

/** 角色那一格的预览 (同「查看全部」画廊里的那一格); [voiceActorLabel] = 「CV」那几个字 */
internal fun characterCardPreview(info: RelatedCharacterInfo, voiceActorLabel: String): CardPreview = info.cardPreview(voiceActorLabel).toCardPreview()

/** 制作人员那一格的预览 (同「查看全部」画廊里的那一格) */
internal fun staffCardPreview(info: RelatedPersonInfo): CardPreview = info.cardPreview().toCardPreview()
