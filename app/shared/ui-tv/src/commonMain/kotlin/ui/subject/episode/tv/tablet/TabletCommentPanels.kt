/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode.tv.tablet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItemsWithLifecycle
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.ui.comment.CommentColumn
import me.him188.ani.app.ui.comment.CommentItemStyle
import me.him188.ani.app.ui.comment.CommentState
import me.him188.ani.app.ui.comment.LocalCommentItemStyle
import me.him188.ani.app.ui.comment.UIComment
import me.him188.ani.app.ui.comment.UICommentSource
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.foundation.tv.tvTouchFlingBehavior
import me.him188.ani.app.ui.foundation.widgets.LocalToaster
import me.him188.ani.app.ui.foundation.widgets.showLoadError
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.episode_comments
import me.him188.ani.app.ui.lang.tablet_player_replies
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel
import me.him188.ani.app.ui.subject.episode.tv.threadReplies
import org.jetbrains.compose.resources.stringResource

/**
 * 本集评论 (同 YouTube 的评论面板): 栏顶「评论 N」+ ✕, 下面一楼一条 ([TabletCommentItem]), 楼下摆前几条回复, 点了往里推一层看一整楼 ([onOpenThread]).
 * 只读: 直连 Bangumi 时评论、回应都发不出去, 不放「写评论」, 回应只看.
 * 分隔线与贴纸胶囊换成面板里那一套 ([TabletHairline]、[tabletCommentItemStyle]): 上游的实底压在模糊底上是一块板子, 分隔线比底还亮.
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
    val state = vm.episodeCommentState
    val toaster = LocalToaster.current
    LaunchedEffect(state) {
        state.commentLoadFailures.collect { toaster.showLoadError(LoadError.fromException(it)) }
    }
    val openOriginal = tabletOpenOriginal(page.episodePresentation.episodeId)
    Column(Modifier.fillMaxSize()) {
        val items = state.list.collectAsLazyPagingItemsWithLifecycle()
        TabletPanelHeader(stringResource(Lang.episode_comments), onClose, note = tabletCommentCount(state, items)?.toString(), scrolled = gridState.canScrollBackward)
        CompositionLocalProvider(LocalCommentItemStyle provides tabletCommentItemStyle()) {
            CommentColumn(
                items,
                modifier = Modifier.fillMaxWidth().weight(1f),
                hasDividerLine = false,
                state = gridState,
            ) { index, comment ->
                TabletCommentItem(
                    comment,
                    onOpenThread = onOpenThread,
                    onOpenOriginal = openOriginal(comment),
                )
                if (index != items.itemCount - 1) TabletHairline()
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
    // 换了一楼就从顶上看起
    val listState = remember(comment) { LazyListState() }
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
    }
}

/** 一整楼里回复往右缩进多少: 回复的头像对齐主楼的正文. */
private val TABLET_THREAD_REPLY_INDENT = 48.dp
private val TABLET_THREAD_REPLY_AVATAR_SIZE = 28.dp
