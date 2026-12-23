/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.episode

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.models.preference.HlsAdFilteringMode
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.ScopedHttpClientUserAgent
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.media.hls.HlsPlaybackOptions
import me.him188.ani.app.domain.media.hls.HlsPlaybackPreparer
import me.him188.ani.app.domain.media.hls.HlsPlaybackProxySession
import me.him188.ani.app.domain.media.player.prefetch.MediaPrefetchController
import me.him188.ani.app.domain.media.fetch.MediaFetchSession
import me.him188.ani.app.domain.media.player.data.TorrentMediaData
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.MediaResolutionException
import me.him188.ani.app.domain.media.resolver.MediaResolveDeadline
import me.him188.ani.app.domain.media.resolver.MediaResolveDeadlineReporter
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.media.resolver.MediaSourceOpenException
import me.him188.ani.app.domain.media.resolver.OpenFailures
import me.him188.ani.app.domain.media.resolver.ResolutionFailures
import me.him188.ani.app.domain.media.resolver.TorrentBackedMediaDataProvider
import me.him188.ani.app.domain.media.resolver.TorrentOpenProgress
import me.him188.ani.app.domain.media.resolver.TorrentOpenProgressReporter
import me.him188.ani.app.domain.media.resolver.UnsupportedMediaException
import me.him188.ani.app.domain.media.selector.MediaSelector
import me.him188.ani.app.domain.media.DisguisedContainerException
import me.him188.ani.app.domain.media.range.ParallelRangePlayback
import me.him188.ani.app.domain.mediasource.MediaSourceTags
import me.him188.ani.app.domain.mediasource.instance.GetMediaSourceInstancesUseCase
import me.him188.ani.app.domain.player.VideoLoadingState
import me.him188.ani.app.domain.player.diagnostics.PlayTimeline
import me.him188.ani.app.domain.player.toLogText
import me.him188.ani.app.domain.settings.GetVideoScaffoldConfigUseCase
import me.him188.ani.app.videoplayer.link.PlayerMediaSwap
import me.him188.ani.datasources.api.Media
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.currentPlatform
import me.him188.ani.utils.platform.isIos
import org.koin.core.Koin
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.PlaybackException
import org.openani.mediamp.errorOrNull
import org.openani.mediamp.source.MediaData
import org.openani.mediamp.source.UriMediaData
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext

class MediaFetchSelectBundle(
    val mediaFetchSession: MediaFetchSession,
    val mediaSelector: MediaSelector,
)

// episodeId 改变, 需要全部清空
// 如果 episodeId 不变, 但是 EpisodeCollectionInfo 变了, 只需要更新一些信息.

/**
 * PlayerSession 封装对 [MediampPlayer] 的控制. 主要是解析 Media 并播放: [loadMedia].
 */
class PlayerSession(
    val player: MediampPlayer,
    koin: Koin,
    backgroundScope: CoroutineScope,
    private val mainDispatcher: CoroutineContext = Dispatchers.Main.immediate,
) {
    val mediaResolver: MediaResolver by koin.inject()
    private val hlsPlaybackPreparer: HlsPlaybackPreparer by koin.inject()
    // 只有 iOS 注册: 网盘原文件、卡死过的直链经本机代理取 (见 ParallelRangePlayback)
    private val parallelRangePlayback: ParallelRangePlayback? by lazy { koin.getOrNull() }
    private val getVideoScaffoldConfigUseCase: GetVideoScaffoldConfigUseCase by koin.inject()
    private val getMediaSourceInstancesUseCase: GetMediaSourceInstancesUseCase by koin.inject()

    /** 正在播的地址被拒时换新的 */
    private val linkTracker = PlaybackLinkTracker { mediaResolver }

    /** 正在播的放不下去了 (接不上、地址被拒) 时, 它接着放已缓冲的, 新的在后台装好再换下来 (见 [loadMedia]) */
    val handover = PlaybackHandover(
        player, linkTracker.unreachable, linkTracker.rejected,
        isUnreachable = { linkTracker.isUnreachable }, isRejected = { linkTracker.isRejected },
    )

    private val handoverClient by lazy { koin.getOrNull<HttpClientProvider>()?.get(ScopedHttpClientUserAgent.BROWSER) }
    private val handoverLinkCheck = HandoverLinkCheck { handoverClient }

    /** 后台换源换下来之前试新的地址 (见 [HandoverLinkCheck]); 打不开时返回原因 */
    internal var checkHandoverLink: suspend (MediaData) -> Throwable? = { handoverLinkCheck.failureOf(it) }

    /** 要「装好就播」时先问它 */
    @Volatile
    var startGate: PlaybackStartGate = PlaybackStartGate.Always

    /** 「打开时先不播放」, 排在 [startGate] 前面问 (它说不播时 [startGate] 不问), 见 [PlaybackStartHold] */
    @Volatile
    var startHold: PlaybackStartGate = PlaybackStartGate.Always

    private val hlsPlaybackProxySessionFlow = MutableStateFlow<HlsPlaybackProxySession?>(null)
    private var hlsPlaybackProxySession: HlsPlaybackProxySession?
        get() = hlsPlaybackProxySessionFlow.value
        set(value) {
            hlsPlaybackProxySessionFlow.value = value
        }

    /**
     * 提前缓存指定时间范围的媒体数据 (如自动跳过 OP 后的位置), 见 [MediaPrefetchController].
     */
    val prefetchController: MediaPrefetchController = MediaPrefetchController(
        player,
        hlsPlaybackProxySessionFlow,
        backgroundScope,
    )

    private val _videoLoadingStateFlow: MutableStateFlow<VideoLoadingState> =
        MutableStateFlow(VideoLoadingState.Initial)

    /**
     * 当前的视频加载状态.
     */
    val videoLoadingState: StateFlow<VideoLoadingState> get() = _videoLoadingStateFlow.asStateFlow()

    private val _resolveDeadline = MutableStateFlow<MediaResolveDeadline?>(null)

    /**
     * 正在解析 ([VideoLoadingState.ResolvingSource]) 的这一轮最多等到什么时候; 不在解析、或解析器不按超时等时为 `null`.
     * 由解析器经 [MediaResolveDeadlineReporter] 报来 (见 [reportResolveAttempt]).
     */
    val resolveDeadline: StateFlow<MediaResolveDeadline?> get() = _resolveDeadline.asStateFlow()

    private val _torrentOpenProgress = MutableStateFlow<TorrentOpenProgress?>(null)

    /**
     * 打开 BT 资源、在等种子信息时连上了几个节点; 不在这一步时为 `null`.
     * 由 `TorrentMediaDataProvider.open` 经 [TorrentOpenProgressReporter] 报来.
     */
    val torrentOpenProgress: StateFlow<TorrentOpenProgress?> get() = _torrentOpenProgress.asStateFlow()

    private val _loadedMedia = MutableStateFlow<Media?>(null)

    /**
     * 当前装进播放器的资源, 停止播放 ([stopPlayback]) 后为 `null`.
     *
     * 与选源器的选中项不总是一致: 播放中改了搜索名, 选源会话会重建、新的选源器暂时什么都没选, 播放器却照旧在播原来那个.
     */
    val loadedMedia: StateFlow<Media?> get() = _loadedMedia.asStateFlow()

    init {
        backgroundScope.launch {
            // 打开失败由 loadMedia 记录, 这里记录媒体加载成功后播放过程中的错误
            player.state.collect { state ->
                val error = state.errorOrNull ?: return@collect
                if (_videoLoadingStateFlow.value is VideoLoadingState.Succeed) {
                    logger.warn(error) { "Player error during playback" }
                }
            }
        }
    }

    /**
     * 解析 media 并从 [startPositionMillis] 开始播放这个 media.
     *
     * @param startPositionMillis 起播位置, 续播时为记忆的进度. 播放器在打开媒体时就定位到这里
     * ([MediampPlayer.setMediaData]), 而不是先从头起播、缓冲, 再跳转并重新缓冲.
     * 经 HLS 代理播放时它同时是预缓存的起点 ([HlsPlaybackPreparer.prepare]);
     * 播放器打开的是去除广告后的播放列表, 两者都在这条时间轴上.
     * @param positionAtHandover 在后台换源 ([handover]) 时, 换下来的那一刻问它从哪里打开新的; 不给或给 `null` 时用旧的最后播到的位置
     */
    suspend fun loadMedia(
        media: Media?,
        episodeInfo: EpisodeMetadata,
        startPositionMillis: Long = 0L,
        playWhenReady: Boolean = true,
        positionAtHandover: (suspend () -> Long?)? = null,
    ) = coroutineScope {
        val backgroundScope = this
        PlayerMediaSwap.listener?.let { listener -> coroutineContext.job.invokeOnCompletion { listener.onEnd(player) } }
        // 正在播的已确认接不上: 它接着放已缓冲的, 新的装好再换下来
        val behind = media?.let { next ->
            handover.begin(this, loadedMedia.value?.takeIf { isPlayingFine(it) }, next) {
                _videoLoadingStateFlow.value = VideoLoadingState.ResolvingSource
                stopPlayback(toSwap = true)
            }
        }
        if (behind == null) {
            _videoLoadingStateFlow.value = VideoLoadingState.Initial // 避免一直显示已取消 (.Cancelled)
            stopPlayback(toSwap = media != null)
        }
        PlayTimeline.mark("t_stopped")
        if (media == null) {
            return@coroutineScope
        }
        if (behind == null) _loadedMedia.value = media

        // 装不成: 后台换源时旧的还在放就接着放, 报给换源那边换下一条 (见 PlaybackHandover.failures)
        suspend fun fail(state: VideoLoadingState.Failed) {
            if (behind?.oldPlaying == true) return handover.reportFailure(media, state)
            _videoLoadingStateFlow.value = state
            stopPlayback()
        }

        var preparedHlsPlaybackProxySession: HlsPlaybackProxySession? = null
        try {
            if (behind == null) _videoLoadingStateFlow.value = VideoLoadingState.ResolvingSource
            PlayTimeline.mark("resolve_start", media.mediaSourceId)
            val source = try {
                withContext(MediaResolveDeadlineReporter { _resolveDeadline.value = it }) {
                    mediaResolver.resolve(
                        media,
                        episodeInfo,
                    )
                }
            } finally {
                _resolveDeadline.value = null
            }
            PlayTimeline.mark("resolved")
            _videoLoadingStateFlow.compareAndSet(
                VideoLoadingState.ResolvingSource,
                VideoLoadingState.DecodingData(
                    engineKey = (source as? TorrentBackedMediaDataProvider)?.engineKey,
                ),
            )

            var data = try {
                withContext(TorrentOpenProgressReporter { _torrentOpenProgress.value = it }) {
                    source.open(scopeForCleanup = backgroundScope) // may throw MediaSourceOpenException
                }
            } finally {
                _torrentOpenProgress.value = null
            }
            var startAt = startPositionMillis
            var playNow = playWhenReady
            if (behind != null) {
                // 换下来之前先试一下新的能不能打开 (旧的还在放): 打不开就不换, 报给换源那边换下一条
                checkHandoverLink(data)?.let { cause ->
                    logger.warn { "${media.mediaId} cannot be opened (${cause.message}), not handing over" }
                    fail(VideoLoadingState.UnknownError(cause))
                    return@coroutineScope
                }
                // 新的拿到了: 这时才停下旧的, 从它最后播到的位置、照它的播放意图接着放
                behind.detach()
                startAt = positionAtHandover?.invoke() ?: behind.positionMillis ?: startPositionMillis
                playNow = behind.playWhenReady
                stopPlayback(toSwap = true)
                _loadedMedia.value = media
                _videoLoadingStateFlow.value = VideoLoadingState.DecodingData(engineKey = (source as? TorrentBackedMediaDataProvider)?.engineKey)
                behind.close()
                logger.info { "Handing over to ${media.mediaId} at ${startAt}ms" }
            }
            val proxied = try {
                parallelRangePlayback?.prepare(data, player, media.mediaId)
            } catch (e: DisguisedContainerException) {
                // 名字写着 .mp4、里面是播放器放不了的 MKV: 已经记下, 重新解析一次拿转码流 (见 DisguisedContainers)
                logger.info { "${media.mediaId}: ${e.message}, resolving again for a transcoded stream" }
                data = mediaResolver.resolve(media, episodeInfo).open(scopeForCleanup = backgroundScope)
                parallelRangePlayback?.prepare(data, player, media.mediaId)
            }
            val preparedData = (proxied?.let { PreparedMediaData(it.data, it.session) } ?: prepareHlsPlaybackIfEnabled(
                data.forPlatformPlayer(),
                media,
                startPositionHintMillis = startAt.takeIf { it > 0L },
            )).also {
                preparedHlsPlaybackProxySession = it.session
            }.data

            linkTracker.track(media, episodeInfo, data, preparedData)
            logger.info { "Set media data to player at ${startAt}ms: ${preparedData.toLogText()}" }
            PlayTimeline.mark("set_media", "at ${startAt}ms")
            // v2: setMediaData 挂起直到媒体真正打开, 播放意图和起播位置随打开一并生效.
            withContext(mainDispatcher) {
                player.setMediaData(preparedData, playWhenReady = playNow && startHold.admit() && startGate.admit(), startPositionMillis = startAt)
            }
            PlayTimeline.mark("player_opened")
            hlsPlaybackProxySession = preparedHlsPlaybackProxySession
            preparedHlsPlaybackProxySession = null

            _videoLoadingStateFlow.value = VideoLoadingState.Succeed(
                // 打开阶段可能从云盘回退到本地 BT, 此时 data 才是真正承载播放的引擎;
                // 只有不产出 TorrentMediaData 的实现才退回 provider 声明的引擎.
                engineKey = (data as? TorrentMediaData)?.engineKey
                    ?: (source as? TorrentBackedMediaDataProvider)?.engineKey,
            )
        } catch (e: UnsupportedMediaException) {
            logger.warn { IllegalStateException("Failed to resolve video source, unsupported media", e) }
            fail(VideoLoadingState.UnsupportedMedia)
        } catch (e: MediaSourceOpenException) { // during playerState.setVideoSource
            logger.warn {
                IllegalStateException(
                    "Failed to resolve video source due to VideoSourceOpenException",
                    e,
                )
            }
            fail(
                when (e.reason) {
                    OpenFailures.NO_MATCHING_FILE -> VideoLoadingState.NoMatchingFile
                    OpenFailures.UNSUPPORTED_VIDEO_SOURCE -> VideoLoadingState.UnsupportedMedia
                    OpenFailures.ENGINE_DISABLED -> VideoLoadingState.UnsupportedMedia
                },
            )
        } catch (e: MediaResolutionException) { // during MediaResolver.resolve
            logger.warn {
                IllegalStateException(
                    "Failed to resolve video source due to VideoSourceResolutionException",
                    e,
                )
            }
            fail(
                when (e.reason) {
                    ResolutionFailures.FETCH_TIMEOUT -> VideoLoadingState.ResolutionTimedOut
                    ResolutionFailures.ENGINE_ERROR -> VideoLoadingState.UnknownError(e)
                    ResolutionFailures.NETWORK_ERROR -> VideoLoadingState.NetworkError
                    ResolutionFailures.NO_MATCHING_RESOURCE -> VideoLoadingState.NoMatchingFile
                    ResolutionFailures.WEB_ENGINE_UNAVAILABLE -> VideoLoadingState.WebEngineUnavailable
                },
            )
        } catch (e: CancellationException) { // 切换数据源 (含 MediaLoadCancellationException)
            // 后台换源时旧的还在放: 画面照常, 不报已取消 (又改选别的时照样在后台换)
            if (behind?.oldPlaying != true) _videoLoadingStateFlow.value = VideoLoadingState.Cancelled
            throw e
        } catch (e: PlaybackException) { // during player.setMediaData, 播放器拒绝了这个媒体
            logger.warn { IllegalStateException("Player rejected the media data", e) }
            fail(VideoLoadingState.UnknownError(e))
        } catch (e: Throwable) {
            logger.error { IllegalStateException("Failed to resolve video source with unknown error", e) }
            fail(VideoLoadingState.UnknownError(e))
        } finally {
            preparedHlsPlaybackProxySession?.close()
            behind?.close()
        }
    }

    suspend fun stopPlayback() = stopPlayback(toSwap = false)

    /** @param toSwap 停下是为了马上装别的 (见 [PlayerMediaSwap]) */
    private suspend fun stopPlayback(toSwap: Boolean) {
        linkTracker.clear()
        _loadedMedia.value = null
        stopPlayer(toSwap)
        PlayTimeline.mark("t_stop_player_done")
        closeHlsPlaybackProxySession()
    }

    /**
     * 断网时停下播放器, 加载提示改成在等网. 恢复后重新 [loadMedia].
     *
     * 先改加载状态再停: 播放器一停错误就没了, 那一刻要已经是在等网, 不然换源那边以为失败结束了, 把等网本身取消.
     */
    suspend fun stopForNetwork() {
        _videoLoadingStateFlow.value = VideoLoadingState.WaitingForNetwork
        stopPlayback()
    }

    /** 还没装资源时的等网提示: 只在没东西可显示时换上, 只撤自己换上的. 开始加载 ([loadMedia]) 时也会撤掉. */
    fun showWaitingForNetwork(waiting: Boolean) {
        _videoLoadingStateFlow.update { state ->
            when {
                waiting && (state == VideoLoadingState.Initial || state == VideoLoadingState.Cancelled) -> VideoLoadingState.WaitingForNetwork
                !waiting && state == VideoLoadingState.WaitingForNetwork -> VideoLoadingState.Initial
                else -> state
            }
        }
    }

    /**
     * 换集时停下上一集: [stopPlayback] 之外把加载状态放回 [VideoLoadingState.Initial]. 不放回的话上一集的「已装好」或「加载失败」
     * 一直留着, 下一集要是一个资源都没选中 (都没找到、等着手动选), 播放画面既不提示正在查找也不提示没找到, 只剩空白.
     */
    suspend fun stopForNextEpisode() {
        stopPlayback()
        _videoLoadingStateFlow.value = VideoLoadingState.Initial
    }

    fun close() {
        linkTracker.clear()
        closeHlsPlaybackProxySession()
        player.close()
    }

    private suspend fun stopPlayer(toSwap: Boolean) {
        PlayTimeline.mark("t_stop_to_main")
        withContext(mainDispatcher) {
            PlayTimeline.mark("t_stop_on_main")
            if (toSwap) PlayerMediaSwap.listener?.onBegin(player)
            player.stopPlayback()
            PlayTimeline.mark("t_stop_main_done")
        }
    }

    private suspend fun prepareHlsPlaybackIfEnabled(
        data: MediaData,
        media: Media,
        startPositionHintMillis: Long?,
    ): PreparedMediaData {
        if (data !is UriMediaData) {
            return PreparedMediaData(data)
        }
        val config = getVideoScaffoldConfigUseCase.invoke().first()
        // 不为跳过 OP/ED 转发分片 (proxySegments): 跳过的时间点只来自片源自带的章节, HLS 在线源没有章节, 跳转目标的预取不会发生
        val options = HlsPlaybackOptions(
            filterSegments = when (config.effectiveHlsAdFilteringMode) {
                HlsAdFilteringMode.ALL -> true
                HlsAdFilteringMode.SMART -> MediaSourceTags.HLS_ADS in mediaSourceTags(media.mediaSourceId)
                HlsAdFilteringMode.OFF -> false
            },
            // AVPlayer 认不出伪装成图片的分片, ExoPlayer 与 mpv 能直接放
            unwrapDisguisedSegments = currentPlatform().isIos(),
            // AVPlayer 不照请求头去取 (User-Agent 换成它自己的, 源站据此回 403), 地址不以 .m3u8 结尾的播放列表也不认:
            // 带请求头的 HLS 由应用自己去取, 经本地代理交给它
            forwardRequestHeaders = currentPlatform().isIos() && data.headers.isNotEmpty(),
        )
        if (!options.isEnabled) {
            return PreparedMediaData(data)
        }
        val result = hlsPlaybackPreparer.prepare(data, options, startPositionHintMillis)
        return PreparedMediaData(result.data, result.session)
    }

    private suspend fun mediaSourceTags(mediaSourceId: String): List<String> {
        return getMediaSourceInstancesUseCase().first()
            .find { it.mediaSourceId == mediaSourceId }
            ?.config?.tags
            .orEmpty()
    }

    private fun closeHlsPlaybackProxySession() {
        hlsPlaybackProxySession?.close()
        hlsPlaybackProxySession = null
    }

    companion object {
        private val logger = logger<PlayerSession>()
    }

    private data class PreparedMediaData(
        val data: MediaData,
        val session: HlsPlaybackProxySession? = null,
    )
}


//class EpisodeMediaFetchSelectMediator(
//    val subjectId: Int,
//    private val bundleFlow: Flow<SubjectEpisodeInfoBundle>,
//    private val flowContext: CoroutineContext = Dispatchers.Default,
//    private val koin: Koin = GlobalKoin,
//) : KoinComponent {
//    private val mediaSourceManager: MediaSourceManager by inject()
//
//    private val flowScope = CoroutineScope(flowContext)
//
//    val mediaFetchSession: SharedFlow<MediaFetchSession> = bundleFlow
////        .flatMapLatest {
////            combine(it.subjectCollectionInfoFlow, it.episodeCollectionInfoFlow) { subject, episode ->
////                MediaFetchRequest.create(subject.subjectInfo, episode.episodeInfo)
////            }
////        }
//        .map {
//            MediaFetchRequest.create(it.subjectCollectionInfo.subjectInfo, it.episodeCollectionInfo.episodeInfo)
//        }
//        .distinctUntilChanged() // re-create fetch session iff part of the infos related to fetch changes.
//        .flatMapLatest { request ->
//            mediaSourceManager.createFetchFetchSession(flowOf(request))
//        } // the above won't throw.
//        .shareIn(flowScope, SharingStarted.WhileSubscribed(), 1)
//
//    val mediaSelector: SharedFlow<MediaSelector> = mediaFetchSession
//        .map { fetchSession ->
//            MediaSelectorFactory.withKoin(getKoin())
//                .create(subjectId, fetchSession.cumulativeResults)
//        }
//        .shareIn(flowScope, SharingStarted.WhileSubscribed(), 1)
//
//    override fun getKoin(): Koin = koin
//}

//interface SubjectEpisodeCollectionSession {
//    val subjectId: Int
//
//    /**
//     * A flow of the current episode id.
//     */
//    val episodeIdFlow: StateFlow<Int>
//
//    /**
//     * A flow of the current episode info.
//     */
//    val episodeInfoFlow: Flow<EpisodeCollectionInfo>
//
//    suspend fun switchEpisode(episodeId: Int)
//
//    data class Output(
//        val subjectInfo: SubjectCollectionInfo,
//        val episodeInfo: EpisodeCollectionInfo,
//    )
//}
//
///**
// *
// */
//class SubjectEpisodeCollectionSessionImpl(
//    override val subjectId: Int,
//    initialEpisodeId: Int,
//    private val flowContext: CoroutineContext = Dispatchers.Default,
//    private val koin: Koin = GlobalKoin
//) : SubjectEpisodeCollectionSession, KoinComponent {
//    private val getEpisodeCollectionInfoFlowUseCase: GetEpisodeCollectionInfoFlowUseCase by inject()
//
//    class State(
//        val subjectId: Int,
//        val episodeId: Int,
//    )
//
//    private val stateFlow = MutableStateFlow(State(subjectId, initialEpisodeId))
//
//    override val episodeIdFlow = stateFlow.map { it.episodeId }.stateIn(
//        CoroutineScope(flowContext), SharingStarted.WhileSubscribed(), initialEpisodeId,
//    )
//
//    override val episodeInfoFlow: Flow<EpisodeCollectionInfo> = episodeIdFlow.flatMapLatest {
//        getEpisodeCollectionInfoFlowUseCase(subjectId, it)
//    }
//
//    override suspend fun switchEpisode(
//        episodeId: Int,
//    ) {
//
//    }
//
//    override fun getKoin(): Koin = koin
//}
