/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeRequest
import me.him188.ani.app.ui.foundation.AniSelectionContainer
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.tv.tvPrefersTmdbText
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.subject_details_no_summary
import me.him188.ani.app.ui.lang.subject_episode_mark_watched
import me.him188.ani.app.ui.lang.subject_episode_unwatch
import me.him188.ani.app.ui.lang.video_player_select_episode
import me.him188.ani.app.ui.subject.details.SubjectDetailsLoadState
import me.him188.ani.app.ui.subject.details.sections.episodeMetaText
import me.him188.ani.app.ui.subject.details.sections.episodeStillImageUrl
import me.him188.ani.app.ui.subject.details.sections.mergedEpisodeDesc
import me.him188.ani.app.ui.subject.details.sections.tvEpisodeName
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.jetbrains.compose.resources.stringResource

/**
 * 播放页里一集的详情 ([TabletSidePanel.EPISODE_DETAILS], 长按选集里的一集打开): 占侧边那一块 (分栏的右栏、竖屏视频下面、全屏的抽屉),
 * 视频一直露着. 栏顶「选集」(推进来的时候带 ←), 下面从上往下是剧照 (这一部有剧照时每集都留这块, 没有剧照的那一集留空底)、
 * 「集号. 集名」、时长与播出日期、完整简介 (长了在这一块里滚), 最底下一排「‹」上一集 · 标记看过 / 取消看过 · 下一集「›」;
 * 整块左右滑也换集. 面板就是侧边那一块的大小, 换集时高度不变, 只换里面的字和图 (换集回到顶上).
 */
@Composable
internal fun TabletEpisodeDetailsPanel(
    vm: EpisodeViewModel,
    details: TabletEpisodeDetails,
    onNavigate: (delta: Int) -> Unit,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val episodeList by vm.episodeListUiStateFlow.collectAsStateWithLifecycle()
    val item = episodeList?.let { list ->
        (list.allEpisodes + list.mainEpisodes + list.otherEpisodes).firstOrNull { it.episodeId == details.episodeId }
    }
    val loadState by vm.episodeDetailsState.subjectDetailsStateLoader.state.collectAsStateWithLifecycle()
    val state = (loadState as? SubjectDetailsLoadState.Ok)?.value
    val stills by remember(state) { state?.tmdbEpisodeStillsFlow ?: emptyFlow() }.collectAsStateWithLifecycle(emptyMap())
    val runtimes by remember(state) { state?.tmdbEpisodeRuntimesFlow ?: emptyFlow() }.collectAsStateWithLifecycle(emptyMap())
    val overviews by remember(state) { state?.tmdbEpisodeOverviewsFlow ?: emptyFlow() }.collectAsStateWithLifecycle(emptyMap())
    val names by remember(state) { state?.tmdbEpisodeNamesFlow ?: emptyFlow() }.collectAsStateWithLifecycle(emptyMap())
    // 换集回到顶上
    val scroll = remember(details.episodeId) { ScrollState(0) }
    val index = details.order.indexOf(details.episodeId)
    val hasPrevious = index > 0
    val hasNext = index >= 0 && index < details.order.lastIndex
    val swipePx = with(LocalDensity.current) { TABLET_EPISODE_DETAILS_SWIPE.toPx() }
    val toggleWatched = rememberTabletEpisodeWatchedToggle(vm)

    Column(Modifier.fillMaxSize()) {
        TabletPanelHeader(
            stringResource(Lang.video_player_select_episode),
            onClose,
            onBack = onBack,
            scrolled = scroll.canScrollBackward,
        )
        var dragX by remember { mutableFloatStateOf(0f) }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(hasPrevious, hasNext) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onDragEnd = {
                            when {
                                dragX <= -swipePx && hasNext -> onNavigate(1)
                                dragX >= swipePx && hasPrevious -> onNavigate(-1)
                            }
                            dragX = 0f
                        },
                        onDragCancel = { dragX = 0f },
                    ) { change, amount ->
                        change.consume()
                        dragX += amount
                    }
                }
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 这一部有剧照时每集都留出剧照那一块 (这一集没有就空着底), 换集时下面的字不跟着上下跳
            if (stills.isNotEmpty()) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(TABLET_EPISODE_DETAILS_STILL_RATIO)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f)),
                ) {
                    stills[details.episodeId]?.let { url ->
                        AsyncImage(
                            episodeStillImageUrl(url),
                            contentDescription = null,
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }
            if (item != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AniSelectionContainer {
                        Text(
                            "${item.sort}. ${item.tvEpisodeName(names)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    episodeMetaText(runtimes[item.episodeId], item.airDate)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                AniSelectionContainer {
                    Text(
                        mergedEpisodeDesc(overviews[item.episodeId], item.desc, tmdbOnly = tvPrefersTmdbText())
                            .ifBlank { stringResource(Lang.subject_details_no_summary) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TabletEpisodeDetailsNavButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, enabled = hasPrevious) { onNavigate(-1) }
            val watched = item?.isDoneOrDropped == true
            FilledTonalButton(
                onClick = { item?.let { toggleWatched(it.episodeId, watched) } },
                enabled = item != null,
                modifier = Modifier.weight(1f).height(TABLET_EPISODE_DETAILS_CONTROL),
            ) {
                Text(
                    stringResource(if (watched) Lang.subject_episode_unwatch else Lang.subject_episode_mark_watched),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            TabletEpisodeDetailsNavButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, enabled = hasNext) { onNavigate(1) }
        }
    }
}

/**
 * 把一集标成看过 / 取消看过 ([watched] = 现在算看过, 点了取消); 写不进去时提示. 侧边的本集详情与电脑版选集卡的右键菜单共用.
 */
@Composable
internal fun rememberTabletEpisodeWatchedToggle(vm: EpisodeViewModel): (episodeId: Int, watched: Boolean) -> Unit {
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    return remember(vm, scope, toaster) {
        { episodeId, watched ->
            val type = if (watched) UnifiedCollectionType.NOT_COLLECTED else UnifiedCollectionType.DONE
            scope.launch {
                vm.setEpisodeCollectionType.invokeSafe(SetEpisodeCollectionTypeRequest(vm.subjectId, episodeId, type))
                    ?.let { toaster.showLoadError(it) }
            }
        }
    }
}

/** 换到相邻那一集的圆钮 (与主按钮同高); 到头那一侧变淡、点了不动. */
@Composable
private fun TabletEpisodeDetailsNavButton(icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(TABLET_EPISODE_DETAILS_CONTROL)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

private const val TABLET_EPISODE_DETAILS_STILL_RATIO = 16f / 9f

/** 底下那一排的高 (主按钮与两颗圆钮). */
private val TABLET_EPISODE_DETAILS_CONTROL = 44.dp

/** 左右滑过这么远才换集. */
private val TABLET_EPISODE_DETAILS_SWIPE = 56.dp
