/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.state

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import me.him188.ani.app.data.models.subject.RelatedCharacterInfo
import me.him188.ani.app.data.models.subject.RelatedPersonInfo
import me.him188.ani.app.data.models.subject.RelatedSubjectInfo
import me.him188.ani.app.data.models.subject.SubjectAiringInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionStats
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.SubjectProgressInfo
import me.him188.ani.app.data.network.TmdbAiring
import me.him188.ani.app.data.network.TmdbSubjectText
import me.him188.ani.app.data.repository.subject.EpisodesFetchState
import me.him188.ani.app.data.repository.subject.SubjectRefreshFailure
import me.him188.ani.app.ui.comment.CommentReportState
import me.him188.ani.app.ui.comment.CommentState
import me.him188.ani.app.ui.rating.EditableRatingActions
import me.him188.ani.app.ui.rating.EditableRatingUiState
import me.him188.ani.app.ui.subject.AiringLabelState
import me.him188.ani.app.ui.subject.SubjectProgressState
import me.him188.ani.app.ui.subject.collection.components.EditableSubjectCollectionTypeState
import me.him188.ani.app.ui.subject.collection.components.SubjectCollectionTypeEditActions
import me.him188.ani.app.ui.subject.episode.list.EpisodeListUiState
import me.him188.ani.datasources.api.topic.UnifiedCollectionType

/**
 * 条目详情页的用户动作: 编辑收藏类型、评分.
 */
interface SubjectDetailsActions : SubjectCollectionTypeEditActions, EditableRatingActions {
    companion object Noop : SubjectDetailsActions,
        SubjectCollectionTypeEditActions by SubjectCollectionTypeEditActions.Noop,
        EditableRatingActions by EditableRatingActions.Noop
}

/**
 * 条目详情页 UI 状态.
 *
 * 随条目数据变化的展示内容都在 [uiState] 里, 页面只订阅这一个 flow; 用户动作见 [SubjectDetailsActions].
 * 其余是分页数据源和评论 (评论的乐观更新仍在 [CommentState] 里).
 */
@Stable
class SubjectDetailsState(
    val subjectId: Int,
    val info: SubjectInfo?,

    // 附加信息, pager
    val staffPager: Flow<PagingData<RelatedPersonInfo>>,
    val exposedStaffPager: Flow<PagingData<RelatedPersonInfo>>,
    val charactersPager: Flow<PagingData<RelatedCharacterInfo>>,
    val exposedCharactersPager: Flow<PagingData<RelatedCharacterInfo>>,
    val relatedSubjectsPager: Flow<PagingData<RelatedSubjectInfo>>,
    val subjectCommentState: CommentState,
    /**
     * 页面展示内容. 数据未加载时为 [SubjectDetailsUiState.Placeholder].
     */
    val uiState: StateFlow<SubjectDetailsUiState>,
    val subjectCommentReportState: CommentReportState? = null,
    /** TMDB 横版背景图 URL (TV 详情页 Hero 用); null = 加载中或不可用. 惰性: 无收集者时不发请求. */
    val tmdbBackdropUrlFlow: Flow<String?> = flowOf(null),
    /** TMDB 分集缩略图 (episodeId -> URL, TV 选集卡片用); 空 = 加载中或不可用. 惰性: 无收集者时不发请求. */
    val tmdbEpisodeStillsFlow: Flow<Map<Int, String>> = flowOf(emptyMap()),
    /** TMDB 分集时长 (episodeId -> 分钟, TV 选集信息行用); Bangumi 侧无此数据. 惰性同上. */
    val tmdbEpisodeRuntimesFlow: Flow<Map<Int, Int>> = flowOf(emptyMap()),
    /** TMDB 中文分集简介 (episodeId -> 简介, TV 选集卡片优先展示); Bangumi 的简介多为日文. 惰性同上. */
    val tmdbEpisodeOverviewsFlow: Flow<Map<Int, String>> = flowOf(emptyMap()),
    /** TMDB 集名 (episodeId -> 集名), 只有非中文界面有 (见 TmdbEpisodeMedia.name); TV 选集区用. 惰性同上. */
    val tmdbEpisodeNamesFlow: Flow<Map<Int, String>> = flowOf(emptyMap()),
    /**
     * 整段替换 [SubjectInfo.summary] 的 TMDB 简介: 非中文界面是讲本条目的那段 (界面语言); 中文界面仅当 Bangumi 简介整段无中文
     * (全日文原文/纯英文) 时是讲本条目的 TMDB 中文简介 + 原文. null = 不需要替换 / TMDB 无翻译 / 加载中 (用原文). 惰性同上.
     */
    val tmdbSummaryOverrideFlow: Flow<String?> = flowOf(null),
    /**
     * 讲本条目的 TMDB 文字 (界面语言的标题、简介与对应的季, 见 TmdbSubjectText); 电视各页的共享表用它. 还没取到为 null. 惰性同上.
     */
    val tmdbSubjectTextFlow: Flow<TmdbSubjectText?> = flowOf(null),
    /**
     * bgm.tv 简介兜底, 仅当 Ani 服务器返回的简介为空时请求 (服务端部分条目 summary 缺失).
     * 语义: null = 结果未出 (加载中); "" = 已确认 bgm.tv 也没有 (此时才轮到 TMDB 兜底);
     * 非空 = bgm.tv 的简介, 整段替代 (不合并). 惰性同上.
     */
    val bangumiSummaryFallbackFlow: Flow<String?> = flowOf(""),
    /** 各集播放进度 (episodeId -> 0..1 观看比例, TV 选集卡片进度条用); 无记录的集不含在内. */
    val playProgressFlow: Flow<Map<Int, Float>> = flowOf(emptyMap()),
    /** TMDB 上的播出情况, TV 详情页据此修正播出状态文字 (见 rememberTmdbAiringLabelState); null = 没匹配到或加载中. 惰性同上. */
    val tmdbAiringFlow: Flow<TmdbAiring?> = flowOf(null),
    /** 分集在本进程里取过没有 (见 [EpisodesFetchState]): TV 播放键在分集还没出来时据此等着或弹说明. */
    val episodesFetchStateFlow: Flow<EpisodesFetchState> = flowOf(EpisodesFetchState.Fetched(0)),
    /** 显示的是本地缓存、去 Bangumi 刷新却没成功时的记录 (见 [SubjectRefreshFailure]); 页面据此提示一次. */
    val refreshFailureFlow: Flow<SubjectRefreshFailure?> = flowOf(null),
    /** 连同分集重取本条目; 分集上次没取到时 TV 播放键按下去用. */
    val refetchEpisodes: suspend () -> Unit = {},
    actions: SubjectDetailsActions = SubjectDetailsActions.Noop,
) : SubjectDetailsActions by actions {
    val detailsTabLazyListState = LazyListState()
    val commentTabLazyGridState = LazyGridState()
}

/**
 * 条目详情页随条目数据变化的展示内容, 由 [me.him188.ani.app.data.models.subject.SubjectCollectionInfo] 等派生.
 *
 * 所有字段来自同一次 `combine`, 因此彼此一致: 不会出现头部已经显示看过、选集却还是未看的情况.
 */
@Immutable
data class SubjectDetailsUiState(
    val subjectId: Int,
    val displayName: String,
    val selfCollectionType: UnifiedCollectionType,
    /** 全站收藏数. 自己修改收藏类型后会随之变化. */
    val collectionStats: SubjectCollectionStats,
    /** `null` 表示加载中. */
    val airingInfo: SubjectAiringInfo?,
    /** `null` 表示加载中. */
    val progressInfo: SubjectProgressInfo?,
    val episodeListUiState: EpisodeListUiState,
    /** `null` 表示加载中. */
    val totalStaffCount: Int?,
    /** `null` 表示加载中. */
    val totalCharactersCount: Int?,
    /** 收藏类型编辑 (按钮状态、"全部标记看过" 对话框). */
    val collectionTypeEdit: EditableSubjectCollectionTypeState.Presentation,
    /** 评分与评分编辑对话框. */
    val rating: EditableRatingUiState,
    val isPlaceholder: Boolean = false,
) {
    val selfCollected: Boolean get() = selfCollectionType != UnifiedCollectionType.NOT_COLLECTED

    companion object {
        val Placeholder = SubjectDetailsUiState(
            subjectId = 0,
            displayName = "",
            selfCollectionType = UnifiedCollectionType.NOT_COLLECTED,
            collectionStats = SubjectCollectionStats.Zero,
            airingInfo = null,
            progressInfo = null,
            episodeListUiState = EpisodeListUiState.Placeholder,
            totalStaffCount = null,
            totalCharactersCount = null,
            collectionTypeEdit = EditableSubjectCollectionTypeState.Presentation.Placeholder,
            rating = EditableRatingUiState.Placeholder,
            isPlaceholder = true,
        )
    }
}

/**
 * 供 [me.him188.ani.app.ui.subject.AiringLabel] 使用的适配: 该组件仍以 [AiringLabelState] 为参数 (收藏页、播放页也在用).
 */
@Composable
fun SubjectDetailsUiState.rememberAiringLabelState(): AiringLabelState {
    val airingInfo = airingInfo
    val progressInfo = progressInfo
    return remember(airingInfo, progressInfo) { AiringLabelState(airingInfo, progressInfo) }
}

/**
 * 供播放按钮使用的适配, 见 [rememberAiringLabelState].
 */
@Composable
fun SubjectDetailsUiState.rememberSubjectProgressState(): SubjectProgressState {
    val progressInfo = progressInfo
    return remember(progressInfo) { SubjectProgressState(progressInfo) }
}
