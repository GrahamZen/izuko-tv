/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.android.tv

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.tvprovider.media.tv.Channel
import androidx.tvprovider.media.tv.ChannelLogoUtils
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.preferredDisplayName
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.models.preference.TvContinueWatching
import me.him188.ani.app.data.models.subject.preferredDisplayName
import me.him188.ani.app.data.models.subject.tvPrefersTmdbText
import me.him188.ani.app.data.models.subject.tvUseOriginalTitle
import me.him188.ani.app.data.network.toTmdbLanguage
import me.him188.ani.app.data.repository.subject.SubjectNsfw
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.network.SubjectService
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.network.TrendsRepository
import me.him188.ani.app.data.network.tmdbStillHeroSizeUrl
import me.him188.ani.app.data.repository.player.EpisodePlayHistoryRepository
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.episode.EpisodeCompletionContext.mapAirDate
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.platform.perf.PerfTimeline
import me.him188.ani.app.ui.main.continueWatchingLandscapeImage
import me.him188.ani.app.ui.main.TvContinueWatchingNextSeasons
import me.him188.ani.app.ui.main.TvContinueWatchingPick
import me.him188.ani.app.ui.main.TvContinueWatchingSources
import me.him188.ani.app.ui.main.tvContinueWatchingPicks
import me.him188.ani.app.ui.main.tvContinueWatchingTicks
import me.him188.ani.app.ui.main.withWatchedHere
import me.him188.ani.app.ui.subject.collection.TvContinueWatchingLines
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.logging.error
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.core.Koin
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import androidx.compose.ui.text.intl.Locale as ComposeLocale

/**
 * 向安卓系统主屏 (Android TV / Google TV launcher) 写入预览频道内容:
 *
 * - 系统 "继续观看" (Watch Next) 行: 同探索页「继续观看」那一行 (设置「继续观看」, 见 TvContinueWatching): 在看的番 / 订了的番里有下一集能看的
 *   是竖海报, 订阅的下一集是那一集的横图 (TMDB 单集剧照, 没有就用整部背景图, 都没有退回竖海报; 看完了的番接上下一季); 都按播出日排 (见 tvContinueWatchingPicks,
 *   写成依次递减的 last_engagement 时刻). 有接着看的那一集的 (还没开始看的是第一集) 点了直接进播放器, 追平连载、看完的进详情页.
 *   接着看哪一集同 hero 与播放键 (见 TvContinueWatchingPick), 新的一集到点播出时当场换上 (只按本地的放送时刻重算, 见 tvContinueWatchingTicks).
 *   用户在这一行里移除一张卡 / 在频道卡片上「添加到接下来播放」改收藏还是订阅跟着设置「主屏操作」(见 TvPlayNextSync):
 *   收藏 = 移除标成搁置、添加标成在看; 订阅 = 移除取消订阅带出这张卡的那一部、添加照「订阅时默认」订阅. 移除的卡挡到它换了一集再写回去.
 * - 自建 "热门动画" 频道: 最近热门番剧 (探索页同款数据), 点了进条目详情页
 *
 * 跳转走 `ani://subjects/...` / `ani://episodes/...` 深链接 (见 ResolveEpisodeLinkUseCase).
 * 数据由系统 TvProvider 数据库保存并由 launcher 展示, 不需要 app 常驻.
 *
 * 卡片多宽由 launcher 按 `poster_art_aspect_ratio` 定: 卡高一样, 竖海报 2:3 是窄卡, 横图 16:9 是宽卡.
 *
 * 封面图由 launcher 自己下载, 走不了应用连 Bangumi 的线路: 应用经加密直连时 (大陆连不上官方) 官方图床 launcher 也连不上.
 * 所以 Bangumi 的封面按交给浏览器的规则换站 ([BangumiEndpointProvider.webLink], 加密直连时换到社区镜像), 线路一换
 * ([BangumiEndpointProvider.webMirrorRoot]) 各频道跟着重写. 只开着加密直连、没有别的可用线路时仍是官方地址.
 */
object TvHomeChannels {
    private val logger = logger<TvHomeChannels>()

    private const val CHANNEL_INTERNAL_ID = "animeko_trending"
    private const val CHANNEL_DISPLAY_NAME = "热门动画"
    private const val TRENDING_LIMIT = 15
    private const val WATCH_NEXT_LIMIT = 10
    private const val DESCRIPTION_MAX_LENGTH = 200

    /** 「接下来播放」这张表变了之后等多久再对一遍, 把我们自己重写时连着来的变化合成一次. */
    private val PLAY_NEXT_SETTLE = 500.milliseconds

    /** 下一集播出后多久内算「新集」. */
    private val NEW_EPISODE_WINDOW = 7.days

    /** 「继续观看」行按时间重算的间隔, 见 [collectWatchNext]. */
    private val TIME_RECHECK_INTERVAL = 15.minutes

    private val trendingUpdatedThisProcess = AtomicBoolean(false)

    /** 「继续观看」行与「接下来播放」的收集每进程只起一份, 见 [keepUpdated]. */
    private val watchNextStartedThisProcess = AtomicBoolean(false)

    /** 「接下来播放」的对账与「继续观看」行的重写都改这张表, 别让它们同时改同一批行. */
    private val watchNextMutex = Mutex()

    /**
     * 在 MainActivity 启动后调用, 非 TV 设备直接跳过.
     *
     * - 热门动画频道: 每进程对一次热门榜, 没变就不动 (内容一天也变不了几次, 见 [updateTrendingChannel]);
     * - 系统"继续观看"行: 只在进程启动时写一次的话, 用户在详情页把番标成"看过"之后, 主屏那一行
     *   还会挂着它直到下次冷启动. 它在应用退到后台时才写 (见 [collectWatchNext]), 所以跟着进程走, 不随 activity 结束:
     *   按返回退出时 activity 先销毁, 进程稍后才转入后台;
     * - 「今日更新」频道: 同样退到后台才取、才写, 一天一次 (见 [TvHomeTodayChannel]).
     */
    suspend fun keepUpdated(context: Context, koin: Koin) {
        if (!isTvDevice(context)) return
        // 系统主屏频道 (PreviewPrograms / WatchNextPrograms) 是 Android TV Oreo (API 26) 才有的,
        // 更低版本上 TvProvider 没有这些 URI, 直接跳过而不是让下面的 runCatching 吞一堆异常.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!withContext(Dispatchers.IO_) { hasTvProvider(context) }) {
            logger.info { "No TvProvider on this device, home channels skipped" }
            return
        }

        // 长期收集期间不拿着 activity: 只有弹添加频道确认框那一步需要它
        val appContext = context.applicationContext
        if (trendingUpdatedThisProcess.compareAndSet(false, true)) {
            runCatching { updateTrendingChannel(context, koin) }
                .onFailure { logger.error(it) { "Failed to update trending channel" } }
            // 线路换了封面跟着换站 (见类注释); 地址没变时 updateTrendingChannel 自己跳过, 所以收到当前值那一次也无妨
            ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.IO_) {
                koin.get<BangumiEndpointProvider>().webMirrorRoot.collect {
                    runCatching { updateTrendingChannel(appContext, koin) }
                        .onFailure {
                            if (it is CancellationException) throw it
                            logger.error(it) { "Failed to update trending channel" }
                        }
                }
            }
        }

        // 「今日更新」频道在这里建好 (第一次要弹添加频道确认框), 内容由它自己在后台按天重写
        val todayChannelId = runCatching { TvHomeTodayChannel.ensureChannel(context) }
            .onFailure { logger.error(it) { "Failed to create today channel" } }
            .getOrNull()

        val tmdb = koin.get<TmdbImageService>()
        val settingsRepository = koin.get<SettingsRepository>()
        if (watchNextStartedThisProcess.compareAndSet(false, true)) {
            // 两者共用一份 TvPlayNextSync: 它靠 beginRewrite / endRewrite 认出我们自己重写带来的变化
            val playNext = TvPlayNextSync(appContext, koin)
            ProcessLifecycleOwner.get().lifecycleScope.launch {
                launch { watchPlayNext(appContext, playNext) }
                collectWatchNext(appContext, koin, tmdb, settingsRepository, playNext)
            }
        }
        todayChannelId?.let { TvHomeTodayChannel.start(appContext, koin, it) }
    }

    /**
     * 进程在时盯着「接下来播放」这张表, 用户加卡 / 移除卡当场对到收藏 (见 [TvPlayNextSync]).
     * 我们自己重写一次会连着来二十来个变化, 合成一次, 过一会儿在锁里对一遍.
     */
    private suspend fun watchPlayNext(appContext: Context, playNext: TvPlayNextSync) {
        callbackFlow {
            val unregister = playNext.watch(appContext) { trySend(Unit) }
            awaitClose { unregister() }
        }.catch {
            // 系统不让监听时不当场对账, 每次重写前照样对一遍; 这里抛出去会带崩整个应用
            logger.error(it) { "Failed to watch Play Next" }
        }.conflate().collect {
            delay(PLAY_NEXT_SETTLE)
            runCatching {
                watchNextMutex.withLock {
                    withContext(Dispatchers.IO_) { playNext.apply(playNext.detect(ownWatchNextRows(appContext))) }
                }
            }.onFailure {
                if (it is CancellationException) throw it
                logger.error(it) { "Failed to check Play Next changes" }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun collectWatchNext(
        appContext: Context,
        koin: Koin,
        tmdb: TmdbImageService,
        settingsRepository: SettingsRepository,
        playNext: TvPlayNextSync,
    ) {
        val collections = koin.get<SubjectCollectionRepository>()
        val subscriptions = koin.get<SubscriptionReads>()
        // 放什么同探索页「继续观看」那一行 (设置「继续观看」; 「订阅」关着时照在看)
        val mode = combine(
            settingsRepository.themeSettings.flow.map { it.tvContinueWatching },
            subscriptions.settingsFlow.map { it.enabled },
        ) { setting, subscriptionsOn ->
            if (setting != TvContinueWatching.Doing && !subscriptionsOn) TvContinueWatching.Doing else setting
        }.distinctUntilChanged()
        val nextSeasons = TvContinueWatchingNextSeasons(collections, koin.get<SeriesGraphTableRepository>())
        val sources = mode.flatMapLatest { m ->
            val list = when (m) {
                TvContinueWatching.Doing ->
                    collections.mostRecentlyUpdatedSubjectCollectionsFlow(WATCH_NEXT_LIMIT, listOf(UnifiedCollectionType.DOING))
                        .map { TvContinueWatchingSources(it) }

                else -> {
                    // 并上本机记的看过 (同探索页, 见 TvContinueWatchingWatchedHere.kt)
                    val subscribed = subscriptions.subscriptionsFlow.map { it.keys }.distinctUntilChanged()
                        .flatMapLatest { ids -> collections.subjectCollectionsOfflineFlow(ids) }
                        .withWatchedHere(subscriptions.watchedHereFlow)
                    // 订阅的下一集那一种跨季 (同探索页, 见 TvContinueWatchingNextSeasons)
                    if (m == TvContinueWatching.NextEpisodes) {
                        nextSeasons.withNextSeasons(subscribed).combine(subscriptions.watchedHereFlow) { s, watched -> s.withWatchedHere(watched) }
                    } else {
                        subscribed.map { TvContinueWatchingSources(it) }
                    }
                }
            }
            list.map { m to it }
        }
        val entries = combine(
            sources,
            // NSFW 设置一变也重算 (见 toWatchNextEntry)
            SubjectNsfw.mode,
            // 接着看的那一集看到一半时, 卡片上的进度条取最后记下的进度
            koin.get<EpisodePlayHistoryRepository>().allHistoriesFlow,
            // 下一集播出、「新集」过期都只随时间变, 数据不动也要重算: 到这几部下一集播出的时刻就算 (只用本地的放送时刻, 不发请求),
            // 最长隔 TIME_RECHECK_INTERVAL
            sources.flatMapLatest { (_, s) -> tvContinueWatchingTicks(s.infos + s.nextSeasons.values, TIME_RECHECK_INTERVAL) },
            // 「显示原名」一改, 标题与集名跟着换
            settingsRepository.uiSettings.flow,
        ) { (m, sourcesNow), _, histories, now, ui ->
            val list = sourcesNow.infos
            val historyByEpisode = histories.associateBy { it.episodeId }
            val useOriginalTitle = tvUseOriginalTitle(ui.subjectAppearance.useOriginalTitle, Locale.getDefault().language)
            // 非中文界面没开「显示原名」: 看过的番用 TMDB 标题 (只查持久缓存, 不发请求; 同 SubjectInfo.tvTitle)
            val tmdbLanguage = ComposeLocale(Locale.getDefault().toLanguageTag()).toTmdbLanguage()
            val tmdbTitles = if (!ui.subjectAppearance.useOriginalTitle && tvPrefersTmdbText(tmdbLanguage)) {
                tmdb.peekCachedEpisodeStills((list + sourcesNow.nextSeasons.values).map { it.subjectId }, tmdbLanguage)
                    .mapNotNull { (id, stills) -> stills.subjectTitle?.let { id to it } }.toMap()
            } else {
                emptyMap()
            }
            // 简介前面写追更信息, 同探索页继续观看卡片的第二行 (每次现取文案, 跟着界面语言)
            val progressLines = TvContinueWatchingLines.load()
            // 选与排同探索页 (订阅那两种只放有下一集能看的); 主屏按 last_engagement 从新到旧排, 照这个先后写成依次递减的时刻
            // (播出时刻在前, 算不出的接在后面)
            val picks = tvContinueWatchingPicks(
                list, historyByEpisode, now, onlyWatchable = m != TvContinueWatching.Doing, nextSeasonOf = sourcesNow.nextSeasonOf,
            )
            var previous = Long.MAX_VALUE
            picks.mapNotNull { pick ->
                val info = pick.info
                pick.toWatchNextEntry(now, useOriginalTitle, tmdbTitles[info.subjectId], progressLines.of(info, now))
                    ?.let { entry ->
                        val engagement = minOf(pick.airedAt?.toEpochMilliseconds() ?: entry.lastEngagementTimeMillis, previous - 1)
                        previous = engagement
                        entry.copy(
                            lastEngagementTimeMillis = engagement,
                            landscape = m == TvContinueWatching.NextEpisodes,
                        ) to info
                    }
            }
        }
        // 封面按线路换站 (见类注释), 线路一换这一行跟着重写
        val endpoints = koin.get<BangumiEndpointProvider>()
        val routedEntries = combine(entries, endpoints.webMirrorRoot) { pairs, _ ->
            pairs.map { (entry, info) -> entry.copy(posterUri = endpoints.webLink(entry.posterUri)) to info }
        }
        // 这一行只在主屏露出来 (应用退到后台) 时看得到: 应用在前台时不算也不写, 退到后台按最新数据写一次.
        // 在前台照写的话, 播放中每分钟记一次进度就整行删了重插: 系统要拉起被杀掉的频道进程、主屏跟着重载这一行,
        // 内存紧的电视上正压在开播最忙的那十几秒.
        ProcessLifecycleOwner.get().lifecycle.currentStateFlow
            .map { it.isAtLeast(Lifecycle.State.STARTED) }
            .distinctUntilChanged()
            .flatMapLatest { foreground -> if (foreground) emptyFlow() else routedEntries }
            // 只比卡片真正用到的字段: 看一集、刷新一次都会让上游重新发射, 而那些变化与这一行无关;
            // 前后两次退到后台之间没变也不重写
            .distinctUntilChangedBy { pairs -> pairs.map { it.first } }
            .collectLatest { pairs ->
                runCatching {
                    // 调用方在主线程的 lifecycleScope 里
                    val cards = withContext(Dispatchers.IO_) {
                        pairs.map { (entry, info) ->
                            async {
                                val landscape = entry.episode?.takeIf { entry.landscape }?.let {
                                    tmdb.continueWatchingLandscapeImage(settingsRepository, info, it.episodeId, ::tmdbStillHeroSizeUrl)
                                }
                                WatchNextCard(entry, landscape)
                            }
                        }.awaitAll()
                    }
                    watchNextMutex.withLock {
                        withContext(Dispatchers.IO_) { writeWatchNext(appContext, cards, playNext) }
                    }
                }
                    .onFailure {
                        if (it is CancellationException) throw it
                        logger.error(it) { "Failed to update watch-next row" }
                    }
            }
    }

    private fun isTvDevice(context: Context): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    /**
     * 系统里有没有主屏频道与「接下来播放」用的 TvProvider. 有的电视 (如海信 VIDAA) 声明是 TV 却没有它:
     * 写频道报 `Unknown URL`, 监听「接下来播放」直接抛 SecurityException.
     */
    private fun hasTvProvider(context: Context): Boolean {
        val client = context.contentResolver.acquireContentProviderClient(TvContractCompat.AUTHORITY) ?: return false
        client.close()
        return true
    }

    /** 一张"继续观看"卡片除横图外的全部内容: 用它判断要不要重写这一行, 见 [keepUpdated]. */
    private data class WatchNextEntry(
        val subjectId: Int,
        val title: String,
        val description: String,
        val posterUri: String,
        val lastEngagementTimeMillis: Long,
        /** 有进度时要播的那一集; null = 还没看, 进详情页. */
        val episode: WatchNextEpisode?,
        /** 按 [episode] 画横图 (设置「继续观看」选了订阅的下一集); 否则竖海报. */
        val landscape: Boolean = false,
    ) {
        /** 卡上那一集: 分集 id, 0 = 进详情页的卡 (见 TvPlayNextSync.dismissed) */
        val episodeKey: Int get() = episode?.episodeId ?: 0
    }

    /** 有进度的条目接着看的那一集: 点了直接进播放器 (追平连载、下一集还没播时进详情页); 订阅的下一集那一种按它画横图. */
    private data class WatchNextEpisode(
        val episodeId: Int,
        val sort: EpisodeSort,
        val title: String,
        val link: String,
        /** WatchNextPrograms.WATCH_NEXT_TYPE_*. */
        val watchNextType: Int,
        /** 这一集看到一半时的位置与时长, 主屏画进度条; 没看过这一集为 null. */
        val positionMillis: Long?,
        val durationMillis: Long?,
    )

    /** 写进主屏的一张卡: [landscapeImageUri] 为 null 时 (不是横图那一种, 或 TMDB 没有横图) 画竖海报. */
    private data class WatchNextCard(
        val entry: WatchNextEntry,
        val landscapeImageUri: String?,
    )

    /**
     * 没有海报的条目不写进主屏 (卡片会是一块空白). NSFW 作品在设置不是「显示」时也不写: 主屏是系统画的, 打不了码 (见 SubjectNsfw).
     * 接着看的那一集同探索页那一行与 hero ([TvContinueWatchingPick.episode]): 有就点了直接进播放器, 看到一半写 CONTINUE + 进度,
     * 最近 [NEW_EPISODE_WINDOW] 内播出的标成「新集」(WATCH_NEXT_TYPE_NEW); 没有 (追平、看完) 的进详情页. 排序时间由调用方按播出日写.
     *
     * @param tmdbTitle 非中文界面没开「显示原名」时的 TMDB 标题 (见 SubjectInfo.tvTitle); null 时按 [useOriginalTitle] 取 Bangumi 的.
     * @param progressLine 追更信息 (见 TvContinueWatchingLines), 写在简介前面; null = 只写简介.
     */
    private fun TvContinueWatchingPick.toWatchNextEntry(
        now: Instant,
        useOriginalTitle: Boolean,
        tmdbTitle: String?,
        progressLine: String?,
    ): WatchNextEntry? {
        val subject = info.subjectInfo
        if (subject.imageLarge.isBlank()) return null
        if (SubjectNsfw.modeOf(subject.subjectId) != NsfwMode.DISPLAY) return null
        val episode = episode?.let { target ->
            val airedAt = info.recurrence.mapAirDate(target.episodeInfo.airDate)
            val isNew = resume == null && airedAt != null && airedAt <= now && now - airedAt <= NEW_EPISODE_WINDOW
            target.toWatchNextEpisode(
                link = episodeDeepLink(subject.subjectId, target, info.episodes),
                watchNextType = when {
                    resume != null -> TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                    isNew -> TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEW
                    else -> TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                },
                resume = resume,
                useOriginalTitle = useOriginalTitle,
            )
        }
        return WatchNextEntry(
            subjectId = subject.subjectId,
            title = tmdbTitle ?: subject.preferredDisplayName(useOriginalTitle),
            description = listOfNotNull(progressLine, formatDescription(subject.summary).ifEmpty { null })
                .joinToString(" · ").take(DESCRIPTION_MAX_LENGTH),
            posterUri = subject.imageLarge,
            lastEngagementTimeMillis = info.lastUpdated,
            episode = episode,
        )
    }

    private fun EpisodeCollectionInfo.toWatchNextEpisode(
        link: String,
        watchNextType: Int,
        resume: EpisodeHistory?,
        useOriginalTitle: Boolean,
    ) =
        WatchNextEpisode(
            episodeId = episodeId,
            sort = episodeInfo.sort,
            title = episodeInfo.preferredDisplayName(useOriginalTitle),
            link = link,
            watchNextType = watchNextType,
            positionMillis = resume?.positionMillis,
            durationMillis = resume?.durationMillis?.takeIf { it > 0 },
        )

    /**
     * 本应用名下的「接下来播放」行 (TvProvider 只返回本应用写的, 含系统替用户复制进来的).
     * 系统查询没给结果时为 null: 读不出不等于这一行空了, 调用方这一轮不对账、不重写 (见 [TvPlayNextSync.detect]).
     */
    private fun ownWatchNextRows(context: Context): List<WatchNextProgram>? {
        val rows = context.contentResolver.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, null, null, null, null)?.use { cursor ->
            buildList { while (cursor.moveToNext()) add(WatchNextProgram.fromCursor(cursor)) }
        }
        if (rows == null) logger.warn { "Play Next: the watch-next row could not be read, skipped this round" }
        return rows
    }

    /**
     * 系统"继续观看"行: 全量重写为 [cards] (先删本 app 写过的行再插入, 免去 diff).
     * TvProvider 查询只会返回本 app 写入的行, 不会误删其他 app 的数据.
     *
     * 先对一遍用户的操作 ([TvPlayNextSync]): 移除过的卡挡到它换了一集再写 (见 [TvPlayNextSync.dismissed]); 用户在频道卡片上「添加到接下来播放」
     * 时系统复制进来的卡 (类型 WATCHLIST, 我们自己不写这种) 留着, 除非这部已经在要写的卡里 (标成在看 / 订阅后由我们按集画的那张替掉);
     * 这一行是别的用户写的时连手动卡一起删 (那是别人加的, 留着会算成当前用户加的).
     * 读不出这一行时这一轮不对账也不重写 (删不掉旧的, 也分不出哪些是用户移除的), 记录留着, 下次退到后台或这一行要放的变了再写.
     */
    private fun writeWatchNext(context: Context, cards: List<WatchNextCard>, playNext: TvPlayNextSync) {
        PerfTimeline.mark("后台任务", "写主屏「继续观看」")
        val resolver = context.contentResolver
        val existing = ownWatchNextRows(context) ?: return
        val changes = playNext.detect(existing)
        playNext.apply(changes)
        val dismissed = playNext.dismissed(cards.associate { it.entry.subjectId to it.entry.episodeKey })
        val toWrite = cards.filterNot { it.entry.subjectId in changes.removed || it.entry.subjectId in dismissed }
        val cardSubjects = toWrite.mapTo(HashSet()) { it.entry.subjectId }
        playNext.beginRewrite()
        for (row in existing) {
            if (!changes.foreign && row.watchNextType == TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST &&
                subjectIdOf(row.intentUri, row.internalProviderId) !in cardSubjects
            ) {
                continue
            }
            if (row.watchNextType == TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST) playNext.forgetManual(row.id)
            resolver.delete(TvContractCompat.buildWatchNextProgramUri(row.id), null, null)
        }

        val written = HashMap<Long, Int>()
        for ((entry, landscapeImageUri) in toWrite) {
            val episode = entry.episode
            val builder = WatchNextProgram.Builder()
                .setType(TvContractCompat.WatchNextPrograms.TYPE_TV_SERIES)
                .setWatchNextType(episode?.watchNextType ?: TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                .setLastEngagementTimeUtcMillis(entry.lastEngagementTimeMillis)
                .setTitle(entry.title)
                .setDescription(entry.description)
                .setIntentUri(episode?.link?.let(Uri::parse) ?: subjectDeepLink(entry.subjectId))
                .setInternalProviderId(entry.subjectId.toString())
            if (landscapeImageUri != null) {
                builder.setPosterArtUri(Uri.parse(landscapeImageUri))
                    .setPosterArtAspectRatio(TvContractCompat.WatchNextPrograms.ASPECT_RATIO_16_9)
            } else {
                builder.setPosterArtUri(Uri.parse(entry.posterUri))
                    .setPosterArtAspectRatio(TvContractCompat.WatchNextPrograms.ASPECT_RATIO_2_3)
            }
            if (episode != null) {
                builder.setEpisodeTitle(episode.title)
                val sort = episode.sort
                if (sort is EpisodeSort.Normal) builder.setEpisodeNumber(sort.plainNumber(), sort.number.toInt())
                if (episode.positionMillis != null && episode.durationMillis != null) {
                    builder.setLastPlaybackPositionMillis(episode.positionMillis.toInt())
                        .setDurationMillis(episode.durationMillis.toInt())
                }
            }
            resolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, builder.build().toContentValues())
                ?.let { written[ContentUris.parseId(it)] = entry.subjectId }
        }
        playNext.endRewrite(
            written,
            episodes = toWrite.associate { it.entry.subjectId to it.entry.episodeKey },
        )
        logger.info {
            val images = imageHosts(toWrite.map { (entry, landscapeImageUri) -> landscapeImageUri ?: entry.posterUri })
            "Watch-next row updated (${toWrite.size}, images on $images): " + toWrite.joinToString { (entry, landscapeImageUri) ->
                val isNew = entry.episode?.watchNextType == TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEW
                "${entry.subjectId} ${if (landscapeImageUri != null) "16:9" else "2:3"}${if (isNew) " new" else ""} ${entry.episode?.link ?: "details"}"
            }
        }
    }

    /**
     * 直接进播放器的链接. 优先 `ani://subjects/<条目>?ep=<集号>`: 按本地分集表解析, 不发网络请求;
     * 集号对不上唯一一集正片时 (没有集号 / 重号 / 不是正片) 用 `ani://episodes/<分集>`, 那条要先问 Bangumi 这一集属于哪个条目.
     */
    private fun episodeDeepLink(subjectId: Int, episode: EpisodeCollectionInfo, episodes: List<EpisodeCollectionInfo>): String {
        val ep = episode.episodeInfo.ep
        if (ep is EpisodeSort.Normal && ep.number > 0 &&
            episodes.singleOrNull { it.episodeInfo.type == EpisodeType.MainStory && it.episodeInfo.ep == ep }?.episodeId == episode.episodeId
        ) {
            return "ani://subjects/$subjectId?ep=${ep.plainNumber()}"
        }
        return "ani://episodes/${episode.episodeId}"
    }

    /**
     * 自建"热门动画"预览频道: 全量重写 (先删本频道旧节目再插入, 免去 diff).
     *
     * 热门列表只有海报和名字, 简介要逐个取条目. 频道里上次写的节目 (TvProvider 存着, 含简介) 就是现成的:
     * 热门榜没变 (同样的番、同样的顺序、标题与海报) 就整个跳过 —— 简介是空的也不重取: Bangumi 上本来就没写简介的
     * (刚公布的续作常这样) 取了还是空; 偶尔上次没取到的, 等热门榜变了跟新上榜的一起补. 变了的话已有的番照用存着的简介,
     * 只给新上榜的 (或简介是空的) 去取.
     */
    private suspend fun updateTrendingChannel(context: Context, koin: Koin) {
        // NSFW 作品在设置不是「显示」时不放 (主屏打不了码, 见 SubjectNsfw); 没有海报的不放 (卡片会是一块空白)
        val trending = koin.get<TrendsRepository>().getTrendsInfo().subjects
            .filter { SubjectNsfw.modeOf(it.bangumiId) == NsfwMode.DISPLAY }
            .take(TRENDING_LIMIT)
            .filter { it.imageLarge.isNotBlank() }
        if (trending.isEmpty()) return

        val resolver = context.contentResolver
        val channelId = ensureChannel(context, CHANNEL_INTERNAL_ID, CHANNEL_DISPLAY_NAME)
        val existing = trendingPrograms(context, channelId)
        val descriptions = existing.associate { it.subjectId to it.description }
        val endpoints = koin.get<BangumiEndpointProvider>()
        val wanted = trending.map {
            TrendingProgram(it.bangumiId, it.nameCn, endpoints.webLink(it.imageLarge), descriptions[it.bangumiId].orEmpty())
        }
        if (wanted.map { it.withoutDescription() } == existing.map { it.withoutDescription() }) {
            logger.info { "Trending channel unchanged (${wanted.size} programs), skipped" }
            return
        }

        // 简介: 频道里有的照用, 没有的从服务器补 (失败留空, 不影响卡片展示, 下次再补)
        val subjectService = koin.get<SubjectService>()
        val missing = wanted.filter { it.description.isEmpty() }
        val fetched = coroutineScope {
            missing.map { program ->
                async {
                    program.subjectId to runCatching { subjectService.getSubjectCollection(program.subjectId)?.summary }
                        .getOrNull().orEmpty().let(::formatDescription)
                }
            }.map { it.await() }
        }.toMap()

        resolver.query(TvContractCompat.PreviewPrograms.CONTENT_URI, null, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val program = PreviewProgram.fromCursor(cursor)
                if (program.channelId == channelId) {
                    resolver.delete(TvContractCompat.buildPreviewProgramUri(program.id), null, null)
                }
            }
        }

        var inserted = 0
        wanted.forEachIndexed { index, subject ->
            val program = PreviewProgram.Builder()
                .setChannelId(channelId)
                .setType(TvContractCompat.PreviewPrograms.TYPE_TV_SERIES)
                .setTitle(subject.title)
                .setDescription(fetched[subject.subjectId] ?: subject.description)
                .setPosterArtUri(Uri.parse(subject.posterUri))
                .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
                .setIntentUri(subjectDeepLink(subject.subjectId))
                .setInternalProviderId(subject.subjectId.toString())
                // launcher 按 weight 降序排, 保持热门榜原始顺序
                .setWeight(wanted.size - index)
                .build()
            resolver.insert(TvContractCompat.PreviewPrograms.CONTENT_URI, program.toContentValues())
            inserted++
        }
        logger.info {
            "Trending channel updated: $inserted programs (fetched ${missing.size} summaries, " +
                    "images on ${imageHosts(wanted.map { it.posterUri })})"
        }
    }

    /** "热门动画"频道里的一个节目; [description] 已按 [formatDescription] 截好, 没有为空. */
    private data class TrendingProgram(
        val subjectId: Int,
        val title: String,
        val posterUri: String,
        val description: String,
    ) {
        /** 比较热门榜有没有变时不看简介, 见 [updateTrendingChannel]. */
        fun withoutDescription() = copy(description = "")
    }

    /** 频道里现有的节目, 按 launcher 的顺序 (weight 降序). */
    private fun trendingPrograms(context: Context, channelId: Long): List<TrendingProgram> {
        val programs = ArrayList<Pair<Int, TrendingProgram>>()
        context.contentResolver.query(TvContractCompat.PreviewPrograms.CONTENT_URI, null, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val program = PreviewProgram.fromCursor(cursor)
                if (program.channelId != channelId) continue
                val subjectId = program.internalProviderId?.toIntOrNull() ?: continue
                programs += program.weight to TrendingProgram(
                    subjectId,
                    program.title.orEmpty(),
                    program.posterArtUri?.toString().orEmpty(),
                    program.description.orEmpty(),
                )
            }
        }
        return programs.sortedByDescending { it.first }.map { it.second }
    }

    /**
     * 查找或创建本 app 的一个预览频道 (按 [internalId] 认), 返回频道 id. 新建时请求 launcher 显示它 (系统弹确认框, 要 activity 的 context).
     */
    internal fun ensureChannel(context: Context, internalId: String, displayName: String): Long {
        val resolver = context.contentResolver
        resolver.query(TvContractCompat.Channels.CONTENT_URI, null, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val channel = Channel.fromCursor(cursor)
                if (channel.internalProviderId == internalId) return channel.id
            }
        }

        val channel = Channel.Builder()
            .setType(TvContractCompat.Channels.TYPE_PREVIEW)
            .setDisplayName(displayName)
            .setInternalProviderId(internalId)
            .setAppLinkIntentUri(Uri.parse("ani://subjects"))
            .build()
        val uri = requireNotNull(
            resolver.insert(TvContractCompat.Channels.CONTENT_URI, channel.toContentValues()),
        ) { "Failed to insert TV channel" }
        val channelId = ContentUris.parseId(uri)

        runCatching {
            ChannelLogoUtils.storeChannelLogo(
                context, channelId,
                context.packageManager.getApplicationIcon(context.packageName).toBitmap(),
            )
        }.onFailure { logger.error(it) { "Failed to store channel logo" } }

        // 请求 launcher 显示该频道 (系统会弹确认对话框). 失败不致命:
        // 用户仍可在主屏"自定义频道"里手动打开
        runCatching { TvContractCompat.requestChannelBrowsable(context, channelId) }
            .onFailure { logger.error(it) { "Failed to request channel browsable" } }
        return channelId
    }

    internal fun subjectDeepLink(subjectId: Int): Uri = Uri.parse("ani://subjects/$subjectId")

    /** 日志用: 卡片的图在哪些域名上 (launcher 下不下得到, 见类注释). */
    internal fun imageHosts(uris: List<String>): String = uris.mapNotNull { Uri.parse(it).host }.distinct().joinToString()

    internal fun formatDescription(summary: String): String {
        return summary.replace('\n', ' ').trim().take(DESCRIPTION_MAX_LENGTH)
    }
}

/** 集号写成 `5` / `5.5` (`toString` 会补零成 `05`). */
internal fun EpisodeSort.Normal.plainNumber(): String =
    if (number % 1f == 0f) number.toInt().toString() else number.toString()
