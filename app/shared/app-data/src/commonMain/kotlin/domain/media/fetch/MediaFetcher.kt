/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import io.ktor.client.plugins.ServerResponseException
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.episode.displayName
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.models.subject.SubjectSeriesInfo
import me.him188.ani.app.data.models.subject.nameCnOrName
import me.him188.ani.app.data.repository.RepositoryAuthorizationException
import me.him188.ani.app.data.repository.RepositoryException
import me.him188.ani.app.data.repository.RepositoryNetworkException
import me.him188.ani.app.data.repository.RepositoryRateLimitedException
import me.him188.ani.app.data.repository.RepositoryRequestError
import me.him188.ani.app.data.repository.RepositoryServiceUnavailableException
import me.him188.ani.app.data.repository.RepositorySubjectNotAccessibleException
import me.him188.ani.app.data.repository.RepositoryUnknownException
import me.him188.ani.app.domain.media.query.SiteBudget
import me.him188.ani.app.domain.media.selector.MediaSelectorSourceTiers
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.mediasource.search.AnimeNames
import me.him188.ani.app.domain.mediasource.web.BlockReason
import me.him188.ani.app.domain.mediasource.web.BlockedException
import me.him188.ani.app.domain.player.diagnostics.PlayTimeline
import me.him188.ani.app.platform.DevSwitches
import me.him188.ani.app.platform.currentAniBuildConfig
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.paging.SizedSource
import me.him188.ani.datasources.api.source.MediaFetchRequest
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.MediaSource
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.source.MediaSourceTier
import me.him188.ani.datasources.api.source.toStringMultiline
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.coroutines.cancellableCoroutineScope
import me.him188.ani.utils.coroutines.flows.flowOfEmptyList
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import me.him188.ani.utils.platform.collections.EnumMap
import me.him188.ani.utils.platform.collections.ImmutableEnumMap
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val DEFAULT_RATE_LIMIT_RETRY_DELAY = 30.seconds

/**
 * [MediaFetcher], 为支持从多个 [MediaSource] 并行获取 [Media] 的综合查询工具.
 *
 * 封装了获取查询进度, 重试失败的查询, 以及合并结果等功能.
 *
 * @see MediaSourceMediaFetcher
 */
interface MediaFetcher {
    /**
     * 创建一个惰性查询会话, 从多个 [MediaSource] 并行获取 [Media].
     *
     * 查询仅在 [MediaFetchSession.cumulativeResults] 被 collect 时开始.
     *
     * @param flowContext 传递给 [MediaFetchSession] 的 flow 的 context. (用于 [Flow.flowOn].) 将会与 [MediaSourceMediaFetcher.flowContext] 叠加.
     * @see MediaFetchRequest.Companion.create
     */
    fun newSession(
        request: MediaFetchRequest,
        flowContext: CoroutineContext = EmptyCoroutineContext
    ): MediaFetchSession {
        return newSession(flowOf(request), flowContext)
    }

    /**
     * 创建一个惰性查询会话, 从多个 [MediaSource] 并行获取 [Media].
     *
     * 查询仅在 [MediaFetchSession.cumulativeResults] 被 collect 时开始.
     *
     * @param requestLazy 用于动态请求的 [MediaFetchRequest] 流. 只有第一个元素会被使用.
     *
     * @param flowContext 传递给 [MediaFetchSession] 的 flow 的 context. (用于 [Flow.flowOn].) 将会与 [MediaSourceMediaFetcher.flowContext] 叠加.
     *
     * @see MediaFetchRequest.Companion.create
     */
    fun newSession(
        requestLazy: Flow<MediaFetchRequest>,
        flowContext: CoroutineContext = EmptyCoroutineContext,
    ): MediaFetchSession
}

/**
 * 根据 [SubjectInfo] 和 [EpisodeInfo] 创建一个 [MediaFetchRequest].
 *
 * @param episode 当前剧集, 仅作提示.
 * @param episodes 条目的全部剧集, 按剧集顺序; 数据源用它做序号映射与缓存陈旧判定.
 * @param seriesInfo 系列信息, 用于推导回退搜索关键词 ([computeFallbackSearchKeywords]). 未知时只能从条目自己的名字推导.
 */
fun MediaFetchRequest.Companion.create(
    subject: SubjectInfo,
    episode: EpisodeInfo,
    episodes: List<EpisodeInfo> = emptyList(),
    seriesInfo: SubjectSeriesInfo? = null,
): MediaFetchRequest {
    return MediaFetchRequest(
        subjectId = subject.subjectId.toString(),
        episodeId = episode.episodeId.toString(),
        subjectNameCN = subject.nameCnOrName,
        subjectNames = subject.allNames,
        episodeSort = episode.sort,
        episodeName = episode.displayName,
        episodeEp = episode.ep,
        episodes = episodes.map {
            MediaFetchRequest.Episode(
                episodeId = it.episodeId.toString(),
                sort = it.sort,
                ep = it.ep,
                name = it.displayName,
                airDate = it.airDate,
                durationSeconds = it.durationSeconds,
            )
        },
        fallbackSearchKeywords = computeFallbackSearchKeywords(
            subject.allNames,
            seriesInfo?.seriesSubjectNamesWithoutSelf.orEmpty(),
        ),
        seasonEpisodeCount = seriesInfo?.splitSeason.seasonEpisodeCount(),
        catalogSubjectName = subject.nameCnOrName,
        nameHints = fetchNameHintsOf(subject, seriesInfo),
    )
}

class MediaFetcherConfig(
    val enableBTFetcher: Boolean
) { // 战未来
    companion object {
        val Default = MediaFetcherConfig(true)
    }
}

/**
 * 一个 [MediaFetcher] 的实现, 从多个 [MediaSource] 并行[查询][MediaSource.fetch].
 *
 * @param configProvider 配置每一个 [MediaFetchSession]. 会在创建 [MediaFetchSession] 时调用.
 * @param flowContext 传递给 [MediaFetchSession] 的 flow 的 context. (用于 [Flow.flowOn].)
 */
class MediaSourceMediaFetcher(
    private val configProvider: () -> MediaFetcherConfig,
    private val mediaSources: List<MediaSourceInstance>,
    private val flowContext: CoroutineContext = Dispatchers.Default,
    /** 同时在查的数据源个数的上限, 为 null 时不限 (见 [MediaSourceSearchLimiter]). */
    private val searchLimiter: MediaSourceSearchLimiter? = null,
    /** 选源用的层级表, 开查先后与排队按它 (见 [SourceStartOrder.startTierOf]); 还没有时为 null */
    private val sourceTiers: () -> MediaSelectorSourceTiers? = { null },
    /** 条目 (请求的 subjectId) 记住的数据源 (自动选源先只等它), 开查时排最前 (见 [SourceStartOrder.of] 的 `first`); 没有时为 null */
    private val rememberedSourceOf: (suspend (subjectId: String) -> String?)? = null,
    /** [rememberedSourceOf] 跑在这上面. 不用查询的线程池: 冷启动时那里排满了各源的活, 读一次库要等一两秒 */
    private val lookupContext: CoroutineContext = Dispatchers.Default,
    /** 站点在拦人时的冷却 (见 [CoolingFetch]); 为 null 时不冷却 */
    private val siteCooling: SiteCooling? = null,
    /** 各站每小时的账 (见 [CoolingFetch]); 为 null 时不记 */
    private val siteBudget: SiteBudget? = null,
) : MediaFetcher {
    private inner class MediaSourceResultImpl(
        override val instanceId: String,
        override val mediaSourceId: String,
        override val sourceInfo: MediaSourceInfo,
        override val kind: MediaSourceKind,
        override val location: MediaSourceLocation,
        private val config: MediaFetcherConfig,
        val disabled: Boolean,
        pagedSources: Flow<SizedSource<MediaMatch>>,
        private val flowContext: CoroutineContext,
        /** 这个源查询时要占名额的上限; null 不占 (见 [SelfLimitedMediaSource]). */
        private val searchLimiter: MediaSourceSearchLimiter?,
        /** 开查时这个源换到的线程池通道 (见 [SearchDispatchers.forSource]) */
        private val searchLane: suspend () -> CoroutineContext = { EmptyCoroutineContext },
        /** 排队等名额按的层级 (见 [SourceStartOrder.startTierOf]) */
        private val searchTier: MediaSourceTier? = sourceInfo.tier,
    ) : MediaSourceFetchResult, SynchronizedObject() {
        /**
         * 为了确保线程安全, 对 [state] 的写入必须谨慎.
         *
         * [state] 只能在 [results] 的 flow 里, 或者在 [restart] 与 [pause] 中修改.
         */
        override val state: MutableStateFlow<MediaSourceFetchState> =
            MutableStateFlow(if (disabled) MediaSourceFetchState.Disabled else MediaSourceFetchState.Idle)
        private val restartCount = MutableStateFlow(0) // 只能在 [restart] 与 [pause] 内修改

        /** 最近一次发到 [results] 的结果. 暂停的那一代不查询, 把它重新发一次 (见 [pause]). */
        private val publishedResults = MutableStateFlow<List<Media>>(emptyList())

        override val results by lazy {
            restartCount.flatMapLatest { restartCount ->

                state.value.let { currentState ->
                    // 注意, 读 state 可能是线程不安全的, 因此检查一次 coroutine cancellation.
                    // 因为 [results] flow 被 share, 只有可能有一个协程在执行本代码, 相当于拥有 mutual exclusion.
                    // [state] 还能在 [restart] 中修改, 但 [restart] 在修改 [state] 之后一定会操作 [restartCount], 
                    // 导致本 flow 被 cancel ([flatMapLatest]).
                    currentCoroutineContext().ensureActive()

                    // 此时的 currentState 是可信的

                    if (restartCount == 0 && currentState is MediaSourceFetchState.Disabled)
                        return@flatMapLatest flowOf(FetchUpdate.Results(restartCount, emptyList())) // 禁用的数据源, 第一次查询给空列表, 必须要 restart 才能发起查询

                    // 暂停的这一代不查询, 只把暂停前拿到的结果按本代重发一次:
                    // 还没开始就被暂停的数据源 replay 里没有任何值, 不发的话等它的人会一直挂着
                    if (currentState is MediaSourceFetchState.Paused && currentState.id == restartCount) {
                        return@flatMapLatest flowOf(FetchUpdate.Results(restartCount, publishedResults.value))
                    }

                    val lastRestartCount = when (currentState) {
                        is MediaSourceFetchState.Completed -> currentState.id
                        else -> -1
                    }
                    if (lastRestartCount == restartCount) {
                        // 这个 [restartCount] 已经跑过一次了, 不要重复跑
                        return@flatMapLatest emptyFlow() // 返回空 flow, 复用 replayCache
                    }
                }

                var terminalState: MediaSourceFetchState.Completed? = null
                pagedSources
                    .flatMapMerge { sources ->
                        sources.mediaBatches()
                    }
                    .run { searchLimiter?.let { withSearchPermit(it, kind, searchTier, sourceInfo.displayName, mediaSourceId) } ?: this }
                    // 只有搜索本身换到这个源的通道上: 起步交的空结果、状态与结果的发布留在原处, 排在后面的源也不会连这一步都轮不到
                    // (选源器要等每个源都交过一次才开始判断)
                    .flowOn(searchLane())
                    .onStart {
                        // 排队等名额 (见 searchLimiter) 也算在查. 与 [pause] 互斥: 这一代若已经被暂停换代, 不能再把状态改回 Working
                        synchronized(this@MediaSourceResultImpl) {
                            if (this@MediaSourceResultImpl.restartCount.value == restartCount) {
                                state.value = MediaSourceFetchState.Working
                            }
                        }
                    }
                    .catch { exception ->
                        terminalState = when {
                            exception is BlockedException -> when (val reason = exception.reason) {
                                is BlockReason.Captcha -> MediaSourceFetchState.CaptchaRequired(
                                    exception.request,
                                    restartCount,
                                )

                                is BlockReason.RateLimited -> MediaSourceFetchState.RateLimited(
                                    retryAt = currentTimeMillis() +
                                            (reason.retryAfter ?: DEFAULT_RATE_LIMIT_RETRY_DELAY).inWholeMilliseconds,
                                    id = restartCount,
                                )

                                else -> MediaSourceFetchState.Failed(exception, restartCount)
                            }

                            else -> MediaSourceFetchState.Failed(exception, restartCount)
                        }
                        logUpstreamException(exception)
                    }
                    .runningFold(emptyList<Media>()) { acc, list ->
                        acc + list
                    }
                    .throttleSourceResults()
                    .map<List<Media>, FetchUpdate> { list ->
                        FetchUpdate.Results(restartCount, list.distinctBy { it.mediaId })
                    }
                    .onStart {
                        // 启动时 emit emptyList, 更新 replayCache 为 empty. 
                        // 这是为了处理 cancellation. 如果 results collect 在 emit 第一个 list 之前就被 cancel, 就会记忆一个 MediaSourceFetchState.Failed, 并且下次重新 collect 也不会重试.
                        emit(FetchUpdate.Results(restartCount, emptyList()))
                    }
                    .onCompletion { exception ->
                        if (exception == null) {
                            // flatMapLatest buffers its output. Publish the terminal state only after
                            // all preceding results have reached shareIn, including partial failures.
                            emit(FetchUpdate.Completed(terminalState ?: MediaSourceFetchState.Succeed(restartCount)))
                        } else {
                            synchronized(this@MediaSourceResultImpl) {
                                // Cancellation of an old run must not terminate a restarted query.
                                if (this@MediaSourceResultImpl.restartCount.value == restartCount &&
                                    state.value !is MediaSourceFetchState.Completed
                                ) {
                                    state.value = MediaSourceFetchState.Abandoned(exception, restartCount)
                                }
                            }
                            if (exception !is CancellationException) {
                                logger.error(exception) { "Failed to fetch media from $mediaSourceId due to downstream error" }
                            }
                        }
                    }
            }.transform { update ->
                currentCoroutineContext().ensureActive()
                if (update.generation != restartCount.value) return@transform
                when (update) {
                    is FetchUpdate.Results -> {
                        publishedResults.value = update.results
                        emit(update.results)
                    }

                    is FetchUpdate.Completed -> {
                        // This transform runs on the shareIn collector side of flatMapLatest's buffer.
                        // Earlier emits have updated replay before a terminal state becomes visible.
                        val published = synchronized(this@MediaSourceResultImpl) {
                            if (update.generation != restartCount.value) false else {
                                if (update.state is MediaSourceFetchState.Succeed) rateLimitAutoRestartBudget = 1
                                state.value = update.state
                                true
                            }
                        }
                        if (published) logger.info { "${sourceInfo.displayName} finished: ${update.state::class.simpleName}, ${publishedResults.value.size} media" }
                        if (published && update.state is MediaSourceFetchState.RateLimited && state.value == update.state) {
                            scheduleRateLimitAutoRestart(update.state)
                        }
                    }
                }
            }.shareIn(
                // **兜底的异常处理器不能缺**: 单个数据源的失败本该被上面的 `.catch` 收成
                // [MediaSourceFetchState.Failed], 但 `flatMapMerge` 是用 launch 并发收集各个子流的 ——
                // 子协程里抛出的异常会绕过那个 catch 直接打到这个 scope 上。
                // `CoroutineScope(ctx)` 在 ctx 没有 Job 时会自己补一个普通 Job, 而没有 handler 时
                // 未捕获异常走默认处理器 = **整个进程被杀**。
                // 2026-09-21 真机: 某个 RSS 源因为番剧名里带英文引号 (「孤独摇滚！」的别名
                // `Bocchi the "Guitar Hero" Rock Story`) 把模板里的 JSON 打断, 服务端回 400,
                // 异常逃到这里, app 当场挂掉。一个数据源出错不该拖垮整个应用。
                //
                // 只加 handler, 不动 Job 层级: 换成自建的 SupervisorJob 会把这条流从调用方的生命周期里
                // 断开, 会话结束时搜索协程就不会被取消了。
                CoroutineScope(
                    flowContext + CoroutineExceptionHandler { _, throwable ->
                        logger.error(throwable) {
                            "Unhandled exception in media fetch session of ${sourceInfo.displayName}, " +
                                    "its results are terminated"
                        }
                    },
                ),
                replay = 1, started = SharingStarted.WhileSubscribed(),
            ).onCompletion {
                if (it == null)
                    logger.error { "results is completed normally, however it shouldn't" }
            }
        }

        private fun logUpstreamException(exception: Throwable) {
            when (exception) {
                is ServerResponseException -> {
                    logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to ${exception.response.status}" }
                }

                is IOException -> {
                    logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to network error" }
                }

                is BlockedException -> {
                    logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to blocked: ${exception.reason}" }
                }

                is CancellationException -> {
                    logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to CancellationException" }
                }

                is CloudDriveAuthException -> {
                    logger.info { "Skipped ${sourceInfo.displayName}: cloud drive ${exception.driveId} is not logged in" }
                }

                is RepositoryException -> {
                    when (exception) {
                        is RepositoryAuthorizationException -> {
                            logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to forbidden" }
                        }

                        is RepositoryNetworkException -> {
                            logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to network error" }
                        }

                        is RepositoryRateLimitedException -> {
                            logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to rate limited" }
                        }

                        is RepositoryServiceUnavailableException -> {
                            logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to service unavailable" }
                        }

                        is RepositoryUnknownException -> {
                            logger.error(exception) { "Failed to fetch media from ${sourceInfo.displayName} due to unknown error" }
                        }

                        is RepositoryRequestError -> {
                            logger.warn { "Failed to fetch media from ${sourceInfo.displayName} due to request error: ${exception.localizedMessage}" }
                        }

                        is RepositorySubjectNotAccessibleException -> {
                            logger.warn { "Failed to fetch media from ${sourceInfo.displayName}: subject ${exception.subjectId} is not accessible" }
                        }
                    }
                }

                else -> {
                    logger.error(exception) { "Failed to fetch media from ${sourceInfo.displayName} due to upstream error" }
                }
            }
        }

        // 限流自动重试: 到点自动 restart 一次. 若重试后仍被限流则不再自动重试, 等待用户手动操作.
        private var rateLimitAutoRestartBudget = 1

        private fun scheduleRateLimitAutoRestart(rateLimited: MediaSourceFetchState.RateLimited) {
            val allowed = synchronized(this) {
                if (rateLimitAutoRestartBudget <= 0) {
                    false
                } else {
                    rateLimitAutoRestartBudget--
                    true
                }
            }
            if (!allowed) return
            CoroutineScope(flowContext).launch {
                delay((rateLimited.retryAt - currentTimeMillis()).coerceAtLeast(0))
                if (state.value == rateLimited) {
                    restart()
                }
            }
        }

        override fun restart() {
            // 不允许同时调用 restart
            synchronized(this) {
                while (true) {
                    when (val value = state.value) {
                        is MediaSourceFetchState.Completed,
                        MediaSourceFetchState.Disabled -> {
                            restartCount.value += 1
                            // 必须使用 CAS
                            // 如果 [results] 现在有人 collect, [state] 可能会被变更. 
                            // 我们只需要在它没有被其他人修改的时候, 把它修改为 [Idle].
                            if (state.compareAndSet(value, MediaSourceFetchState.Idle)) {
                                break
                            }
                            // Ok if we lost race - the [results] must be running
                        }

                        MediaSourceFetchState.Idle,
                        MediaSourceFetchState.Working -> {
                            break
                        }
                    }
                }
            }
        }

        override fun pause() {
            synchronized(this) {
                when (state.value) {
                    MediaSourceFetchState.Idle,
                    MediaSourceFetchState.Working -> {
                        // 先写状态再换代: 新一代开始时读到的必须已经是 Paused (见 [results]).
                        // 换代让 flatMapLatest 取消进行中的查询; 旧一代之后的结果与终态都按代号丢弃.
                        val next = restartCount.value + 1
                        state.value = MediaSourceFetchState.Paused(next)
                        restartCount.value = next
                    }

                    else -> {} // 已完成、已禁用或已暂停: 没有要停的查询
                }
            }
        }

        override fun enable() {
            while (true) {
                val value = state.value
                if (value == MediaSourceFetchState.Disabled) {
                    if (restartCount.compareAndSet(0, 1)) { // 非 0 表示有人已经 [restart] 过了
                        state.compareAndSet(value, MediaSourceFetchState.Idle)
                        break
                    }
                } else {
                    break
                }
            }
        }
    }

    private inner class MediaFetchSessionImpl(
        request: Flow<MediaFetchRequest>,
        private val config: MediaFetcherConfig,
        private val flowContext: CoroutineContext,
    ) : MediaFetchSession {
        private val initialFetchRequest: Flow<MediaFetchRequest> =
            request.take(1) // 只采用第一个, as per described in [fetch]
                .onEach {
                    logger.info { "MediaFetchSessionImpl pagedSources creating, request: \n${it.toStringMultiline()}" }
                    // 各数据源开页前都要认部: 拿到请求就在后台先算 (同一份结果大家共用), 不等第一个源搜到结果再现算.
                    // 放在 IO 线程: 电视上要算一两百毫秒, 占着 Default 的一个线程会让各源起步的协程排队
                    CoroutineScope(Dispatchers.IO_).launch { AnimeNames.awaitIdentityOf(it) }
                }
                .shareIn(CoroutineScope(flowContext), started = SharingStarted.Lazily, replay = 1) // only 
                .take(1) // 只采用 replayCache, 让后面 flow 能完结

        private val overrideFetchRequest = MutableStateFlow<MediaFetchRequest?>(null)

        override val latestRequest: Flow<MediaFetchRequest> =
            combine(initialFetchRequest, overrideFetchRequest) { initial, override ->
                override ?: initial
            }
        override val request: Flow<MediaFetchRequest> = latestRequest.take(1) // 否则会一直显示加载

        private val startTiers = SourceStartOrder.startTiers(sourceTiers)

        override val mediaSourceResults: List<MediaSourceFetchResult> = mediaSources
            .filter {
                if (config.enableBTFetcher) true else it.source.kind != MediaSourceKind.BitTorrent
            }
            .map { instance ->
                MediaSourceResultImpl(
                    instanceId = instance.instanceId,
                    mediaSourceId = instance.source.mediaSourceId,
                    sourceInfo = instance.source.info,
                    kind = instance.source.kind,
                    location = instance.source.location,
                    config = config,
                    disabled = !instance.isEnabled,
                    pagedSources = CoolingFetch(siteCooling, instance, siteBudget).let { cooling ->
                        this.request.map { cooling.fetch(it) { r -> instance.source.fetchWithSeriesName(r) } }
                    },
                    flowContext = flowContext,
                    searchLimiter = searchLimiter.takeUnless { instance.source is SelfLimitedMediaSource },
                    searchLane = { SearchDispatchers.forSource(searchRanks.await().getValue(instance.instanceId)) },
                    searchTier = SourceStartOrder.startTierOf(instance.source.mediaSourceId, instance.source.info.tier, startTiers),
                )
            }

        /** 这部番记住的源 ([rememberedSourceOf]), 建会话时就在 [lookupContext] 上开始读; 开关关着或没给 [rememberedSourceOf] 时为 null. */
        private val rememberedSource: Deferred<String?>? = rememberedSourceOf
            ?.takeIf { DevSwitches.searchRememberedFirst.value }
            ?.let { lookup ->
                CoroutineScope(lookupContext).async {
                    PlayTimeline.mark("t_first_lookup")
                    lookup(request.first().subjectId)
                }
            }

        /**
         * 各源在开查先后里的位次 (见 [SourceStartOrder]), 第一个开查的源来取时算一次. 这部番记住的源 ([rememberedSourceOf]) 排最前、
         * 先拿搜索线程, 限流也排它到队首: 自动选源先只等它, 别的源再多也先查它 ([DevSwitches.searchRememberedFirst] 关时不管它).
         * 记住的源建会话时就开始读 ([rememberedSource]), 到这里最多再等 [REMEMBERED_SOURCE_TIMEOUT], 还没读到就照常排.
         */
        private val searchRanks: Deferred<Map<String, Int>> = CoroutineScope(flowContext).async(start = CoroutineStart.LAZY) {
            val remembered = rememberedSource?.let { lookup ->
                withTimeoutOrNull(REMEMBERED_SOURCE_TIMEOUT) { lookup.await() }
                    .also { PlayTimeline.mark("search_first", it ?: if (lookup.isCompleted) "none" else "timed out") }
            }
            if (remembered != null) searchLimiter?.prioritize(remembered)
            SourceStartOrder.of(mediaSourceResults, startTiers, first = remembered)
                .withIndex().associate { (rank, index) -> mediaSourceResults[index].instanceId to rank }
        }

        override val cumulativeResults: Flow<List<Media>> = kotlin.run {
            if (mediaSourceResults.isEmpty()) {
                return@run flowOfEmptyList()
            }
            SourceStartOrder.combineInOrder(mediaSourceResults.map { it.results }, SourceStartOrder.of(mediaSourceResults, startTiers)) { lists ->
                lists.asSequence().flatten().toList()
            }.map { list ->
                list.distinctBy { it.mediaId } // distinct globally by id, just to be safe
            }.flowOn(flowContext)
                .run {
                    if (currentAniBuildConfig.isDebug && ENABLE_WATCHDOG) {
                        flow {
                            cancellableCoroutineScope {
                                val watchdog = launch {
                                    while (true) {
                                        delay(2000)
                                        logger.info {
                                            val states = mediaSourceResults.map { it.state.value }
                                            "cumulativeResults is still being collected, states=$states"
                                        }
                                    }
                                }
                                collect { emit(it) }
                                watchdog.cancel()
                            }
                        }
                    } else {
                        this
                    }
                }.onCompletion {
                    if (it == null)
                        logger.error { "cumulativeResults is completed normally, however it shouldn't" }
                }
        }

        override val hasCompleted = if (mediaSourceResults.isEmpty()) {
            flowOf(CompletedConditions.AllCompleted)
        } else {
            combine(mediaSourceResults.map { it.state }) {
                val pairs = mediaSourceResults.groupBy { it.kind }.mapValues { results ->
                    val states = results.value.map { it.state }
                    when {
                        // 该类型数据源全部禁用时返回 null，如果返回 false 会导致 awaitCompletion 无法结束
                        states.all { it.value is MediaSourceFetchState.Disabled } -> null
                        states.all { it.value is MediaSourceFetchState.Completed || it.value is MediaSourceFetchState.Disabled } -> true
                        else -> false
                    }
                }
                CompletedConditions(
                    ImmutableEnumMap<MediaSourceKind, _> { kind ->
                        pairs[kind]
                    },
                )
            }.flowOn(flowContext)
        }

        override fun setFetchRequest(request: MediaFetchRequest) {
            if (request == overrideFetchRequest.value) {
                return
            }
            overrideFetchRequest.value = request
            restartSources(includeDisabled = false)
        }
    }

    override fun newSession(
        requestLazy: Flow<MediaFetchRequest>,
        flowContext: CoroutineContext
    ): MediaFetchSession {
        return MediaFetchSessionImpl(requestLazy, configProvider(), this.flowContext + flowContext)
    }

    private companion object {
        private val logger = logger<MediaSourceMediaFetcher>()
        private const val ENABLE_WATCHDOG = false

        /** 读条目记住的源最多等这么久, 读不出来就照常排, 不让各源开查跟着等 */
        private val REMEMBERED_SOURCE_TIMEOUT = 300.milliseconds
    }
}

data class CompletedConditions(
    private val values: EnumMap<MediaSourceKind, Boolean?>
) {
    fun allCompleted() = values.values.all { it ?: true }

    operator fun get(kind: MediaSourceKind): Boolean? = try {
        values[kind]
    } catch (e: NoSuchElementException) {
        null
    }

    companion object {
        val AllCompleted = CompletedConditions(
            ImmutableEnumMap { true },
        )
    }
}

/** Ordered updates crossing flatMapLatest's buffer before entering the shared result cache. */
private sealed interface FetchUpdate {
    val generation: Int

    data class Results(override val generation: Int, val results: List<Media>) : FetchUpdate
    data class Completed(val state: MediaSourceFetchState.Completed) : FetchUpdate {
        override val generation: Int get() = state.id
    }
}

/**
 * 用户在查询请求编辑器里改了当前集的集数时, 选择器按改后的集数匹配 (站点集数与 Bangumi 对不上时的修正手段).
 * 请求里的集数只对请求指向的那一集生效 (查询会话按条目共用).
 */
internal fun EpisodeInfo.withRequestedNumbers(request: MediaFetchRequest): EpisodeInfo {
    if (request.episodeId != episodeId.toString()) return this
    if (request.episodeSort == sort && request.episodeEp == ep) return this
    return copy(sort = request.episodeSort, ep = request.episodeEp)
}
