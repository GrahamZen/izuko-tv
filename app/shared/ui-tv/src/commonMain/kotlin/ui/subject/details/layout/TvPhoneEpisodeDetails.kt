/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.layout

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.tv.tvPrefersTmdbText
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_details_no_summary
import me.him188.ani.app.ui.lang.subject_episode_mark_watched
import me.him188.ani.app.ui.lang.subject_episode_unwatch
import me.him188.ani.app.ui.subject.details.sections.episodeMetaText
import me.him188.ani.app.ui.subject.details.sections.episodeStillImageUrl
import me.him188.ani.app.ui.subject.details.sections.mergedEpisodeDesc
import me.him188.ani.app.ui.subject.details.sections.tvEpisodeName
import me.him188.ani.app.ui.subject.episode.list.EpisodeListItem
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.stringResource

/**
 * 手机上 (isTouchPhone) 的本集详情 (长按选集卡开; 电视、平板见 [TvEpisodeDetailsDialog], 参数相同): 底部面板, 从上往下是
 * 剧照 (满宽, 16:9 原样裁, 不放大)、标题「集号. 集名」、时长与播出日期一行、简介, 最底下一排「‹」上一集 · 标记看过 / 取消看过 · 下一集「›」。
 * 整块左右滑也换到 [episodes] 里相邻那一集 ([onNavigate]); 到头那一侧的箭头变淡、滑也不动。
 * 面板定高, 换集时不跳: 这一部有剧照时 ([reserveStill]) 每集都留出剧照那一块 (这一集没有就空着底), 标题总占两行、
 * 时长与日期那一行总留着, 面板高到状态栏下面 (整页盖住), 简介占剩下的高度 (长了在里面滚, 换集回到顶上)。
 */
@Composable
internal fun TvPhoneEpisodeDetailsSheet(
    target: EpisodeListItem,
    episodes: List<EpisodeListItem>,
    onNavigate: (EpisodeListItem) -> Unit,
    stillUrl: String?,
    runtime: Int?,
    overview: String?,
    names: Map<Int, String>,
    onSetCollectionType: (UnifiedCollectionType) -> Unit,
    onDismiss: () -> Unit,
    reserveStill: Boolean = stillUrl != null,
) {
    val watched = target.isDoneOrDropped
    val index = episodes.indexOfFirst { it.episodeId == target.episodeId }
    val previous = if (index > 0) episodes[index - 1] else null
    val next = if (index >= 0) episodes.getOrNull(index + 1) else null
    val swipePx = with(LocalDensity.current) { TV_PHONE_EPISODE_SWIPE.toPx() }
    val summary = mergedEpisodeDesc(overview, target.desc, tmdbOnly = tvPrefersTmdbText())
        .ifBlank { stringResource(Lang.subject_details_no_summary) }
    // 换集回到顶上
    val summaryScroll = remember(target.episodeId) { ScrollState(0) }
    AniCenteredPanelDialog(
        onDismissRequest = onDismiss,
        phoneMaxWidth = TV_PHONE_EPISODE_DETAILS_MAX_WIDTH,
        // 高到状态栏下面: 只露一截的话各处顶栏高矮不一, 总会露出半截顶栏
        phoneCoversPage = true,
    ) {
        var dragX by remember { mutableFloatStateOf(0f) }
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .pointerInput(previous, next) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragEnd = {
                            when {
                                dragX <= -swipePx -> next?.let(onNavigate)
                                dragX >= swipePx -> previous?.let(onNavigate)
                            }
                            dragX = 0f
                        },
                        onDragCancel = { dragX = 0f },
                    ) { change, amount ->
                        change.consume()
                        dragX += amount
                    }
                },
            verticalArrangement = Arrangement.spacedBy(TV_PHONE_EPISODE_GAP),
        ) {
            if (reserveStill) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(TV_PHONE_EPISODE_STILL_RATIO).clip(RoundedCornerShape(TV_PHONE_EPISODE_STILL_CORNER))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    if (stillUrl != null) {
                        AsyncImage(
                            episodeStillImageUrl(stillUrl),
                            contentDescription = null,
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AniSelectionContainer {
                    Text(
                        "${target.sort}. ${target.tvEpisodeName(names)}",
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp),
                        fontWeight = FontWeight.Bold,
                        minLines = 2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    episodeMetaText(runtime, target.airDate).orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            AniSelectionContainer(Modifier.weight(1f).verticalScroll(summaryScroll)) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = TV_PHONE_EPISODE_SUMMARY_LINE_HEIGHT),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvPhoneEpisodeNavButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, enabled = previous != null) { previous?.let(onNavigate) }
                FilledTonalButton(
                    onClick = {
                        onSetCollectionType(if (watched) UnifiedCollectionType.NOT_COLLECTED else UnifiedCollectionType.DONE)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f).height(TV_PHONE_EPISODE_CONTROL),
                ) {
                    Text(
                        stringResource(if (watched) Lang.subject_episode_unwatch else Lang.subject_episode_mark_watched),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                TvPhoneEpisodeNavButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, enabled = next != null) { next?.let(onNavigate) }
            }
        }
    }
}

/** 换到相邻那一集的圆钮 (与主按钮同高); 到头那一侧变淡、点了不动。 */
@Composable
private fun TvPhoneEpisodeNavButton(icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(TV_PHONE_EPISODE_CONTROL)
            .alpha(if (enabled) 1f else TV_PHONE_EPISODE_DISABLED_ALPHA)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

private const val TV_PHONE_EPISODE_STILL_RATIO = 16f / 9f
private val TV_PHONE_EPISODE_STILL_CORNER = 12.dp
private val TV_PHONE_EPISODE_GAP = 14.dp

/** 横过来时面板最宽这么多, 居中. */
private val TV_PHONE_EPISODE_DETAILS_MAX_WIDTH = 560.dp

/** 简介的行高. */
private val TV_PHONE_EPISODE_SUMMARY_LINE_HEIGHT = 24.sp

/** 底下那一排的高 (主按钮与两颗圆钮)。 */
private val TV_PHONE_EPISODE_CONTROL = 48.dp
private const val TV_PHONE_EPISODE_DISABLED_ALPHA = 0.38f

/** 左右滑过这么远才换集。 */
private val TV_PHONE_EPISODE_SWIPE = 56.dp
