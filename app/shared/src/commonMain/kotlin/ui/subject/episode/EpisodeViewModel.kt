/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subject.episode

import androidx.annotation.UiThread
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.paging.cachedIn
import androidx.paging.map
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.data.models.episode.nameOrNameCn
import me.him188.ani.app.data.models.episode.renderEpisodeEp
import me.him188.ani.app.data.models.player.playProgressByEpisodeId
import me.him188.ani.app.data.models.preference.EpisodeCommentSort
import me.him188.ani.app.data.models.preference.FullSearchMode
import me.him188.ani.app.data.models.preference.LowRamDevice
import me.him188.ani.app.data.models.preference.SkipOpEdMode
import me.him188.ani.app.data.models.preference.SubjectSearchKeywords
import me.him188.ani.app.data.models.preference.VideoEnhancementDefaultMode
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.data.models.preference.effectiveFullSearchMode
import me.him188.ani.app.data.models.preference.parseMpvOptions
import me.him188.ani.app.data.models.preference.withinPlaybackSpeedCap
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.SubjectProgressInfo
import me.him188.ani.app.data.models.subject.nameCnOrName
import me.him188.ani.app.data.models.subject.nameOrNameCn
import me.him188.ani.app.data.repository.episode.EpisodeCollectionRepository
import me.him188.ani.app.data.repository.episode.EpisodeCommentRepository
import me.him188.ani.app.data.repository.media.ManualBrowseMemory
import me.him188.ani.app.data.repository.media.ManualBrowseMemoryRepository
import me.him188.ani.app.data.repository.media.EpisodePreferencesRepository
import me.him188.ani.app.data.repository.media.SelectorMediaSourceEpisodeCacheRepository
import me.him188.ani.app.data.repository.player.DanmakuRegexFilterRepository
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.data.repository.subject.SetSubjectCollectionTypeOrDeleteUseCase
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.comment.PostCommentUseCase
import me.him188.ani.app.domain.danmaku.DanmakuRepository
import me.him188.ani.app.domain.danmaku.SetDanmakuEnabledUseCase
import me.him188.ani.app.domain.danmaku.rememberSourceSwitches
import me.him188.ani.app.domain.episode.EpisodeDanmakuLoader
import me.him188.ani.app.domain.episode.EpisodeFetchSelectPlayState
import me.him188.ani.app.domain.episode.EpisodeSession
import me.him188.ani.app.domain.episode.GetSubjectRecommendationUseCase
import me.him188.ani.app.domain.episode.PlaybackStartGate
import me.him188.ani.app.domain.episode.PlaybackStartHold
import me.him188.ani.app.domain.episode.SetEpisodeCollectionTypeUseCase
import me.him188.ani.app.domain.episode.SubjectEpisodeInfoBundle
import me.him188.ani.app.domain.episode.SubjectRecommendation
import me.him188.ani.app.domain.episode.UnsafeEpisodeSessionApi
import me.him188.ani.app.domain.episode.episodeIdFlow
import me.him188.ani.app.domain.episode.episodeTimeline
import me.him188.ani.app.domain.episode.findNeighborEpisode
import me.him188.ani.app.domain.episode.getCurrentEpisodeId
import me.him188.ani.app.domain.episode.infoBundleFlow
import me.him188.ani.app.domain.episode.infoLoadErrorFlow
import me.him188.ani.app.domain.episode.mediaFetchSessionFlow
import me.him188.ani.app.domain.episode.mediaSelectorFlow
import me.him188.ani.app.domain.foundation.LoadError
import me.him188.ani.app.domain.media.DroppedFileMedia
import me.him188.ani.app.domain.media.cache.EpisodeCacheStatus
import me.him188.ani.app.domain.media.cache.engine.TorrentEngineAccess
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.domain.media.fetch.MediaFetchSessionRefresh
import me.him188.ani.app.domain.media.fetch.MediaSourceFetchState
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.fetch.MediaSourceResultsFilterer
import me.him188.ani.app.domain.media.fetch.restartSources
import me.him188.ani.app.domain.media.fetch.resumePausedSources
import me.him188.ani.app.domain.media.fetch.startDisabledSources
import me.him188.ani.app.domain.media.player.ActivePlayback
import me.him188.ani.app.domain.media.player.PlaybackActivity
import me.him188.ani.app.domain.media.resolver.MediaResolveDeadline
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.media.resolver.TorrentOpenProgress
import me.him188.ani.app.domain.media.selector.MediaSelector
import me.him188.ani.app.domain.mediasource.GetPreferredWebMediaSourceUseCase
import me.him188.ani.app.domain.mediasource.instance.GetMediaSourceInstancesUseCase
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.domain.player.CacheProgressProvider
import me.him188.ani.app.domain.player.extension.AnalyticsExtension
import me.him188.ani.app.domain.player.extension.BareMagnetSwapExtension
import me.him188.ani.app.domain.player.extension.CacheOnBtPlayExtension
import me.him188.ani.app.domain.player.extension.EpisodeExitAnalyticsExtension
import me.him188.ani.app.domain.player.extension.MarkAsWatchedExtension
import me.him188.ani.app.domain.player.extension.MediaFetchAnalyticsExtension
import me.him188.ani.app.domain.player.extension.NextEpisodeWarmupExtension
import me.him188.ani.app.domain.player.extension.ObserveWebMediaSourcePreferenceExtension
import me.him188.ani.app.domain.player.extension.PlaybackLineageExtension
import me.him188.ani.app.domain.player.extension.PauseMediaFetchWhilePlayingExtension
import me.him188.ani.app.domain.player.extension.SearchAfterNetworkOutageExtension
import me.him188.ani.app.domain.player.extension.pauseSearchingWhilePlaying
import me.him188.ani.app.domain.player.extension.PlayCacheWithoutSearchingExtension
import me.him188.ani.app.domain.player.extension.PlaybackSpeedExtension
import me.him188.ani.app.domain.player.extension.PreferredTracksExtension
import me.him188.ani.app.domain.player.extension.RememberPlayProgressExtension
import me.him188.ani.app.domain.player.extension.SaveMediaPreferenceExtension
import me.him188.ani.app.domain.player.extension.PlaybackFailureReportExtension
import me.him188.ani.app.domain.player.extension.PlaybackPerfTraceExtension
import me.him188.ani.app.domain.player.extension.PairedDeviceGoneExtension
import me.him188.ani.app.domain.player.extension.PlaybackStallReopenExtension
import me.him188.ani.app.domain.player.extension.PlayTimelineExtension
import me.him188.ani.app.domain.player.extension.SeekPreviewDecoderFaultExtension
import me.him188.ani.app.domain.player.extension.SourceProfileExtension
import me.him188.ani.app.domain.player.extension.SourceSelectionExtension
import me.him188.ani.app.domain.player.extension.WebViewDeferralExtension
import me.him188.ani.app.domain.player.extension.SwitchMediaOnPlayerErrorExtension
import me.him188.ani.app.domain.player.extension.SwitchNextEpisodeExtension
import me.him188.ani.app.domain.player.extension.UserResumedSources
import me.him188.ani.app.domain.settings.GetDanmakuRegexFilterListFlowUseCase
import me.him188.ani.app.domain.together.TogetherPlayerExtension
import me.him188.ani.app.domain.together.playbackAutomationSuppressed
import me.him188.ani.app.domain.tvremote.TvRemoteHandoff
import me.him188.ani.app.domain.tvremote.TvRemoteSession
import me.him188.ani.app.domain.settings.GetMediaSelectorSettingsUseCase
import me.him188.ani.app.domain.usecase.GlobalKoin
import me.him188.ani.app.navigation.EpisodeNavigationGuardRegistry
import me.him188.ani.app.platform.Context
import me.him188.ani.app.ui.comment.BangumiCommentSticker
import me.him188.ani.app.ui.comment.CommentEditorState
import me.him188.ani.app.ui.comment.CommentMapperContext
import me.him188.ani.app.ui.comment.CommentMapperContext.parseToUIComment
import me.him188.ani.app.ui.comment.CommentMapperContext.toCommentVoteValue
import me.him188.ani.app.ui.comment.CommentReportState
import me.him188.ani.app.ui.comment.CommentState
import me.him188.ani.app.ui.comment.EditCommentSticker
import me.him188.ani.app.ui.comment.UICommentSource
import me.him188.ani.app.ui.danmaku.DanmakuSendStyle
import me.him188.ani.app.ui.danmaku.UIDanmakuEvent
import me.him188.ani.app.ui.danmaku.toDanmakuSendStyle
import me.him188.ani.app.ui.episode.PlayingEpisodeSummary
import me.him188.ani.app.ui.episode.danmaku.MatchingDanmakuPresenter
import me.him188.ani.app.ui.episode.danmaku.MatchingDanmakuUiState
import me.him188.ani.app.ui.episode.share.MediaShareData
import me.him188.ani.app.ui.foundation.AbstractViewModel
import me.him188.ani.app.ui.foundation.HasBackgroundScope
import me.him188.ani.app.ui.foundation.getStringOffMain
import me.him188.ani.app.ui.foundation.launchInBackground
import me.him188.ani.app.ui.foundation.lists.PaginatedGroup
import me.him188.ani.app.ui.foundation.stateOf
import me.him188.ani.app.ui.lang.Lang
import me.him188.ani.app.ui.lang.remote_web_lang
import me.him188.ani.app.ui.mediafetch.MediaSelectorState
import me.him188.ani.app.ui.mediafetch.MediaSourceInfoProvider
import me.him188.ani.app.ui.mediafetch.MediaSourceResultListPresentation
import me.him188.ani.app.ui.mediafetch.MediaSourceResultListPresenter
import me.him188.ani.app.ui.mediafetch.MediaSourceResultPresentation
import me.him188.ani.app.ui.mediafetch.createTestMediaSelectorState
import me.him188.ani.app.ui.mediaselect.MediaSelectorMode
import me.him188.ani.app.ui.mediaselect.WatchingEpisode
import me.him188.ani.app.ui.mediaselect.bt.BtFilterState
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowseState
import me.him188.ani.app.ui.mediaselect.manual.ManualBrowseTarget
import me.him188.ani.app.ui.mediaselect.toWatchingEpisode
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSummary
import me.him188.ani.app.ui.mediaselect.summary.MediaSelectorSummaryStateProducer
import me.him188.ani.app.ui.mediaselect.summary.orStillPlayingIn
import me.him188.ani.app.ui.settings.danmaku.DanmakuRegexFilterState
import me.him188.ani.app.ui.subject.AiringLabelState
import me.him188.ani.app.ui.subject.collection.components.EditableSubjectCollectionTypeState
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsStateFactory
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsStateLoader
import me.him188.ani.app.ui.subject.episode.details.DanmakuListState
import me.him188.ani.app.ui.subject.episode.details.DanmakuListStateProducer
import me.him188.ani.app.ui.subject.episode.details.EpisodeCarouselState
import me.him188.ani.app.ui.subject.episode.details.EpisodeDetailsState
import me.him188.ani.app.ui.subject.episode.list.EpisodeListUiState
import me.him188.ani.app.ui.subject.episode.statistics.DanmakuStatistics
import me.him188.ani.app.ui.subject.episode.statistics.VideoStatistics
import me.him188.ani.app.ui.subject.episode.statistics.VideoStatisticsCollector
import me.him188.ani.app.ui.subject.episode.video.PlayerSkipOpEdState
import me.him188.ani.app.ui.subject.episode.video.loading.bufferedAheadMillisFlow
import me.him188.ani.app.ui.subject.episode.video.sidesheet.EpisodeSelectorState
import me.him188.ani.app.ui.user.SelfInfoStateProducer
import me.him188.ani.app.ui.user.SelfInfoUiState
import me.him188.ani.app.videoplayer.player.applyMpvOptions
import me.him188.ani.app.videoplayer.player.isMpv
import me.him188.ani.app.videoplayer.ui.ControllerVisibility
import me.him188.ani.app.videoplayer.ui.PlayerControllerState
import me.him188.ani.app.videoplayer.videoenhancement.VideoEnhancementMode
import me.him188.ani.app.videoplayer.videoenhancement.createVideoEnhancementController
import me.him188.ani.danmaku.api.DanmakuContent
import me.him188.ani.danmaku.api.DanmakuEvent
import me.him188.ani.danmaku.api.DanmakuInfo
import me.him188.ani.danmaku.api.DanmakuServiceId
import me.him188.ani.danmaku.api.provider.DanmakuFetchResult
import me.him188.ani.danmaku.api.provider.DanmakuProviderId
import me.him188.ani.danmaku.ui.DanmakuConfig
import me.him188.ani.danmaku.ui.DanmakuHostState
import me.him188.ani.danmaku.ui.DanmakuPresentation
import me.him188.ani.danmaku.ui.DanmakuTrackProperties
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.isDoneOrDropped
import me.him188.ani.utils.coroutines.SingleTaskExecutor
import me.him188.ani.utils.coroutines.flows.FlowRestarter
import me.him188.ani.utils.coroutines.flows.flowOfEmptyList
import me.him188.ani.utils.coroutines.flows.flowOfNull
import me.him188.ani.utils.coroutines.flows.restartable
import me.him188.ani.utils.coroutines.flows.shareTransparentlyIn
import me.him188.ani.utils.coroutines.sampleWithInitial
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.annotations.TestOnly
import org.koin.core.Koin
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.openani.mediamp.InternalMediampApi
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.MediampPlayerFactory
import org.openani.mediamp.PlaybackState
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.features.chapters
import org.openani.mediamp.metadata.Chapter
import kotlin.concurrent.Volatile
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds


private const val OP_ED_AUTO_SKIP_BASE_SAMPLE_INTERVAL_MILLIS = 1_000L

private fun opEdAutoSkipSampleIntervalMillis(playbackSpeed: Float): Long {
    val effectiveSpeed = playbackSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f
    return (OP_ED_AUTO_SKIP_BASE_SAMPLE_INTERVAL_MILLIS / effectiveSpeed).toLong().coerceAtLeast(1L)
}


@Stable
data class EpisodePageState(
    val selfInfo: SelfInfoUiState,
    val mediaSelectorState: MediaSelectorState,
    val mediaSourceResultListPresentation: MediaSourceResultListPresentation,
    val danmakuStatistics: DanmakuStatistics,
    val subjectPresentation: SubjectPresentation,
    val episodePresentation: EpisodePresentation,
    val danmakuEnabled: Boolean,
    val danmakuConfig: DanmakuConfig,
    val isLoading: Boolean = false,
    val loadError: EpisodePageLoadError? = null,
    val isPlaceholder: Boolean = false,
    val playingEpisodeSummary: PlayingEpisodeSummary?, // null means placeholder TODO: should distinguish placeholder
    val mediaSelectorSummary: MediaSelectorSummary,
    /**
     * preferKind == BitTorrent && mediaSourceResultListPresentation.btSources.isNotEmpty() → BT, 否则 AUTO (null / WEB / LocalCache / iOS 都是 AUTO).
     */
    val initialMediaSelectorMode: MediaSelectorMode,
    /**
     * subjectEpisodeBundle?.episodeInfo?.toWatchingEpisode(); 会话未就绪为 null.
     */
    val watchingEpisode: WatchingEpisode?,
    val matchingDanmakuPresenter: MatchingDanmakuPresenter?,
    val matchingDanmakuUiState: MatchingDanmakuUiState?,
    val fetchRequest: MediaFetchRequest?,
    /**
     * 由 Bangumi 信息直接生成、未套用用户改动的请求; 编辑对话框用它做「恢复 Bangumi 名称」.
     */
    val defaultFetchRequest: MediaFetchRequest?,
    val shareData: MediaShareData,
)

/**
 * 播放页的加载错误
 */
sealed class EpisodePageLoadError {
    /**
     * 关键的条目和剧集信息加载错误.
     *
     * 这只包含 [SubjectEpisodeInfoBundle.subjectInfo] 和 [SubjectEpisodeInfoBundle.episodeInfo].
     *
     * 这两个信息是极其关键的信息, 如果加载错误就无法显示整个页面.
     */
    data class SubjectError(
        val loadError: LoadError,
    ) : EpisodePageLoadError()

    /**
     * [SubjectEpisodeInfoBundle.seriesInfo] 或者 [SubjectEpisodeInfoBundle.subjectCompleted] 等用来让查询更准确的信息加载错误.
     *
     * 缺少这些信息仍然可以继续查询和播放, 只是不太准确.
     * 注意, 这可能会在离线播放时发生.
     */
    data class SeriesError(
        val loadError: LoadError,
    ) : EpisodePageLoadError()
}

/**
 * 要查看有关剧集播放页的详细信息，请参阅 PR 文档 [#1439](https://github.com/open-ani/animeko/pull/1439).
 *
 * @see EpisodeFetchSelectPlayState
 */
@Stable
open class EpisodeViewModel(
    val subjectId: Int,
    initialEpisodeId: Int,
    initialIsFullscreen: Boolean = false,
    context: Context,
    val getCurrentDate: () -> PackedDate = { PackedDate.now() },
    private val koin: Koin = GlobalKoin,
) : KoinComponent, AbstractViewModel(), HasBackgroundScope {
    // region dependencies
    private val playerStateFactory: MediampPlayerFactory<*> by inject()
    private val episodeCollectionRepository: EpisodeCollectionRepository by inject()
    private val downloadManager: MediaDownloadManager by inject()
    private val playbackActivity: PlaybackActivity by inject()
    private val danmakuRepository: DanmakuRepository by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val danmakuRegexFilterRepository: DanmakuRegexFilterRepository by inject()
    private val episodePlayHistoryRepository: EpisodePlayHistoryRepository by inject()
    private val mediaSourceManager: MediaSourceManager by inject()
    private val episodeCommentRepository: EpisodeCommentRepository by inject()
    private val subjectDetailsStateFactory: SubjectDetailsStateFactory by inject()
    private val setDanmakuEnabledUseCase: SetDanmakuEnabledUseCase by inject()
    private val postCommentUseCase: PostCommentUseCase by inject()
    private val getMediaSelectorSettings: GetMediaSelectorSettingsUseCase by inject()
    private val getMediaSourceInstances: GetMediaSourceInstancesUseCase by inject()
    private val selectorEpisodeCacheRepository: SelectorMediaSourceEpisodeCacheRepository by inject()
    private val episodePreferencesRepository: EpisodePreferencesRepository by inject()
    val setEpisodeCollectionType: SetEpisodeCollectionTypeUseCase by inject()
    private val getSubjectRecommendations: GetSubjectRecommendationUseCase by inject()
    private val getDanmakuRegexFilterListFlowUseCase: GetDanmakuRegexFilterListFlowUseCase by inject()
    private val setSubjectCollectionTypeOrDeleteUseCase: SetSubjectCollectionTypeOrDeleteUseCase by inject()
    private val getPreferredWebMediaSource: GetPreferredWebMediaSourceUseCase by inject()
    private val webSessionManager: WebSessionManager by inject()
    private val manualBrowseMemoryRepository: ManualBrowseMemoryRepository by inject()

    /** 平台交互状态对自动跳过的额外约束。 */
    protected open val isAutoSkipOpEdAllowed: Boolean get() = true
    // endregion

    private val tasker = SingleTaskExecutor(backgroundScope.coroutineContext)

    private val tvRemote = TvRemoteSession.open(koin, backgroundScope.coroutineContext, subjectId) // 手机遥控电视: 播放器接电视

    val player: MediampPlayer = tvRemote?.player ?: playerStateFactory
        .create(context, backgroundScope.coroutineContext)
        .apply {
            if (!isMpv()) return@apply
            // datastore 读取很快, 可以接受这里的 blocking coroutine
            runBlocking { applyCustomOptions() }
        }

    val videoEnhancement = createVideoEnhancementController(
        player,
        backgroundScope.coroutineContext,
    )

    /**
     * 上次**应用切后台**时是不是"正在播放而被自动暂停"的 —— 回到前台要不要自动恢复的依据.
     * 只由 `AutoPauseEffect` (见 EpisodePage) 读写.
     *
     * 放在 VM 上而不是组合里: 保留会话的形态下 (见 `AniUiBehavior.retainPlaybackSession`)
     * 退出播放页会销毁组合但本 VM 还活着, 存在组合里的话再进来必然是初值, 用户自己按的暂停
     * 会被误恢复成播放. 初值 `true` 与原先那个 `rememberSaveable` 一致 (首次进页面也会尝试
     * 恢复一次, 此时播放器还没有内容, 是空操作).
     *
     * **与 [autoPausedOffPage] 是两个维度, 必须分开记账** (2026-08-22): 那条管"播放页不在前台"
     * (导航去了更深的页面, 或退出了播放页), 由 `RetainedPlaybackSessionHolder` 按导航状态维护.
     * 共用一个字段的话两边会互相清账 —— 离开播放页那一下是 holder 先按下暂停, 本页随后收到的
     * ON_STOP 看到的已经是"没在播", 按本条的语义它就该把标志清成 false, 顺手把 holder 记下的
     * "回来要恢复"一起抹掉; 表现就是"从人物/条目全屏页返回后播放器停着不动".
     *
     * **它只管"回到前台要不要接着播"这一件事, 不负责后台期间的按住**: 应用在后台时流水线自己
     * 还会重新起播 (loadMedia 末尾的 `setMediaData(playWhenReady = true)`, 后台自动换源重试就会
     * 走到), 而本标志是生命周期事件驱动的, 只在切后台那一下动一次. 持续按住由
     * `RetainedPlaybackSessionHolder` 的第 2 条做 (那一维**不记账**, 免得两边互相清账).
     *
     * 只在按键/生命周期回调里读写, 不在组合里读, 因此是普通 var.
     */
    var autoPausedOnBackground: Boolean = true

    /**
     * 播放画面**不在用户眼前**期间是不是"正在播放而被自动暂停"的 —— 回到播放页要不要自动恢复的
     * 依据. 只由 `RetainedPlaybackSessionHolder` 读写 (第 2 条).
     *
     * "不在眼前"含两种: 播放页不在导航栈顶 (导航去了别的页面, 或退出了播放页), 以及应用整个退到
     * 后台而播放页仍是栈顶 (按 HOME 走开). 后者也记在这里而不是 [autoPausedOnBackground] 上,
     * 是为了走 holder 那条"等新输出面出画再放声音"的恢复路径; 两本账各写各的字段, 见第 2 条.
     *
     * 初值 `false`: 首次进页面没有"上一次的自动暂停"要还回去, 起播由流水线自己负责.
     */
    var autoPausedOffPage: Boolean = false

    /**
     * 此刻允许「回桌面自动进系统小窗」: 播放页或触屏小窗的小窗策略登记着 ([setAutoPictureInPictureArmed]). 这时应用退到后台不该按暂停:
     * 小窗或后台续播交给系统 (iOS 进小窗时也会先报退到后台), 见 `RetainedPlaybackSessionHolder` 第 2 条; 安卓上宿主不看它
     * (进了小窗应用仍算在前台, 停到后台就是没进成).
     */
    val autoPictureInPictureArmed: Boolean get() = autoPictureInPictureOwners.isNotEmpty()

    private val autoPictureInPictureOwners = mutableSetOf<Any>()

    /**
     * [owner] (播放页或触屏小窗) 登记或撤销「回桌面自动进系统小窗」. 按登记者记: 离开播放页时小窗先进场登记、播放页后退场撤销,
     * 各撤各的, 播放页的撤销不会把小窗的登记一起抹掉.
     */
    fun setAutoPictureInPictureArmed(owner: Any, armed: Boolean) {
        if (armed) autoPictureInPictureOwners += owner else autoPictureInPictureOwners -= owner
    }

    /** `null` 表示本次播放尚未调整过倍速, 此时跟随配置. */
    private val playbackSpeedOverride = MutableStateFlow<Float?>(null)

    /**
     * 当前生效的倍速. 作用域为一次播放 (本 ViewModel 的生命周期), 播放页内切集保持.
     */
    private val playbackSpeedFlow: Flow<Float> = combine(
        settingsRepository.videoScaffoldConfig.flow,
        playbackSpeedOverride,
    ) { config, override ->
        override ?: config.withinPlaybackSpeedCap().playbackSpeed
    }.distinctUntilChanged()

    /** 选源面板开着: 「打开选源面板时」那档开着期间搜索一直查完, 不因开播而暂停 (见 [PauseMediaFetchWhilePlayingExtension]). */
    private val mediaSelectorShown = MutableStateFlow(false)

    /** 打开过选源面板的那个查询会话: 之后暂停只停还没开始查的 (见 [pauseSearchingWhilePlaying]). 切集换了会话就不算. */
    @Volatile
    private var selectorOpenedFetchSession: MediaFetchSession? = null

    /** 用户在选源面板里单独放开 (继续查、重试) 的数据源: 之后暂停搜索时不停它们 (见 [UserResumedSources]). */
    private val userResumedSources = UserResumedSources()

    /** 用户开了「完整搜索」: 本播放页之后搜索一直查完, 开播、关选源面板都不再暂停. */
    private val _fullMediaSearch = MutableStateFlow(false)

    private val lowRamDevice = koin.getOrNull<LowRamDevice>()?.value == true

    /** 一起看跟随房主中: 自动下一集、自动跳过片头片尾这些本机的自动行为让路, 自己调的倍速也不生效 (见 [setPlaybackSpeed]) */
    val playbackAutomationSuppressed = koin.playbackAutomationSuppressed()

    /** 设置里的「完整搜索」三档 (见 [FullSearchMode]; 没选过的按设备定). */
    private val fullSearchSetting = settingsRepository.mediaSelectorSettings.flow
        .map { it.effectiveFullSearchMode(lowRamDevice) }
        .stateIn(backgroundScope, SharingStarted.Eagerly, if (lowRamDevice) FullSearchMode.Manual else FullSearchMode.OnPanel)

    /** 选源面板里「完整搜索」开关的值; 设置里是「始终」时为 `null` (不显示开关). */
    val fullMediaSearch: StateFlow<Boolean?> = combine(fullSearchSetting, _fullMediaSearch) { mode, full ->
        if (mode == FullSearchMode.Always) null else full
    }.stateIn(backgroundScope, SharingStarted.Eagerly, false)

    private fun searchesToCompletion() = _fullMediaSearch.value || fullSearchSetting.value == FullSearchMode.Always

    /** 选源面板开着就放开搜索 (「打开选源面板时」那档); 「只手动」时开着面板也照常暂停. */
    private fun selectorKeepsSearching() = mediaSelectorShown.value && fullSearchSetting.value != FullSearchMode.Manual

    @OptIn(UnsafeEpisodeSessionApi::class)
    protected val fetchPlayState = EpisodeFetchSelectPlayState(
        subjectId, initialEpisodeId, player, backgroundScope,
        extensions = tvRemote?.extensions(playbackSpeedOverride) ?: listOf(
            AnalyticsExtension,
            EpisodeExitAnalyticsExtension,
            MediaFetchAnalyticsExtension,
            PlaybackPerfTraceExtension,
            PlayTimelineExtension,
            PlaybackSpeedExtension.Factory(playbackSpeedFlow),
            // 一起看: 跟随中从房主的位置打开, 所以排在记忆进度前面 (起播位置取第一个给出意见的扩展)
            TogetherPlayerExtension,
            RememberPlayProgressExtension,
            MarkAsWatchedExtension,
            CacheOnBtPlayExtension,
            SwitchNextEpisodeExtension.Factory(
                getNextEpisode = { currentEpisodeId -> computeAutoPlayNextEpisodeId(currentEpisodeId) },
            ),
            SwitchMediaOnPlayerErrorExtension,
            BareMagnetSwapExtension,
            PlaybackStallReopenExtension, // 连接卡死时原地重开 (iOS 报)
            PairedDeviceGoneExtension, // 从配对的设备播着时那台没了: 提前换源
            SearchAfterNetworkOutageExtension,
            SeekPreviewDecoderFaultExtension,
            PlaybackFailureReportExtension,
            SourceProfileExtension,
            WebViewDeferralExtension,
            // 有下载完的缓存时直接播, 不搜索 (设置 - 存储); 排在自动选源前面, 暂停赶在数据源开查之前
            PlayCacheWithoutSearchingExtension.Factory(canHold = { !selectorKeepsSearching() }),
            SourceSelectionExtension,
            PauseMediaFetchWhilePlayingExtension.Factory(
                canPause = { !selectorKeepsSearching() && !searchesToCompletion() },
                selectorOpened = { it === selectorOpenedFetchSession },
                keep = userResumedSources::contains,
            ),
            SaveMediaPreferenceExtension,
            ObserveWebMediaSourcePreferenceExtension,
            PlaybackLineageExtension,
            NextEpisodeWarmupExtension,
            // 字幕跟界面语言、音轨原声优先, 手动换过的按番记住 (界面语言用 remote_web_lang: 各语言资源里写的语言标记)
            PreferredTracksExtension.Factory(uiLanguage = { getStringOffMain(Lang.remote_web_lang) }),
        ),
        koin,
        sharingStarted = SharingStarted.WhileSubscribed(5_000),
        analyticsContext = object : EpisodeFetchSelectPlayState.AnalyticsContext {
            override suspend fun isFullscreen(): Boolean? {
                return withContext(Dispatchers.Main) { this@EpisodeViewModel.isFullscreen }
            }
        },
        createFetchSession = tvRemote?.let { it::emptyFetchSession },
    )

    val mediaResolver: MediaResolver get() = fetchPlayState.playerSession.mediaResolver

    /** 见 [PlaybackStartGate]; 电视的保留会话宿主看管这个会话期间装上它的 */
    var playbackStartGate: PlaybackStartGate by fetchPlayState.playerSession::startGate

    /** 「打开时先不播放」(平板模式), 见 [PlaybackStartHold] */
    val startHold = PlaybackStartHold { fetchPlayState.episodeSessionFlow.value.episodeId }.also { fetchPlayState.playerSession.startHold = TvRemoteHandoff.startGate(subjectId, player, { fetchPlayState.episodeSessionFlow.value.episodeId }, it) }

    /**
     * 选择器模式, 会话内保持; null = 尚未锁存, 宿主用 `vm.mediaSelectorMode ?: page.initialMediaSelectorMode`.
     * 锁存: 宿主打开选择器时 `if (vm.mediaSelectorMode == null && !page.isLoading) vm.mediaSelectorMode = page.initialMediaSelectorMode`,
     * 锁存后 [EpisodePageState.initialMediaSelectorMode] 的异步翻转 (btSources 就绪) 对已打开的容器无效; 加载中打开则不锁存, 由宿主的 LaunchedEffect(mode) 响应翻转.
     */
    var mediaSelectorMode: MediaSelectorMode? by mutableStateOf(null)

    /**
     * 全屏播放器的手动查找 / BT 容器是否可见. 放 VM 而不是 EpisodeVideo 的 rememberSaveable:
     * 容器从侧边栏页面打开, 侧边栏页面被 closeSideSheet 销毁后容器仍要保留.
     */
    var fullscreenSelectorVisible: Boolean by mutableStateOf(false)

    /**
     * BT 页会话内 UI 状态, 传给每次重建的 [MediaSelectorState] (占位分支也传同一实例).
     */
    val btFilterState: BtFilterState = BtFilterState()

    /**
     * 构造一次, 三个宿主共用. 声明位置必须在 [fetchPlayState] 与所有 `by inject()` 之后: Kotlin 按声明顺序初始化.
     */
    @OptIn(UnsafeEpisodeSessionApi::class)
    val manualBrowseState: ManualBrowseState = ManualBrowseState(
        browsableSources = getMediaSourceInstances().map { instances ->
            instances.filter { it.isEnabled && it.source.supportsBrowsing }
        },
        webSessionManager = webSessionManager,
        target = fetchPlayState.episodeSessionFlow.flatMapLatest { it.infoBundleFlow }.map { bundle ->
            bundle?.let {
                ManualBrowseTarget(
                    subjectId = subjectId,
                    subjectName = it.subjectInfo.nameCnOrName,
                    episodeSort = it.episodeInfo.sort,
                    episodeSortText = it.episodeInfo.sort.toString(),
                    subjectNames = it.subjectInfo.allNames,
                    episodeEp = it.episodeInfo.ep,
                    splitSeason = it.seriesInfo.splitSeason,
                )
            }
        }.distinctUntilChanged(),
        preferredSourceId = combine(
            manualBrowseMemoryRepository.flow(subjectId),
            getPreferredWebMediaSource(subjectId),
        ) { memory, preferred -> memory?.mediaSourceId ?: preferred },
        rememberSelection = settingsRepository.mediaSelectorSettings.flow.map { it.rememberManualSelection }.distinctUntilChanged(),
        onRememberSelectionChange = { remember ->
            settingsRepository.mediaSelectorSettings.update { copy(rememberManualSelection = remember) }
            // 关掉「记住选择」也结束本条目已有的记忆, 否则下一集仍会按旧记忆回放.
            if (!remember) forgetBrowseMemory()
        },
        onPlay = { pick, memory -> playBrowsedMedia(pick.media, memory) },
        backgroundScope = backgroundScope,
    )


    /** 当前装进播放器的资源, 见 PlayerSession.loadedMedia. */
    val loadedMedia: StateFlow<Media?> get() = fetchPlayState.playerSession.loadedMedia

    /** 正在解析的这一轮最多等到什么时候 (网页嗅探才有), 加载提示据此倒数. 见 PlayerSession.resolveDeadline. */
    val resolveDeadline: StateFlow<MediaResolveDeadline?> get() = fetchPlayState.playerSession.resolveDeadline

    /** 打开 BT 资源时等种子信息的进展 (连上几个节点), 见 PlayerSession.torrentOpenProgress. */
    val torrentOpenProgress: StateFlow<TorrentOpenProgress?> get() = fetchPlayState.playerSession.torrentOpenProgress

    /** 当前这一集的会话 (查询结果与条目信息), 控制台的选源调试接口读它. */
    val episodeSession: StateFlow<EpisodeSession> get() = fetchPlayState.episodeSessionFlow

    private val torrentEngineAccess: TorrentEngineAccess by inject()

    /** BT 服务是否已经起来. 没起来时解析 BT 资源其实是在等它 (第一次要十几秒). */
    val btServiceConnected: StateFlow<Boolean> get() = torrentEngineAccess.isServiceConnected

    /**
     * 播放失败时会不会自动换下一个源: 设置开着, 且优先类型是在线 (其余情况 SwitchMediaOnPlayerErrorExtension 不换).
     * 加载提示据此决定要不要说「超时自动换源」.
     */
    val autoSwitchesOnFailure: Flow<Boolean> = combine(
        settingsRepository.videoScaffoldConfig.flow.map { it.autoSwitchMediaOnPlayerError },
        settingsRepository.mediaSelectorSettings.flow.map { it.preferKind == MediaSourceKind.WEB },
    ) { enabled, preferWeb -> enabled && preferWeb }.distinctUntilChanged()

    // region Subject and episode data info flows
    @UnsafeEpisodeSessionApi
    private val episodeIdFlow get() = fetchPlayState.episodeIdFlow

    @UnsafeEpisodeSessionApi
    private val subjectEpisodeInfoBundleFlow: Flow<SubjectEpisodeInfoBundle?> get() = fetchPlayState.infoBundleFlow

    @UnsafeEpisodeSessionApi
    private val subjectEpisodeInfoBundleLoadErrorFlow = fetchPlayState.infoLoadErrorFlow
        .filterNotNull()
        .stateIn(backgroundScope, SharingStarted.WhileSubscribed(), null)

    @UnsafeEpisodeSessionApi
    protected val subjectCollectionFlow =
        subjectEpisodeInfoBundleFlow.filterNotNull().map { it.subjectCollectionInfo }
            .distinctUntilChanged()

    @UnsafeEpisodeSessionApi
    private val subjectInfoFlow = subjectCollectionFlow.map { it.subjectInfo }.distinctUntilChanged()

    @UnsafeEpisodeSessionApi
    private val episodeCollectionFlow = subjectEpisodeInfoBundleFlow.map { it?.episodeCollectionInfo }
        .distinctUntilChanged()

    protected val episodeCollectionsFlow = episodeCollectionRepository.subjectEpisodeCollectionInfosFlow(subjectId)
        .shareInBackground()

    /**
     * 自动连播会挑的那一集; null = 没有下一集, 或下一集确定还没播出.
     *
     * **单一来源**: [SwitchNextEpisodeExtension] 与电视端片尾的「接下来播放」提示都读它 ——
     * 提示里写的那一集与真正会播的那一集必须是同一集, 两处各写一份判据迟早分家.
     */
    /**
     * [computeAutoPlayNextEpisodeId] 的流形态: 换集即重算并发一个新值 (没有下一集就是 null).
     *
     * 电视端片尾的「接下来播放」提示收它 —— 每次发射同时也是"换集了"这个信号 (提示要借它复位
     * 本集内的"不再提示"标记). 不加 distinctUntilChanged: 相邻两集的下一集当然不同, 而"值没变"
     * 只会发生在数据还没到位的重复计算上, 那时也该让下游重新走一遍.
     */
    @OptIn(UnsafeEpisodeSessionApi::class, ExperimentalCoroutinesApi::class)
    val autoPlayNextEpisodeIdFlow: Flow<Int?> = episodeIdFlow
        .distinctUntilChanged()
        .mapLatest { computeAutoPlayNextEpisodeId(it) }

    @OptIn(UnsafeEpisodeSessionApi::class)
    suspend fun computeAutoPlayNextEpisodeId(currentEpisodeId: Int): Int? {
        val subject = subjectCollectionFlow.first()
        // 只在同类型剧集间接续: 正片接下一集正片, SP01 接 SP02 (见 findNeighborEpisode)
        val nextEpisode = episodeCollectionsFlow.first()
            .findNeighborEpisode(currentEpisodeId, offset = 1) ?: return null

        // 只拦"确定还没播出"的下一集. 不能写成 !isReleased —— 那是"一定已播出"的
        // 否定即"不确定播没播", 而 SP / OVA 常常没有播出日期, 会被一律当成没开播, 于是
        // 下一集是 SP 时既不自动连播、播放器也不显示"下一集"按钮
        return if (subject.episodeTimeline().isUpcoming(nextEpisode.episodeId)) null else nextEpisode.episodeId
    }

    @UnsafeEpisodeSessionApi
    private val episodeInfoFlow = episodeCollectionFlow.map { it?.episodeInfo }.distinctUntilChanged()
    // endregion


    val playerControllerState = PlayerControllerState(ControllerVisibility.Invisible)
    private val mediaSourceInfoProvider: MediaSourceInfoProvider = MediaSourceInfoProvider(
        getSourceInfoFlow = { mediaSourceManager.infoFlowByMediaSourceId(it) },
    )

    val cacheProgressInfoFlow = CacheProgressProvider(
        player, backgroundScope,
        prefetchProgress = fetchPlayState.playerSession.prefetchController.prefetchProgress,
    ).cacheProgressInfoFlow

    /**
     * "视频统计" bottom sheet 显示内容
     */
    @OptIn(UnsafeEpisodeSessionApi::class)
    val videoStatisticsFlow: Flow<VideoStatistics> = VideoStatisticsCollector(
        fetchPlayState.mediaSelectorFlow
            .filterNotNull(), // // TODO: 2025/1/3 check filterNotNull
        fetchPlayState.playerSession.videoLoadingState,
        player,
        mediaSourceInfoProvider,
        mediaSourceLoading = fetchPlayState.episodeSessionFlow.flatMapLatest { it.mediaSourceLoadingFlow },
        backgroundScope,
    ).videoStatisticsFlow

    val videoScaffoldConfig: VideoScaffoldConfig by settingsRepository.videoScaffoldConfig
        .flow.map { it.withinPlaybackSpeedCap() }.produceState(VideoScaffoldConfig.Default.withinPlaybackSpeedCap())

    /** 当前生效的用户倍速范围. */
    val playbackSpeedRange: ClosedFloatingPointRange<Float>
        get() = videoScaffoldConfig.minPlaybackSpeed..videoScaffoldConfig.maxPlaybackSpeed

    /**
     * 总是对本次播放生效; 仅在开启「记住播放倍速」时才另外写回配置.
     * 一起看跟随房主时倍速听房主的 (一起看会把播放器改回房主的倍速): 这一下不生效也不记住,
     * 否则播放器被改回去了, 记住的却是自己调的那一档, 换集或退出房间后就按它播.
     */
    fun setPlaybackSpeed(speed: Float) {
        if (playbackAutomationSuppressed.value) return
        playbackSpeedOverride.value = speed
        launchInBackground {
            if (settingsRepository.videoScaffoldConfig.flow.first().rememberPlaybackSpeed) {
                settingsRepository.videoScaffoldConfig.update {
                    copy(playbackSpeed = speed)
                }
            }
        }
    }

    /**
     * 桌面端: 用户是否通过播放器内按钮开启了窗口置顶. 退出播放页时需要自动取消置顶.
     */
    var desktopAlwaysOnTopSetByPlayer: Boolean = false

    val playerVolumeFlow: Flow<VideoScaffoldConfig.PlayerVolume> =
        settingsRepository.videoScaffoldConfig.flow.map { it.playerVolume }

    val danmakuRegexFilterState = DanmakuRegexFilterState(
        list = danmakuRegexFilterRepository.flow.produceState(emptyList()),
        add = {
            launchInBackground { danmakuRegexFilterRepository.add(it) }
        },
        edit = { regex, filter ->
            launchInBackground {
                danmakuRegexFilterRepository.update(filter.id, filter.copy(regex = regex))
            }
        },
        remove = {
            launchInBackground { danmakuRegexFilterRepository.remove(it) }
        },
        switch = {
            launchInBackground {
                danmakuRegexFilterRepository.update(it.id, it.copy(enabled = !it.enabled))
            }
        },
        onExport = { danmakuRegexFilterRepository.export() },
        onImport = { danmakuRegexFilterRepository.import(it) },
    )


    private val selfInfoFlow = SelfInfoStateProducer(koin = getKoin()).flow

    /**
     * @see EpisodePageState.initialMediaSelectorMode
     */
    private fun initialMediaSelectorModeFlow(
        mediaSourceResultsFlow: Flow<List<MediaSourceResultPresentation>>,
    ): Flow<MediaSelectorMode> = combine(
        settingsRepository.mediaSelectorSettings.flow,
        mediaSourceResultsFlow,
    ) { settings, results ->
        if (settings.preferKind == MediaSourceKind.BitTorrent && results.any { it.kind == MediaSourceKind.BitTorrent }) {
            MediaSelectorMode.BT
        } else {
            MediaSelectorMode.AUTO
        }
    }.distinctUntilChanged()


    @OptIn(UnsafeEpisodeSessionApi::class)
    protected val recommendationsFlow = subjectInfoFlow.map { getSubjectRecommendations(it) }
        .shareTransparentlyIn(backgroundScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    @OptIn(UnsafeEpisodeSessionApi::class)
    val episodeDetailsState: EpisodeDetailsState = run {
        EpisodeDetailsState(
            subjectInfo = subjectInfoFlow.produceState(SubjectInfo.Empty),
            airingLabelState = AiringLabelState(
                subjectCollectionFlow.map { it.airingInfo }.produceState(null),
                subjectCollectionFlow.map {
                    SubjectProgressInfo.compute(it.subjectInfo, it.episodes, getCurrentDate(), it.recurrence)
                }
                    .produceState(null),
            ),
            // 初值 null = 还没拿到: 请求失败时 produceState 停在这里, 界面据此与"拿到了但一条都没有"分开
            recommendations = recommendationsFlow
                .map<List<SubjectRecommendation>, List<SubjectRecommendation>?> { it }
                .produceState(null),
            subjectDetailsStateLoader = SubjectDetailsStateLoader(subjectDetailsStateFactory, backgroundScope),
        )
    }

    /**
     * 分集列表 (TV 播放器的选集条用). `null` 表示还没到.
     *
     * 与详情页那份 [EpisodeListUiState] 用的是同一个算法, 区别只在数据来源: 这里走播放器自己的
     * 数据路径 (播放会话的 info bundle), 那是起播的必经之路 —— 没有它连播哪一集都不知道,
     * 因此它必然比 [EpisodeDetailsState.subjectDetailsStateLoader] 那套完整详情状态先到.
     *
     * 选集条原先直接读详情状态里的分集列表, 于是"能不能选集"被绑在了整套详情状态的组装上;
     * 而那套东西在起播这一刻要跟种子引擎/解码器抢 CPU, 实测首次 Ok 的耗时波动在 88ms ~ 2.7 秒
     * (与条目是否新鲜无关, 纯粹是 Dispatchers.Default 排队), 表现为按下键后选集条迟迟不出来.
     * 详情状态仍然负责 TMDB 剧照/时长/简介那些增量信息 —— 它们没到只是卡片暂时无图, 不该
     * 反过来卡住整条选集条的可用性.
     *
     * 不带详情页那份 minuteTicker: 少数"播放期间正好有新集开播"的情况下 `isBroadcast` 会偏旧,
     * 代价只是那一张卡的未开播标记, 不值得为它每分钟重算一遍整个列表.
     */
    @OptIn(UnsafeEpisodeSessionApi::class)
    val episodeListUiStateFlow: StateFlow<EpisodeListUiState?> = subjectCollectionFlow
        .map { EpisodeListUiState.from(it, Clock.System.now()) }
        .stateIn(backgroundScope, SharingStarted.Eagerly, null)

    /**
     * 剧集列表分页分组
     */
    @OptIn(UnsafeEpisodeSessionApi::class)
    val episodeGroups = episodeCollectionsFlow.map { episodes ->
        episodes.chunked(100).mapIndexed { groupIndex, chunk ->
            val startItemIndex = groupIndex * 100
            val startEp = groupIndex * 100 + 1
            val endEp = startEp + chunk.size - 1
            PaginatedGroup(
                title = "第 $startEp-$endEp 话",
                items = chunk,
                startIndex = startItemIndex,
                groupIndex = groupIndex,
            )
        }
    }.produceState(emptyList())

    /**
     * 剧集列表
     */
    @OptIn(UnsafeEpisodeSessionApi::class)
    val episodeCarouselState: EpisodeCarouselState = run {
        val episodeCacheStatusListState by episodeCollectionsFlow.flatMapLatest { list ->
            if (list.isEmpty()) {
                return@flatMapLatest flowOfEmptyList()
            }
            combine(
                list.map { collection ->
                    downloadManager.downloadStatusForEpisode(subjectId, collection.episodeId).map {
                        collection.episodeId to it
                    }
                },
            ) {
                it.toList()
            }
        }.produceState(emptyList())

        // 只订阅本条目剧集的播放记录, 换算成按剧集 id 索引的进度
        val playProgressByEpisodeId by episodeCollectionsFlow
            .map { list -> list.map { it.episodeId } }
            .distinctUntilChanged()
            .flatMapLatest { episodeIds -> episodePlayHistoryRepository.flowByEpisodeIds(episodeIds) }
            .map { it.playProgressByEpisodeId() }
            .produceState(emptyMap())

        val collectionButtonEnabled = MutableStateFlow(false)
        EpisodeCarouselState(
            episodes = episodeCollectionsFlow.produceState(emptyList()),
            playProgress = { playProgressByEpisodeId[it.episodeId] },
            playingEpisode = episodeIdFlow.combine(episodeCollectionsFlow) { id, collections ->
                collections.firstOrNull { it.episodeId == id }
            }.produceState(null),
            cacheStatus = {
                episodeCacheStatusListState.firstOrNull { status ->
                    status.first == it.episodeInfo.episodeId
                }?.second ?: EpisodeCacheStatus.NotCached
            },
            onSelect = {
                launchInBackground {
                    switchEpisode(it.episodeInfo.episodeId)
                }
            },
            onChangeCollectionType = { episode, it ->
                collectionButtonEnabled.value = false
                launchInBackground {
                    try {
                        episodeCollectionRepository.setEpisodeCollectionType(
                            subjectId,
                            episodeId = episode.episodeInfo.episodeId,
                            collectionType = it,
                        )
                    } finally {
                        collectionButtonEnabled.value = true
                    }
                }
            },
            backgroundScope = backgroundScope,
            groupsState = episodeGroups,
        )
    }

    @OptIn(UnsafeEpisodeSessionApi::class)
    val editableSubjectCollectionTypeState: EditableSubjectCollectionTypeState =
        EditableSubjectCollectionTypeState(
            selfCollectionTypeFlow = subjectCollectionFlow
                .map { it.collectionType },
            hasAnyUnwatched = {
                val collections =
                    episodeCollectionsFlow.firstOrNull() ?: return@EditableSubjectCollectionTypeState true
                collections.any { !it.collectionType.isDoneOrDropped() }
            },
            onSetSelfCollectionType = { setSubjectCollectionTypeOrDeleteUseCase(subjectId, it) },
            onSetAllEpisodesWatched = {
                episodeCollectionRepository.setAllEpisodesWatched(subjectId)
            },
            backgroundScope,
        )

    var isFullscreen: Boolean by mutableStateOf(initialIsFullscreen)
    private val sidebarState = EpisodeSidebarState { isFullscreen }
    var sidebarVisible: Boolean by sidebarState::isVisible
    val commentLazyGirdState: LazyGridState = LazyGridState()

    /**
     * 播放器内切换剧集
     */
    @OptIn(UnsafeEpisodeSessionApi::class)
    val episodeSelectorState: EpisodeSelectorState = EpisodeSelectorState(
        itemsFlow = episodeCollectionsFlow.combine(subjectCollectionFlow) { list, subject ->
            val timeline = subject.episodeTimeline()
            list.map {
                it.toPresentation(timeline)
            }
        },
        onSelect = {
            launchInBackground {
                switchEpisode(it.episodeId)
            }
        },
        currentEpisodeId = episodeIdFlow,
        parentCoroutineContext = backgroundScope.coroutineContext,
    )


    @OptIn(UnsafeEpisodeSessionApi::class)
    protected val episodeDanmakuLoader = EpisodeDanmakuLoader(
        player = player,
        // TODO: 2025/1/6 this is not very good. May see old data. 
        selectedMedia = fetchPlayState.mediaSelectorFlow.transformLatest {
            if (it == null) {
                emit(null)
            } else {
                emitAll(it.selected)
            }
        },
        bundleFlow = fetchPlayState.infoBundleFlow.filterNotNull().distinctUntilChanged(),
        danmakuRepository = danmakuRepository,
        getDanmakuRegexFilterListFlowUseCase = getDanmakuRegexFilterListFlowUseCase,
        backgroundScope,
        sharingStarted = SharingStarted.WhileSubscribed(5_000),
    ).also { it.rememberSourceSwitches(settingsRepository.danmakuSettings, backgroundScope) }

    /**
     * Danmaku event flow to be processed by UI DanmakuHost.
     */
    val uiDanmakuEventFlow = danmakuRepository.selfId.flatMapLatest { selfId ->
        fun createDanmakuPresentation(
            data: DanmakuInfo,
            selfId: String?,
        ) = DanmakuPresentation(data, isSelf = selfId == data.senderId)

        episodeDanmakuLoader.danmakuEventFlow.mapNotNull { event ->
            when (event) {
                is DanmakuEvent.Add -> {
                    val data = event.danmaku
                    if (data.text.isBlank()) {
                        null
                    } else {
                        UIDanmakuEvent.Add(createDanmakuPresentation(data, selfId))
                    }
                }

                is DanmakuEvent.Repopulate -> {
                    UIDanmakuEvent.Repopulate(
                        event.list
                            .filter { it.text.any { c -> !c.isWhitespace() } }
                            .map { createDanmakuPresentation(it, selfId) },
                        withContext(Dispatchers.Main) {
                            player.currentPositionMillis.value
                        },
                    )
                }
            }
        }
    }.shareInBackground(
        started = SharingStarted.WhileSubscribed(5000), // Must be some time, because when switching full-screen (i.e. configuration change), UI may stop collect for some milliseconds.
        replay = 1,
    ) // This is lazy. If user puts app into background, queries will abort.

    val allDanmakuListFlow = combine(
        episodeDanmakuLoader.allDanmakuFlow,
        danmakuRepository.selfId,
    ) { danmakuList, selfId ->
        danmakuList.map {
            DanmakuPresentation(it, isSelf = selfId == it.senderId)
        }
    }.shareInBackground(
        started = SharingStarted.WhileSubscribed(5000),
        replay = 1,
    )

    val danmakuListStateProducer = DanmakuListStateProducer(
        danmakuFlow = allDanmakuListFlow,
        fetchResultsFlow = episodeDanmakuLoader.fetchResults,
    )

    val danmakuListState = danmakuListStateProducer.stateFlow
        .stateIn(
            backgroundScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = DanmakuListState.Loading,
        )


    private val commentStateRestarter = FlowRestarter()
    private val commentLoadFailureChannel = Channel<Throwable>(Channel.BUFFERED)

    @OptIn(UnsafeEpisodeSessionApi::class)
    val episodeCommentsPager = episodeIdFlow
        .restartable(commentStateRestarter)
        .flatMapLatest { episodeId ->
            episodeCommentRepository.subjectEpisodeCommentsPager(episodeId.toLong())
        }.cachedIn(backgroundScope)

    @OptIn(UnsafeEpisodeSessionApi::class)
    val episodeCommentState: CommentState = CommentState(
        list = episodeCommentsPager.map { page -> page.map { it.parseToUIComment() } }.cachedIn(backgroundScope),
        countState = stateOf(null),
        onSubmitCommentReaction = { comment, value, selected ->
            // 直连之后表情回应走 bangumi 自己的接口, 全部评论都能回应
            episodeCommentRepository.submitReaction(
                // 用评论所属集而非当前播放集: 自动连播/页内切集后两者可能不一致
                episodeId = comment.episodeId ?: episodeIdFlow.first().toLong(),
                commentId = comment.sourceCommentId,
                value = value,
                selected = selected,
            )
        },
        backgroundScope = backgroundScope,
        commentLoadFailures = commentLoadFailureChannel.receiveAsFlow(),
        onSubmitCommentVote = { _, _ ->
            // 点赞/点踩是 Ani 自己的概念; 直连 bangumi 之后评论只有表情回应 (见 submitReaction)
        },
    )

    /** 换本集评论的排序 (TV 播放器评论胶囊的长按菜单), 记进播放器配置, 之后每集都照它排. */
    fun setEpisodeCommentSort(sort: EpisodeCommentSort) {
        launchInBackground {
            settingsRepository.videoScaffoldConfig.update { copy(episodeCommentSort = sort) }
        }
    }

    /**
     * 举报评论走的是 Ani 服务器 (它自己的审核后台), 直连 bangumi 之后没有这个东西 ——
     * bangumi 的举报只在网页上做. 评论菜单里的"举报"因此整个不给 (那两个组件都认 null).
     */
    val commentReportState: CommentReportState? = null

    @OptIn(UnsafeEpisodeSessionApi::class)
    val commentEditorState: CommentEditorState = CommentEditorState(
        showExpandEditCommentButton = true,
        initialEditExpanded = false,
        panelTitle = subjectInfoFlow
            .combine(episodeInfoFlow) { sub, epi -> "${sub.displayName} ${epi?.renderEpisodeEp()}" }
            .produceState(null),
        stickers = flowOf(BangumiCommentSticker.map { EditCommentSticker(it.first, it.second) })
            .produceState(emptyList()),
        richTextRenderer = { text ->
            withContext(Dispatchers.Default) {
                with(CommentMapperContext) { parseBBCode(text) }
            }
        },
        onSend = { context, content -> postCommentUseCase(context, content) },
        backgroundScope = backgroundScope,
    )


    /**
     * 章节 (进度条上的分段 + 跳过 OP/ED 的依据).
     *
     * 直连之前这里还合并了一份 Ani 服务器的众包 OP/ED 时间点 (用户手动跳过时上报, 服务端汇总
     * 后下发). 那份数据在 Ani 服务器上, 没了; 现在**只认片源自己带的章节** —— MKV 分章的片源
     * 照旧能跳, 没分章的片源就只能手动.
     */
    private val combinedChaptersFlow: Flow<List<Chapter>> = player.chapters ?: flowOf(emptyList())

    // Chapters to be displayed on progress slider
    val progressChaptersFlow: Flow<List<Chapter>> = combinedChaptersFlow

    val playerSkipOpEdState: PlayerSkipOpEdState = PlayerSkipOpEdState(
        chapters = combinedChaptersFlow.produceState(emptyList()),
        onSkip = {
            launchInBackground(Dispatchers.Main) {
                player.seekTo(it)
            }
        },
        videoLength = player.mediaProperties.mapNotNull { it?.durationMillis?.milliseconds }
            .produceState(0.milliseconds),
        mode = settingsRepository.videoScaffoldConfig.flow
            .map { it.effectiveSkipOpEdMode }
            .distinctUntilChanged()
            .produceState(SkipOpEdMode.AUTO),
    )

    private val matchingDanmakuProviderId = MutableStateFlow<DanmakuProviderId?>(null)

    val pageState = fetchPlayState.episodeSessionFlow.transformLatest { episodeSession ->
        logger.info { "Switching to new episodeSession ${episodeSession.episodeId}" }
        coroutineScope {
            emitAll(createPageStateFlow(episodeSession))
            awaitCancellation()
        }
    }.stateIn(backgroundScope, started = SharingStarted.WhileSubscribed(5_000), null)

    private val danmakuConfigState = mutableStateOf(DanmakuConfig.Default)
    val danmakuHostState = DanmakuHostState(danmakuConfigState, DanmakuTrackProperties.Default)

    private fun CoroutineScope.createPageStateFlow(episodeSession: EpisodeSession): Flow<EpisodePageState> {
        val defaultFetchRequests = DefaultFetchRequestCache()
        // 保证数据源会一直查询, 否则会显示许多 CANCELLED 日志
        episodeSession.fetchSelectFlow.flatMapLatest {
            it?.mediaFetchSession?.cumulativeResults ?: flowOfEmptyList()
        }.launchIn(this)

        val filteredSourceResults = MediaSourceResultsFilterer(
            results = episodeSession.fetchSelectFlow.map {
                it?.mediaFetchSession?.mediaSourceResults ?: emptyList()
            },
            settings = settingsRepository.mediaSelectorSettings.flow,
            flowScope = this,
        ).filteredSourceResults
            .shareIn(this, started = SharingStarted.Lazily, replay = 1)

        val mediaSourceResultsFlow = MediaSourceResultListPresenter(
            filteredSourceResults,
            getPreferredWebMediaSource(subjectId),
            includedMediaFlow = episodeSession.fetchSelectFlow.flatMapLatest {
                it?.mediaSelector?.filteredCandidatesMedia ?: flowOfEmptyList()
            },
        ).presentationFlow
            .shareIn(this, SharingStarted.Lazily, replay = 1)

        val matchingDanmakuPresenter = matchingDanmakuProviderId.map { providerId ->
            episodeDanmakuLoader
                .getInteractiveDanmakuFetcherOrNull(providerId)
                ?.startInteractiveMatch()
                ?.let { MatchingDanmakuPresenter(it, this) }
        }.shareIn(this, started = SharingStarted.Lazily, replay = 1)

        val mediaSelectorSummaryStateProducer = MediaSelectorSummaryStateProducer(
            episodeSession.fetchSelectFlow.mapNotNull { it?.mediaSelector }
                .flatMapLatest { it.selectedMaybeExcludedMedia }
                .onStart { emit(null) }
                .orStillPlayingIn(this, fetchPlayState.playerSession.loadedMedia),
            filteredSourceResults,
            getMediaSelectorSettings(),
            getMediaSourceInstances.getAsMediaSourceInfoWithId(),
        ).flow.stateIn(
            this,
            started = SharingStarted.Lazily,
            initialValue = MediaSelectorSummary.AutoSelecting(listOf(), estimate = 10.seconds),
        )

        val selectedMediaFlow =
            episodeSession.fetchSelectFlow.flatMapLatest { it?.mediaSelector?.selected ?: flowOfNull() }
        return me.him188.ani.utils.coroutines.flows.combine(
            selfInfoFlow,
            episodeSession.infoBundleFlow.distinctUntilChanged().onStart { emit(null) },
            episodeSession.infoLoadErrorStateFlow,
            episodeSession.fetchSelectFlow,
            combine(
                episodeDanmakuLoader.danmakuLoadingStateFlow,
                episodeDanmakuLoader.fetchResults,
                settingsRepository.danmakuEnabled.flow,
                ::DanmakuStatistics,
            ).distinctUntilChanged(),
            settingsRepository.danmakuEnabled.flow,
            settingsRepository.danmakuConfig.flow,
            episodeSession.fetchSelectFlow.map { fetchSelect ->
                if (fetchSelect != null) {
                    MediaSelectorState(
                        fetchSelect.mediaSelector,
                        filteredSourceResults,
                        mediaSourceInfoProvider,
                        getPreferredWebMediaSource(subjectId),
                        backgroundScope,
                        webSessionManager,
                        btFilterState,
                        onUserSelect = { forgetBrowseMemory() },
                    )
                } else {
                    // TODO: 2025/1/22 We should not use createTestMediaSelectorState
                    @OptIn(TestOnly::class)
                    createTestMediaSelectorState(backgroundScope, btFilterState)
                }
            },
            mediaSourceResultsFlow.map { MediaSourceResultListPresentation(it) },
            mediaSelectorSummaryStateProducer,
            initialMediaSelectorModeFlow(mediaSourceResultsFlow),
            matchingDanmakuPresenter,
            matchingDanmakuPresenter.flatMapLatest { it?.uiState ?: flowOfNull() },
            combine(selectedMediaFlow, player.mediaData) { selectedMedia, mediaData ->
                MediaShareData.from(selectedMedia, mediaData)
            },
        ) { authState, subjectEpisodeBundle, subjectLoadError, fetchSelect, danmakuStatistics, danmakuEnabled, danmakuConfig, mediaSelectorState, mediaSourceResultsPresentation, mediaSelectorSummary, initialMediaSelectorMode, matchingDanmakuPresenter, matchingDanmaku, shareData ->

            val (subject, episode) = if (subjectEpisodeBundle == null) {
                SubjectPresentation.Placeholder to EpisodePresentation.Placeholder
            } else { // modern JVM will optimize out the Pair creation
                Pair(
                    subjectEpisodeBundle.subjectInfo.toPresentation(),
                    subjectEpisodeBundle.episodeCollectionInfo.toPresentation(subjectEpisodeBundle.subjectCollectionInfo.episodeTimeline()),
                )
            }

            if (subjectLoadError != null) { // TODO: 2025/1/6 display load error in UI 
                logger.warn { "InfoBundle load error: $subjectLoadError" }
            }

            fun getLoadError(): EpisodePageLoadError? {
                // 注意, 这是有显示优先级的. 优先显示重大错误.
                subjectLoadError?.let {
                    return EpisodePageLoadError.SubjectError(subjectLoadError)
                }
                return null
            }

            EpisodePageState(
                selfInfo = authState,
                mediaSelectorState = mediaSelectorState,
                mediaSourceResultListPresentation = mediaSourceResultsPresentation,
                danmakuStatistics = danmakuStatistics,
                subjectPresentation = subject,
                episodePresentation = episode,
                danmakuEnabled = danmakuEnabled,
                danmakuConfig = danmakuConfig,
                isLoading = subjectEpisodeBundle == null,
                loadError = getLoadError(),
                playingEpisodeSummary = if (subjectEpisodeBundle == null) {
                    null
                } else {
                    PlayingEpisodeSummary(
                        episodeSort = subjectEpisodeBundle.episodeInfo.sort,
                        episodeName = subjectEpisodeBundle.episodeInfo.displayName,
                        subjectName = subjectEpisodeBundle.subjectInfo.displayName,
                        episodeOriginalName = subjectEpisodeBundle.episodeInfo.nameOrNameCn,
                        subjectOriginalName = subjectEpisodeBundle.subjectInfo.nameOrNameCn,
                        subjectTags = listOf(), // todo: tags, see figma
                        subjectCoverUrl = subjectEpisodeBundle.subjectInfo.imageLarge,
                        rating = subjectEpisodeBundle.subjectInfo.ratingInfo,
                        selfRatingInfo = subjectEpisodeBundle.subjectCollectionInfo.selfRatingInfo,
                    )
                },
                mediaSelectorSummary = mediaSelectorSummary,
                initialMediaSelectorMode = initialMediaSelectorMode,
                watchingEpisode = subjectEpisodeBundle?.episodeInfo?.toWatchingEpisode(),
                matchingDanmakuPresenter = matchingDanmakuPresenter,
                matchingDanmakuUiState = matchingDanmaku?.copy(
                    initialQuery = subjectEpisodeBundle?.subjectInfo?.nameCnOrName ?: "",
                ),
                // 查询会话按条目共用, 其请求里的当前剧集是首次打开的那一集; 编辑器展示并提交本集
                fetchRequest = fetchSelect?.mediaFetchSession?.latestRequest?.first()?.let { request ->
                    subjectEpisodeBundle?.episodeInfo?.let { request.withCurrentEpisode(it) } ?: request
                },
                defaultFetchRequest = subjectEpisodeBundle?.let { defaultFetchRequests.of(it) },
                shareData = shareData,
            )
        }
    }

    suspend fun switchEpisode(episodeId: Int) {
        // 页内切集不经过 AniNavigator, 需在此单独过导航守卫 (如一起看跟随中只能去 host 所在集);
        // 引导性的切集走 extension 的 context.switchEpisode, 不经过这里, 不受影响.
        if (!EpisodeNavigationGuardRegistry.checkOrNotifyDenied(subjectId, episodeId)) return
        // 在后台 dispatchers 中操作
        backgroundScope.launch {
            fetchPlayState.switchEpisode(episodeId)
        }.join()
    }

    @OptIn(UnsafeEpisodeSessionApi::class)
    suspend fun postDanmaku(danmaku: DanmakuContent): DanmakuInfo {
        return withContext(Dispatchers.Default) {
            danmakuRepository.post(
                fetchPlayState.getCurrentEpisodeId(),
                danmaku,
                // 昵称走 bangumi 的; dandanplay 那条路的昵称由应用自己指定 (见 DanmakuRepository.post)
                userName = selfInfoFlow.first().selfInfo?.nickname?.takeIf { it.isNotBlank() } ?: "Izuko TV 用户",
            )
        }
    }

    /**
     * 发送弹幕时使用的样式 (颜色, 位置), 持久化在 [SettingsRepository.danmakuSettings].
     */
    val danmakuSendStyleFlow: Flow<DanmakuSendStyle> =
        settingsRepository.danmakuSettings.flow.map { it.toDanmakuSendStyle() }

    fun setDanmakuSendStyle(style: DanmakuSendStyle) {
        launchInBackground {
            settingsRepository.danmakuSettings.update {
                copy(sendColor = style.color, sendLocation = style.location)
            }
        }
    }

    fun setDanmakuEnabled(enabled: Boolean) {
        launchInBackground {
            setDanmakuEnabledUseCase(enabled)
        }
    }

    fun savePlayerVolume(volume: Float, mute: Boolean) {
        launchInBackground {
            tasker.invoke {
                delay(200)
                settingsRepository.videoScaffoldConfig
                    .update { copy(playerVolume = VideoScaffoldConfig.PlayerVolume(volume, mute)) }
            }
        }
    }

    /**
     * 选源面板里的「刷新」: 重新查询数据源, 禁用的只在开着「完整搜索」(或设置为「始终」) 时一并查.
     * 不改「完整搜索」, 开播后的暂停照常 (见 PauseMediaFetchWhilePlayingExtension).
     */
    fun refreshFetch() {
        val includeDisabled = searchesToCompletion()
        launchInBackground {
            // 手动重新查询: 清除本条目的 web 源搜索缓存, 让数据源真正重新搜索
            selectorEpisodeCacheRepository.clearByRequestedSubject(subjectId)
            // Although it's flow, it should be ready.
            currentMediaFetchSession()
                ?.restartSources(includeDisabled)
        }
    }

    /**
     * 「跳过 OP/ED」按钮.
     *
     * 原先跳完还会把时间点上报给 Ani 服务器做众包统计 (见 combinedChaptersFlow 的说明),
     * 直连之后没有那个服务器, 只剩下跳这一件事.
     */
    fun onClickSkipOpEd(currentPositionMillis: Long) {
        player.skip(videoScaffoldConfig.opEdSkipDuration.inWholeMilliseconds)
    }

    /**
     * 选源面板打开: 开播后被暂停的数据源放开重新查, 面板里才看得到它们的结果; 开着期间不再暂停.
     * 设置里是「只手动」时不放开 (面板里写着已暂停, 按「完整搜索」才继续). 不清搜索缓存.
     */
    fun onMediaSelectorShown() {
        mediaSelectorShown.value = true
        if (fullSearchSetting.value == FullSearchMode.Manual) return
        withMediaFetchSession {
            selectorOpenedFetchSession = it
            it.resumePausedSources()
        }
    }

    /**
     * 选源面板关闭: 正在播放、又没开「完整搜索」时暂停搜索; 面板放开过的还在查的让它查完, 只停还没开始查的 (见 [pauseSearchingWhilePlaying]).
     * 没在播放时照常查, 等播起来再暂停 (见 [PauseMediaFetchWhilePlayingExtension]).
     */
    fun onMediaSelectorHidden() {
        mediaSelectorShown.value = false
        if (searchesToCompletion() || !player.state.value.isPlaying) return
        withMediaFetchSession { session ->
            session.pauseSearchingWhilePlaying(
                session === selectorOpenedFetchSession,
                keep = { it.kind == MediaSourceKind.LocalCache || userResumedSources.contains(session, it) },
            )
        }
    }

    /**
     * 播放时检测到搜索导致画面卡顿 (电视的播放哨兵判的): 设置里「完整搜索」没选过、眼下是「打开选源面板时」的, 改成「只手动」,
     * 并当场暂停还在查的数据源 (本地缓存除外). 用户自己选过档、或这一页开了「完整搜索」的不动. 返回 true = 改了, 调用方提示用户.
     */
    suspend fun onSearchCausedStutter(): Boolean {
        if (_fullMediaSearch.value) return false
        val settings = settingsRepository.mediaSelectorSettings
        val current = settings.flow.first()
        if (current.fullSearchMode != null || current.effectiveFullSearchMode(lowRamDevice) != FullSearchMode.OnPanel) return false
        settings.update { copy(fullSearchMode = FullSearchMode.Manual) }
        withMediaFetchSession { session ->
            session.pauseSearchingWhilePlaying(
                selectorOpened = false,
                keep = { it.kind == MediaSourceKind.LocalCache || userResumedSources.contains(session, it) },
            )
        }
        return true
    }

    /**
     * 「完整搜索」开关 (选源面板 / 手机控制中心). 打开时放开被暂停的数据源, 本播放页之后一直查完;
     * 关上后回到默认: 播放时、选源面板关着就暂停.
     */
    fun setFullMediaSearch(enabled: Boolean) {
        _fullMediaSearch.value = enabled
        if (enabled) withMediaFetchSession { it.resumePausedSources() }
    }

    /** 当前这一集的查询会话, 还没建好就等它建好. */
    @OptIn(UnsafeEpisodeSessionApi::class)
    private suspend fun currentMediaFetchSession(): MediaFetchSession? = fetchPlayState.mediaFetchSessionFlow.filterNotNull().firstOrNull()

    /** 现在这一集的选源器, 还没建好就等它建好; 等的途中换了集为 `null` (不能把资源选进别的集). */
    private suspend fun mediaSelectorOfCurrentEpisode(): MediaSelector? {
        val session = fetchPlayState.episodeSessionFlow.value
        return fetchPlayState.episodeSessionFlow
            .mapLatest { current ->
                if (current !== session) return@mapLatest null
                current.fetchSelectFlow.filterNotNull().first().mediaSelector
            }
            .first()
    }

    private fun withMediaFetchSession(block: (MediaFetchSession) -> Unit) {
        launchInBackground {
            currentMediaFetchSession()
                ?.let(block)
        }
    }

    fun restartSource(instanceId: String) {
        launchInBackground {
            val session = currentMediaFetchSession() ?: return@launchInBackground
            val result = session.mediaSourceResults.find { it.instanceId == instanceId } ?: return@launchInBackground
            // 用户点的 (继续查 / 重试): 之后暂停搜索时也让它查完
            userResumedSources.add(session, instanceId)
            // 手动刷新单个源: 只清除该源的搜索缓存, 让它真正重新搜索, 不影响其他源的缓存
            selectorEpisodeCacheRepository.clearByRequestedSubjectAndSource(subjectId, result.mediaSourceId)
            result.restart()
        }
    }

    /**
     * 手机控制台的「重新搜索（含新数据源）」: 用最新的数据源列表换一个查询会话, 新启用的源加入; 禁用的只在开着
     * 「完整搜索」时一并查 (同「刷新」, 见 [refreshFetch]). 不改「完整搜索」; 换会话时已经在播, 不算开播, 不会被暂停.
     */
    @OptIn(UnsafeEpisodeSessionApi::class)
    fun rebuildFetchSession() {
        val includeDisabled = searchesToCompletion()
        launchInBackground {
            val old = currentMediaFetchSession()
            koin.get<MediaFetchSessionRefresh>().request()
            if (!includeDisabled) return@launchInBackground
            withTimeoutOrNull(30.seconds) {
                fetchPlayState.mediaFetchSessionFlow.filterNotNull().first { it !== old }
            }?.startDisabledSources()
        }
    }

    /**
     * 把正在播的资源原地重新解析、装进播放器 (例如给它挂上了新的外挂字幕), 装好后回到现在的位置.
     * 资源还在加载时返回 `false`.
     */
    suspend fun reloadCurrentMedia(): Boolean = fetchPlayState.reloadCurrentMedia(player.currentPositionMillis.value)

    /**
     * 在当前剧集播放用户拖入的本地视频文件 [file], 不经过数据源选择.
     *
     * 只对当前剧集的本次播放有效: 不更新数据源偏好, 之后仍可在数据源选择器中换回其他资源;
     * 切换剧集或重新进入播放页后照常自动选择数据源. 若剧集信息加载完成前切换了剧集, 则放弃播放.
     */
    fun playDroppedFile(file: SystemPath) {
        logger.info { "Playing dropped file: $file" }
        playTemporarily(DroppedFileMedia.create(file))
    }

    /**
     * 在当前剧集播放不在搜索结果里的 [media] (例如手机上从网盘分享里手动挑的文件), 规则同 [playDroppedFile]:
     * 不更新数据源偏好, 只对这一次有效.
     */
    fun playTemporarily(media: Media) {
        launchInBackground {
            val mediaSelector = mediaSelectorOfCurrentEpisode() ?: return@launchInBackground
            mediaSelector.selectTemporarily(media)
        }
    }

    /**
     * [ManualBrowseState] 的 onPlay: 取当前 session 的 selector;
     * memory != null → `select(media)` 后写记忆; 否则 `selectTemporarily(media)`.
     * 记忆写入失败只记日志: select 已经发生, 页面按成功关闭.
     */
    suspend fun playBrowsedMedia(media: Media, memory: ManualBrowseMemory?) { // 手机遥控电视的手动查找也走它 (RemotePhoneManualBrowse)
        val mediaSelector = mediaSelectorOfCurrentEpisode() ?: return
        if (memory != null) {
            mediaSelector.select(media)
            try {
                manualBrowseMemoryRepository.set(subjectId, memory)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn(e) { "Failed to save manual browse memory for subject $subjectId" }
            }
        } else {
            mediaSelector.selectTemporarily(media)
        }
    }

    /**
     * 删除本条目的浏览记忆, 下一集回到自动匹配. 失败只记日志.
     */
    private suspend fun forgetBrowseMemory() {
        try {
            manualBrowseMemoryRepository.remove(subjectId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Failed to remove manual browse memory for subject $subjectId" }
        }
    }

    fun onUIReady() {
        fetchPlayState.onUIReady()
    }

    @UiThread
    suspend fun collectDanmakuConfig() {
        pageState
            .filterNotNull()
            .collect { state ->
                danmakuConfigState.value = state.danmakuConfig
            }
    }

    init {
        // 正在播的这一集与缓冲余量: 缓存下载据此给播放让路 (见 PlaybackActivity). 播放页销毁时撤掉
        launchInBackground {
            try {
                @OptIn(UnsafeEpisodeSessionApi::class)
                combine(episodeIdFlow, player.playbackState, player.bufferedAheadMillisFlow()) { episodeId, state, ahead ->
                    when (state) {
                        PlaybackState.PLAYING, PlaybackState.PAUSED_BUFFERING ->
                            ActivePlayback(subjectId, episodeId, ahead, stalled = state == PlaybackState.PAUSED_BUFFERING)

                        // 还开着这一集但没在走: 这一集的缓存继续排着, 别的缓存不用让路
                        PlaybackState.CREATED, PlaybackState.READY, PlaybackState.PAUSED ->
                            ActivePlayback(subjectId, episodeId, bufferedAheadMillis = null, stalled = false)

                        PlaybackState.FINISHED, PlaybackState.ERROR, PlaybackState.DESTROYED -> null
                    }
                }.distinctUntilChanged().collect { playbackActivity.update(this@EpisodeViewModel, it) }
            } finally {
                playbackActivity.update(this@EpisodeViewModel, null)
            }
        }

        // **新建的缓存要能出现在选源菜单里.**
        //
        // 资源列表是进这一集时做的**一次性快照** (MediaSourceMediaFetcher 的 runningFold), 之后
        // 新建的缓存不会被带进来 —— 真机症状: 在缓存页给当前集开了下载, 下完回到播放器, 数据源里
        // 找不到它, 要退出重进才有 (2026-08-29 日志确认: 缓存 18:00:41 才建好, 而 fetch 在进集时).
        //
        // 只重启**本地缓存那一个源**: 它的 results 会重开 runningFold 发一遍全量, 新缓存的 mediaId
        // 是新的, 会话级的 distinctBy 把它加进去而不动其他源; 别的源不受影响, 也就不会触发一轮
        // 真正的网络搜索. 逐条筛选有记忆表, 这次重算只算新增的那一条.
        launchInBackground {
            @OptIn(UnsafeEpisodeSessionApi::class)
            fetchPlayState.episodeSessionFlow
                .flatMapLatest { episodeSession ->
                    episodeSession.fetchSelectFlow
                        .mapNotNull { it?.mediaFetchSession }
                        .distinctUntilChanged()
                        .map { episodeSession.episodeId to it }
                }
                .flatMapLatest { (episodeId, session) ->
                    // 基线要在**会话就绪之后**才取: 会话可能是从后台恢复来的 (retained session),
                    // 它的快照早于本 ViewModel 创建, 那期间新建的缓存会落进"首值"里被 drop 掉.
                    // 基线取晚了只会多重启一次 (本地源, 不发网络请求), 取早了就会漏.
                    //
                    // 比的是**列表本身**而不是 cacheId 集合: 新建缓存先以占位对象入列, 那一刻
                    // getCachedMedia() 还会抛而被跳过; 等真身 attach 换上来时 cacheId 没变,
                    // 按 id 比会把这第二次 (也是唯一有效的那次) 通知吞掉, 那一条就要退出重进才出现.
                    // MediaCache 没有 equals, 列表按对象身份比较, 占位换真身即视为变化.
                    // 只看**当前这一集**的缓存: 本地源的匹配在两边都有 episodeId 时是按 id 精确
                    // 比的 (MediaFetchRequest.matches), 别集的缓存本来就进不了这一集的结果, 为它
                    // 重启一次纯属空转 —— 批量缓存一整季时那是每建一条都空转一轮.
                    // 空 episodeId 的缓存留着: 那种走的是模糊匹配 (按集名/集号), 可能命中本集.
                    val episodeIdString = episodeId.toString()
                    // 上游把 MediaCacheManager 改名 MediaDownloadManager 并换了接口:
                    // listCacheForSubject -> downloadsForSubject, 元素从 MediaCache 变成 MediaDownload.
                    downloadManager.downloadsForSubject(subjectId)
                        .map { downloads ->
                            downloads.map { it.cache }.filter {
                                it.metadata.episodeId == episodeIdString || it.metadata.episodeId.isEmpty()
                            }
                        }
                        .distinctUntilChanged()
                        // 首值当基线: 那一刻的现状就是本地源 fetch 时看到的东西
                        // (MediaCacheStorageSource.fetch 里读的是 storage.listFlow.first()).
                        //
                        // **严格说这两个时刻不是同一个**: 本地源的快照取在它真正跑 fetch 的那一刻,
                        // 本基线取在这个收集器订阅的那一刻 —— 都由"会话可用"触发, 但顺序不保证.
                        // 缓存恰好建在这几毫秒里的话, 首值已经含它而快照没有, 它就会被 drop 掉,
                        // 那一条仍要退出重进才出现. 不去消除这个窗口, 两个理由:
                        // - 够不着: 缓存只有两个创建者 —— 用户在缓存页手动开 (点不进几毫秒),
                        //   CacheOnBtPlayExtension (在选源完成、起播之后才建, 是秒级之后);
                        // - "新会话无条件重启一次本地源"这个省事修法代价更大: restart() 会把该源
                        //   置回加载中重新 fetch, 而会话刚建立那一刻正是自动选源在跑, 本地源短暂
                        //   空掉会让它错过已下好的缓存去选在线源 —— 拿一个必经路径上的竞态换一个
                        //   够不着的窗口.
                        // 真要根治得拿本地源自己的 results 做差集; 注意没下完的缓存被 fetch 跳过
                        // (getCachedMedia 会抛), 根本不在 results 里, 差集会长期非空, 判据要另设.
                        .drop(1)
                        .map { session }
                }
                .collectLatest { session ->
                    session.mediaSourceResults
                        .filter { it.mediaSourceId == MediaDownloadManager.LOCAL_FS_MEDIA_SOURCE_ID }
                        .forEach { result ->
                            // restart() 在 Working 时直接返回, **且不排队** (MediaFetcher 里那个
                            // when 对 Working 是 break). 而这里天然会连着来两次: 占位缓存入列
                            // 触发第一次, 真身 attach 换上来触发第二次 —— 只有第二次那份是能
                            // getCachedMedia() 的. 第二次落在第一次的查询窗口里就被静默丢掉,
                            // 那条缓存仍要退出重进才出现, 正是本段要修的症状本身.
                            // 等它跑完再重启; collectLatest 保证期间又有新变化时这次等待作废.
                            result.state.first { it !is MediaSourceFetchState.Working }
                            result.restart()
                        }
                }
        }

        launchInBackground {
            val defaultMode = settingsRepository.videoScaffoldConfig.flow
                .first()
                .videoEnhancementDefaultMode
            videoEnhancement?.setMode(
                when (defaultMode) {
                    VideoEnhancementDefaultMode.OFF -> VideoEnhancementMode.OFF
                    VideoEnhancementDefaultMode.PERFORMANCE -> VideoEnhancementMode.PERFORMANCE
                    VideoEnhancementDefaultMode.QUALITY -> VideoEnhancementMode.QUALITY
                },
            )
        }

        // 跳过 OP 和 ED
        launchInBackground {
            settingsRepository.videoScaffoldConfig.flow
                .map { it.effectiveSkipOpEdMode }
                .distinctUntilChanged()
                .debounce(1000)
                .collectLatest { mode ->
                    val prefetchController = fetchPlayState.playerSession.prefetchController
                    if (mode == SkipOpEdMode.OFF) {
                        prefetchController.setPrefetchRequest(null)
                        return@collectLatest
                    }

                    // 根据当前倍速调整采样间隔, 使其在媒体时间线上对应一秒.
                    val positionSamples = player.features[PlaybackSpeed]?.let { playbackSpeed ->
                        playbackSpeed.valueFlow
                            .onStart { emit(playbackSpeed.value) }
                            .distinctUntilChanged()
                            .flatMapLatest { speed ->
                                player.currentPositionMillis.sampleWithInitial(
                                    opEdAutoSkipSampleIntervalMillis(speed),
                                )
                            }
                    } ?: player.currentPositionMillis.sampleWithInitial(
                        OP_ED_AUTO_SKIP_BASE_SAMPLE_INTERVAL_MILLIS,
                    )
                    @OptIn(UnsafeEpisodeSessionApi::class)
                    combine(
                        positionSamples,
                        episodeIdFlow,
                        episodeCollectionsFlow,
                    ) { pos, id, collections ->
                        // 不止一集并且当前是第一集时不跳过.
                        // 只挡会自己动的那两档: 手动档不会自己动, 头一集把"跳过"按钮亮出来没有坏处.
                        // 「自动+保留按钮」档在头一集是整档让路 (连按钮也不给), 与纯自动档一致 ——
                        // 头一集的 OP 多半是第一次看, 本来就不该由我们插手.
                        val firstEpisodeBlocked = mode != SkipOpEdMode.MANUAL &&
                                collections.size > 1 && collections.getOrNull(0)?.episodeId == id
                        val skipAllowed = !firstEpisodeBlocked &&
                                isAutoSkipOpEdAllowed && !playbackAutomationSuppressed.value
                        if (skipAllowed) {
                            playerSkipOpEdState.update(pos)
                            // 即将自动跳过时, 提前缓存跳转目标处的数据, 跳过后可立即续播
                            prefetchController.setPrefetchRequest(playerSkipOpEdState.prefetchRequest)
                        } else {
                            prefetchController.setPrefetchRequest(null)
                        }
                    }.collect()
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        videoEnhancement?.close()
        webSessionManager.cancelAutoSolves()
        backgroundScope.launch(NonCancellable + CoroutineName("EpisodeViewModel#onCleared")) {
            fetchPlayState.onClose()
        }
    }

    override fun getKoin(): Koin = koin

    fun setDanmakuSourceEnabled(serviceId: DanmakuServiceId, enabled: Boolean) {
        episodeDanmakuLoader.setEnabled(serviceId, enabled)
    }

    fun setDanmakuSourceShiftMillis(serviceId: DanmakuServiceId, shiftMillis: Long) {
        episodeDanmakuLoader.setShiftMillis(serviceId, shiftMillis)
    }

    fun startMatchingDanmakuForService(serviceId: DanmakuServiceId) {
        val providerId = pageState.value?.danmakuStatistics?.fetchResults
            ?.firstOrNull { it.serviceId == serviceId }?.providerId ?: return
        startMatchingDanmaku(providerId)
    }

    fun startMatchingDanmaku(id: DanmakuProviderId) {
        matchingDanmakuProviderId.value = id
    }

    fun cancelMatchingDanmaku() {
        matchingDanmakuProviderId.value = null
    }

    @OptIn(UnsafeEpisodeSessionApi::class)
    fun onMatchingDanmakuComplete(provider: DanmakuProviderId, result: List<DanmakuFetchResult>) {
        episodeDanmakuLoader.overrideResults(provider, result)
        // 之后在这一集发的弹幕也发到手动选的库, 见 DanmakuRepository.rememberManualMatch
        backgroundScope.launch {
            danmakuRepository.rememberManualMatch(fetchPlayState.getCurrentEpisodeId(), result)
        }
        cancelMatchingDanmaku()
    }

    fun updateFetchRequest(request: MediaFetchRequest) {
        val includeDisabled = searchesToCompletion()
        launchInBackground {
            // 条目级的搜索名按条目记住, 下一集与下次进页都用它; 与 Bangumi 名字一致时清掉记录.
            // 分集字段每集不同, 只作用于本次会话
            pageState.value?.defaultFetchRequest?.let { default ->
                episodePreferencesRepository.setSearchKeywords(
                    subjectId,
                    SubjectSearchKeywords(request.subjectNames)
                        .takeIf { request.subjectNames != default.subjectNames },
                )
            }
            // 编辑查询条件后会重启各源的搜索, 同样清除本条目的 web 源搜索缓存
            selectorEpisodeCacheRepository.clearByRequestedSubject(subjectId)
            val session = fetchPlayState.episodeSessionFlow
                .firstOrNull()
                ?.fetchSelectFlow
                ?.firstOrNull()
                ?.mediaFetchSession
                ?: return@launchInBackground
            session.setFetchRequest(request)
            // 禁用的数据源只在开着「完整搜索」时一并查 (同「刷新」, 见 restartSources)
            if (includeDisabled) session.startDisabledSources()
        }
    }

    @OptIn(UnsafeEpisodeSessionApi::class)
    fun retryLoad(error: EpisodePageLoadError) {
        launchInBackground {
            when (error) {
                is EpisodePageLoadError.SeriesError -> {
                    fetchPlayState.restartLoad()
                }

                is EpisodePageLoadError.SubjectError -> {
                    fetchPlayState.restartLoad()
                }
            }
        }
    }

    private suspend fun MediampPlayer.applyCustomOptions() {
        val config = try {
            settingsRepository.playerKernelConfig.flow.map { it.mpvOptions }.first()
        } catch (e: Exception) {
            if (e !is CancellationException) logger.warn(e) { "Failed to get custom mpv options." }
            return
        }

        applyMpvOptions(parseMpvOptions(config))
    }
}

/**
 * 把请求里的当前剧集换成 [episode], 其余字段 (条目名等) 不变. 查询会话按条目共用时, 请求里的当前剧集是创建会话的那一集.
 * 请求的当前剧集已是 [episode] 时原样返回, 用户在编辑器里改过的集数保留.
 */
private fun MediaFetchRequest.withCurrentEpisode(episode: EpisodeInfo): MediaFetchRequest {
    if (episodeId == episode.episodeId.toString()) return this
    return copy(
        episodeId = episode.episodeId.toString(),
        episodeSort = episode.sort,
        episodeName = episode.displayName,
        episodeEp = episode.ep,
    )
}
