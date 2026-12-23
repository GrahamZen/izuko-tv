/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.person

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalUriHandler
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItemsWithLifecycle
import me.him188.ani.app.data.models.person.InfoboxRowInfo
import me.him188.ani.app.data.models.person.PersonSubjectSummary
import me.him188.ani.app.navigation.LocalNavigator
import me.him188.ani.app.navigation.SubjectDetailPlaceholder
import me.him188.ani.app.tools.formatDateTime
import me.him188.ani.app.ui.comment.CommentState
import me.him188.ani.app.ui.comment.UIComment
import me.him188.ani.app.ui.external.placeholder.placeholder
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.ImageViewer
import me.him188.ani.app.ui.foundation.LocalAniUiBehavior
import me.him188.ani.app.ui.foundation.ProvideTouchShellUiBehavior
import me.him188.ani.app.ui.foundation.touchShellUiBehavior
import me.him188.ani.app.ui.foundation.avatar.AvatarImage
import me.him188.ani.app.ui.foundation.focus.TvAnchoredStrip
import me.him188.ani.app.ui.foundation.focus.tvBringIntoViewOnFocus
import me.him188.ani.app.ui.foundation.focus.tvHeaderActionFirst
import me.him188.ani.app.ui.foundation.ifThen
import me.him188.ani.app.ui.foundation.layout.rememberConnectedScrollState
import me.him188.ani.app.ui.foundation.rememberImageViewerHandler
import me.him188.ani.app.ui.foundation.tv.tvCardTextInset
import me.him188.ani.app.ui.foundation.tv.tvFocusableCard
import me.him188.ani.app.ui.foundation.tv.tvReadableBlock
import me.him188.ani.app.ui.foundation.widgets.AniBottomSheetDefaults
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.windowSizeCap
import me.him188.ani.app.ui.richtext.RichTextDefaults
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.foundation_richtext_external_app_link_warning_prefix
import me.him188.ani.app.ui.lang.foundation_richtext_open_failed_prefix
import me.him188.ani.app.ui.lang.person_details_career_actor
import me.him188.ani.app.ui.lang.person_details_career_artist
import me.him188.ani.app.ui.lang.person_details_career_illustrator
import me.him188.ani.app.ui.lang.person_details_career_mangaka
import me.him188.ani.app.ui.lang.person_details_career_producer
import me.him188.ani.app.ui.lang.person_details_career_seiyu
import me.him188.ani.app.ui.lang.person_details_career_writer
import me.him188.ani.app.ui.lang.person_details_comments
import me.him188.ani.app.ui.lang.person_details_comments_count
import me.him188.ani.app.ui.lang.person_details_meta
import me.him188.ani.app.ui.lang.person_details_no_comments
import me.him188.ani.app.ui.lang.person_details_person
import me.him188.ani.app.ui.lang.person_details_role_character
import me.him188.ani.app.ui.lang.person_details_role_mecha
import me.him188.ani.app.ui.lang.person_details_role_organization
import me.him188.ani.app.ui.lang.person_details_role_ship
import me.him188.ani.app.ui.lang.subject_details_view_all
import me.him188.ani.app.ui.subject.details.components.COVER_WIDTH_TO_HEIGHT_RATIO
import me.him188.ani.app.ui.subject.details.components.SubjectCommentColumn
import me.him188.ani.app.ui.subject.details.components.SubjectDetailsDefaults
import me.him188.ani.app.ui.subject.details.sections.SectionHeader
import me.him188.ani.app.ui.subject.details.sections.CommentsGridDialog
import me.him188.ani.app.ui.subject.details.sections.CommentThreadDialog
import me.him188.ani.app.ui.subject.details.sections.LocalViewAllCommentsList
import me.him188.ani.app.ui.subject.details.sections.groupThousands
import me.him188.ani.app.ui.subject.details.sections.toPlainText
import me.him188.ani.app.ui.subject.details.sections.viewAllPanelOrigin
import org.jetbrains.compose.resources.stringResource

/**
 * 人物/角色详情内各处点击的导航行为.
 *
 * **有预览环境 ([LocalPeoplePreviewHandler]) 时, 点人物/角色不导航, 而是把预览换成那个人** ——
 * 与页面上点圆头像 ([rememberPeopleClickHandler]) 同一个去处. 先前这里是无条件导航, 于是同一个圆头像
 * "在页面上点开预览、在预览弹窗里点却整页跳走"; 在播放器里代价尤其大: 跳走就离开了播放器, 播放**被暂停**
 * (用户 2026-09-18). 进全屏的入口只留预览头部那颗「打开完整页面」.
 *
 * 点**作品**仍然照常导航: 那本来就是去条目详情页, 预览给不出对应形态.
 *
 * @param onBeforeNavigate 任何导航前调用 (侧边预览 sheet 用它先关闭自己). 走预览分支时不调用 ——
 * 那一路不离开当前弹窗, 只是换个人.
 */
@Immutable
class PeopleDetailsNavigation(
    val onClickPerson: (personId: Int) -> Unit,
    val onClickCharacter: (characterId: Int) -> Unit,
    val onClickSubject: (PersonSubjectSummary) -> Unit,
)

@Composable
fun rememberPeopleDetailsNavigation(onBeforeNavigate: () -> Unit = {}): PeopleDetailsNavigation {
    val navigator = LocalNavigator.current
    val preview = LocalPeoplePreviewHandler.current
    return remember(navigator, onBeforeNavigate, preview) {
        PeopleDetailsNavigation(
            onClickPerson = {
                if (preview != null) {
                    preview(PeoplePreviewTarget.Person(it))
                } else {
                    onBeforeNavigate()
                    navigator.navigatePersonDetails(it)
                }
            },
            onClickCharacter = {
                if (preview != null) {
                    preview(PeoplePreviewTarget.Character(it))
                } else {
                    onBeforeNavigate()
                    navigator.navigateCharacterDetails(it)
                }
            },
            onClickSubject = { subject ->
                onBeforeNavigate()
                navigator.navigateSubjectDetails(
                    subject.subjectId,
                    placeholder = SubjectDetailPlaceholder(
                        id = subject.subjectId,
                        name = subject.name,
                        nameCN = subject.nameCn,
                        coverUrl = subject.imageLarge,
                    ),
                )
            },
        )
    }
}

/** 人物职业/角色类型文案, 用于 `声优 · 518 人收藏` meta 行. */
@Composable
internal fun personKindLabel(career: List<String>): String {
    for (c in career) {
        val res = when (c) {
            "seiyu" -> Lang.person_details_career_seiyu
            "producer" -> Lang.person_details_career_producer
            "mangaka" -> Lang.person_details_career_mangaka
            "artist" -> Lang.person_details_career_artist
            "writer" -> Lang.person_details_career_writer
            "illustrator" -> Lang.person_details_career_illustrator
            "actor" -> Lang.person_details_career_actor
            else -> null
        }
        if (res != null) return stringResource(res)
    }
    return stringResource(Lang.person_details_person)
}

@Composable
internal fun characterRoleLabel(role: Int): String = stringResource(
    when (role) {
        2 -> Lang.person_details_role_mecha
        3 -> Lang.person_details_role_ship
        4 -> Lang.person_details_role_organization
        else -> Lang.person_details_role_character
    },
)

@Composable
internal fun peopleMetaLine(kindLabel: String, collects: Int): String =
    stringResource(Lang.person_details_meta, kindLabel, remember(collects) { groupThousands(collects) })

/**
 * 头部行: 竖版立绘/照片 (固定 110x147, crop 顶部对齐) + 名字/原名/meta 行. 用于单栏与侧边预览.
 */
@Composable
internal fun PeopleHeaderRow(
    imageUrl: String?,
    displayName: String,
    originalName: String?,
    metaLine: String,
    modifier: Modifier = Modifier,
    isPlaceholder: Boolean = false,
    /** 点击图片的回调 (如打开大图查看器). 为 `null` 时图片不可点击. */
    onClickImage: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(110.dp, 147.dp)
                .clip(MaterialTheme.shapes.medium)
                .then(if (onClickImage != null) Modifier.clickable(onClick = onClickImage) else Modifier)
                .placeholder(isPlaceholder),
        ) {
            AvatarImage(
                imageUrl,
                Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
            )
        }
        Column(Modifier.weight(1f)) {
            AniSelectionContainer {
                Text(
                    displayName,
                    Modifier.placeholder(isPlaceholder),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!originalName.isNullOrBlank() && originalName != displayName) {
                AniSelectionContainer {
                    Text(
                        originalName,
                        Modifier.padding(top = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                metaLine,
                Modifier.padding(top = 8.dp).placeholder(isPlaceholder),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** 多栏中栏的标题块: 大标题 + 原名 + meta 行 (对应 Figma `Title` 96 高). */
@Composable
internal fun PeopleTitleBlock(
    displayName: String,
    originalName: String?,
    metaLine: String,
    modifier: Modifier = Modifier,
    isPlaceholder: Boolean = false,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AniSelectionContainer {
            Text(
                displayName,
                Modifier.placeholder(isPlaceholder),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!originalName.isNullOrBlank() && originalName != displayName) {
            AniSelectionContainer {
                Text(
                    originalName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            metaLine,
            Modifier.placeholder(isPlaceholder),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 基本信息键值表, 结构同条目详情的作品信息表. */
@Composable
internal fun PeopleInfoTable(
    rows: List<InfoboxRowInfo>,
    modifier: Modifier = Modifier,
    labelWidth: Dp = 78.dp,
    rowSpacing: Dp = 12.dp,
) {
    Column(modifier.fillMaxWidth().tvReadableBlock(focusable = true), verticalArrangement = Arrangement.spacedBy(rowSpacing)) {
        for (row in rows) {
            Row(Modifier.fillMaxWidth()) {
                Text(
                    row.key,
                    Modifier.width(labelWidth),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                AniSelectionContainer(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(
                        row.value,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** 横向条目卡: 2:3 封面 + 标题 + 说明 (职位/主配角). */
@Composable
internal fun PeopleSubjectCard(
    subject: PersonSubjectSummary,
    caption: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 96.dp,
    /** 长按出的预览 (iPhone / iPad, 见 [PeopleCardPreview]); null = 不出 */
    preview: PeopleCardPreview? = null,
) {
    val previewed = rememberPeopleCardPreview(preview, MaterialTheme.shapes.small, onClick)
    // 描边、内缩与"关掉涟漪焦点层"都只为遥控器示焦服务, 必须一起跟着形态走 —— 见 tvFocusableCard
    val textInset = tvCardTextInset()
    Column(
        modifier.width(width).tvFocusableCard(previewed.onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(COVER_WIDTH_TO_HEIGHT_RATIO).clip(MaterialTheme.shapes.small).then(previewed.imageModifier)) {
            AvatarImage(subject.imageLarge, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        Text(
            subject.displayName,
            Modifier.padding(horizontal = textInset),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (caption != null) {
            Text(
                caption,
                Modifier.padding(horizontal = textInset),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Figma 组件 `PersonCastCard` 的头像宽度; 头像高按 3:4 (96x128). */
internal val PersonCastCardWidth = 96.dp

/**
 * 人物卡, 对应 Figma 组件 `PersonCastCard`: 头像固定 96x128 (crop, 顶部对齐) + 角色名 + 作品名 (左对齐).
 * [circleCrop] 用于真人照片 (声优条): 圆形头像 + 居中文本.
 */
@Composable
internal fun PeoplePortraitCard(
    imageUrl: String?,
    name: String,
    caption: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = PersonCastCardWidth,
    circleCrop: Boolean = false,
    /** 长按出的预览 (iPhone / iPad, 见 [PeopleCardPreview]); null = 不出 */
    preview: PeopleCardPreview? = null,
) {
    val previewed = rememberPeopleCardPreview(preview, if (circleCrop) CircleShape else MaterialTheme.shapes.small, onClick)
    // 描边与文字内缩一起跟着形态走, 同 [PeopleSubjectCard]
    val textInset = tvCardTextInset()
    Column(
        modifier.width(width).tvFocusableCard(previewed.onClick),
        horizontalAlignment = if (circleCrop) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (circleCrop) {
            Box(Modifier.size(width).clip(CircleShape).then(previewed.imageModifier)) {
                AvatarImage(
                    imageUrl,
                    Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                )
            }
        } else {
            Box(Modifier.size(width, width * 4 / 3).clip(MaterialTheme.shapes.small).then(previewed.imageModifier)) {
                AvatarImage(
                    imageUrl,
                    Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                )
            }
        }
        Text(
            name,
            Modifier.padding(horizontal = textInset),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (caption != null) {
            Text(
                caption,
                Modifier.padding(horizontal = textInset),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 通用横滑条区块: 标题 (+可选 查看全部) + 横滑内容.
 *
 * TV 上是锚位条 (聚焦卡停在行首, 入场不横跳), 见 [TvAnchoredStrip]; 手机形态不变.
 * [itemContent] 的第二个参数必须挂到卡片的可聚焦节点上.
 */
@Composable
internal fun <T : Any> PeopleStripSection(
    title: String,
    items: LazyPagingItems<T>,
    modifier: Modifier = Modifier,
    onViewAll: (() -> Unit)? = null,
    itemSpacing: Dp = 12.dp,
    /**
     * 非 null 时横滑内容换成这一行 (预览弹窗的原生行, 见 [PeoplePreviewRows]), [itemContent] 不用. 焦点进到原生行里时 Compose 不替它滚,
     * 整块在焦点进来时自己滚进可见范围.
     */
    nativeRow: (@Composable () -> Unit)? = null,
    itemContent: @Composable (T, Modifier) -> Unit,
) {
    if (items.itemCount == 0) return
    // 标题行的「查看全部」夹在上一块与原生行之间, 上下键按几何挑不中它 (见 tvHeaderActionFirst): 原生行上下键先经过它
    val viewAll = remember { FocusRequester() }
    var viewAllFocused by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth().ifThen(nativeRow != null) { tvBringIntoViewOnFocus() },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onViewAll != null) {
            SectionHeader(
                title,
                actionLabel = stringResource(Lang.subject_details_view_all),
                onAction = onViewAll,
                actionModifier = Modifier.focusRequester(viewAll).onFocusChanged { viewAllFocused = it.isFocused }.viewAllPanelOrigin(),
            )
        } else {
            SectionHeader(title)
        }
        if (nativeRow != null) {
            Box(Modifier.ifThen(onViewAll != null) { tvHeaderActionFirst(viewAll, { viewAllFocused }) }) {
                nativeRow()
            }
        } else {
            TvAnchoredStrip(items.itemCount, itemSpacing = itemSpacing) { i, itemModifier ->
                val item = items[i] ?: return@TvAnchoredStrip
                itemContent(item, itemModifier)
            }
        }
    }
}

/**
 * 评论区块: 标题 (+`N 条` 入口) + 前几条预览 (纯文本, 同条目评价预览). 无评分.
 */
@Composable
internal fun PersonCommentsSection(
    state: CommentState,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier,
    maxPreviewItems: Int = 3,
) {
    val comments = state.list.collectAsLazyPagingItemsWithLifecycle()
    // 标题行右边的「N 条」夹在上一块 (出演作品等横滑行) 与评论之间, 上下键按几何挑不中它 (见 tvHeaderActionFirst):
    // 从上面下来先落到它, 第一条评论按上回到它
    val showAll = remember { FocusRequester() }
    var showAllFocused by remember { mutableStateOf(false) }
    // 电视上点一条直接开那一整楼 (见 ViewAllCommentsList.hasThread); -1 = 没开
    val commentsList = LocalViewAllCommentsList.current
    var threadAt by remember { mutableIntStateOf(-1) }
    if (threadAt >= 0) {
        CommentThreadDialog(stringResource(Lang.person_details_comments), comments, threadAt, showRating = false, onDismissRequest = { threadAt = -1 })
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            stringResource(Lang.person_details_comments),
            actionLabel = state.count?.takeIf { it > 0 }
                ?.let { stringResource(Lang.person_details_comments_count, remember(it) { groupThousands(it) }) }
                ?: stringResource(Lang.subject_details_view_all),
            onAction = onShowAll,
            actionModifier = Modifier.focusRequester(showAll).onFocusChanged { showAllFocused = it.isFocused }.viewAllPanelOrigin(),
        )
        val previewCount = minOf(comments.itemCount, maxPreviewItems)
        if (previewCount == 0) {
            Text(
                stringResource(Lang.person_details_no_comments),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(
                Modifier.tvHeaderActionFirst(showAll, { showAllFocused }, upFromContent = false),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (i in 0 until previewCount) {
                    val comment = comments[i] ?: continue
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PersonCommentPreviewItem(
                        comment,
                        Modifier
                            .ifThen(i == 0) { focusProperties { up = showAll } }
                            .viewAllPanelOrigin()
                            .clip(MaterialTheme.shapes.small)
                            .clickable(onClick = { if (commentsList.hasThread) threadAt = i else onShowAll() }),
                    )
                }
            }
        }
    }
}

/** 单条评论预览: `头像 名字 时间` + 纯文本摘要 (截断). */
@Composable
private fun PersonCommentPreviewItem(
    comment: UIComment,
    modifier: Modifier = Modifier,
    maxTextLines: Int = 3,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AvatarImage(
                comment.author?.avatarUrl,
                Modifier.size(24.dp).clip(CircleShape),
            )
            Text(
                comment.author?.nickname ?: "",
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatDateTime(comment.createdAt, showTime = false),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Text(
            remember(comment) { comment.content.toPlainText() },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = maxTextLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 全量评论 sheet: 复用剧集/条目评论列 ([SubjectCommentColumn]), 支持 BBCode 表情/图片/链接.
 * 与条目评论 sheet 的差别: 人物评论无评分, 也没有 "写评价" 入口.
 *
 * TV 上改为大号居中弹窗 (可导航的纯文本评论卡片网格, 确认键展开全文, 返回键关闭).
 */
@Composable
internal fun PersonCommentsSheet(
    state: CommentState,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    originalCommentsUrl: String? = null,
) {
    // 平板上页面照上游写法, 评论弹窗仍同详情页 (见 touchShellUiBehavior)
    if (touchShellUiBehavior.panelsAsCenteredDialogs) {
        val gridComments = state.list.collectAsLazyPagingItemsWithLifecycle()
        ProvideTouchShellUiBehavior {
            CommentsGridDialog(
                title = stringResource(Lang.person_details_comments),
                comments = gridComments,
                onDismissRequest = onDismissRequest,
                showRating = false,
                count = state.count,
            )
        }
        return
    }
    val browserNavigator = LocalUriHandler.current
    val toaster = LocalToaster.current
    val externalAppLinkWarningPrefix = stringResource(Lang.foundation_richtext_external_app_link_warning_prefix)
    val openLinkFailedPrefix = stringResource(Lang.foundation_richtext_open_failed_prefix)
    val imageViewer = rememberImageViewerHandler()

    ModalBottomSheet(
        onDismissRequest,
        modifier = modifier.windowSizeCap(), // iOS 转屏 (见 windowSizeCap)
        sheetMaxWidth = AniBottomSheetDefaults.sheetMaxWidth(), // 手机的排法上满宽
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                state.count?.takeIf { it > 0 }?.let {
                    stringResource(Lang.person_details_comments) + " · " + remember(it) { groupThousands(it) }
                } ?: stringResource(Lang.person_details_comments),
                Modifier.padding(horizontal = 16.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            SubjectDetailsDefaults.SubjectCommentColumn(
                state = state,
                onClickUrl = { url ->
                    RichTextDefaults.checkSanityAndOpen(
                        url,
                        browserNavigator,
                        toaster,
                        externalAppLinkWarningPrefix,
                        openLinkFailedPrefix,
                    )
                },
                onClickImage = { imageViewer.viewImage(it) },
                onOpenOriginal = originalCommentsUrl?.let { url ->
                    { browserNavigator.openUri(url) }
                },
                connectedScrollState = rememberConnectedScrollState(),
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            )
        }
    }
    ImageViewer(imageViewer) { imageViewer.clear() }
}
