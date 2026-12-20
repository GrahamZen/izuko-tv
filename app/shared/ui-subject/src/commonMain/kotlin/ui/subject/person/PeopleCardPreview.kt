/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.person

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import me.him188.ani.app.data.models.person.PersonSubjectSummary
import me.him188.ani.app.data.models.subject.CharacterInfo
import me.him188.ani.app.data.models.subject.PersonInfo
import me.him188.ani.app.data.models.subject.RelatedCharacterInfo
import me.him188.ani.app.data.models.subject.RelatedPersonInfo
import me.him188.ani.app.data.models.subject.nameCn

/**
 * 人物页 / 角色页那几排卡片 ([PeopleSubjectCard]、[PeoplePortraitCard]) 与「查看全部」画廊 (见 ViewAllGalleries) 里的一格长按出的预览写什么:
 * 一部番 ([Subject]) 或一个角色 / 人物 ([People]).
 * 预览本身由外壳提供 (iPhone / iPad 的系统长按菜单, 见 [LocalPeopleCardPreviewHost]); 没有提供时卡片照常点.
 */
@Immutable
sealed interface PeopleCardPreview {
    /** 一部番: [subtitle] 写卡片底下那行 (职位、主配角); [obscured] = 封面要打码 (预览不给原图). */
    data class Subject(
        val subjectId: Int,
        val title: String,
        val subtitle: String,
        val imageUrl: String,
        val obscured: Boolean,
    ) : PeopleCardPreview

    /** 一个角色或人物: 预览先放 [imageUrl] (同卡片上的图), 补简介时换 [largeImageUrl]; [originalName] 同标题时为空. */
    data class People(
        val target: PeoplePreviewTarget,
        val title: String,
        val originalName: String,
        val subtitle: String,
        val imageUrl: String,
        val largeImageUrl: String,
    ) : PeopleCardPreview
}

/** 一张卡登记成预览后的样子: [imageModifier] 挂在卡片的图上 (预览从这块抬起), 点卡片改用 [onClick] (等系统判定长按与否). */
class PeopleCardPreviewed(val imageModifier: Modifier, val onClick: () -> Unit)

/** 把一张卡登记成长按预览 ([shape] 是那块图的形状, 抬起时照它的圆角). 由外壳实现, 见 [LocalPeopleCardPreviewHost]. */
interface PeopleCardPreviewHost {
    @Composable
    fun register(preview: PeopleCardPreview, shape: CornerBasedShape, onClick: () -> Unit): PeopleCardPreviewed
}

/** 触屏外壳在 iPhone / iPad 上提供 (系统长按菜单); 电视与安卓上为 null, 卡片照常点. */
val LocalPeopleCardPreviewHost = staticCompositionLocalOf<PeopleCardPreviewHost?> { null }

/** [preview] 为 null 或外壳没提供预览时原样返回 [onClick]. */
@Composable
internal fun rememberPeopleCardPreview(preview: PeopleCardPreview?, shape: CornerBasedShape, onClick: () -> Unit): PeopleCardPreviewed {
    val host = LocalPeopleCardPreviewHost.current
    if (host == null || preview == null) return PeopleCardPreviewed(Modifier, onClick)
    return host.register(preview, shape, onClick)
}

/** 这一部的预览; [subtitle] 同卡片底下那行. */
internal fun PersonSubjectSummary.cardPreview(subtitle: String?, obscured: Boolean): PeopleCardPreview =
    PeopleCardPreview.Subject(subjectId, displayName, subtitle.orEmpty(), imageLarge, obscured)

/** 这个角色的预览; [subtitle] 同卡片底下那行 (出自哪部). */
internal fun CharacterInfo.cardPreview(subtitle: String?): PeopleCardPreview = PeopleCardPreview.People(
    PeoplePreviewTarget.Character(id),
    title = displayName,
    originalName = name.takeIf { it.isNotBlank() && it != displayName }.orEmpty(),
    subtitle = subtitle.orEmpty(),
    imageUrl = imageMedium.ifBlank { imageLarge },
    largeImageUrl = imageLarge,
)

/** 这个人物的预览. */
internal fun PersonInfo.cardPreview(subtitle: String?): PeopleCardPreview = PeopleCardPreview.People(
    PeoplePreviewTarget.Person(id),
    title = displayName,
    originalName = name.takeIf { it.isNotBlank() && it != displayName }.orEmpty(),
    subtitle = subtitle.orEmpty(),
    imageUrl = imageMedium.ifBlank { imageLarge },
    largeImageUrl = imageLarge,
)

/** 条目的一个角色的预览: 标题下那行写「主角 · CV 某某」, [voiceActorLabel] = 「CV」那几个字. */
fun RelatedCharacterInfo.cardPreview(voiceActorLabel: String): PeopleCardPreview = character.cardPreview(
    listOfNotNull(
        role.nameCn.takeIf { it.isNotBlank() },
        character.actors.firstOrNull()?.let { "$voiceActorLabel ${it.displayName}" },
    ).joinToString(" · "),
)

/** 条目的一个制作人员的预览: 标题下那行写职位. */
fun RelatedPersonInfo.cardPreview(): PeopleCardPreview = personInfo.cardPreview(position.nameCn)
