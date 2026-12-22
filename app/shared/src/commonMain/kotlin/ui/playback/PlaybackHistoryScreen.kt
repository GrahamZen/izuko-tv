/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.playback

import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.repository.episode.EpisodeCollectionRepository
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.tools.formatDateTime
import me.him188.ani.app.ui.adaptive.AniTopAppBar
import me.him188.ani.app.ui.adaptive.AniTopAppBarDefaults
import me.him188.ani.app.ui.foundation.rememberNsfwPolicy
import me.him188.ani.app.ui.foundation.AbstractViewModel
import me.him188.ani.app.ui.foundation.tv.TouchTopBarAction
import me.him188.ani.app.ui.foundation.tv.TouchTopBarActions
import me.him188.ani.app.ui.foundation.tv.TouchTopBarLeading
import me.him188.ani.app.ui.foundation.tv.touchTopBarActive
import me.him188.ani.app.ui.foundation.widgets.AniAlertDialog
import me.him188.ani.app.ui.foundation.widgets.AniTextButton
import me.him188.ani.app.ui.foundation.widgets.dismissDialogButton
import me.him188.ani.app.ui.foundation.AsyncImage
import me.him188.ani.app.ui.foundation.ProvideCompositionLocalsForPreview
import me.him188.ani.app.ui.foundation.layout.AniWindowInsets
import me.him188.ani.app.ui.foundation.navigation.BackHandler
import me.him188.ani.app.ui.foundation.navigation.BackHandlerWithGesture
import me.him188.ani.app.ui.foundation.rememberAsyncHandler
import me.him188.ani.app.ui.foundation.rememberCurrentTopAppBarContainerColor
import me.him188.ani.app.ui.foundation.theme.AniThemeDefaults
import me.him188.ani.app.ui.foundation.tv.TouchPhoneStatusBarScrollToTop
import me.him188.ani.app.ui.foundation.tvLongPressKey
import me.him188.ani.app.ui.foundation.widgets.PullToRefreshBox
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.cache_subject_cancel
import me.him188.ani.app.ui.lang.cache_subject_delete
import me.him188.ani.app.ui.lang.playback_history_cover
import me.him188.ani.app.ui.lang.playback_history_delete_confirmation
import me.him188.ani.app.ui.lang.playback_history_delete_selected
import me.him188.ani.app.ui.lang.playback_history_delete_title
import me.him188.ani.app.ui.lang.playback_history_empty
import me.him188.ani.app.ui.lang.playback_history_enter_selection_mode
import me.him188.ani.app.ui.lang.playback_history_episode_label
import me.him188.ani.app.ui.lang.playback_history_exit_selection
import me.him188.ani.app.ui.lang.playback_history_progress_unknown_duration
import me.him188.ani.app.ui.lang.playback_history_select_all
import me.him188.ani.app.ui.lang.playback_history_selected_count
import me.him188.ani.app.ui.lang.playback_history_title
import me.him188.ani.app.ui.lang.playback_history_unknown_episode
import me.him188.ani.app.ui.lang.playback_history_unknown_subject
import org.jetbrains.compose.resources.stringResource
import org.koin.core.component.KoinComponent
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import org.koin.core.component.inject
import kotlin.math.floor

@Immutable
data class PlaybackHistoryUiItem(
    val episodeId: Int,
    val subjectId: Int?,
    val episodeSort: Float?,
    val subjectName: String?,
    val subjectImageUrl: String?,
    val episodeName: String?,
    val positionMillis: Long,
    val durationMillis: Long?,
    val updatedAtMillis: Long,
)

@Stable
class PlaybackHistoryViewModel : AbstractViewModel(), KoinComponent {
    private val repository: EpisodePlayHistoryRepository by inject()

    val stateFlow = repository.flow
        .stateInBackground(emptyList())

    fun delete(episodeIds: Collection<Int>) {
        if (episodeIds.isEmpty()) return
        backgroundScope.launch {
            repository.removeAll(episodeIds)
        }
    }

}

@Composable
fun PlaybackHistoryScreen(
    vm: PlaybackHistoryViewModel,
    onNavigateBack: () -> Unit,
    onOpenHistory: (PlaybackHistoryUiItem) -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    windowInsets: WindowInsets = AniWindowInsets.forPageContent(),
    /** TV (fork): 遥控器长按一条打开这部番的详情页 */
    onOpenSubject: ((PlaybackHistoryUiItem) -> Unit)? = null,
) {
    val histories by vm.stateFlow.collectAsStateWithLifecycle()

    PlaybackHistoryScreen(
        histories = histories.toUiItems(),
        onNavigateBack = onNavigateBack,
        onOpenHistory = onOpenHistory,
        onDelete = vm::delete,
        modifier = modifier,
        navigationIcon = navigationIcon,
        windowInsets = windowInsets,
        onOpenSubject = onOpenSubject,
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PlaybackHistoryScreen(
    histories: List<PlaybackHistoryUiItem>,
    onNavigateBack: () -> Unit,
    onOpenHistory: (PlaybackHistoryUiItem) -> Unit,
    onDelete: (Collection<Int>) -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    windowInsets: WindowInsets = AniWindowInsets.forPageContent(),
    /** TV (fork): 遥控器长按一条打开这部番的详情页 (遥控器不再长按进多选, 多选点顶栏的按钮; 触屏长按照旧进多选) */
    onOpenSubject: ((PlaybackHistoryUiItem) -> Unit)? = null,
) {
    val appBarColors = AniThemeDefaults.topAppBarColors()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val topAppBarContainerColor by rememberCurrentTopAppBarContainerColor(appBarColors, scrollBehavior)
    val listState = rememberLazyListState()
    TouchPhoneStatusBarScrollToTop(listState)

    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedEpisodeIds by rememberSaveable { mutableStateOf(emptySet<Int>()) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    val inSelection = selectionMode || selectedEpisodeIds.isNotEmpty()
    val allSelected = histories.isNotEmpty() && selectedEpisodeIds.size == histories.size

    LaunchedEffect(histories) {
        val validIds = histories.mapTo(mutableSetOf()) { it.episodeId }
        selectedEpisodeIds = selectedEpisodeIds.filterTo(mutableSetOf()) { it in validIds }
    }

    BackHandlerWithGesture(inSelection) {
        selectionMode = false
        selectedEpisodeIds = emptySet()
    }
    BackHandler(!inSelection) {
        onNavigateBack()
    }

    if (showDeleteDialog) {
        PlaybackHistoryDeleteDialog(
            onDismiss = { showDeleteDialog = false },
            onConfirm = {
                onDelete(selectedEpisodeIds)
                selectionMode = false
                selectedEpisodeIds = emptySet()
                showDeleteDialog = false
            },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            PlaybackHistoryTopBar(
                inSelection = inSelection,
                selectedCount = selectedEpisodeIds.size,
                allSelected = allSelected,
                hasEntries = histories.isNotEmpty(),
                onEnterSelection = { selectionMode = true },
                onExitSelection = {
                    selectionMode = false
                    selectedEpisodeIds = emptySet()
                },
                onToggleSelectAll = {
                    selectionMode = true
                    selectedEpisodeIds = if (allSelected) {
                        emptySet()
                    } else {
                        histories.mapTo(mutableSetOf()) { it.episodeId }
                    }
                },
                onDeleteSelected = { showDeleteDialog = true },
                navigationIcon = navigationIcon,
                windowInsets = AniWindowInsets.forTopAppBarWithoutDesktopTitle(),
            )
        },
        containerColor = AniThemeDefaults.pageContentBackgroundColor,
        contentWindowInsets = windowInsets.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { padding ->
        // 底部让开的 (手势条、手机的底栏) 放进列表的内容留白: 列表铺到屏底、在底栏下面透着, 最后一条滚得上来
        val layoutDirection = LocalLayoutDirection.current
        Box(
            modifier = Modifier
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(layoutDirection),
                )
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .fillMaxSize(),
        ) {
            if (histories.isEmpty()) {
                EmptyPlaybackHistory(Modifier.fillMaxSize())
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(PlaybackHistoryTestTags.LIST),
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 12.dp + padding.calculateBottomPadding()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(histories, key = { it.episodeId }) { history ->
                        val selected = history.episodeId in selectedEpisodeIds
                        PlaybackHistoryListItem(
                            item = history,
                            selected = selected,
                            selectionMode = inSelection,
                            topAppBarContainerColor = topAppBarContainerColor,
                            onClick = {
                                if (inSelection) {
                                    selectedEpisodeIds = selectedEpisodeIds.toggle(history.episodeId)
                                } else {
                                    onOpenHistory(history)
                                }
                            },
                            onLongClick = {
                                selectionMode = true
                                selectedEpisodeIds = selectedEpisodeIds + history.episodeId
                            },
                            modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth()
                                // TV (fork): 确认键整个接管 —— 短按照旧播放, 长按进详情页, 不再进多选 (多选点顶栏的按钮);
                                // 只放按下那一发的话 combinedClickable 自己也认遥控器长按, 两个长按会一起触发
                                .then(
                                    if (onOpenSubject == null || inSelection) Modifier
                                    else Modifier.tvLongPressKey(onLongPress = { onOpenSubject(history) }, onShortPress = { onOpenHistory(history) }),
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaybackHistoryTopBar(
    inSelection: Boolean,
    selectedCount: Int,
    allSelected: Boolean,
    hasEntries: Boolean,
    onEnterSelection: () -> Unit,
    onExitSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    navigationIcon: @Composable () -> Unit,
    windowInsets: WindowInsets,
) {
    if (inSelection) {
        val selectedCountText = stringResource(Lang.playback_history_selected_count, selectedCount)
        val exitSelectionText = stringResource(Lang.playback_history_exit_selection)
        val selectAllText = stringResource(Lang.playback_history_select_all)
        val deleteSelectedText = stringResource(Lang.playback_history_delete_selected)
        AniTopAppBar(
            title = { AniTopAppBarDefaults.Title(selectedCountText) },
            // 手机上照 iOS 画 (iOS 26 起交给系统顶栏; 删除挪到右边那一组里), 见 TouchTopBarLeading
            navigationIcon = {
                TouchTopBarLeading(TouchTopBarAction("exit-selection", Icons.Rounded.Close, exitSelectionText, onClick = onExitSelection)) {
                    IconButton(onClick = onExitSelection) {
                        Icon(Icons.Rounded.Close, exitSelectionText)
                    }
                }
            },
            actions = {
                val selectAllIcon = if (allSelected) Icons.Default.Deselect else Icons.Default.SelectAll
                TouchTopBarActions(
                    listOf(
                        TouchTopBarAction("select-all", selectAllIcon, selectAllText, enabled = hasEntries, onClick = onToggleSelectAll),
                        TouchTopBarAction("delete", Icons.Rounded.Delete, deleteSelectedText, enabled = selectedCount > 0, onClick = onDeleteSelected),
                    ),
                ) {
                    IconButton(onClick = onToggleSelectAll, enabled = hasEntries) {
                        Icon(selectAllIcon, selectAllText)
                    }
                }
            },
            avatar = {
                if (!touchTopBarActive()) {
                    IconButton(onClick = onDeleteSelected, enabled = selectedCount > 0) {
                        Icon(Icons.Rounded.Delete, deleteSelectedText, tint = MaterialTheme.colorScheme.error)
                    }
                }
            },
            colors = AniThemeDefaults.topAppBarColors(),
            windowInsets = windowInsets,
        )
    } else {
        val enterSelectionText = stringResource(Lang.playback_history_enter_selection_mode)
        AniTopAppBar(
            title = { AniTopAppBarDefaults.Title(stringResource(Lang.playback_history_title)) },
            navigationIcon = navigationIcon,
            actions = {
                TouchTopBarActions(listOf(TouchTopBarAction("select", Icons.Default.Checklist, enterSelectionText, enabled = hasEntries, onClick = onEnterSelection))) {
                    IconButton(
                        onClick = onEnterSelection,
                        enabled = hasEntries,
                    ) {
                        Icon(Icons.Default.Checklist, enterSelectionText)
                    }
                }
            },
            colors = AniThemeDefaults.topAppBarColors(),
            windowInsets = windowInsets,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaybackHistoryListItem(
    item: PlaybackHistoryUiItem,
    selected: Boolean,
    selectionMode: Boolean,
    topAppBarContainerColor: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val subjectName = item.subjectName?.takeIf { it.isNotBlank() }
        ?: stringResource(Lang.playback_history_unknown_subject)
    val coverContentDescription = stringResource(Lang.playback_history_cover, subjectName)

    Surface(
        modifier
            .clip(MaterialTheme.shapes.large)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("${PlaybackHistoryTestTags.ITEM_PREFIX}${item.episodeId}"),
        shape = MaterialTheme.shapes.large,
        tonalElevation = if (selected) 6.dp else 1.dp,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else topAppBarContainerColor,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlaybackHistoryCover(
                imageUrl = item.subjectImageUrl,
                contentDescription = coverContentDescription,
                modifier = Modifier.size(width = 72.dp, height = 96.dp),
                subjectId = item.subjectId,
            )
            Column(
                Modifier.weight(1f).animateContentSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    subjectName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(PlaybackHistoryTestTags.SUBJECT_NAME),
                )
                Text(
                    episodeText(item),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(PlaybackHistoryTestTags.EPISODE_NAME),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        formatDateTime(item.updatedAtMillis),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.testTag(PlaybackHistoryTestTags.DATE),
                    )
                    Text(
                        progressText(item),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.testTag(PlaybackHistoryTestTags.PROGRESS_TEXT),
                    )
                }
                val progress = item.durationMillis?.takeIf { it > 0L }?.let {
                    item.positionMillis.toFloat() / it
                }
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.testTag("${PlaybackHistoryTestTags.CHECKBOX_PREFIX}${item.episodeId}"),
                )
            }
        }
    }
}

@Composable
private fun PlaybackHistoryCover(
    imageUrl: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    /** 哪部的封面: NSFW 作品打码 (自己的记录不从列表里去掉, 见 NsfwPolicy.ownedCoverDownsample). */
    subjectId: Int? = null,
) {
    if (imageUrl.isNullOrBlank()) {
        Box(
            modifier
                .aspectRatio(3f / 4f)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Rounded.History,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        AsyncImage(
            model = imageUrl,
            contentDescription = contentDescription,
            modifier = modifier
                .aspectRatio(3f / 4f)
                .clip(MaterialTheme.shapes.medium),
            contentScale = ContentScale.Crop,
            downsampleLongEdgePx = subjectId?.let { rememberNsfwPolicy().ownedCoverDownsample(it) },
        )
    }
}

@Composable
private fun EmptyPlaybackHistory(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            stringResource(Lang.playback_history_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlaybackHistoryDeleteDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AniAlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(Lang.playback_history_delete_title)) },
        text = { Text(stringResource(Lang.playback_history_delete_confirmation)) },
        confirmButton = {
            AniTextButton(onConfirm) {
                Text(stringResource(Lang.cache_subject_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = dismissDialogButton(stringResource(Lang.cache_subject_cancel), onDismiss),
    )
}

@Composable
private fun episodeText(item: PlaybackHistoryUiItem): String {
    val episodeLabel = item.episodeSort?.let { sort ->
        stringResource(Lang.playback_history_episode_label, sort.formatEpisodeSort())
    }
    val episodeName = item.episodeName?.takeIf { it.isNotBlank() }
        ?: stringResource(Lang.playback_history_unknown_episode)
    return if (episodeLabel == null) episodeName else "$episodeLabel · $episodeName"
}

@Composable
private fun progressText(item: PlaybackHistoryUiItem): String {
    val position = item.positionMillis.formatDuration()
    val duration = item.durationMillis?.takeIf { it > 0L }?.formatDuration()
        ?: stringResource(Lang.playback_history_progress_unknown_duration)
    return "$position / $duration"
}

private fun List<EpisodeHistory>.toUiItems(): List<PlaybackHistoryUiItem> {
    return asSequence()
        .filterNot(EpisodeHistory::isDeleted)
        .sortedByDescending { it.updatedAtMillis }
        .map {
            PlaybackHistoryUiItem(
                episodeId = it.episodeId,
                subjectId = it.subjectId,
                episodeSort = it.episodeSort,
                subjectName = it.subjectName,
                subjectImageUrl = it.subjectImageUrl,
                episodeName = it.episodeName,
                positionMillis = it.positionMillis,
                durationMillis = it.durationMillis,
                updatedAtMillis = it.updatedAtMillis,
            )
        }
        .toList()
}

private fun Set<Int>.toggle(id: Int): Set<Int> {
    return if (id in this) this - id else this + id
}

private fun Float.formatEpisodeSort(): String {
    return if (this == floor(this)) this.toInt().toString() else toString()
}

private fun Long.formatDuration(): String {
    val totalSeconds = (this / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = totalSeconds % 3600 / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "${hours}:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "${minutes}:${seconds.toString().padStart(2, '0')}"
    }
}

object PlaybackHistoryTestTags {
    const val LIST = "playbackHistoryList"
    const val ITEM_PREFIX = "playbackHistoryItem-"
    const val CHECKBOX_PREFIX = "playbackHistoryCheckbox-"
    const val SYNC_PENDING_LIST = "playbackHistorySyncPendingList"
    const val SYNC_PENDING_ITEM_PREFIX = "playbackHistorySyncPendingItem-"
    const val SUBJECT_NAME = "playbackHistorySubjectName"
    const val EPISODE_NAME = "playbackHistoryEpisodeName"
    const val DATE = "playbackHistoryDate"
    const val PROGRESS_TEXT = "playbackHistoryProgressText"
}

@Composable
@Preview
private fun PreviewPlaybackHistoryScreen() {
    ProvideCompositionLocalsForPreview {
        PlaybackHistoryScreen(
            histories = listOf(
                PlaybackHistoryUiItem(
                    episodeId = 1,
                    subjectId = 100,
                    episodeSort = 1f,
                    subjectName = "孤独摇滚！",
                    subjectImageUrl = "",
                    episodeName = "转啊转",
                    positionMillis = 420_000,
                    durationMillis = 1_440_000,
                    updatedAtMillis = 1_700_000_000_000,
                ),
            ),
            onNavigateBack = {},
            onOpenHistory = {},
            onDelete = {},
        )
    }
}
