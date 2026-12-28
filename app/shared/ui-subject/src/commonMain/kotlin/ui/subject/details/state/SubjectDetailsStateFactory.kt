/*
 * Copyright (C) 2024-2025 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.details.state

import androidx.compose.ui.text.intl.Locale
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import me.him188.ani.app.data.models.subject.tvPrefersTmdbText
import me.him188.ani.app.data.network.TmdbSubjectText
import me.him188.ani.app.data.network.subjectText
import me.him188.ani.app.data.repository.subject.episodesPending
import me.him188.ani.app.data.repository.subject.withoutHiddenNsfw
import me.him188.ani.app.data.models.subject.RelatedCharacterInfo
import me.him188.ani.app.data.models.subject.SelfRatingInfo
import me.him188.ani.app.data.models.subject.SubjectAiringKind
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.toTmdbMatchHints
import me.him188.ani.app.data.models.subject.SubjectProgressInfo
import me.him188.ani.app.data.network.BangumiRelatedPeopleService
import me.him188.ani.app.data.network.BangumiSummaryService
import me.him188.ani.app.data.network.TmdbAiring
import me.him188.ani.app.data.network.TmdbEpisodeStills
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.network.matchToEpisodes
import me.him188.ani.app.data.network.newestAiredDateStringOrNull
import me.him188.ani.app.data.network.toTmdbLanguage
import me.him188.ani.app.data.repository.episode.BangumiCommentRepository
import me.him188.ani.app.data.repository.episode.EpisodeCollectionRepository
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.data.repository.subject.SetSubjectCollectionTypeOrDeleteUseCase
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.subject.SubjectRelationsRepository
import me.him188.ani.app.data.models.player.playProgressByEpisodeId
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.ui.comment.CommentMapperContext.parseToUIComment
import me.him188.ani.app.ui.comment.CommentMapperContext.toCommentVoteValue
import me.him188.ani.app.ui.comment.CommentState
import me.him188.ani.app.ui.comment.UICommentSource
import me.him188.ani.app.ui.foundation.produceState
import me.him188.ani.app.ui.rating.EditableRatingActions
import me.him188.ani.app.ui.rating.EditableRatingUiState
import me.him188.ani.app.ui.rating.RatingEditController
import me.him188.ani.app.ui.subject.collection.components.EditableSubjectCollectionTypeState
import me.him188.ani.app.ui.subject.collection.components.SubjectCollectionTypeEditActions
import me.him188.ani.app.ui.subject.details.updateRating
import me.him188.ani.app.ui.subject.episode.list.EpisodeListUiState
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.toLocalDateOrNull
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.platform.annotations.TestOnly
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

interface SubjectDetailsStateFactory {
    fun create(subjectInfoFlow: Flow<SubjectInfo>): Flow<SubjectDetailsState>
    fun create(subjectInfo: SubjectInfo): Flow<SubjectDetailsState>

    /**
     * @param placeholder 通常是仅仅包含少量信息的预加载的 subject 信息.
     *        例如从探索页导航到详情页时, subject 名字和封面图时已知的, 可以作为预加载信息以第一时间显示一些东西.
     */
    fun create(
        subjectId: Int,
        placeholder: SubjectInfo? = null
    ): Flow<SubjectDetailsState>

    fun create(subjectCollectionInfo: SubjectCollectionInfo, scope: CoroutineScope): SubjectDetailsState
}

class DefaultSubjectDetailsStateFactory : SubjectDetailsStateFactory, KoinComponent {
    private val settingsRepository: SettingsRepository by inject()
    private val subjectCollectionRepository: SubjectCollectionRepository by inject()
    private val episodeCollectionRepository: EpisodeCollectionRepository by inject()
    private val episodePlayHistoryRepository: EpisodePlayHistoryRepository by inject()
    private val bangumiRelatedPeopleService: BangumiRelatedPeopleService by inject()
    private val subjectRelationsRepository: SubjectRelationsRepository by inject()
    private val bangumiCommentRepository: BangumiCommentRepository by inject()
    private val setSubjectCollectionTypeOrDeleteUseCase: SetSubjectCollectionTypeOrDeleteUseCase by inject()
    private val tmdbImageService: TmdbImageService by inject()
    private val bangumiSummaryService: BangumiSummaryService by inject()

    override fun create(
        subjectInfoFlow: Flow<SubjectInfo>
    ): Flow<SubjectDetailsState> = flow {
        coroutineScope {
            subjectInfoFlow.transformLatest { subjectInfo ->
                coroutineScope {
                    val subjectCollectionFlow = subjectCollectionRepository.subjectCollectionFlow(subjectInfo.subjectId)
                        .shareIn(this, started = SharingStarted.Eagerly, replay = 1)

                    emit(createImpl(subjectInfo, subjectCollectionFlow))
                    awaitCancellation()
                }
            }.collect()
            awaitCancellation()
        }
    }

    override fun create(
        subjectInfo: SubjectInfo,
    ): Flow<SubjectDetailsState> = flow {
        coroutineScope {
            val subjectCollectionFlow = subjectCollectionRepository.subjectCollectionFlow(subjectInfo.subjectId)
                .shareIn(this, started = SharingStarted.Eagerly, replay = 1)

            emit(createImpl(subjectInfo, subjectCollectionFlow))
            awaitCancellation()
        }
    }

    override fun create(subjectId: Int, placeholder: SubjectInfo?): Flow<SubjectDetailsState> = flow {
        coroutineScope {
            val subjectCollectionInfoFlow = subjectCollectionRepository.subjectCollectionFlow(subjectId)
                .stateIn(this)

            emit(createImpl(subjectCollectionInfoFlow.value.subjectInfo, subjectCollectionInfoFlow))

            awaitCancellation()
        }
    }

    override fun create(subjectCollectionInfo: SubjectCollectionInfo, scope: CoroutineScope): SubjectDetailsState {
        val subjectCollectionInfoFlow = MutableStateFlow(subjectCollectionInfo)
        return scope.createImpl(subjectCollectionInfoFlow.value.subjectInfo, subjectCollectionInfoFlow)
    }

    private fun CoroutineScope.createImpl(
        subjectInfo: SubjectInfo,
        subjectCollectionFlow: SharedFlow<SubjectCollectionInfo>,
    ): SubjectDetailsState {
        val subjectId = subjectInfo.subjectId
        // 条目先到、分集还在取的时候第二项为 true: 有了分集才算得准的 (连载状态、照 TMDB 认是哪一季) 先不给
        val collectionAndEpisodesPending = combine(
            subjectCollectionFlow,
            subjectCollectionRepository.episodesFetchStateFlow(subjectId),
        ) { collection, fetch ->
            collection to fetch.episodesPending(collection.episodes.isNotEmpty())
        }.distinctUntilChanged()
        val editableSubjectCollectionTypeState = EditableSubjectCollectionTypeState(
            selfCollectionTypeFlow = subjectCollectionFlow
                .map { it.collectionType },
            hasAnyUnwatched = { episodeCollectionRepository.hasUnwatchedEpisodes(subjectId) },
            onSetSelfCollectionType = {
                setSubjectCollectionTypeOrDeleteUseCase(subjectId, it)
            },
            onSetAllEpisodesWatched = {
                episodeCollectionRepository.setAllEpisodesWatched(subjectId)
            },
            this,
        )

        val ratingEditController = RatingEditController(
            isCollected = {
                val collection = subjectCollectionFlow.replayCache.firstOrNull() ?: return@RatingEditController false
                collection.collectionType != UnifiedCollectionType.NOT_COLLECTED
            },
            currentSelfRating = {
                subjectCollectionFlow.replayCache.firstOrNull()?.selfRatingInfo ?: SelfRatingInfo.Empty
            },
            onRate = { request ->
                subjectCollectionRepository.updateRating(
                    subjectId,
                    request,
                )
            },
            this,
            subjectId,
        )
        val ratingUiStateFlow = ratingEditController.uiStateFlow(
            ratingInfo = subjectCollectionFlow.map { it.subjectInfo.ratingInfo },
            selfRatingInfo = subjectCollectionFlow.map { it.selfRatingInfo },
            enableEdit = subjectCollectionFlow.map { it.collectionType != UnifiedCollectionType.NOT_COLLECTED },
        )

        val actions = object : SubjectDetailsActions,
            SubjectCollectionTypeEditActions by editableSubjectCollectionTypeState,
            EditableRatingActions by ratingEditController {}


        val commentsCount = MutableStateFlow<Int?>(null)
        val comments = bangumiCommentRepository.subjectCommentsPager(subjectId) { commentsCount.value = it }
            .map { page ->
                page.map { it.parseToUIComment() }
            }
            .cachedIn(this)

        val subjectCommentState = CommentState(
            list = comments,
            countState = commentsCount.produceState(null, this),
            onSubmitCommentReaction = { _, _, _ -> },
            backgroundScope = this,
            onSubmitCommentVote = { comment, vote ->
                // 只有 Ani 源的评价可投票; Bangumi 源的评价 reviewId 为空
                if (comment.source == UICommentSource.ANI && comment.sourceCommentId.isNotEmpty()) {
                    bangumiCommentRepository.voteSubjectReview(
                        subjectId = subjectId,
                        reviewId = comment.sourceCommentId,
                        vote = vote?.toCommentVoteValue(),
                    )
                }
            },
        )

        val relatedPersonsFlow = subjectRelationsRepository.subjectRelatedPersonsFlow(subjectId)
            .stateIn(this, SharingStarted.Eagerly, null)

        val relatedCharactersFlow = subjectRelationsRepository.subjectRelatedCharactersFlow(subjectId)
            .stateIn(this, SharingStarted.Eagerly, null)

        val minuteTicker = flow {
            while (true) {
                emit(Unit)
                delay(1.minutes)
            }
        }

        // 只订阅本条目剧集的播放记录, 换算成按剧集 id 索引的进度
        @OptIn(ExperimentalCoroutinesApi::class)
        val playProgressFlow = subjectCollectionFlow
            .map { collection -> collection.episodes.map { it.episodeId } }
            .distinctUntilChanged()
            .flatMapLatest { episodeIds -> episodePlayHistoryRepository.flowByEpisodeIds(episodeIds) }
            .map { it.playProgressByEpisodeId() }
        // TMDB 分集数据 (缩略图 URL + 时长 + 本地化简介) 对齐到 episodeId: 播出日期优先
        // (0/+1/-1 天容差, 深夜档跨日两边常差一天, 实测 DanMachi III: Bangumi 10-02 vs TMDB 10-03),
        // 无日期的老番 (如 1997 剑风传奇) 按集号兜底 (byEpisodeNumber 仅 TMDB 单季剧非空).
        // 简介语言跟随 APP 语言设置, 用户切换语言后 (combine) 自动按新语言重取.
        // Lazily: 仅 TV 详情页收集, 其他平台不发起 TMDB 请求.
        val tmdbLanguageFlow = settingsRepository.uiSettings.flow
            .map { (it.appLanguage ?: Locale.current).toTmdbLanguage() }
            .distinctUntilChanged()
        val tmdbEpisodeMediaFlow = combine(
            collectionAndEpisodesPending.filter { (_, episodesPending) -> !episodesPending }.map { it.first },
            tmdbLanguageFlow,
        ) { collection, language ->
            // 连载番的永久缓存可能不含新播集: 传"最后一集播出日期"触发陈旧重取 (进程内每条目一次)
            // 拉取失败 (null) 与"确实没有剧照"在这里等价: 本页每次收集都重新请求, 不留负缓存
            val stills = tmdbImageService.getEpisodeStills(
                subjectId, subjectInfo.name, language,
                newestWantedAirDate = collection.episodes.newestAiredDateStringOrNull(),
                // 条目开播日: 分集全无日期时靠它认领 TMDB 的哪一季 (见 tmdbOwnSeasonNumber)
                subjectAirDate = subjectInfo.airDate.toLocalDateOrNull()?.toString(),
                subjectEpisodeCount = collection.episodes.size,
                subjectEpisodeNames = collection.episodes.map { it.episodeInfo.name },
                hints = subjectInfo.toTmdbMatchHints(),
                // Bangumi 算出「未开播」或一集都没录时要看 TMDB 是不是其实已经开播 (见 rememberTmdbAiringLabelState),
                // 缓存里的播出情况还证明不了开播就重取
                refreshAiring = collection.airingInfo.kind == SubjectAiringKind.UPCOMING || collection.episodes.isEmpty(),
            ) ?: TmdbEpisodeStills()
            val stillUrls = mutableMapOf<Int, String>()
            val runtimes = mutableMapOf<Int, Int>()
            val overviews = mutableMapOf<Int, String>()
            val names = mutableMapOf<Int, String>()
            val subjectAirDateString = subjectInfo.airDate.toLocalDateOrNull()?.toString()
            for ((episodeId, media) in stills.matchToEpisodes(collection.episodes, subjectAirDateString)) {
                media.stillUrl?.let { stillUrls[episodeId] = it }
                media.runtimeMinutes?.let { runtimes[episodeId] = it }
                media.overview?.let { overviews[episodeId] = it }
                media.name?.let { names[episodeId] = it }
            }
            val summaryOverride = if (tvPrefersTmdbText(language)) {
                // 非中文界面: 讲本条目自己的 TMDB 简介 (界面语言, 见 TmdbEpisodeStills.subjectOverview) 整段替换; 没有就照用 Bangumi 的
                stills.subjectOverview
            } else {
                // 中文界面: 仅当 Bangumi 简介整段无中文 (全日文原文/纯英文, 自带翻译的混排简介不算) 且 TMDB 有讲本条目的中文简介时生效
                // (同上, 续作季不拿整部的) —— TMDB 中文简介在前, Bangumi 原文简介附在后面 (原文不丢, 供对照)
                stills.subjectOverview?.takeIf { summaryHasNoChinese(subjectInfo.summary) }?.let { tmdbOverview ->
                    val original = subjectInfo.summary.trim()
                    if (original.isEmpty()) tmdbOverview else "$tmdbOverview\n\n$original"
                }
            }
            TmdbSubjectMedia(
                stillUrls.toMap(), runtimes.toMap(), overviews.toMap(), names.toMap(), summaryOverride,
                subjectText = stills.subjectText(),
                airing = stills.airing,
            )
        }.shareIn(this, SharingStarted.Lazily, replay = 1)

        val state = SubjectDetailsState(
            subjectId = subjectInfo.subjectId,
            info = subjectInfo,
            staffPager = relatedPersonsFlow
                .filterNotNull()
                .map {
                    PagingData.from(
                        it,
                        sourceLoadStates = LoadStates(
                            LoadState.NotLoading(true), LoadState.NotLoading(true), LoadState.NotLoading(true),
                        ),
                    )
                }
                .cachedIn(this),
            exposedStaffPager = relatedPersonsFlow
                .filterNotNull()
                .map { list ->
                    list.take(EXPOSED_STAFF_COUNT)
                }
                .map { PagingData.from(it) }
                .cachedIn(this),
            charactersPager = relatedCharactersFlow.filterNotNull().map {
                PagingData.from(
                    it,
                    sourceLoadStates = LoadStates(
                        LoadState.NotLoading(true), LoadState.NotLoading(true), LoadState.NotLoading(true),
                    ),
                )
            }.cachedIn(this),
            relatedSubjectsPager = bangumiRelatedPeopleService.relatedSubjectsFlow(subjectId)
                // NSFW 设为隐藏时去掉 (见 SubjectNsfw)
                .withoutHiddenNsfw { it.subjectId }
                .map {
                    // This response contains the complete list; no further pages will arrive.
                    PagingData.from(
                        it,
                        sourceLoadStates = LoadStates(
                            LoadState.NotLoading(true), LoadState.NotLoading(true), LoadState.NotLoading(true),
                        ),
                    )
                }
                // 取不到 (Bangumi 连不上…) 时这一块按出错显示; 不接住的话异常会经 cachedIn 带倒整个详情页
                .catch { e ->
                    emit(
                        PagingData.from(
                            emptyList(),
                            sourceLoadStates = LoadStates(
                                LoadState.Error(e), LoadState.NotLoading(true), LoadState.NotLoading(true),
                            ),
                        ),
                    )
                }
                .cachedIn(this),
            exposedCharactersPager = relatedCharactersFlow
                .filterNotNull()
                .map { it.computeExposed() }
                .map { PagingData.from(it) }
                .cachedIn(this),
            subjectCommentState = subjectCommentState,
            actions = actions,
            // 页面展示内容只从这一处派生, 每分钟重算一次以跟上日期变化 (播出状态、未开播判断)
            uiState = combine(
                minuteTicker,
                collectionAndEpisodesPending,
                playProgressFlow,
                combine(relatedPersonsFlow, relatedCharactersFlow) { persons, characters ->
                    persons?.size to characters?.size
                },
                combine(editableSubjectCollectionTypeState.presentationFlow, ratingUiStateFlow) { c, r -> c to r },
            ) { _, (collection, episodesPending), playProgress, (staffCount, charactersCount), (collectionTypeEdit, rating) ->
                val now = Clock.System.now()
                SubjectDetailsUiState(
                    subjectId = subjectId,
                    displayName = collection.subjectInfo.displayName,
                    selfCollectionType = collection.collectionType,
                    collectionStats = collection.subjectInfo.collectionStats,
                    airingInfo = collection.airingInfo.takeUnless { episodesPending },
                    progressInfo = SubjectProgressInfo.compute(
                        collection.subjectInfo, collection.episodes, PackedDate.now(),
                        recurrence = collection.recurrence,
                    ),
                    episodeListUiState = EpisodeListUiState.from(collection, now, playProgress),
                    totalStaffCount = staffCount,
                    totalCharactersCount = charactersCount,
                    collectionTypeEdit = collectionTypeEdit,
                    rating = rating,
                )
            }.stateIn(
                this, SharingStarted.WhileSubscribed(5000),
                // 统计先用已有的条目信息, 避免加载前显示 0
                SubjectDetailsUiState.Placeholder.copy(
                    subjectId = subjectId,
                    collectionStats = subjectInfo.collectionStats,
                    rating = EditableRatingUiState.Placeholder.copy(ratingInfo = subjectInfo.ratingInfo),
                ),
            ),
            // Lazily: 仅 TV 详情页 Hero 收集此 flow, 其他平台不发起 TMDB 请求.
            // 请求挂住时这个一次性 flow 永远不发射, Hero 会一直按"有图"排版等待 (背景空白),
            // 因此限时重试, 全部失败按无图处理 (回退竖版封面排版).
            tmdbBackdropUrlFlow = flow {
                emit(
                    retryWithTimeoutOrNull {
                        tmdbImageService.getBackdropUrl(
                            subjectId,
                            subjectInfo.name,
                            // 用开播日期 (此处拿不到分集): 新番刚播时 TMDB 往往还没上传 backdrop,
                            // 负缓存据此限期失效, 不然补图之后这个条目也永远不会再查
                            activeAsOfDate = subjectInfo.airDate.toLocalDateOrNull()?.toString(),
                            hints = subjectInfo.toTmdbMatchHints(),
                        )
                    },
                )
            }.shareIn(this, SharingStarted.Lazily, replay = 1),
            // 分集缩略图/时长/中文简介: TMDB 按播出日期索引 (季/集号与 Bangumi 对不齐,
            // 播出日期是唯一可靠键), 这里对齐到 episodeId. Lazily 同上, 仅 TV 选集卡片收集.
            tmdbEpisodeStillsFlow = tmdbEpisodeMediaFlow.map { it.episodeStills },
            tmdbEpisodeRuntimesFlow = tmdbEpisodeMediaFlow.map { it.episodeRuntimes },
            tmdbEpisodeOverviewsFlow = tmdbEpisodeMediaFlow.map { it.episodeOverviews },
            tmdbEpisodeNamesFlow = tmdbEpisodeMediaFlow.map { it.episodeNames },
            // 整段替换 Bangumi 简介的 TMDB 简介 (见 TmdbSubjectMedia.summaryOverride; 无则 null, UI 用原文)
            tmdbSummaryOverrideFlow = tmdbEpisodeMediaFlow.map { it.summaryOverride },
            // 讲本条目的 TMDB 文字 (标题、简介与对应的季, 见 TmdbSubjectText)
            tmdbSubjectTextFlow = tmdbEpisodeMediaFlow.map { it.subjectText },
            // TMDB 上的播出情况: Bangumi 条目没人维护 (分集没日期 / 没录分集) 时修正详情页的播出状态文字
            tmdbAiringFlow = tmdbEpisodeMediaFlow.map { it.airing },
            episodesFetchStateFlow = subjectCollectionRepository.episodesFetchStateFlow(subjectId),
            refreshFailureFlow = subjectCollectionRepository.subjectRefreshFailureFlow(subjectId),
            refetchEpisodes = { subjectCollectionRepository.refreshSubjectCollection(subjectId) },
            // Ani 服务器简介为空时直连 bgm.tv 补 (仅替代不合并); 简介不为空则直接发 "" (已解析、无需兜底).
            // 网络错误 (getSummary 抛出) 也按 "" 处理: 本次进页降级到 TMDB 兜底, 下次进页重试.
            // Lazily 同上, 仅 TV 详情页收集.
            bangumiSummaryFallbackFlow = if (subjectInfo.summary.isBlank()) {
                flow {
                    emit(runCatching { bangumiSummaryService.getSummary(subjectId) }.getOrNull().orEmpty())
                }.shareIn(this, SharingStarted.Lazily, replay = 1)
            } else {
                flowOf("")
            },
            // 各集播放进度比例, TV 选集卡片底部进度条用. Lazily 同上.
            playProgressFlow = episodePlayHistoryRepository.flow.map { histories ->
                buildMap {
                    for (history in histories) {
                        val duration = history.durationMillis ?: continue
                        if (duration <= 0) continue
                        put(history.episodeId, (history.positionMillis.toFloat() / duration).coerceIn(0f, 1f))
                    }
                }
            }.shareIn(this, SharingStarted.Lazily, replay = 1),
        )
        return state
    }
}

@TestOnly
class TestSubjectDetailsStateFactory : SubjectDetailsStateFactory {
    @TestOnly
    override fun create(subjectInfoFlow: Flow<SubjectInfo>): Flow<SubjectDetailsState> {
        return emptyFlow()
    }

    override fun create(subjectInfo: SubjectInfo): Flow<SubjectDetailsState> {
        return emptyFlow()
    }

    override fun create(subjectId: Int, placeholder: SubjectInfo?): Flow<SubjectDetailsState> {
        return emptyFlow()
    }

    override fun create(subjectCollectionInfo: SubjectCollectionInfo, scope: CoroutineScope): SubjectDetailsState {
        throw UnsupportedOperationException()
    }

}

/**
 * 执行 [block], 单次最长等待 [timeout]; 超时或失败则重试, 共尝试 [attempts] 次, 全部失败返回 null.
 * 超时的尝试立即重发, 立刻抛错的尝试等 1 秒再试 (避免密集重试). 外层取消正常传播.
 */
private suspend fun <T> retryWithTimeoutOrNull(
    attempts: Int = 5,
    timeout: Duration = 5.seconds,
    block: suspend () -> T,
): T? {
    repeat(attempts) {
        try {
            return withTimeout(timeout) { block() }
        } catch (e: TimeoutCancellationException) {
            // 超时: 立即重试
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            delay(1.seconds)
        }
    }
    return null
}

/** 角色区块露出数 (Figma 定稿 1515:336: 8 个). */
private const val EXPOSED_CHARACTERS_COUNT = 8

/** 制作人员露出数 (Figma 定稿三栏右栏卡: 10 个职位; 双栏/手机由 UI 层截取前 6). */
private const val EXPOSED_STAFF_COUNT = 10

private fun List<RelatedCharacterInfo>.computeExposed(): List<RelatedCharacterInfo> {
    // 主角优先; 主角不足 4 个时按原始顺序补足 (含配角).
    val mains = filter { it.isMainCharacter() }
    return if (mains.size >= 4) {
        mains.take(EXPOSED_CHARACTERS_COUNT)
    } else {
        take(EXPOSED_CHARACTERS_COUNT)
    }
}

/** TMDB 整合数据 (分集图/时长/简介 + 整部简介替换), 一次抓取共享给多个 flow. */
private class TmdbSubjectMedia(
    val episodeStills: Map<Int, String>,
    val episodeRuntimes: Map<Int, Int>,
    val episodeOverviews: Map<Int, String>,
    /** 分集的 TMDB 集名 (只有非中文界面有, 见 TmdbEpisodeMedia.name). */
    val episodeNames: Map<Int, String>,
    /**
     * 替换 Bangumi 整部简介的文字: 非中文界面是讲本条目的 TMDB 简介; 中文界面是 Bangumi 简介整段无中文时的
     * 讲本条目的 TMDB 中文简介 + 原文附后. 不需要覆盖或 TMDB 无翻译时为 null.
     */
    val summaryOverride: String?,
    /** 讲本条目的 TMDB 文字 (标题只有非中文界面有, 见 TmdbEpisodeStills.subjectTitle). */
    val subjectText: TmdbSubjectText,
    val airing: TmdbAiring?,
)

/**
 * Bangumi 简介是否"整段没有中文内容" (全日文原文 / 纯英文 / 整段为空) —— 此时才值得用 TMDB 中文简介整段替换.
 *
 * 逐行分类: 一行含 CJK 汉字且假名占比很低 (< 20%, 容忍引用日文原名的少量假名) 记作**中文行**,
 * 其余记作**原文行**; 判据是两类的**字数比**. Bangumi 自带翻译的中日混排简介是整段对译, 中文字数与
 * 原文字数同量级; 而"日文简介里混进一行全汉字短句"这种**误判**只占零头. 796 条语料实测两者分得很开:
 * 误判在 0.01~0.08 (東京喰種√A 的「悲劇、2周目。」0.01、響け！ユーフォニアム3 0.04、劇場版 呪術廻戦 0
 * 的「『呪術廻戦』原点」0.05、さわらないで小手指くん 的「小手指向陽・高校1年生。」0.07), 真翻译最低
 * 0.22 (幻夢戦記レダ, 中文是缩写版), 常见 0.35~1.07 (映像研 0.43、ONE PIECE 0.68、かぐや様 1.07) ——
 * [CHINESE_SUMMARY_RATIO] 取在这段空档中间, 两边都留了一倍余量.
 *
 * **不能按行数比**: 中文翻译常常压成一整段一行, 而日文原文拆成十几行 (ONE PIECE 的中文段一行 217 字
 * 对 13 行原文), 行数比 0.15 会把这类判成"没有中文"而误替换 —— 实测 8 处变化里 5 处是这种回归.
 *
 * 汉字在中日之间码位相同, 无从分辨, 所以**假名是唯一的语言信号**: 没有假名的日文体言句
 * (「小手指向陽・高校1年生。」) 与中文句子字符上完全一样, 单行判不出来, 只能靠全段的量比。
 *
 * 空简介返回 true: Ani 服务器有些条目 summary 就是空的 (实测 無職転生Ⅲ, bgm.tv 有而服务器无),
 * 此时正是最需要 TMDB 中文简介顶上的情形 (调用处的空串分支依赖这里放行).
 */
internal fun summaryHasNoChinese(summary: String): Boolean {
    var chineseChars = 0
    var originalChars = 0
    for (line in summary.lineSequence()) {
        val text = line.trim()
        if (text.isEmpty()) continue
        var han = 0
        var kana = 0
        for (c in text) {
            when (c) {
                in '一'..'鿿' -> han++
                in '぀'..'ヿ' -> kana++
            }
        }
        if (han == 0 && kana == 0) continue // 纯英文/符号行两边都不计
        if (han > 0 && kana < han * 0.2f) chineseChars += han + kana else originalChars += han + kana
    }
    if (chineseChars == 0) return true
    if (originalChars == 0) return false // 整段都是中文
    return chineseChars < originalChars * CHINESE_SUMMARY_RATIO
}

/** 中文字数占原文字数低于此比例时, 视为误判的零星几行而不是真翻译, 见 [summaryHasNoChinese]. */
private const val CHINESE_SUMMARY_RATIO = 0.15f
