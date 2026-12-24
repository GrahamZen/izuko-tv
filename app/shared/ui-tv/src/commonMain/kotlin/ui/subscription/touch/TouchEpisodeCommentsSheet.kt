/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.paging.cachedIn
import androidx.paging.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.data.repository.episode.EpisodeCommentRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.ui.comment.CommentMapperContext.parseToUIComment
import me.him188.ani.app.ui.comment.CommentState
import me.him188.ani.app.ui.comment.UIComment
import me.him188.ani.app.ui.foundation.ImageViewer
import me.him188.ani.app.ui.foundation.LocalImageViewerHandler
import me.him188.ani.app.ui.foundation.dialogs.PlatformDialogProperties
import me.him188.ani.app.ui.foundation.rememberImageViewerHandler
import me.him188.ani.app.ui.foundation.stateOf
import me.him188.ani.app.ui.foundation.widgets.AniCenteredPanelDialog
import me.him188.ani.app.ui.foundation.widgets.AniPanelInnerBackHandler
import me.him188.ani.app.ui.subject.episode.tv.tablet.EpisodeCommentComposerHost
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletCommentsPanel
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletThreadPanel
import me.him188.ani.app.ui.subject.episode.tv.tablet.TabletThreadRefreshEffect

/**
 * 订阅动态里每一条的「评论」打开的这一集评论: 面板同播放页 —— 评论列表 ([TabletCommentsPanel]), 点一楼推进去看整楼 ([TabletThreadPanel]),
 * 返回键先退回列表; 装在同「全部订阅」那样的弹窗里. 评论按 [episodeId] 从 Bangumi 取 ([EpisodeCommentRepository]),
 * 排序与播放页的评论共用一个设置 (这里换了, 播放页也跟着换).
 */
@Composable
internal fun TouchEpisodeCommentsSheet(episodeId: Int, onDismiss: () -> Unit) {
    val repository = remember { GlobalKoin.getOrNull<EpisodeCommentRepository>() } ?: return
    val settings = remember { GlobalKoin.getOrNull<SettingsRepository>() }
    // 转成界面上的评论 (解析 BBCode) 不在主线程上做
    val scope = rememberCoroutineScope { Dispatchers.Default }
    val state = remember(episodeId) { episodeCommentState(repository, episodeId, scope) }
    val defaultSort = VideoScaffoldConfig.Default.episodeCommentSort
    val sort by remember(settings) {
        settings?.videoScaffoldConfig?.flow?.map { it.episodeCommentSort } ?: flowOf(defaultSort)
    }.collectAsState(defaultSort)
    var thread by remember(episodeId) { mutableStateOf<UIComment?>(null) }
    val grid = rememberLazyGridState()
    // 评论里的图点了看大图 (同播放页): 单独一层全屏窗口盖在面板上, 返回键先关它
    val imageViewer = rememberImageViewerHandler()
    AniCenteredPanelDialog(onDismissRequest = onDismiss, heightFraction = COMMENTS_SHEET_HEIGHT) {
        CompositionLocalProvider(LocalImageViewerHandler provides imageViewer) {
            // 登着 Bangumi 账号时底下能写评论、在一整楼里回复 (自己的编辑框, 见 EpisodeCommentComposerHost)
            EpisodeCommentComposerHost(episodeId) {
                val open = thread
                if (open == null) {
                    TabletCommentsPanel(
                        state = state,
                        episodeId = episodeId,
                        sort = sort,
                        onSort = { picked -> settings?.let { scope.launch { it.videoScaffoldConfig.update { copy(episodeCommentSort = picked) } } } },
                        onClose = onDismiss,
                        onOpenThread = { thread = it },
                        gridState = grid,
                    )
                } else {
                    AniPanelInnerBackHandler { thread = null }
                    TabletThreadRefreshEffect(state.list, open, onFresh = { fresh -> if (thread?.stableId == fresh.stableId) thread = fresh })
                    TabletThreadPanel(open, episodeId, onBack = { thread = null }, onClose = onDismiss)
                }
            }
        }
        if (imageViewer.viewing.value) {
            Dialog(
                onDismissRequest = { imageViewer.clear() },
                properties = PlatformDialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, usePlatformInsets = false),
            ) {
                Box(Modifier.fillMaxSize()) { ImageViewer(imageViewer) { imageViewer.clear() } }
            }
        }
    }
}

/** 一集的评论状态, 同播放页 (EpisodeViewModel.episodeCommentState) 的取法: Bangumi 的吐槽箱, 回应走 Bangumi 自己的接口. */
private fun episodeCommentState(repository: EpisodeCommentRepository, episodeId: Int, scope: CoroutineScope): CommentState = CommentState(
    list = repository.subjectEpisodeCommentsPager(episodeId.toLong())
        .map { page -> page.map { it.parseToUIComment() } }
        .cachedIn(scope),
    countState = stateOf(null),
    onSubmitCommentReaction = { comment, value, selected ->
        repository.submitReaction(
            episodeId = comment.episodeId ?: episodeId.toLong(),
            commentId = comment.sourceCommentId,
            value = value,
            selected = selected,
        )
    },
    backgroundScope = scope,
)

private const val COMMENTS_SHEET_HEIGHT = 0.9f
