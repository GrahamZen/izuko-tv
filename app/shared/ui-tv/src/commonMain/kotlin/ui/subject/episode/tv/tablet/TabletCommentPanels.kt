/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItemsWithLifecycle
import me.him188.ani.app.data.models.preference.EpisodeCommentSort
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.ui.comment.CommentItemStyle
import me.him188.ani.app.ui.comment.CommentState
import me.him188.ani.app.ui.comment.LocalCommentItemStyle
import me.him188.ani.app.ui.comment.UIComment
import me.him188.ani.app.ui.comment.UICommentSource
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.PullToRefreshBox
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.comment_empty_title
import me.him188.ani.app.ui.lang.episode_comment_web_reply_hint
import me.him188.ani.app.ui.lang.episode_comment_web_write_hint
import me.him188.ani.app.ui.lang.episode_comments
import me.him188.ani.app.ui.lang.media_selector_retry
import me.him188.ani.app.ui.lang.tablet_player_replies
import me.him188.ani.app.ui.search.isFinishedAndEmpty
import me.him188.ani.app.ui.search.isLoadingFirstPageOrRefreshing
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.tv.label
import me.him188.ani.app.ui.subject.episode.tv.threadReplies
import me.him188.ani.app.ui.subject.episode.tv.tvSortCommentThreads
import org.jetbrains.compose.resources.stringResource

/**
 * 本集评论 (同 YouTube 的评论面板): 栏顶「评论 N」+ 排序 + ✕, 下面一楼一条 ([TabletCommentItem]), 楼下摆前几条回复, 点了往里推一层看一整楼 ([onOpenThread]).
 * 楼的先后按设置里的评论排序 (同电视评论面板, 四种, 栏顶的排序菜单改; 换了排序回到最上面), 见 [rememberTabletCommentThreads].
 * 底下一条「写评论…」(登着 Bangumi 账号时, 见 [TabletCommentComposer]; 发到 Bangumi 网站的评论框); 回应只看.
 * 分隔线与贴纸胶囊换成面板里那一套 ([TabletHairline]、[tabletCommentItemStyle]): 上游的实底压在模糊底上是一块板子, 分隔线比底还亮.
 * 下拉刷新; 第一次拉不到时一句「重试」(失败原因另有提示).
 */
@Composable
internal fun TabletCommentsPanel(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    onClose: () -> Unit,
    onOpenThread: (UIComment) -> Unit,
    /** 列表滚到哪: 由外层记住, 从一整楼退回来时还在原处. */
    gridState: LazyGridState,
) {
    TabletCommentsPanel(
        state = vm.episodeCommentState,
        episodeId = page.episodePresentation.episodeId,
        sort = vm.videoScaffoldConfig.episodeCommentSort,
        onSort = vm::setEpisodeCommentSort,
        onClose = onClose,
        onOpenThread = onOpenThread,
        gridState = gridState,
    )
}

/**
 * 本集评论面板本身: [state] 是 [episodeId] 那一集的评论, 按 [sort] 排, 栏顶换排序走 [onSort].
 * 播放页从播放器取这几样 (上面那个); 不在播放页的地方 (手机订阅动态卡片上的「评论」) 自己按一集建好了给.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabletCommentsPanel(
    state: CommentState,
    episodeId: Int,
    sort: EpisodeCommentSort,
    onSort: (EpisodeCommentSort) -> Unit,
    onClose: () -> Unit,
    onOpenThread: (UIComment) -> Unit,
    gridState: LazyGridState,
) {
    val toaster = LocalToaster.current
    LaunchedEffect(state) {
        state.commentLoadFailures.collect { toaster.showLoadError(LoadError.fromException(it)) }
    }
    val openOriginal = tabletOpenOriginal(episodeId)
    val items = state.list.collectAsLazyPagingItemsWithLifecycle()
    val threads = rememberTabletCommentThreads(items, sort)
    // 换了排序: 回到最上面 (新排序的第一楼); 新顺序排出来之后才滚
    var listedSort by remember { mutableStateOf(sort) }
    LaunchedEffect(threads) {
        if (listedSort == sort) return@LaunchedEffect
        listedSort = sort
        gridState.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize()) {
        TabletPanelHeader(
            stringResource(Lang.episode_comments),
            onClose,
            note = tabletCommentCount(state, items)?.toString(),
            scrolled = gridState.canScrollBackward,
            trailing = { TabletCommentSortButton(sort, onSelect = onSort) },
        )
        PullToRefreshBox(
            isRefreshing = items.isLoadingFirstPageOrRefreshing,
            onRefresh = { items.refresh() },
            modifier = Modifier.fillMaxWidth().weight(1f),
            touchOnly = true,
            contentAlignment = Alignment.TopCenter,
        ) {
            when {
                items.isFinishedAndEmpty -> Text(
                    stringResource(Lang.comment_empty_title),
                    Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                threads.isEmpty() && items.loadState.refresh is LoadState.Error -> Box(Modifier.padding(24.dp)) {
                    TabletSourceTextAction(Icons.Rounded.Refresh, stringResource(Lang.media_selector_retry)) { items.retry() }
                }

                else -> CompositionLocalProvider(LocalCommentItemStyle provides tabletCommentItemStyle()) {
                    LazyVerticalGrid(
                        GridCells.Fixed(1),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        flingBehavior = tvTouchFlingBehavior(),
                    ) {
                        itemsIndexed(threads, key = { _, comment -> comment.stableId }) { index, comment ->
                            Column {
                                TabletCommentItem(
                                    comment,
                                    onOpenThread = onOpenThread,
                                    onOpenOriginal = openOriginal(comment),
                                )
                                if (index != threads.lastIndex) TabletHairline()
                            }
                        }
                    }
                }
            }
        }
        LocalTabletCommentComposer.current?.let { composer ->
            TabletCommentComposeBar(stringResource(Lang.episode_comment_web_write_hint), onClick = composer.write)
        }
    }
}

/**
 * 本集评论的楼, 按 [sort] 排好 (同电视评论面板, 见 [tvSortCommentThreads]); 评论面板与视频下面的评论卡片 (取第一楼) 共用.
 * 只在评论集合或排序变了时重排: 贴贴 / 回复让计数变了不挪位置. Bangumi 的吐槽箱一次给全部楼层, 排的是拉到的整份.
 */
@Composable
internal fun rememberTabletCommentThreads(items: LazyPagingItems<UIComment>, sort: EpisodeCommentSort): List<UIComment> {
    val snapshot = items.itemSnapshotList
    val ids = remember(snapshot) { snapshot.mapNotNull { it?.stableId } }
    val order = remember(ids, sort) { tvSortCommentThreads(snapshot.filterNotNull(), sort).map { it.stableId } }
    return remember(snapshot, order) {
        val byId = snapshot.filterNotNull().associateBy { it.stableId }
        order.mapNotNull { byId[it] }
    }
}

/** 栏顶的排序: 图标按钮, 点开四种排序 (当前那种打勾), 选了写进设置 (同电视评论按钮长按的排序菜单). */
@Composable
private fun TabletCommentSortButton(current: EpisodeCommentSort, onSelect: (EpisodeCommentSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = current.label())
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (sort in EpisodeCommentSort.entries) {
                DropdownMenuItem(
                    text = { Text(sort.label(), color = if (sort == current) tabletAccent else Color.Unspecified) },
                    onClick = {
                        expanded = false
                        if (sort != current) onSelect(sort)
                    },
                    trailingIcon = if (sort == current) {
                        { Icon(Icons.Rounded.Check, contentDescription = null, tint = tabletAccent) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/**
 * 「评论」旁边写的条数 = 有几楼: 评论状态没给数 ([CommentState.count]) 时, 拉完的列表长度就是 (Bangumi 的吐槽箱一次给全部楼层, 只有一页).
 * 还在拉、拉失败、一楼都没有时 null (不写数).
 */
internal fun tabletCommentCount(state: CommentState, items: LazyPagingItems<UIComment>): Int? = state.count
    ?: items.itemCount.takeIf { it > 0 && items.loadState.refresh is LoadState.NotLoading && items.loadState.append.endOfPaginationReached }

/** 贴纸胶囊是玻璃底、圆头, 已贴只换字色 (同 [TabletTabChip]). */
@Composable
private fun tabletCommentItemStyle(): CommentItemStyle {
    val glass = glassContainerColor()
    val accent = tabletAccent
    return remember(glass, accent) {
        CommentItemStyle(
            stickerShape = CircleShape,
            stickerContainer = glass,
            stickerSelectedContent = accent,
        )
    }
}

/** 菜单里「去网页看原帖」: Bangumi 的评论打开这一集的讨论页; 别的来源没有网页, 不给. */
@Composable
private fun tabletOpenOriginal(episodeId: Int): (UIComment) -> (() -> Unit)? {
    val uriHandler = LocalUriHandler.current
    return remember(uriHandler, episodeId) {
        { comment ->
            if (comment.source == UICommentSource.BANGUMI) {
                { uriHandler.openUri("https://bgm.tv/ep/$episodeId") }
            } else {
                null
            }
        }
    }
}

/**
 * 一整楼 (同 YouTube 的回复页): 栏顶 ← (回到评论列表)、「回复 N」、✕ (收起整个评论面板).
 * 最上面是主楼, 一条细线下面是全部回复 (往右缩进一截、头像小一号), 每条都是 [TabletCommentItem], 回复同层某条回复时多一行「回复 某人」.
 * 登着 Bangumi 账号时底下一条「回复 某人…」, 回复的是主楼 (见 [TabletCommentComposer]).
 */
@Composable
internal fun TabletThreadPanel(
    comment: UIComment,
    episodeId: Int,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val replies = comment.threadReplies
    val openOriginal = tabletOpenOriginal(episodeId)
    // 换了一楼就从顶上看起; 同一楼重拉了 (回复之后) 留在原处
    val listState = remember(comment.stableId) { LazyListState() }
    Column(Modifier.fillMaxSize()) {
        TabletPanelHeader(
            stringResource(Lang.tablet_player_replies),
            onClose,
            note = replies.size.takeIf { it > 0 }?.toString(),
            onBack = onBack,
            scrolled = listState.canScrollBackward,
        )
        CompositionLocalProvider(LocalCommentItemStyle provides tabletCommentItemStyle()) {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                state = listState,
                contentPadding = PaddingValues(bottom = 12.dp),
                flingBehavior = tvTouchFlingBehavior(),
            ) {
                item {
                    TabletCommentItem(comment, reactionsClipped = false, onOpenOriginal = openOriginal(comment))
                    if (replies.isNotEmpty()) TabletHairline()
                }
                items(replies) { reply ->
                    TabletCommentItem(
                        reply,
                        Modifier.padding(start = TABLET_THREAD_REPLY_INDENT),
                        avatarSize = TABLET_THREAD_REPLY_AVATAR_SIZE,
                        replyToName = reply.replyTo?.authorName,
                        reactionsClipped = false,
                        onOpenOriginal = openOriginal(reply),
                    )
                }
            }
        }
        LocalTabletCommentComposer.current?.let { composer ->
            val author = comment.replyHintName
            TabletCommentComposeBar(
                if (author != null) {
                    stringResource(Lang.episode_comment_web_reply_hint, author)
                } else {
                    stringResource(Lang.episode_comment_web_write_hint)
                },
                onClick = { composer.reply(comment) },
            )
        }
    }
}

/** 一整楼里回复往右缩进多少: 回复的头像对齐主楼的正文. */
private val TABLET_THREAD_REPLY_INDENT = 48.dp
private val TABLET_THREAD_REPLY_AVATAR_SIZE = 28.dp
