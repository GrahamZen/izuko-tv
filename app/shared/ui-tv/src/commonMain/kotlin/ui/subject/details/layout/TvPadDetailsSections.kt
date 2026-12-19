/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import me.him188.ani.app.data.models.subject.RelatedCharacterInfo
import me.him188.ani.app.data.models.subject.RelatedPersonInfo
import me.him188.ani.app.data.models.subject.RelatedSubjectInfo
import me.him188.ani.app.data.models.subject.Tag
import me.him188.ani.app.tools.formatDateTime
import me.him188.ani.app.ui.comment.UIComment
import me.him188.ani.app.ui.comment.UIRichText
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.avatar.AvatarImage
import me.him188.ani.app.ui.foundation.rememberAsyncImageRetryState
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.tv.FillTvTmdbTextsFromCache
import me.him188.ani.app.ui.foundation.tv.LocalTvPointerUi
import me.him188.ani.app.ui.foundation.tv.isTouchPhone
import me.him188.ani.app.ui.foundation.tv.rememberTvTmdbTitles
import me.him188.ani.app.ui.foundation.tv.tvGridBleed
import me.him188.ani.app.ui.foundation.tv.tvRowPastStartDim
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.tv.tvUseOriginalTitle
import me.him188.ani.app.ui.foundation.tv.wall.CardPreview
import me.him188.ani.app.ui.foundation.tv.wall.CardPreviewTarget
import me.him188.ani.app.ui.foundation.tv.wall.rememberCoverCardPreview
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.aniGlassButtonColor
import me.him188.ani.app.ui.foundation.widgets.aniGlassEdge
import me.him188.ani.app.ui.foundation.widgets.aniPanelSubtitleStyle
import me.him188.ani.app.ui.foundation.widgets.aniVerticalScrollFade
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_episode_close
import me.him188.ani.app.ui.lang.subject_details_characters
import me.him188.ani.app.ui.lang.subject_details_episodes
import me.him188.ani.app.ui.lang.subject_details_related_subjects
import me.him188.ani.app.ui.lang.subject_details_staff
import me.him188.ani.app.ui.lang.subject_details_voice_actor_label
import me.him188.ani.app.ui.lang.subject_details_tags
import me.him188.ani.app.ui.lang.subject_details_tab_comments
import me.him188.ani.app.ui.lang.subject_details_view_all
import me.him188.ani.app.ui.lang.pad_subject_details_all_episodes
import me.him188.ani.app.ui.lang.subject_episode_cache
import me.him188.ani.app.ui.rating.FiveRatingStars
import me.him188.ani.app.ui.richtext.UIRichElement
import me.him188.ani.app.ui.subject.details.components.COVER_WIDTH_TO_HEIGHT_RATIO
import me.him188.ani.app.ui.subject.details.components.rememberNavigateToRelatedSubject
import me.him188.ani.app.ui.subject.details.components.renderSubjectRelation
import me.him188.ani.app.ui.subject.details.sections.CharactersViewAllDialog
import me.him188.ani.app.ui.subject.details.sections.EPISODE_CARD_CORNER
import me.him188.ani.app.ui.subject.details.sections.EPISODE_IMAGE_NAME_ALPHA
import me.him188.ani.app.ui.subject.details.sections.EPISODE_IMAGE_TRACK_ALPHA
import me.him188.ani.app.ui.subject.details.sections.EPISODE_PROGRESS_BAR_HEIGHT
import me.him188.ani.app.ui.subject.details.sections.EPISODE_PROGRESS_BAR_SIDE_INSET
import me.him188.ani.app.ui.subject.details.sections.EPISODE_PROGRESS_BOTTOM_INSET
import me.him188.ani.app.ui.subject.details.sections.EPISODE_STILL_SCRIM_ALPHA
import me.him188.ani.app.ui.subject.details.sections.EPISODE_STILL_SCRIM_START
import me.him188.ani.app.ui.subject.details.sections.GalleryPeopleCell
import me.him188.ani.app.ui.subject.details.sections.StaffViewAllDialog
import me.him188.ani.app.ui.subject.details.sections.VIEW_ALL_GALLERY_COLUMN_SPACING
import me.him188.ani.app.ui.subject.details.sections.VIEW_ALL_GALLERY_TEXT_GAP
import me.him188.ani.app.ui.subject.details.sections.episodeStillImageUrl
import me.him188.ani.app.ui.subject.details.sections.episodeMetaText
import me.him188.ani.app.ui.subject.details.sections.focusEpisodeCardColors
import me.him188.ani.app.ui.subject.details.sections.groupThousands
import me.him188.ani.app.ui.subject.details.sections.rememberCharacterGalleryItems
import me.him188.ani.app.ui.subject.details.sections.rememberStaffGalleryItems
import me.him188.ani.app.ui.subject.details.sections.tvEpisodeName
import me.him188.ani.app.ui.subject.episode.list.EpisodeListItem
import me.him188.ani.app.ui.subject.person.PeoplePreviewTarget
import me.him188.ani.app.ui.subject.person.PeopleRowItem
import me.him188.ani.app.ui.subject.person.rememberPeopleClickHandler
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/*
 * 触屏详情页 (SubjectDetailsPadPage) 头部以下的各区: 选集、角色、制作人员、评价、关联作品. 每区一行标题 + 一条横滑行
 * (行两端留 [TV_PAD_DETAILS_PADDING], 滑动时卡片一直画到页面右缘). 卡片的样子沿用遥控器版 (选集剧照卡、圆头像、海报卡、评论卡),
 * 但没有任何焦点效果: 点一下就是动作, 按下出涟漪.
 */

/** 区块标题行: 标题 (+ 一句计数) 在左, 右边一个「查看全部 ›」. */
@Composable
internal fun TvPadSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    /** 标题行右端的几个文字按钮 (如选集区的缓存与全部选集, 见 [TvPadSectionTextAction]). */
    actions: @Composable RowScope.() -> Unit = {},
    /** 这一区是横滑行时给它的状态: 标题行最右端再放 [TvPointerUi.RowHeaderActions] (电脑版的左右翻页). */
    row: LazyListState? = null,
) {
    Row(
        modifier.fillMaxWidth().height(TV_PAD_SECTION_HEADER_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.weight(1f))
        actions()
        if (actionLabel != null) {
            TextButton(
                onClick = onAction,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) {
                Text(actionLabel)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, Modifier.size(18.dp))
            }
        }
        if (row != null) LocalTvPointerUi.current.RowHeaderActions(row)
    }
}

/** 区块标题行右端的文字按钮: 图标 + 字, 淡一档的正文色 (如选集区的「缓存」「全部选集」). */
@Composable
internal fun TvPadSectionTextAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 6.dp))
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 选集
// ---------------------------------------------------------------------------------------------------------------------

/** 选集行的卡宽: 一屏放几张整卡 (每张至少 [TV_PAD_EPISODE_MIN_WIDTH], 最多 [TV_PAD_EPISODES_PER_ROW] 张), 由行宽 [rowWidth] 倒推. */
private fun tvPadEpisodeCardWidth(rowWidth: Dp): Dp {
    val count = ((rowWidth + TV_PAD_EPISODE_GAP) / (TV_PAD_EPISODE_MIN_WIDTH + TV_PAD_EPISODE_GAP)).toInt()
        .coerceIn(1, TV_PAD_EPISODES_PER_ROW)
    return (rowWidth - TV_PAD_EPISODE_GAP * (count - 1)) / count
}

/**
 * 选集区: 标题行 (标题 + 集数, 右端缓存与全部选集) + 剧照卡横滑行 (一屏正好 [TV_PAD_EPISODES_PER_ROW] 张). 进页时行滚到当前集
 * (它前面露一张), 之后不再自己动. 点卡片播放, 长按开本集详情 (剧照 + 完整简介 + 标记看过 / 取消看过).
 * [startBleed]: 横滑行往左多伸出去的宽度 (详情页里到屏幕左缘, 滑出去的卡片从侧边栏底下出屏, 见 TvPadDetailsScaffold).
 */
@Composable
internal fun TvPadEpisodesSection(
    episodes: List<EpisodeListItem>,
    currentEpisodeId: Int?,
    stills: Map<Int, String>,
    playProgress: Map<Int, Float>,
    runtimes: Map<Int, Int>,
    overviews: Map<Int, String>,
    names: Map<Int, String>,
    onPlay: (EpisodeListItem) -> Unit,
    onSetCollectionType: (EpisodeListItem, UnifiedCollectionType) -> Unit,
    onClickCache: (() -> Unit)?,
    onShowAllEpisodes: () -> Unit,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
    startBleed: Dp = 0.dp,
) {
    var detailsTarget by remember { mutableStateOf<EpisodeListItem?>(null) }
    val rowState = rememberLazyListState()
    val pointer = LocalTvPointerUi.current
    // 进页对齐到当前集只做一次 (返回本页时行的位置由 rememberLazyListState 恢复, 不再跳)
    var aligned by rememberSaveable { mutableStateOf(false) }
    val currentIndex = episodes.indexOfFirst { it.episodeId == currentEpisodeId }
    LaunchedEffect(currentIndex) {
        if (aligned || currentIndex < 0) return@LaunchedEffect
        rowState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
        aligned = true
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 一屏正好放下几张整卡: 卡宽由行宽倒推, 高按剧照比例
        // 手机 (isTouchPhone) 一张整卡就占满一屏: 改成定宽, 一屏露一张半
        val phone = isTouchPhone()
        val cardWidth = if (phone) TV_PAD_PHONE_EPISODE_WIDTH else tvPadEpisodeCardWidth(maxWidth - horizontalPadding * 2)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TV_PAD_SECTION_CONTENT_GAP)) {
            TvPadSectionHeader(
                stringResource(Lang.subject_details_episodes),
                Modifier.padding(horizontal = horizontalPadding),
                note = episodes.size.toString(),
                actions = {
                    // 手机上下载在头部那排小按钮里
                    onClickCache?.takeIf { !phone }?.let { TvPadSectionTextAction(Icons.Rounded.Download, stringResource(Lang.subject_episode_cache), it) }
                    TvPadSectionTextAction(Icons.Rounded.GridView, stringResource(Lang.pad_subject_details_all_episodes), onShowAllEpisodes)
                },
                row = rowState,
            )
            LazyRow(
                Modifier.tvGridBleed(start = startBleed).then(pointer.rowModifier(rowState)),
                state = rowState,
                contentPadding = PaddingValues(start = horizontalPadding + startBleed, end = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(TV_PAD_EPISODE_GAP),
                flingBehavior = tvTouchFlingBehavior(),
            ) {
                itemsIndexed(episodes, key = { _, it -> it.episodeId }) { index, item ->
                    Column(
                        Modifier.width(cardWidth).tvRowPastStartDim(rowState, index),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pointer.EpisodeCard(
                            watched = item.isDoneOrDropped,
                            onShowDetails = { detailsTarget = item },
                            onToggleWatched = {
                                onSetCollectionType(item, if (item.isDoneOrDropped) UnifiedCollectionType.NOT_COLLECTED else UnifiedCollectionType.DONE)
                            },
                        ) {
                            TvPadEpisodeCard(
                                item,
                                stillUrl = stills[item.episodeId],
                                isCurrent = item.episodeId == currentEpisodeId,
                                progress = playProgress[item.episodeId],
                                names = names,
                                onClick = { onPlay(item) },
                                onLongClick = { detailsTarget = item },
                                modifier = pointer.cardModifier().fillMaxWidth().aspectRatio(TV_PAD_EPISODE_WIDTH / TV_PAD_EPISODE_HEIGHT),
                            )
                        }
                        episodeMetaText(runtimes[item.episodeId], item.airDate)?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            pointer.RowFooter(rowState)
        }
    }
    val scope = rememberCoroutineScope()
    detailsTarget?.let { target ->
        TvEpisodeDetailsDialog(
            target,
            episodes = episodes,
            onNavigate = { next ->
                detailsTarget = next
                // 背后的选集行跟着滚到这一集 (它前面露一张, 同进页时的对齐)
                val index = episodes.indexOf(next)
                if (index >= 0) scope.launch { rowState.animateScrollToItem((index - 1).coerceAtLeast(0)) }
            },
            stillUrl = stills[target.episodeId],
            reserveStill = stills.isNotEmpty(),
            runtime = runtimes[target.episodeId],
            overview = overviews[target.episodeId],
            names = names,
            onSetCollectionType = { type -> onSetCollectionType(target, type) },
            onDismiss = { detailsTarget = null },
        )
    }
}

/**
 * 选集卡 (同遥控器版 FocusEpisodeCard 的样子: 剧照铺满、底部压暗写集号与集名; 没剧照时是玻璃底的文字卡).
 * 平板详情页的选集、平板播放页视频下面那一排 (不传剧照) 与侧边选集面板共用. 点击 / 长按都出涟漪.
 *
 * 观看状态 (同 Apple TV: 看完的打勾, 进度只给看到一半的; 一排里多数集看过时不至于每张都拖一条满的进度条):
 * - 正在看: 集号前画声浪图标, 底色是主题色那一档; 不画进度 (进度在播放器上).
 * - 看完 (标了看过 / 抛弃): 集号后一个 ✓, 字压暗 (见 focusEpisodeCardColors); 有剧照时整张图再盖一层半透明黑. 不画进度.
 * - 看到一半: 有剧照时图底一条细进度条; 文字卡从左往右铺一层淡淡的中性色到看到的位置 (不用主题色, 免得像「正在看」).
 *
 * 集号与集名平时贴卡片底部 (有剧照时压在底部的暗色渐变上); [centerText] 为 true 且没剧照时改成上下居中
 * (视频下面那一排的矮文字卡用: 贴底时上面空出的比下面多, 看着往下坠).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvPadEpisodeCard(
    item: EpisodeListItem,
    stillUrl: String?,
    isCurrent: Boolean,
    progress: Float?,
    names: Map<Int, String>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    centerText: Boolean = false,
) {
    val watched = item.isDoneOrDropped
    val colors = focusEpisodeCardColors(isPlaying = isCurrent, isWatched = watched, monochrome = false, glass = true)
    val partial = progress?.takeIf { !watched && !isCurrent && it > 0f && it < 1f }
    val onImage = stillUrl != null
    Box(
        modifier
            .clip(RoundedCornerShape(EPISODE_CARD_CORNER))
            .background(colors.container)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        if (stillUrl != null) {
            val retry = rememberAsyncImageRetryState(stillUrl)
            AsyncImage(
                if (retry.suppressed) null else remember(stillUrl) { episodeStillImageUrl(stillUrl) },
                contentDescription = null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { retry.onError() },
                // 与遥控器版选集卡 / 本集详情弹窗共用同一份解码
                decodeAtOriginalSize = true,
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        EPISODE_STILL_SCRIM_START to Color.Transparent,
                        1f to Color.Black.copy(alpha = EPISODE_STILL_SCRIM_ALPHA),
                    ),
                ),
            )
            if (watched && !isCurrent) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = TV_PAD_WATCHED_STILL_DIM_ALPHA)))
            }
        } else if (partial != null) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(partial)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = TV_PAD_PARTIAL_FILL_ALPHA)),
            )
        }
        val centered = centerText && !onImage
        Column(
            Modifier.align(if (centered) Alignment.CenterStart else Alignment.BottomStart).fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(
                    bottom = when {
                        centered -> 0.dp
                        onImage && partial != null -> 14.dp
                        else -> 10.dp
                    },
                ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val sortColor = if (onImage) Color.White else colors.sort
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (isCurrent) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, Modifier.size(16.dp), tint = sortColor)
                }
                Text(
                    item.sort.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = sortColor,
                    maxLines = 1,
                )
                if (watched) {
                    Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(14.dp), tint = sortColor)
                }
            }
            Text(
                item.tvEpisodeName(names),
                style = MaterialTheme.typography.bodyMedium,
                color = if (onImage) Color.White.copy(alpha = EPISODE_IMAGE_NAME_ALPHA) else colors.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onImage && partial != null) {
            Box(
                Modifier.align(Alignment.BottomStart)
                    .padding(horizontal = EPISODE_PROGRESS_BAR_SIDE_INSET)
                    .padding(bottom = EPISODE_PROGRESS_BOTTOM_INSET)
                    .fillMaxWidth()
                    .height(EPISODE_PROGRESS_BAR_HEIGHT)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = EPISODE_IMAGE_TRACK_ALPHA)),
            ) {
                Box(Modifier.fillMaxWidth(partial).fillMaxHeight().background(colors.progress))
            }
        }
    }
}

/**
 * 只显示集号的一格 (平板播放页侧边选集面板的「集号」样子, 同全部选集弹窗的集号格): 集号居中, 观看状态同 [TvPadEpisodeCard] ——
 * 正在看的前面画声浪图标、底色是主题色那一档; 看完的后面打勾、字压暗; 看到一半的从左铺一层淡淡的中性色到看到的位置. 点击 / 长按都出涟漪.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvPadEpisodeNumberCell(
    item: EpisodeListItem,
    isCurrent: Boolean,
    progress: Float?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val watched = item.isDoneOrDropped
    val colors = focusEpisodeCardColors(isPlaying = isCurrent, isWatched = watched, monochrome = false, glass = true)
    val partial = progress?.takeIf { !watched && !isCurrent && it > 0f && it < 1f }
    Box(
        modifier
            .height(TV_PAD_EPISODE_NUMBER_HEIGHT)
            .clip(RoundedCornerShape(TV_PAD_EPISODE_NUMBER_CORNER))
            .background(colors.container)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        if (partial != null) {
            Box(
                Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(partial)
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = TV_PAD_PARTIAL_FILL_ALPHA)),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (isCurrent) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, Modifier.size(14.dp), tint = colors.sort)
            }
            Text(item.sort.toString(), style = MaterialTheme.typography.titleSmall, color = colors.sort, maxLines = 1)
            if (watched) {
                Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(14.dp), tint = colors.sort)
            }
        }
    }
}

/** 集号格的高、圆角与最窄宽度 (同全部选集弹窗的集号格). */
private val TV_PAD_EPISODE_NUMBER_HEIGHT = 52.dp
private val TV_PAD_EPISODE_NUMBER_CORNER = 12.dp
internal val TV_PAD_EPISODE_NUMBER_MIN_WIDTH = 72.dp

/** 看完的剧照卡整张图上再盖的那层黑的不透明度 (正在看的那张不盖). */
private const val TV_PAD_WATCHED_STILL_DIM_ALPHA = 0.45f

/** 看到一半的文字卡从左铺到进度位置的那层中性色 (onSurface) 的不透明度. */
private const val TV_PAD_PARTIAL_FILL_ALPHA = 0.10f

/** 弹窗标题行右端的玻璃按钮 (「下载」胶囊、关闭圆钮): 高 [TV_PAD_GLASS_BUTTON_HEIGHT], 淡白底 + 细高光边, 同面板弹窗的按钮. */
@Composable
private fun TvPadGlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(TV_PAD_GLASS_BUTTON_HEIGHT),
        shape = CircleShape,
        color = aniGlassButtonColor(),
        border = aniGlassEdge(),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/**
 * 简介弹窗 (点头部的简介或标签行的「更多标签」开): 居中玻璃面板, 标题是条目名、下面一行放送日期与话数 ([meta]), 右上角关闭;
 * 中间全文 (末尾跟别名), 滚不完的那边渐隐; 最下面全部标签, 不随全文滚, 点标签关弹窗进搜索. 触屏用.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvPadSummaryDialog(
    title: String,
    summary: String,
    aliases: String?,
    meta: String?,
    tags: List<Tag>,
    onClickTag: (Tag) -> Unit,
    onDismiss: () -> Unit,
) {
    // 简介里段落之间常连着好几个空行 (尤其「简介原文」前面), 照原样会空出一大块: 连着的空行并成一个
    val text = remember(summary, aliases) {
        listOf(summary, aliases.orEmpty()).filter { it.isNotBlank() }.joinToString("\n\n").replace(TV_PAD_SUMMARY_EXTRA_BLANK_LINES, "\n\n")
    }
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AniSelectionContainer { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    meta?.let {
                        Text(it, style = aniPanelSubtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                TvPadGlassButton(onClick = onDismiss, Modifier.width(TV_PAD_GLASS_BUTTON_HEIGHT)) {
                    Icon(Icons.Rounded.Close, stringResource(Lang.subject_episode_close), Modifier.size(20.dp))
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(TV_PAD_SUMMARY_DIALOG_SECTION_GAP)) {
            if (text.isNotEmpty()) {
                val scroll = rememberScrollState()
                AniSelectionContainer(Modifier.weight(1f, fill = false).aniVerticalScrollFade(scroll).verticalScroll(scroll, flingBehavior = tvTouchFlingBehavior())) {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            if (tags.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(TV_PAD_SUMMARY_DIALOG_TAG_GAP)) {
                    Text(
                        stringResource(Lang.subject_details_tags),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(TV_PAD_SUMMARY_DIALOG_TAG_GAP),
                        verticalArrangement = Arrangement.spacedBy(TV_PAD_SUMMARY_DIALOG_TAG_GAP),
                    ) {
                        tags.forEach { tag ->
                            TvTagChip(
                                tag.name,
                                Modifier.clickable {
                                    onDismiss()
                                    onClickTag(tag)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 角色 / 制作人员
// ---------------------------------------------------------------------------------------------------------------------

/**
 * 角色区: 圆头像横滑行 (同「查看全部」人物画廊的格子 [GalleryPeopleCell]: 圆 + 名字 + 「配音 某某」, 主角压一枚「主角」标签),
 * 取全部角色 [all], 滑到哪加载到哪; 点头像开人物预览. 一行放不下全部时标题行有「查看全部」(开全量弹窗). [startBleed] 同选集区 ([TvPadEpisodesSection]).
 */
@Composable
internal fun TvPadCharactersSection(
    all: LazyPagingItems<RelatedCharacterInfo>,
    totalCount: Int?,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
    startBleed: Dp = 0.dp,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val onClickCharacter = rememberPeopleClickHandler()
    val voiceActor = stringResource(Lang.subject_details_voice_actor_label)
    TvPadPeopleSection(
        title = stringResource(Lang.subject_details_characters),
        items = rememberCharacterGalleryItems(all),
        totalCount = totalCount,
        onBind = { index -> all[index] },
        onClick = { index -> all.peek(index)?.let { onClickCharacter(PeoplePreviewTarget.Character(it.character.id)) } },
        preview = { index -> all.peek(index)?.let { characterCardPreview(it, voiceActor) } },
        onShowAll = { showAll = true },
        horizontalPadding = horizontalPadding,
        startBleed = startBleed,
        modifier = modifier,
    )
    if (showAll) {
        CharactersViewAllDialog(all, totalCount, onDismissRequest = { showAll = false })
    }
}

/** 制作人员区: 同 [TvPadCharactersSection], 名字下面写职位. */
@Composable
internal fun TvPadStaffSection(
    all: LazyPagingItems<RelatedPersonInfo>,
    totalCount: Int?,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
    startBleed: Dp = 0.dp,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    val onClickPerson = rememberPeopleClickHandler()
    TvPadPeopleSection(
        title = stringResource(Lang.subject_details_staff),
        items = rememberStaffGalleryItems(all),
        totalCount = totalCount,
        onBind = { index -> all[index] },
        onClick = { index -> all.peek(index)?.let { onClickPerson(PeoplePreviewTarget.Person(it.personInfo.id)) } },
        preview = { index -> all.peek(index)?.let { staffCardPreview(it) } },
        onShowAll = { showAll = true },
        horizontalPadding = horizontalPadding,
        startBleed = startBleed,
        modifier = modifier,
    )
    if (showAll) {
        StaffViewAllDialog(all, totalCount, onDismissRequest = { showAll = false })
    }
}

/**
 * 圆头像横滑行: 格子定宽 ([tvPadPersonCellWidth]), 圆的直径 [TV_PAD_PERSON_CIRCLE], 格间距同人物画廊 ([VIEW_ALL_GALLERY_COLUMN_SPACING]),
 * 同选集 / 关联作品那几排往两侧出血; 放不下的从右边露出一截. [onBind] 在画到第几个时调 (让分页接着取).
 */
@Composable
private fun TvPadPeopleSection(
    title: String,
    items: List<PeopleRowItem?>,
    totalCount: Int?,
    onBind: (index: Int) -> Unit,
    onClick: (index: Int) -> Unit,
    preview: (index: Int) -> CardPreview?,
    onShowAll: () -> Unit,
    horizontalPadding: Dp,
    startBleed: Dp,
    modifier: Modifier = Modifier,
) {
    val cellWidth = tvPadPersonCellWidth()
    val rowState = rememberLazyListState()
    val pointer = LocalTvPointerUi.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = VIEW_ALL_GALLERY_COLUMN_SPACING
        // 一屏整个露出几个: 一共比这多才给「查看全部」
        val fullyShown = ((maxWidth - horizontalPadding * 2 + gap) / (cellWidth + gap)).toInt()
        Column(verticalArrangement = Arrangement.spacedBy(TV_PAD_SECTION_CONTENT_GAP)) {
            TvPadSectionHeader(
                title,
                Modifier.padding(horizontal = horizontalPadding),
                note = totalCount?.toString(),
                actionLabel = if ((totalCount ?: items.size) > fullyShown) stringResource(Lang.subject_details_view_all) else null,
                onAction = onShowAll,
                row = rowState,
            )
            LazyRow(
                Modifier.tvGridBleed(start = startBleed).then(pointer.rowModifier(rowState)),
                state = rowState,
                contentPadding = PaddingValues(start = horizontalPadding + startBleed, end = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(gap),
                flingBehavior = tvTouchFlingBehavior(),
            ) {
                items(items.size) { index ->
                    onBind(index)
                    // 长按出系统的预览 (iPhone 与 iPad), 从圆头像抬起
                    val cellPreview = rememberCoverCardPreview(preview(index), CircleShape, onClick = { onClick(index) })
                    GalleryPeopleCell(
                        items[index],
                        cellWidth,
                        circleSize = TV_PAD_PERSON_CIRCLE,
                        onClick = cellPreview?.onClick ?: { onClick(index) },
                        onLongPress = null,
                        modifier = Modifier.tvRowPastStartDim(rowState, index).then(pointer.cardModifier()),
                        circleModifier = cellPreview?.imageModifier ?: Modifier,
                    )
                }
            }
            pointer.RowFooter(rowState)
        }
    }
}

/**
 * 一格多宽: 圆两边各留 [TV_PAD_PERSON_CIRCLE_SIDE_ROOM], 且名字那一行 (字号随界面缩放、系统字号) 写得下 [TV_PAD_PERSON_NAME_MIN_CHARS] 个汉字.
 * 按实际字体量, 界面放大时格子跟着变宽.
 */
@Composable
private fun tvPadPersonCellWidth(): Dp {
    val measurer = rememberTextMeasurer()
    // 同 GalleryPeopleCell 名字那一行
    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current
    val nameWidth = remember(measurer, style, density) {
        with(density) { measurer.measure(TV_PAD_PERSON_NAME_SAMPLE, style, maxLines = 1).size.width.toDp() }
    }
    return maxOf(nameWidth, TV_PAD_PERSON_CIRCLE + TV_PAD_PERSON_CIRCLE_SIDE_ROOM * 2)
}

/** [width] 里每格至少 [minCell]、格间 [gap] 时放得下几格 (至少一格, 至多 [maxColumns] 格). */
private fun tvPadColumns(width: Dp, minCell: Dp, gap: Dp, maxColumns: Int = Int.MAX_VALUE): Int =
    ((width + gap) / (minCell + gap)).toInt().coerceIn(1, maxColumns)

// ---------------------------------------------------------------------------------------------------------------------
// 评价
// ---------------------------------------------------------------------------------------------------------------------

/**
 * 评价区: 一行等宽的评论卡, 放得下几张就几张 (按页面宽度定张数, 每张至少 [TV_PAD_REVIEW_MIN_WIDTH]), 不能滑;
 * 点卡进全量评论里它自己那一条, 标题行「查看全部」从第一条起.
 */
@Composable
internal fun TvPadReviewsSection(
    comments: LazyPagingItems<UIComment>,
    totalCount: Int?,
    onShowAll: (initialIndex: Int) -> Unit,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TV_PAD_SECTION_CONTENT_GAP)) {
        TvPadSectionHeader(
            stringResource(Lang.subject_details_tab_comments),
            Modifier.padding(horizontal = horizontalPadding),
            note = totalCount?.takeIf { it > 0 }?.let { groupThousands(it) },
            actionLabel = stringResource(Lang.subject_details_view_all),
            onAction = { onShowAll(0) },
        )
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding)) {
            val columns = tvPadColumns(maxWidth, TV_PAD_REVIEW_MIN_WIDTH, TV_PAD_REVIEW_GAP)
            val shown = minOf(comments.itemCount, columns)
            Row(horizontalArrangement = Arrangement.spacedBy(TV_PAD_REVIEW_GAP)) {
                repeat(columns) { index ->
                    val comment = if (index < shown) comments[index] else null
                    if (comment != null) {
                        TvPadReviewCard(comment, onClick = { onShowAll(index) }, Modifier.weight(1f))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 一张评论卡: 头像 / 昵称 / 星级 / 日期一行, 正文四行截断; 半透明底透出模糊背景. */
@Composable
private fun TvPadReviewCard(comment: UIComment, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(TV_PAD_REVIEW_HEIGHT),
        shape = RoundedCornerShape(TV_PAD_REVIEW_CORNER),
        color = glassContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AvatarImage(comment.author?.avatarUrl, Modifier.size(28.dp).clip(CircleShape))
                Text(
                    comment.author?.nickname ?: comment.author?.id.orEmpty(),
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                comment.rating?.takeIf { it > 0 }?.let { FiveRatingStars(it, starSize = 12.dp) }
                Spacer(Modifier.weight(1f))
                Text(
                    formatDateTime(comment.createdAt, showTime = false),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            val body = remember(comment) { comment.content.plainText() }
            if (body.isNotBlank()) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 富文本里的纯文字 (图片 / 贴纸 / 引用跳过), 给评论卡的摘要用. */
private fun UIRichText.plainText(): String =
    elements.asSequence()
        .filterIsInstance<UIRichElement.AnnotatedText>()
        .flatMap { it.slice }
        .filterIsInstance<UIRichElement.Annotated.Text>()
        .joinToString("") { it.content }
        .trim()

// ---------------------------------------------------------------------------------------------------------------------
// 关联作品
// ---------------------------------------------------------------------------------------------------------------------

/** 关联作品 / 播放页「系列」那张封面的长按预览: 番名下面写关系 ([relation]: 前传、续集……); [obscured] = 封面打着码, 不给原图 (见 [CardPreview]). */
internal fun relatedSubjectPreview(info: RelatedSubjectInfo, title: String, relation: String?, obscured: Boolean): CardPreview = CardPreview(
    CardPreviewTarget.Subject(info.subjectId),
    title = title,
    subtitle = relation.orEmpty(),
    imageUrl = info.image.takeIf { !obscured },
    obscured = obscured,
)

/**
 * 关联作品区: 海报卡横滑行 (海报 + 标题 + 关系), 点卡进那一部的详情页, iPad 与 iPhone 上长按出系统的预览 (同海报卡). NSFW 打码同各页 (见 NsfwPolicy).
 * [startBleed] 同选集区 ([TvPadEpisodesSection]).
 */
@Composable
internal fun TvPadRelatedSection(
    related: LazyPagingItems<RelatedSubjectInfo>,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
    startBleed: Dp = 0.dp,
) {
    val navigateToRelated = rememberNavigateToRelatedSubject()
    val useOriginalTitle = tvUseOriginalTitle()
    // 非中文界面: 查到过 TMDB 标题的番用它 (见 SubjectInfo.tvTitle); 看过的番从持久缓存补
    val tmdbTitles = rememberTvTmdbTitles()
    val snapshot = related.itemSnapshotList
    FillTvTmdbTextsFromCache(remember(snapshot) { snapshot.mapNotNull { it?.subjectId } })
    val nsfw = rememberNsfwPolicy()
    val rowState = rememberLazyListState()
    val pointer = LocalTvPointerUi.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TV_PAD_SECTION_CONTENT_GAP)) {
        TvPadSectionHeader(stringResource(Lang.subject_details_related_subjects), Modifier.padding(horizontal = horizontalPadding), row = rowState)
        LazyRow(
            Modifier.tvGridBleed(start = startBleed).then(pointer.rowModifier(rowState)),
            state = rowState,
            contentPadding = PaddingValues(start = horizontalPadding + startBleed, end = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(TV_PAD_POSTER_GAP),
            flingBehavior = tvTouchFlingBehavior(),
        ) {
            items(related.itemCount) { index ->
                val info = related[index] ?: return@items
                val title = tmdbTitles[info.subjectId] ?: info.preferredDisplayName(useOriginalTitle)
                val relation = info.relation?.let { renderSubjectRelation(it) }
                val open = { navigateToRelated(info) }
                val preview = rememberCoverCardPreview(
                    relatedSubjectPreview(info, title, relation, obscured = nsfw.blurs(info.subjectId)),
                    RoundedCornerShape(TV_PAD_CARD_CORNER),
                    onClick = open,
                )
                Column(
                    Modifier.width(TV_PAD_POSTER_WIDTH)
                        .tvRowPastStartDim(rowState, index)
                        .then(pointer.cardModifier())
                        .clip(RoundedCornerShape(TV_PAD_CARD_CORNER))
                        .clickable(onClick = preview?.onClick ?: open),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AsyncImage(
                        info.image,
                        contentDescription = null,
                        Modifier.fillMaxWidth().aspectRatio(COVER_WIDTH_TO_HEIGHT_RATIO)
                            .then(preview?.imageModifier ?: Modifier)
                            .clip(RoundedCornerShape(TV_PAD_CARD_CORNER))
                            .background(glassContainerColor()),
                        contentScale = ContentScale.Crop,
                        downsampleLongEdgePx = nsfw.coverDownsample(info.subjectId),
                    )
                    Text(
                        title,
                        Modifier.padding(horizontal = 2.dp),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    relation?.let {
                        Text(
                            it,
                            Modifier.padding(horizontal = 2.dp).padding(bottom = 4.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        pointer.RowFooter(rowState)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 占位: 数据在路上时各区块先摆同样几何的淡色块 (标题照常), 到了原地换成真内容, 高度不变、下面的区块不动 (见 SubjectDetailsPadPage)
// ---------------------------------------------------------------------------------------------------------------------

/** 选集区的占位: 标题 + 一屏那几张剧照卡大小的块, 下面留出时长 / 日期那一行. */
@Composable
internal fun TvPadEpisodesSkeleton(horizontalPadding: Dp, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val rowWidth = maxWidth - horizontalPadding * 2
        val cardWidth = tvPadEpisodeCardWidth(rowWidth)
        val count = ((rowWidth + TV_PAD_EPISODE_GAP) / (cardWidth + TV_PAD_EPISODE_GAP)).toInt().coerceAtLeast(1)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TV_PAD_SECTION_CONTENT_GAP)) {
            TvPadSectionHeader(stringResource(Lang.subject_details_episodes), Modifier.padding(horizontal = horizontalPadding))
            Row(Modifier.padding(horizontal = horizontalPadding), horizontalArrangement = Arrangement.spacedBy(TV_PAD_EPISODE_GAP)) {
                repeat(count) {
                    Column(Modifier.width(cardWidth), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvPadSkeletonBlock(
                            Modifier.fillMaxWidth().aspectRatio(TV_PAD_EPISODE_WIDTH / TV_PAD_EPISODE_HEIGHT),
                            RoundedCornerShape(EPISODE_CARD_CORNER),
                        )
                        TvPadSkeletonLine(MaterialTheme.typography.labelMedium, Modifier.fillMaxWidth(TV_PAD_SKELETON_SHORT_LINE))
                    }
                }
            }
        }
    }
}

/** 角色 / 制作人员区的占位: 标题 + 一行圆头像大小的块 (圆 + 两行字), 大小与出血同 [TvPadPeopleSection], 铺满一行. */
@Composable
internal fun TvPadPeopleSkeleton(title: String, horizontalPadding: Dp, modifier: Modifier = Modifier, startBleed: Dp = 0.dp) {
    val cellWidth = tvPadPersonCellWidth()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val gap = VIEW_ALL_GALLERY_COLUMN_SPACING
        // 多画一个, 右边同真的那行一样露出一截
        val count = ((maxWidth - horizontalPadding * 2 + gap) / (cellWidth + gap)).toInt() + 1
        Column(verticalArrangement = Arrangement.spacedBy(TV_PAD_SECTION_CONTENT_GAP)) {
            TvPadSectionHeader(title, Modifier.padding(horizontal = horizontalPadding))
            LazyRow(
                Modifier.tvGridBleed(start = startBleed),
                contentPadding = PaddingValues(start = horizontalPadding + startBleed, end = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(gap),
                userScrollEnabled = false,
            ) {
                items(count) {
                    Column(
                        Modifier.width(cellWidth),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(VIEW_ALL_GALLERY_TEXT_GAP),
                    ) {
                        TvPadSkeletonBlock(Modifier.size(TV_PAD_PERSON_CIRCLE), CircleShape)
                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TvPadSkeletonLine(MaterialTheme.typography.titleSmall, Modifier.fillMaxWidth(TV_PAD_SKELETON_LONG_LINE))
                            TvPadSkeletonLine(MaterialTheme.typography.bodySmall, Modifier.fillMaxWidth(TV_PAD_SKELETON_SHORT_LINE))
                        }
                    }
                }
            }
        }
    }
}

/** 评价区的占位: 标题 + 一行评论卡大小的块, 张数同 [TvPadReviewsSection]. */
@Composable
internal fun TvPadReviewsSkeleton(horizontalPadding: Dp, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TV_PAD_SECTION_CONTENT_GAP)) {
        TvPadSectionHeader(stringResource(Lang.subject_details_tab_comments), Modifier.padding(horizontal = horizontalPadding))
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = horizontalPadding)) {
            val columns = tvPadColumns(maxWidth, TV_PAD_REVIEW_MIN_WIDTH, TV_PAD_REVIEW_GAP)
            Row(horizontalArrangement = Arrangement.spacedBy(TV_PAD_REVIEW_GAP)) {
                repeat(columns) {
                    TvPadSkeletonBlock(Modifier.weight(1f).height(TV_PAD_REVIEW_HEIGHT), RoundedCornerShape(TV_PAD_REVIEW_CORNER))
                }
            }
        }
    }
}

/** 关联作品区的占位: 标题 + 一行海报卡大小的块 (海报 + 标题 + 关系两行字), 放得下几张放几张. */
@Composable
internal fun TvPadRelatedSkeleton(horizontalPadding: Dp, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val count = ((maxWidth - horizontalPadding * 2 + TV_PAD_POSTER_GAP) / (TV_PAD_POSTER_WIDTH + TV_PAD_POSTER_GAP)).toInt()
            .coerceAtLeast(1)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TV_PAD_SECTION_CONTENT_GAP)) {
            TvPadSectionHeader(stringResource(Lang.subject_details_related_subjects), Modifier.padding(horizontal = horizontalPadding))
            Row(Modifier.padding(horizontal = horizontalPadding), horizontalArrangement = Arrangement.spacedBy(TV_PAD_POSTER_GAP)) {
                repeat(count) {
                    Column(Modifier.width(TV_PAD_POSTER_WIDTH), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TvPadSkeletonBlock(
                            Modifier.fillMaxWidth().aspectRatio(COVER_WIDTH_TO_HEIGHT_RATIO),
                            RoundedCornerShape(TV_PAD_CARD_CORNER),
                        )
                        TvPadSkeletonLine(
                            MaterialTheme.typography.titleSmall,
                            Modifier.padding(horizontal = 2.dp).fillMaxWidth(TV_PAD_SKELETON_LONG_LINE),
                        )
                        TvPadSkeletonLine(
                            MaterialTheme.typography.bodySmall,
                            Modifier.padding(horizontal = 2.dp).padding(bottom = 4.dp).fillMaxWidth(TV_PAD_SKELETON_SHORT_LINE),
                        )
                    }
                }
            }
        }
    }
}

/** 一块占位: 卡片空着时的那层玻璃底色. */
@Composable
private fun TvPadSkeletonBlock(modifier: Modifier, shape: Shape) {
    Box(modifier.clip(shape).background(glassContainerColor()))
}

/** 一行字的占位: 高同 [style] 的一行, 字身那么粗的圆角条竖着居中. */
@Composable
private fun TvPadSkeletonLine(style: TextStyle, modifier: Modifier) {
    val density = LocalDensity.current
    val lineHeight = with(density) { style.lineHeight.toDp() }
    val barHeight = with(density) { (style.fontSize * TV_PAD_SKELETON_TEXT_BAR_FRACTION).toDp() }
    Box(modifier.height(lineHeight), contentAlignment = Alignment.CenterStart) {
        TvPadSkeletonBlock(Modifier.fillMaxWidth().height(barHeight), CircleShape)
    }
}

/** 占位里字条的长短 (占格子宽的比例) 与粗细 (占字号的比例). */
private const val TV_PAD_SKELETON_LONG_LINE = 0.7f
private const val TV_PAD_SKELETON_SHORT_LINE = 0.45f
private const val TV_PAD_SKELETON_TEXT_BAR_FRACTION = 0.7f

/** 标题行高 (容得下右边的文字按钮, 有没有按钮都一样高). */
private val TV_PAD_SECTION_HEADER_HEIGHT = 40.dp

/** 标题行到横滑行的间距. */
internal val TV_PAD_SECTION_CONTENT_GAP = 10.dp

/** 选集卡尺寸与间距, 同遥控器版选集轮播. */
private val TV_PAD_EPISODE_WIDTH = 256.dp
private val TV_PAD_EPISODE_HEIGHT = 144.dp
private val TV_PAD_EPISODE_GAP = 16.dp

/** 手机上选集卡的宽 (见 TvPadEpisodesSection). */
private val TV_PAD_PHONE_EPISODE_WIDTH = 240.dp

/** 选集行一屏最多放几张整卡、每张至少多宽 (窄屏时少放几张, 见 tvPadEpisodeCardWidth; 播放页选集面板的剧照卡也按这个宽度排). */
private const val TV_PAD_EPISODES_PER_ROW = 4
internal val TV_PAD_EPISODE_MIN_WIDTH = 220.dp

/** 弹窗标题行玻璃按钮的高 (关闭钮是同大的圆). */
private val TV_PAD_GLASS_BUTTON_HEIGHT = 44.dp

/** 简介弹窗里全文与标签两段之间的间距; 标签之间 (横竖) 与「标签」二字下面的间距. */
private val TV_PAD_SUMMARY_DIALOG_SECTION_GAP = 24.dp
private val TV_PAD_SUMMARY_DIALOG_TAG_GAP = 8.dp

/** 两个以上连着的空行 (中间可夹空白字符). */
private val TV_PAD_SUMMARY_EXTRA_BLANK_LINES = Regex("\n\\s*\n(\\s*\n)+")

/**
 * 角色 / 制作人员的圆头像: 直径取常见平板应用演职员圆头像 (80~100dp) 的中间; 圆两边至少各留多少; 名字至少写得下几个字
 * (格宽按它量, 见 [tvPadPersonCellWidth]) 与量字宽用的样字.
 */
private val TV_PAD_PERSON_CIRCLE = 88.dp
private val TV_PAD_PERSON_CIRCLE_SIDE_ROOM = 8.dp
private const val TV_PAD_PERSON_NAME_MIN_CHARS = 6
private val TV_PAD_PERSON_NAME_SAMPLE = "国".repeat(TV_PAD_PERSON_NAME_MIN_CHARS)

/** 评论卡: 每张最窄多宽、高、圆角、间距. */
private val TV_PAD_REVIEW_MIN_WIDTH = 320.dp
private val TV_PAD_REVIEW_HEIGHT = 156.dp
private val TV_PAD_REVIEW_CORNER = 12.dp
private val TV_PAD_REVIEW_GAP = 16.dp

/** 关联作品海报卡宽度与间距 (海报按封面比例). */
private val TV_PAD_POSTER_WIDTH = 150.dp
private val TV_PAD_POSTER_GAP = 20.dp

/** 人物格与海报卡的圆角 (涟漪也按它裁). */
private val TV_PAD_CARD_CORNER = 10.dp
