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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItemsWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import me.him188.ani.app.domain.comment.CommentContext
import me.him188.ani.app.domain.comment.PostCommentUseCase
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.session.SessionState
import me.him188.ani.app.domain.session.SessionStateProvider
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.comment.BangumiCommentSticker
import me.him188.ani.app.ui.comment.CommentEditorState
import me.him188.ani.app.ui.comment.CommentMapperContext
import me.him188.ani.app.ui.comment.EditCommentSticker
import me.him188.ani.app.ui.comment.TouchCommentEditorSheet
import me.him188.ani.app.ui.comment.UIComment
import me.him188.ani.app.ui.foundation.theme.glassContainerColor
import me.him188.ani.app.ui.subject.episode.EpisodePageState
import me.him188.ani.app.ui.subject.episode.EpisodeViewModel

/**
 * 评论面板 ([TabletCommentsPanel]) 与一整楼 ([TabletThreadPanel]) 底下「写评论…」「回复…」的去处; 没有
 * ([LocalTabletCommentComposer] 为 `null`) 时面板只读.
 *
 * 单集吐槽与回复发到 Bangumi 网站自己的评论框 (见 `PostCommentUseCase`), 要应用登着 Bangumi 账号 ([rememberCanPostEpisodeComment]).
 * 播放页用播放页的编辑框 ([rememberPlayerCommentComposer]); 不在播放页的地方 (订阅动态里一集的评论) 自己建一个 ([EpisodeCommentComposerHost]).
 */
@Stable
internal class TabletCommentComposer(
    val write: () -> Unit,
    val reply: (UIComment) -> Unit,
)

/** 回复这一楼时提示里写的名字; 没有昵称时为 `null`, 提示写成新评论的那句 */
internal val UIComment.replyHintName: String? get() = author?.nickname?.takeIf { it.isNotBlank() }

internal val LocalTabletCommentComposer = staticCompositionLocalOf<TabletCommentComposer?> { null }

/**
 * 面板底下那一条「写评论…」/「回复 某人…」(同 YouTube 评论面板底下的输入条): 只是入口, 点了打开编辑框, 字在编辑框里写.
 * 贴着屏幕底边, 让出系统导航栏.
 */
@Composable
internal fun TabletCommentComposeBar(hint: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .height(40.dp),
        shape = CircleShape,
        color = glassContainerColor(),
    ) {
        Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
            Text(
                hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 开着一整楼时评论重拉了 (刚在这一楼回复, 见 `EpisodeCommentsRefresh`): 把开着的这一楼 ([thread]) 换成 [list] 里新拉到的 ([onFresh]),
 * 新回复就出来了. 收集的是同一份缓存着的分页 (cachedIn), 不另发请求.
 */
@Composable
internal fun TabletThreadRefreshEffect(list: Flow<PagingData<UIComment>>, thread: UIComment, onFresh: (UIComment) -> Unit) {
    val items = list.collectAsLazyPagingItemsWithLifecycle()
    val snapshot = items.itemSnapshotList
    val latestThread by rememberUpdatedState(thread)
    val latestOnFresh by rememberUpdatedState(onFresh)
    LaunchedEffect(snapshot) {
        val fresh = snapshot.firstOrNull { it?.stableId == latestThread.stableId } ?: return@LaunchedEffect
        if (fresh != latestThread) latestOnFresh(fresh)
    }
}

/** 应用登着 Bangumi 账号 (不是本地档) 才能发评论. 只看登录状态, 不发请求. */
@Composable
internal fun rememberCanPostEpisodeComment(): Boolean {
    if (UserProfiles.current.isLocal) return false
    val provider = remember { GlobalKoin.getOrNull<SessionStateProvider>() } ?: return false
    val state by provider.stateFlow.collectAsStateWithLifecycle(initialValue = null)
    return (state as? SessionState.Valid)?.bangumiConnected == true
}

/**
 * 播放页 (平板外框) 的: 用播放页的编辑框 ([EpisodeViewModel.commentEditorState]), 由播放页弹出写评论的面板
 * ([setShowEditCommentSheet], 面板是 [TouchCommentEditorSheet]); 回复时同上游先暂停 ([pauseOnPlaying]). 要先登录 Bangumi 网站时的登录与登录后接着发见
 * [TouchCommentWebLoginHost], 由播放页另外挂.
 */
@Composable
internal fun rememberPlayerCommentComposer(
    vm: EpisodeViewModel,
    page: EpisodePageState,
    setShowEditCommentSheet: (Boolean) -> Unit,
    pauseOnPlaying: () -> Unit,
): TabletCommentComposer? {
    val canPost = rememberCanPostEpisodeComment()
    val episodeId by rememberUpdatedState(page.episodePresentation.episodeId.toLong())
    val latestShowSheet by rememberUpdatedState(setShowEditCommentSheet)
    val latestPause by rememberUpdatedState(pauseOnPlaying)
    return remember(vm, canPost) {
        if (!canPost) return@remember null
        TabletCommentComposer(
            write = {
                vm.commentEditorState.inputHint = null
                vm.commentEditorState.startEdit(CommentContext.Episode(vm.subjectId, episodeId))
                latestShowSheet(true)
            },
            reply = { comment ->
                vm.commentEditorState.inputHint = comment.replyHintName
                vm.commentEditorState.startEdit(CommentContext.EpisodeReply(vm.subjectId, episodeId, comment.sourceCommentId))
                latestShowSheet(true)
                latestPause()
            },
        )
    }
}

/**
 * 不在播放页的评论面板 (订阅动态里一集的评论) 的: 自己建一个编辑框 ([CommentEditorState], 发送同播放页走 `PostCommentUseCase`),
 * 写的时候弹 [TouchCommentEditorSheet], 要先登录 Bangumi 网站时弹 [TouchCommentWebLoginHost]. 应用没登着 Bangumi 账号时面板只读.
 *
 * 不知道是哪部番: 发送目标里的条目 id 写 0, 它只用来认草稿 (发送只看分集).
 */
@Composable
internal fun EpisodeCommentComposerHost(episodeId: Int, content: @Composable () -> Unit) {
    val canPost = rememberCanPostEpisodeComment()
    val postComment = remember { GlobalKoin.getOrNull<PostCommentUseCase>() }
    val scope = rememberCoroutineScope()
    val editor = remember(episodeId) {
        CommentEditorState(
            showExpandEditCommentButton = true,
            initialEditExpanded = false,
            panelTitle = mutableStateOf(null),
            stickers = mutableStateOf(BangumiCommentSticker.map { EditCommentSticker(it.first, it.second) }),
            richTextRenderer = { text -> withContext(Dispatchers.Default) { with(CommentMapperContext) { parseBBCode(text) } } },
            onSend = { target, text -> checkNotNull(postComment)(target, text) },
            backgroundScope = scope,
        )
    }
    var editing by remember(episodeId) { mutableStateOf(false) }
    val composer = remember(editor, canPost, postComment) {
        if (!canPost || postComment == null) return@remember null
        TabletCommentComposer(
            write = {
                editor.inputHint = null
                editor.startEdit(CommentContext.Episode(0, episodeId.toLong()))
                editing = true
            },
            reply = { comment ->
                editor.inputHint = comment.replyHintName
                editor.startEdit(CommentContext.EpisodeReply(0, episodeId.toLong(), comment.sourceCommentId))
                editing = true
            },
        )
    }
    // 能不能发变了也包在同一处: 面板的状态 (滚到哪、开着哪一楼) 不跟着重置
    CompositionLocalProvider(LocalTabletCommentComposer provides composer, content = content)
    if (editing) {
        TouchCommentEditorSheet(
            state = editor,
            onDismiss = {
                editing = false
                editor.cancelSend()
            },
            onSendComplete = { editing = false },
        )
    }
    TouchCommentWebLoginHost(editor, onSent = { editing = false })
}
