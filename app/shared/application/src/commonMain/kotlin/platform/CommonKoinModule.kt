/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.platform

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import me.him188.ani.app.data.models.feedback.FeedbackDevice
import me.him188.ani.app.data.models.preference.BangumiMirrorHosts
import me.him188.ani.app.data.models.preference.LowRamDevice
import me.him188.ani.app.data.models.preference.PikPakConfig
import me.him188.ani.app.data.network.AniEpisodeCommentService
import me.him188.ani.app.data.network.AniSubjectSearchService
import me.him188.ani.app.data.network.BangumiBangumiCommentServiceImpl
import me.him188.ani.app.data.network.BangumiCommentService
import me.him188.ani.app.data.network.BangumiRelatedPeopleService
import me.him188.ani.app.data.network.BangumiStatusPage
import me.him188.ani.app.data.network.BangumiSummaryService
import me.him188.ani.app.data.network.DoublePremiereTableRepository
import me.him188.ani.app.data.network.EpisodeService
import me.him188.ani.app.data.network.EpisodeServiceImpl
import me.him188.ani.app.data.network.GitHubDownloadMirrors
import me.him188.ani.app.data.network.RemoteAppConfigRepository
import me.him188.ani.app.data.network.SealedNoticesRepository
import me.him188.ani.app.data.network.RemoteSubjectService
import me.him188.ani.app.data.network.RecommendationCatalogRepository
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.network.SubjectRecommendationsCache
import me.him188.ani.app.data.network.FeedbackTicketEndpoints
import me.him188.ani.app.data.network.FeedbackTicketService
import me.him188.ani.app.data.network.SubjectFeedbackService
import me.him188.ani.app.data.network.SubjectSeriesIndexService
import me.him188.ani.app.data.network.SubjectService
import me.him188.ani.app.data.network.TmdbImageEndpoints
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.network.TmdbSubjectMapRepository
import me.him188.ani.app.data.network.TrendsRepository
import me.him188.ani.app.data.network.schedule.BangumiScheduleSource
import me.him188.ani.app.data.network.schedule.siteTimes
import me.him188.ani.app.data.persistent.dataStores
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.data.persistent.database.withAniUpgradePolicy
import me.him188.ani.app.data.persistent.database.DeviceAniDatabase
import me.him188.ani.app.data.persistent.database.SelfRatingTagsRepair
import me.him188.ani.app.data.persistent.database.createDatabaseBuilder
import me.him188.ani.app.data.persistent.database.forRoomQueries
import me.him188.ani.app.data.persistent.database.databaseFile
import me.him188.ani.app.data.repository.episode.EpisodeCollectionRepository
import me.him188.ani.app.data.repository.episode.EpisodeSubjectRepository
import me.him188.ani.app.data.repository.episode.EpisodeCollectionSyncer
import me.him188.ani.app.data.repository.feedback.FeedbackRecordRepository
import me.him188.ani.app.data.repository.media.MediaSourceSaves
import me.him188.ani.app.data.repository.media.PlaybackLineageRepository
import me.him188.ani.app.domain.episode.EpisodeTimeHints
import me.him188.ani.app.domain.foundation.SeparateConnectionsFeatureHandler
import me.him188.ani.app.domain.foundation.separateConnectionLanes
import me.him188.ani.app.domain.media.continuation.BorrowedLineages
import me.him188.ani.app.domain.media.continuation.EpisodeCacheRecords
import me.him188.ani.app.data.repository.media.MediaSourceSubscriptionRepository
import me.him188.ani.app.domain.feedback.FeedbackTickets
import me.him188.ani.app.domain.foundation.CloudflareServiceTransport
import me.him188.ani.app.domain.media.continuation.SubjectSourceTable
import me.him188.ani.app.domain.mediasource.profile.SourceProfiles
import me.him188.ani.app.domain.mediasource.search.AnimeNames
import me.him188.ani.app.domain.mediasource.subscription.BundledSubscriptions
import me.him188.ani.app.data.repository.repositoryModules
import me.him188.ani.app.data.repository.subject.BroadcastTimesSync
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.subject.SubjectNsfw
import me.him188.ani.app.data.repository.torrent.TrackerSubscriptionRepository
import me.him188.ani.app.data.repository.torrent.peer.PeerFilterSubscriptionRepository
import me.him188.ani.app.data.repository.user.AccessTokenSession
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.data.repository.user.UserRepository
import me.him188.ani.app.data.repository.user.TokenRepository
import me.him188.ani.app.domain.comment.BangumiWebCommentPoster
import me.him188.ani.app.domain.foundation.AlternativeEndpointsFeature
import me.him188.ani.app.domain.foundation.AlternativeEndpointsFeatureHandler
import me.him188.ani.app.domain.foundation.BangumiEchAddressList
import me.him188.ani.app.domain.foundation.BangumiEchDohList
import me.him188.ani.app.domain.foundation.BangumiEchConfig
import me.him188.ani.app.domain.foundation.BangumiEchFeature
import me.him188.ani.app.domain.foundation.BangumiEchFeatureHandler
import me.him188.ani.app.domain.foundation.BangumiEchTransport
import me.him188.ani.app.domain.foundation.BangumiEndpointProvider
import me.him188.ani.app.domain.foundation.BangumiOriginProbe
import me.him188.ani.app.domain.foundation.BangumiOutageNotices
import me.him188.ani.app.domain.foundation.BangumiOutageWatch
import me.him188.ani.app.domain.foundation.BangumiMirrorListRepository
import me.him188.ani.app.domain.foundation.BangumiRoute
import me.him188.ani.app.domain.foundation.BangumiRoutingFeature
import me.him188.ani.app.domain.foundation.BangumiRouteStats
import me.him188.ani.app.domain.foundation.BangumiRoutingFeatureHandler
import me.him188.ani.app.domain.foundation.ConvertSendCountExceedExceptionFeature
import me.him188.ani.app.domain.foundation.ConvertSendCountExceedExceptionFeatureHandler
import me.him188.ani.app.domain.foundation.CookieJarFeatureHandler
import me.him188.ani.app.domain.foundation.DefaultHttpClientProvider
import me.him188.ani.app.domain.foundation.DefaultHttpClientProvider.HoldingInstanceMatrix
import me.him188.ani.app.domain.foundation.DefaultVersionExpiryService
import me.him188.ani.app.domain.foundation.DeviceBrowserUserAgentHolder
import me.him188.ani.app.domain.foundation.DistributionChannelFeatureHandler
import me.him188.ani.app.domain.foundation.GlobalHttpEventBus
import me.him188.ani.app.domain.foundation.GlobalHttpEvents
import me.him188.ani.app.domain.foundation.HttpClientProvider
import me.him188.ani.app.domain.foundation.MaxRequestsPerHostFeatureHandler
import me.him188.ani.app.domain.foundation.RepoFileUpdates
import me.him188.ani.app.domain.foundation.RepoHostedListFile
import me.him188.ani.app.domain.foundation.SourcePageCacheFeatureHandler
import me.him188.ani.app.domain.foundation.ScopedHttpClientUserAgent
import me.him188.ani.app.domain.foundation.ServerListFeature
import me.him188.ani.app.domain.foundation.ServerListFeatureConfig
import me.him188.ani.app.domain.foundation.SseFeatureHandler
import me.him188.ani.app.domain.notice.Notices
import me.him188.ani.app.domain.notice.profileNoticeLog
import me.him188.ani.app.domain.notice.profileNoticesFile
import me.him188.ani.app.domain.together.TogetherWebSocketsFeatureHandler
import me.him188.ani.app.domain.foundation.UseBangumiTokenFeatureHandler
import me.him188.ani.app.domain.foundation.UserAgentFeature
import me.him188.ani.app.domain.foundation.UserAgentFeatureHandler
import me.him188.ani.app.domain.foundation.VersionExpiryFeatureHandler
import me.him188.ani.app.domain.foundation.VersionExpiryService
import me.him188.ani.app.domain.foundation.WebSourceIdentityFeatureHandler
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.foundation.withValue
import me.him188.ani.app.domain.media.cache.PikPakWebM3uCacheMigration
import me.him188.ani.app.domain.media.cache.engine.AlwaysUseTorrentEngineAccess
import me.him188.ani.app.domain.media.cache.engine.HttpMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.KtorPersistentHttpDownloader
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.engine.PlaybackYieldingGate
import me.him188.ani.app.domain.media.cache.engine.TorrentFileListing
import me.him188.ani.app.domain.media.cache.engine.TorrentMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.cacheMaxGlobalSegments
import me.him188.ani.app.domain.media.cache.engine.cacheMinStartSegments
import me.him188.ani.app.domain.media.cache.engine.createCacheDownloadDispatcher
import me.him188.ani.app.domain.media.cache.storage.HttpMediaCacheStorage
import me.him188.ani.app.domain.media.cache.storage.MediaSaveDirProvider
import me.him188.ani.app.domain.media.cache.storage.TorrentMediaCacheStorage
import me.him188.ani.app.domain.media.download.DownloadOperations
import me.him188.ani.app.domain.media.download.DownloadSpaceGuard
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.supervisor.downloadSupervisorModule
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.fetch.MediaSourceManagerImpl
import me.him188.ani.app.domain.media.player.PlaybackActivity
import me.him188.ani.app.domain.media.query.queryCenterModule
import me.him188.ani.app.domain.mediasource.codec.MediaSourceCodecManager
import me.him188.ani.app.data.repository.media.MediaSourceInstanceRepository
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareIndexFileStore
import me.him188.ani.app.domain.mediasource.clouddrive.LegacyPreferences
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscriptionRequesterImpl
import me.him188.ani.app.domain.mediasource.subscription.MediaSourceSubscriptionUpdater
import me.him188.ani.app.domain.mediasource.web.PageEvaluator
import me.him188.ani.app.domain.mediasource.web.captcha.BrowserImageCaptchaSolver
import me.him188.ani.app.domain.mediasource.web.captcha.CaptchaBrowserFactory
import me.him188.ani.app.domain.mediasource.web.captcha.ImageCaptchaRecognizer
import me.him188.ani.app.domain.mediasource.web.captcha.MacCmsImageCaptchaSolver
import me.him188.ani.app.domain.mediasource.web.captcha.WebSessionManager
import me.him188.ani.app.domain.mediasource.web.captcha.WebSourceCookieJar
import me.him188.ani.app.domain.mediasource.web.captcha.WebSourceIdentityRegistry
import me.him188.ani.app.domain.profile.AccountCollectionsDownload
import me.him188.ani.app.domain.profile.LocalProfileConversion
import me.him188.ani.app.domain.profile.LocalProfileImporter
import me.him188.ani.app.domain.profile.ProfileArchiver
import me.him188.ani.app.domain.profile.SelfCollectionRecords
import me.him188.ani.app.domain.profile.UserProfile
import me.him188.ani.app.domain.profile.UserProfileManager
import me.him188.ani.app.domain.profile.UserProfileRegistry
import me.him188.ani.app.domain.profile.UserProfileSeeder
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.profile.fetchAllCollectedSubjectIds
import me.him188.ani.app.domain.session.BangumiSessionRefresher
import me.him188.ani.app.domain.session.SessionManager
import me.him188.ani.app.domain.session.SessionStateProvider
import me.him188.ani.app.domain.session.canAccessBangumiApiNow
import me.him188.ani.app.domain.session.auth.BangumiOAuthClient
import me.him188.ani.app.domain.session.auth.BangumiOAuthManager
import me.him188.ani.app.domain.session.auth.BangumiOAuthRelayClient
import me.him188.ani.app.domain.session.auth.BangumiWebCookies
import me.him188.ani.app.domain.session.auth.BangumiWebLogin
import me.him188.ani.app.domain.session.auth.bangumiWebCookies
import me.him188.ani.app.domain.session.auth.createBangumiWebLoginClient
import me.him188.ani.app.domain.session.auth.webLoginSites
import me.him188.ani.app.domain.settings.ProxyProvider
import me.him188.ani.app.domain.settings.SettingAdjustment
import me.him188.ani.app.domain.settings.SettingAdjustmentChoice
import me.him188.ani.app.domain.settings.SettingAdjustments
import me.him188.ani.app.domain.settings.SettingsBasedProxyProvider
import me.him188.ani.app.domain.subscription.subscriptionProfileFile
import me.him188.ani.app.domain.torrent.TorrentEngineType
import me.him188.ani.app.domain.torrent.TorrentManager
import me.him188.ani.app.domain.torrent.engines.PikPakEngine
import me.him188.ani.app.domain.update.UpdateManager
import me.him188.ani.app.domain.usecase.useCaseModules
import me.him188.ani.app.domain.subscription.schedule.startSubscriptions
import me.him188.ani.app.domain.subscription.schedule.subscriptionModule
import me.him188.ani.app.domain.tvremote.TvRemoteLink
import me.him188.ani.app.domain.tvremote.downloadSources
import me.him188.ani.app.platform.AppRestarter
import me.him188.ani.app.platform.recoveries
import me.him188.ani.app.ui.subject.details.state.DefaultSubjectDetailsStateFactory
import me.him188.ani.app.ui.subject.details.state.SubjectDetailsStateFactory
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.datasources.bangumi.BangumiApiProvider
import me.him188.ani.datasources.bangumi.BangumiClient
import me.him188.ani.datasources.bangumi.BangumiClientImpl
import me.him188.ani.torrent.pikpak.PikPakCredentials
import me.him188.ani.torrent.pikpak.PikPakSessionStoreAdapter
import me.him188.ani.utils.coroutines.IO_
import me.him188.ani.utils.coroutines.childScope
import me.him188.ani.utils.coroutines.childScopeContext
import me.him188.ani.utils.coroutines.flows.FailedReadRetry
import me.him188.ani.utils.httpdownloader.HttpDownloader
import me.him188.ani.utils.httpdownloader.downloaderRequestsPerHost
import me.him188.ani.utils.io.delete
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.logging.warn
import org.koin.core.KoinApplication
import org.koin.core.scope.Scope
import org.koin.dsl.module
import me.him188.ani.app.data.repository.subjectRewatchFile

private val Scope.client get() = get<BangumiClient>()
private val Scope.database get() = get<AniDatabase>()
/** 缓存索引那几张表只从整机库取, 见 [DeviceAniDatabase]. */
private val Scope.deviceDatabase get() = get<DeviceAniDatabase>().database
private val Scope.settingsRepository get() = get<SettingsRepository>()
private val Scope.bangumiApiProvider get() = get<BangumiApiProvider>()

/**
 * 各端共享的 Koin 装配，默认包含完整缓存/BT 模块。
 *
 * [enableMediaCache] 为 false 时只绑定空存储的 [MediaDownloadManager]，不注册 [HttpDownloader]。
 */
fun KoinApplication.getCommonKoinModule(
    getContext: () -> Context,
    coroutineScope: CoroutineScope,
    enableMediaCache: Boolean = true,
) = listOf(
    useCaseModules(),
    repositoryModules(getContext, coroutineScope),
    queryCenterModule(getContext, coroutineScope),
    downloadSupervisorModule(getContext, coroutineScope) { mediaCacheLocations() },
    otherModules(getContext, coroutineScope, enableMediaCache),
    subscriptionModule(getContext, coroutineScope),
)

private fun KoinApplication.otherModules(
    getContext: () -> Context,
    coroutineScope: CoroutineScope,
    enableMediaCache: Boolean,
) = module {
    // Application services
    single<ProxyProvider> { SettingsBasedProxyProvider(get(), coroutineScope) }
    single<SessionManager> {
        SessionManager(
            tokenRepository = get(),
            coroutineScope = coroutineScope,
            // 刷新走 bangumi 自己的 refresh_token; 它的 accessToken 只有 7 天
            refreshSession = BangumiSessionRefresher({ get<BangumiOAuthClient>() }, { get<BangumiOAuthRelayClient>() }),
            beforeNewLogin = {
                database.subjectCollection().resetAllLastFetched()
                database.episodeCollection().resetAllLastFetched()
            },
        )
    }
    single<BangumiOAuthClient> {
        // 换 token 这一步**不能带 bangumi token** (给 bgm.tv 的 Authorization 头是另一回事),
        // 所以要一个不装 UseBangumiTokenFeature 的裸客户端
        BangumiOAuthClient(get<HttpClientProvider>().get())
    }
    single<BangumiOAuthRelayClient> { BangumiOAuthRelayClient(get<HttpClientProvider>().get()) }
    single<BangumiOAuthManager> {
        BangumiOAuthManager(
            client = get(),
            sessionManager = get(),
            browserFactory = get(),
            scope = coroutineScope,
            trustedMirrorRoot = { get<BangumiEndpointProvider>().trustedMirrorRoot.value },
            // 多人共用时内置浏览器里可能还登着上一个人的 bgm 账号
            clearWebLoginBeforeInAppBrowser = { UserProfiles.registry.state.value.profiles.size > 1 },
            relay = get(),
        )
    }
    single<BangumiWebLogin> {
        BangumiWebLogin(
            newClient = { userAgent ->
                createBangumiWebLoginClient(get<ProxyProvider>().proxy.first(), getOrNull<BangumiEchTransport>(), userAgent)
            },
            routing = { get<BangumiEndpointProvider>().routing.first() },
            recover = { route, cause -> route == BangumiRoute.Ech && getOrNull<BangumiEchTransport>()?.recover(cause) == true },
            tokenName = "${BangumiWebLogin.TOKEN_NAME} · ${getContext().deviceLabel()}",
            currentToken = { (get<TokenRepository>().session.first() as? AccessTokenSession)?.tokens?.bangumiAccessToken },
            saveWebCookies = { get<TokenRepository>().setBangumiWeb(it) },
            scope = coroutineScope,
        )
    }
    // 单集吐槽走 Bangumi 网站的评论框, 带着网页登录: 先用账号密码登录时存下的, 再看应用内浏览器里有没有登着
    single<BangumiWebCommentPoster> {
        BangumiWebCommentPoster(
            newClient = { userAgent ->
                createBangumiWebLoginClient(get<ProxyProvider>().proxy.first(), getOrNull<BangumiEchTransport>(), userAgent)
            },
            routing = { get<BangumiEndpointProvider>().routing.first() },
            recover = { route, cause -> route == BangumiRoute.Ech && getOrNull<BangumiEchTransport>()?.recover(cause) == true },
            webSessions = listOf<suspend () -> BangumiWebCookies?>(
                { get<TokenRepository>().bangumiWeb.first() },
                {
                    val sites = get<BangumiEndpointProvider>().routing.first().webLoginSites()
                    get<CaptchaBrowserFactory>().bangumiWebCookies((sites + "https://${BangumiMirrorHosts.ORIGIN_ROOT}").distinct())
                },
            ),
            selfUserId = { get<UserRepository>().selfInfoFlow.first()?.id },
            // 应用内网页里那份用上了就存下 (连同当时的 UA), 系统 WebView 更新后照样能用; 和存着的一样就不写
            rememberWorking = { web ->
                val tokens = get<TokenRepository>()
                if (tokens.bangumiWeb.first() != web) tokens.setBangumiWeb(web)
            },
        )
    }
    single<SessionStateProvider> {
        get<SessionManager>().stateProvider
    }
    // 数据源发请求时用得到本机浏览器 UA; 数据源由工厂创建拿不到 Context, 在这里装进去
    DeviceBrowserUserAgentHolder.install { getContext().deviceBrowserUserAgent() }

    // 仓库里的文件 (清单、数据表、加密配置) 变了没有, 都问这一份
    single<RepoFileUpdates> {
        // 惰性: HttpClientProvider 反过来要经镜像清单、TMDB 入口清单装换地址的处理器, 见 RepoFileUpdates 的构造参数
        RepoFileUpdates.forApp(
            client = { get<HttpClientProvider>().get() },
            mirrorsOf = { url -> get<GitHubDownloadMirrors>().sourcesOf(url) - url },
        )
    }
    // 本项目的各份清单合在清单分支的一份文件里, 一次取完分给下面各份清单
    single<RepoHostedListFile> { RepoHostedListFile.endpoints(updates = get(), scope = coroutineScope) }
    single<BangumiMirrorListRepository> {
        BangumiMirrorListRepository(cache = get<SettingsRepository>().bangumiMirrorCache, file = get())
    }
    single<TmdbImageEndpoints> {
        val settings = get<SettingsRepository>()
        TmdbImageEndpoints(selection = settings.tmdbImageEndpoint, listCache = settings.tmdbImageHostCache, file = get())
    }
    single<GitHubDownloadMirrors> {
        GitHubDownloadMirrors(listCache = get<SettingsRepository>().githubDownloadMirrorCache, file = get())
    }
    // 自家放在 Cloudflare 上的服务 (反馈中转、故障工单): 直连不通走加密直连, 条件同 bangumi 那条线路 (平台支持且没设代理)
    single<CloudflareServiceTransport> {
        CloudflareServiceTransport(
            echUsable = { getOrNull<BangumiEchTransport>()?.available == true && get<ProxyProvider>().proxy.first() == null },
            preferEch = { !get<BangumiEndpointProvider>().usingOrigin },
            recoverEch = { cause -> getOrNull<BangumiEchTransport>()?.recover(cause) == true },
        )
    }
    single<FeedbackRecordRepository> { FeedbackRecordRepository(get<SettingsRepository>().feedbackRecords) }
    single<Notices> { Notices(profileNoticeLog(getContext(), UserProfiles.current), coroutineScope) }
    single<FeedbackDevice> { FeedbackDevice(getContext().feedbackDeviceId(), getContext().feedbackEnvironment()) }
    single<LowRamDevice> { LowRamDevice(getContext().isLowRamDevice()) }
    single<NetworkStatus>(createdAtStart = true) {
        getContext().createNetworkStatus().also { network -> coroutineScope.launch { network.recoveries.collect { FailedReadRetry.request() } } }
    }
    single<SubjectFeedbackService> {
        SubjectFeedbackService(
            listCache = get<SettingsRepository>().feedbackEndpointCache,
            updates = get(),
            client = { get<HttpClientProvider>().get() },
            scope = coroutineScope,
            transport = get(),
            records = get(),
        )
    }
    single<FeedbackTicketEndpoints> {
        FeedbackTicketEndpoints(get<SettingsRepository>().ticketEndpointCache, get())
    }
    single<FeedbackTicketService> {
        val endpoints = get<FeedbackTicketEndpoints>()
        FeedbackTicketService({ get<HttpClientProvider>().get() }, get()) { FeedbackTicketService.configuredEndpoints(endpoints.current.value) }
    }
    // 启动就建: 每天查一次故障工单与修正请求的处理结果
    single<FeedbackTickets>(createdAtStart = true) {
        FeedbackTickets(
            get(), get(), get(), coroutineScope,
            // 用到时才取: 中转的服务一建好就去拉地址清单, 没有开着的修正请求的人不为它多发请求
            subjectStatus = { ids -> get<SubjectFeedbackService>().status(ids) },
            subjectMap = { id -> get<TmdbSubjectMapRepository>().lookup(id) },
            notices = get(),
            bells = get<SealedNoticesRepository>().releaseNotes,
        ).also { it.start() }
    }
    // 应用自己改用户设置都经它告知或询问 (见 SettingAdjustments)
    single<SettingAdjustments> { SettingAdjustments(coroutineScope) }
    single<BangumiOriginProbe> { BangumiOriginProbe { get<HttpClientProvider>().get() } }
    single<BangumiRouteStats> { BangumiRouteStats() } // 各条线路的成败, 网络体检用
    single<BangumiStatusPage> { BangumiStatusPage(get<SettingsRepository>().bangumiStatusHostCache, get()) { get<HttpClientProvider>().get() } }
    // 启动就建: 应用连不上 Bangumi 时问状态站, 是 Bangumi 自己的故障就发通知, 恢复了发一条「已恢复」
    single<BangumiOutageWatch>(createdAtStart = true) {
        val notices = get<Notices>()
        BangumiOutageWatch(get(), get<BangumiStatusPage>()::fetch, coroutineScope).also { watch ->
            coroutineScope.launch { BangumiOutageNotices.follow(watch, notices) }
        }
    }
    single<VideoEnhancementFallbackSetting>(createdAtStart = true) {
        VideoEnhancementFallbackSetting(get(), get()).also { it.start(coroutineScope) }
    }
    single<SearchConcurrencySetting>(createdAtStart = true) { SearchConcurrencySetting(get(), get()).also { it.start(coroutineScope) } }
    // 加密直连的配置与地址; 连接层 BangumiEchTransport 由支持的平台的模块提供 (安卓与电脑版: ConscryptEchTransport, iOS: IosEchTransport)
    single<BangumiEchConfig> {
        // DoH 清单在第一次拉配置时才建 (建时就去仓库拉): 用不到加密直连的人不为它多发请求
        BangumiEchConfig({ get<HttpClientProvider>().get() }, coroutineScope, dohEndpoints = { get<BangumiEchDohList>().endpoints.value })
    }
    single<BangumiEchDohList> {
        BangumiEchDohList(get<SettingsRepository>().bangumiEchDohCache, get())
    }
    single<BangumiEchAddressList> {
        BangumiEchAddressList(get<SettingsRepository>().bangumiEchAddressCache, get())
    }
    single<BangumiEndpointProvider> {
        val settings = get<SettingsRepository>().bangumiEndpointSettings
        BangumiEndpointProvider(
            settings = settings.flow,
            mirrors = get<BangumiMirrorListRepository>().mirrors,
            scope = coroutineScope,
            echAvailable = getOrNull<BangumiEchTransport>()?.available == true,
            proxyInUse = get<ProxyProvider>().proxy.map { it != null },
            onOriginUnreachable = { workingRoute ->
                val current = settings.flow.first()
                val loggedIn = get<TokenRepository>().session.first() is AccessTokenSession
                // 不替用户改, 问他; 弹之前再问一次官方, 回应了就是刚才整机断网, 不问 (见 BangumiOriginProbe)
                val originDown: suspend () -> Boolean = { !get<BangumiOriginProbe>().answers() }
                if (workingRoute.thirdParty && loggedIn && !current.allowCredentialsViaMirror) {
                    // 通了的是第三方镜像 (前面能带凭证的线路都没通), 已登录而凭证不经过镜像: 光关掉官方, 登录与同步就断了 (见 BangumiMirrorConsent)
                    get<SettingAdjustments>().ask(
                        SettingAdjustment.SwitchBangumiToMirror,
                        listOf(
                            SettingAdjustmentChoice(SettingAdjustment.SwitchBangumiToMirror.ALLOW_CREDENTIALS) {
                                settings.update { afterOriginUnreachable().copy(allowCredentialsViaMirror = true) }
                            },
                            SettingAdjustmentChoice(SettingAdjustment.SwitchBangumiToMirror.LOG_OUT) {
                                get<UserRepository>().clearSelfInfo()
                                settings.update { afterOriginUnreachable() }
                            },
                        ),
                        stillNeeded = originDown,
                    )
                } else {
                    // 问他要不要以后跳过官方
                    get<SettingAdjustments>().ask(
                        SettingAdjustment.SkipBangumiOrigin(workingRoute.kind),
                        listOf(SettingAdjustmentChoice("skip-origin") { settings.update { afterOriginUnreachable() } }),
                        stillNeeded = originDown,
                    )
                }
            },
        )
    }
    single<HttpClientProvider> {
        val sessionManager by inject<SessionManager>()
        DefaultHttpClientProvider(
            get(), coroutineScope,
            featureHandlers = listOf(
                UserAgentFeatureHandler,
                // bangumi 按线路改写 + 前一条不通时回落. 必须在这里注册 —— 没注册的特性会被
                // DefaultHttpClientProvider.extendWithNotSet 静默丢掉
                get<BangumiEndpointProvider>().let {
                    val ech = getOrNull<BangumiEchTransport>()
                    BangumiRoutingFeatureHandler(
                        it.routing, it::reportSettled, it::reportOriginUnreachable,
                        recover = { route, cause -> route == BangumiRoute.Ech && ech?.recover(cause) == true },
                        stats = get(),
                    )
                },
                BangumiEchFeatureHandler(getOrNull<BangumiEchTransport>()),
                // 可换入口的服务 (TMDB 图片…): 请求时换到选定 / 连得上的入口
                AlternativeEndpointsFeatureHandler(listOf(get<TmdbImageEndpoints>())),
                UseBangumiTokenFeatureHandler(
                    sessionManager.sessionFlow.map {
                        (it as? AccessTokenSession)?.tokens?.bangumiAccessToken
                    },
                ),
                DistributionChannelFeatureHandler { currentAniBuildConfig.distroChannel },
                ConvertSendCountExceedExceptionFeatureHandler,
                VersionExpiryFeatureHandler, // handle 426 Upgrade Required -> show blocking dialog
                SseFeatureHandler,
                TogetherWebSocketsFeatureHandler, // 一起看连公共 MQTT 代理
                CookieJarFeatureHandler, // web 数据源统一 cookie jar (构造时注入)
                WebSourceIdentityFeatureHandler, // web 数据源 per-host UA 对齐
                MaxRequestsPerHostFeatureHandler,
                SourcePageCacheFeatureHandler, // 数据源页面短时共用
                SeparateConnectionsFeatureHandler, // 缓存分段各开一条连接
            ),
        )
    }
    // Web 数据源验证码处理 (docs/contributing/code/media/web-captcha.md)
    single<WebSourceCookieJar> { WebSourceCookieJar() }
    single<WebSourceIdentityRegistry> { WebSourceIdentityRegistry() }
    single<WebSessionManager> {
        val browserFactory = get<CaptchaBrowserFactory>()
        val evaluator = PageEvaluator()
        val recognizer = get<ImageCaptchaRecognizer>()
        val settingsRepository = get<SettingsRepository>()
        WebSessionManager(
            browserFactory = browserFactory,
            evaluator = evaluator,
            cookieJar = get(),
            identityRegistry = get(),
            client = get<HttpClientProvider>().get(
                userAgent = ScopedHttpClientUserAgent.BROWSER,
                cookieJar = get(),
                identityRegistry = get(),
            ),
            backgroundScope = coroutineScope,
            solvers = listOf(
                MacCmsImageCaptchaSolver(recognizer),
                BrowserImageCaptchaSolver(recognizer),
            ),
            solverEnabled = {
                settingsRepository.mediaSelectorSettings.flow.first().enableImageCaptchaAutoSolve
            },
            maxSessions = browserFactory.recommendedMaxSessions,
            lowRamDevice = getContext().isLowRamDevice(),
        )
    }
    single<VersionExpiryService> { DefaultVersionExpiryService() }
    // Wire Global HTTP event bus to VersionExpiryService
    run {
        val service = koin.inject<VersionExpiryService>()
        GlobalHttpEventBus = object : GlobalHttpEvents {
            override fun onVersionExpired(latestVersion: String?) {
                service.value.onVersionExpired(latestVersion)
            }
        }
    }
    single<BangumiApiProvider> { BangumiApiProvider(get<HttpClientProvider>().get(useBangumiToken = true)) }
    single<BangumiClient> {
        BangumiClientImpl(
            get<HttpClientProvider>().get(
                userAgent = ScopedHttpClientUserAgent.ANI,
            ),
        )
    }

    single<AniSubjectSearchService> {
        AniSubjectSearchService(
            bangumiV0Api = bangumiApiProvider.v0Api,
            subjectIdsByCollectionType = { types -> database.subjectCollection().subjectIdsByCollectionType(types).first().toSet() },
        )
    }

    // Data layer network services
    single<SubjectService> {
        RemoteSubjectService(
            bangumiApiProvider.subjectApi,
            bangumiApiProvider.collectionApi,
            sessionManager = get(),
            recommendationsCache = SubjectRecommendationsCache(
                catalog = { get<RecommendationCatalogRepository>().current() },
                file = getContext().files.dataDir.resolve("subject-recs.json"),
            ),
        )
    }
    single<EpisodeService> { EpisodeServiceImpl(bangumiApiProvider.v0Api) }
    single { EpisodeSubjectRepository(bangumiApiProvider.v0Api) }

    single<BangumiRelatedPeopleService> { BangumiRelatedPeopleService(bangumiApiProvider.subjectApi) }
    single<BangumiScheduleSource> {
        BangumiScheduleSource(
            // 名册/分集/bangumi-data 都是公开数据, 用匿名客户端
            client = get<HttpClientProvider>().get(),
            store = getContext().dataStores.animeScheduleCacheStore,
        )
    }
    // 放送时刻改了以后跟上: 重读月文件、改条目表里存着的; 启动就建, 先对一遍条目表
    single<BroadcastTimesSync>(createdAtStart = true) {
        BroadcastTimesSync(source = get(), updates = get(), subjects = get<AniDatabase>().subjectCollection(), scope = coroutineScope)
    }
    single<BangumiCommentService> { BangumiBangumiCommentServiceImpl(bangumiApiProvider.subjectApi) }
    single<AniEpisodeCommentService> { AniEpisodeCommentService(bangumiApiProvider.episodeApi, bangumiApiProvider.miscApi) }
    single(createdAtStart = true) {
        EpisodeCollectionSyncer(
            repository = get<EpisodeCollectionRepository>(),
            // 直连: 看过状态直接推给 Bangumi (EpisodeService 的 v0 批量端点)
            pusher = { subjectId, episodeIds, type ->
                get<EpisodeService>().setEpisodeCollection(subjectId, episodeIds, type)
            },
            sessionStateProvider = get(),
            scope = coroutineScope,
        ).also { it.start() }
    }
    single<SubjectSeriesIndexService> {
        SubjectSeriesIndexService(
            bangumiApiProvider.subjectApi,
            scope = coroutineScope,
            graph = { get<SeriesGraphTableRepository>().current() },
        )
    }

    // AnimeScheduleService (Ani 服务器的时间表接口) 已删, 时间表改直连 bangumi
    // 启动就建: 表在后台读盘 / 下载, 第一次走系列时已经备好
    single<SeriesGraphTableRepository>(createdAtStart = true) {
        SeriesGraphTableRepository(
            cache = getContext().dataStores.seriesGraphTableStore,
            tableFile = getContext().files.dataDir.resolve("bgm-series-graph.tsv"),
            updates = get(),
            scope = coroutineScope,
            // 续作换季原先单独下的「续作 → 候选季」表, 换季改由系列关系图在本地算
            obsoleteFiles = listOf(getContext().files.dataDir.resolve("bgm-sequel-seasons.tsv")),
        ).also { repository -> AnimeNames.source = repository::loaded }
    }
    // 首周连播表; 启动就建, 连同时间表缓存里各站点与电视差多少挂到 EpisodeTimeHints 上 (各处算一集的时刻从那里取)
    single<DoublePremiereTableRepository>(createdAtStart = true) {
        DoublePremiereTableRepository(
            file = getContext().files.cacheDir.resolve("double-premieres.json"),
            updates = get(),
            scope = coroutineScope,
        ).also { table -> EpisodeTimeHints.attach(coroutineScope, getContext().dataStores.animeScheduleCacheStore.data.map { it.siteTimes() }, table.subjectIds) }
    }
    // 推荐目录: 探索页推荐与「相关推荐」先在本地答; 启动就建, 后台读盘 / 下载
    single<RecommendationCatalogRepository>(createdAtStart = true) {
        RecommendationCatalogRepository(
            dir = getContext().files.dataDir.resolve("rec-catalog"),
            updates = get(),
            seriesGraph = { get<SeriesGraphTableRepository>().current() },
            scope = coroutineScope,
        )
    }
    // 加密的应用配置 (交流群、弹弹 play 凭据、TMDB token): 取仓库 lists 分支上的密文, 用包里的钥匙解开 (换掉不用发版); 启动就建
    single<RemoteAppConfigRepository>(createdAtStart = true) {
        RemoteAppConfigRepository(
            file = getContext().files.cacheDir.resolve("app-config.json"),
            updates = get(),
            scope = coroutineScope,
        )
    }
    // 加密的应用内通知 (release notices 的附件): 启动就建, 回到前台时取新的 (正在用的电视也收得到)
    single<SealedNoticesRepository>(createdAtStart = true) {
        SealedNoticesRepository(
            file = getContext().files.cacheDir.resolve("sealed-notices.json"),
            mirrors = get(),
            client = { get<HttpClientProvider>().get() },
            scope = coroutineScope,
        )
    }
    single<TmdbSubjectMapRepository> {
        TmdbSubjectMapRepository(
            cache = getContext().dataStores.tmdbSubjectMapStore,
            mapFile = getContext().files.dataDir.resolve("tmdb-subject-map.tsv"),
            updates = get(),
            enabled = get<SettingsRepository>().tmdbImagesDisabled.flow.map { !it },
            scope = coroutineScope,
        )
    }
    // TV 横版 backdrop / 分集剧照; 未配置 ani.tmdb.api.token 时自动关闭
    single<TmdbImageService> {
        // 系列索引传单例: 各建一份的话同一条目的 BFS 会算两遍, 见 TmdbImageService.seriesIndexService
        TmdbImageService(
            get(),
            getContext().dataStores.tmdbImageCacheStore,
            disabledByUserFlow = get<SettingsRepository>().tmdbImagesDisabled.flow,
            injectedSeriesIndexService = get(),
            subjectMap = get(),
            // 用时再取: 构造时就要 BangumiEndpointProvider 会与 HttpClientProvider 绕成环
            bangumiRouting = { get<BangumiEndpointProvider>().currentRouting },
        )
    }
    single<BangumiSummaryService> { BangumiSummaryService(get()) }

    single<UpdateManager> {
        UpdateManager(
            // Android FileProvider 共享整个 updates/ 目录, 见 file_paths.xml
            rootDir = getContext().files.cacheDir.resolve("updates"),
        )
    }

    // 当前用户的库; 缓存索引那几张表另从整机库取 (1 号用户在用时两者是同一个实例)
    single<AniDatabase> { buildAniDatabase(getContext(), UserProfiles.current.databaseFileName) }
    single<DeviceAniDatabase> {
        if (UserProfiles.current.isPrimary) {
            DeviceAniDatabase(get<AniDatabase>())
        } else {
            DeviceAniDatabase(buildAniDatabase(getContext(), UserProfile.PRIMARY_DATABASE_FILE_NAME))
        }
    }
    single<UserProfileRegistry> { UserProfiles.registry }
    single<UserProfileManager> {
        UserProfileManager(
            registry = get(),
            restarter = getOrNull<AppRestarter>() ?: AppRestarter.Unsupported,
            deleteFiles = { profile -> deleteUserProfileFiles(getContext(), profile) },
            beforeSwitch = { target -> get<UserProfileSeeder>().seed(target) },
        )
    }
    // 把本地用户的收藏加到当前登录的 Bangumi 账号 (只增不删), 见 LocalProfileImporter
    single<LocalProfileImporter> {
        LocalProfileImporter(
            deviceDatabase = get(),
            openDatabase = { fileName -> buildAniDatabase(getContext(), fileName) },
            fetchBangumiCollectedIds = { get<SubjectService>().fetchAllCollectedSubjectIds() },
            isCollectedOnBangumi = { subjectId ->
                // 条目接口带着当前账号对它的收藏 (interest), 没收藏时为 null
                val subject = checkNotNull(get<SubjectService>().getSubjectCollection(subjectId)) {
                    "Subject $subjectId is not accessible on Bangumi"
                }
                subject.interest != null
            },
            addBangumiCollection = { subjectId, update -> get<SubjectService>().patchSubjectCollection(subjectId, update) },
            markBangumiEpisodesWatched = { subjectId, episodeIds ->
                // 没登录 / 条目没收藏时它返回 false 而不抛, 同样算失败
                check(get<EpisodeService>().setEpisodeCollection(subjectId, episodeIds, UnifiedCollectionType.DONE)) {
                    "Bangumi did not accept watched episodes of subject $subjectId"
                }
            },
            afterImport = {
                database.subjectCollection().resetAllLastFetched()
                database.episodeCollection().resetAllLastFetched()
                get<SubjectService>().invalidateCollectionCounts()
            },
            rewatchFile = { profile -> subjectRewatchFile(getContext(), profile) },
        )
    }
    // 本地用户导出成文件 / 从文件导入当前的本地用户 (Web 控制台), 见 ProfileArchiver
    single<ProfileArchiver> {
        ProfileArchiver(
            currentProfile = { UserProfiles.current },
            currentDatabase = database,
            deviceDatabase = get(),
            openDatabase = { fileName -> buildAniDatabase(getContext(), fileName) },
            setLocalCollectionType = { subjectId, type ->
                // 本地档的仓库只写本地库; 当前用户若是登录 Bangumi 的, 同一个调用会发请求改他的账号
                check(UserProfiles.current.isLocal) { "Archives can only be restored into a local profile" }
                get<SubjectCollectionRepository>().setSubjectCollectionTypeOrDelete(subjectId, type)
            },
            // 本地档的重取保留库里的收藏状态、评分与看过
            loadEpisodes = { subjectId -> get<SubjectCollectionRepository>().refreshSubjectCollection(subjectId) },
            rewatchFile = { profile -> subjectRewatchFile(getContext(), profile) },
        )
    }
    // 当前用户自己的收藏记录 (计数 / 清除); Bangumi 用户改成本地用户, 见 LocalProfileConversion
    single<SelfCollectionRecords> { SelfCollectionRecords(database) }
    single<LocalProfileConversion> {
        LocalProfileConversion(
            manager = get(),
            records = get(),
            pending = get(),
            // 刚启动时登录状态要等刷新令牌才有; 等不到按登录着算 (先去取账号里的收藏, 取不到就不改)
            isLoggedIn = { withTimeoutOrNull(5.seconds) { get<SessionStateProvider>().canAccessBangumiApiNow() } ?: true },
            downloadAccountCollections = { onProgress -> get<AccountCollectionsDownload>().download(onProgress) },
            clearSession = { get<UserRepository>().clearSelfInfo() },
        )
    }
    deviceMigration(getContext) { fileName -> buildAniDatabase(getContext(), fileName) }
    bangumiProfileConversion(getContext)
    together(coroutineScope)
    // 手机与电视同步观看数据 (两边都要, 见 TvSyncKoin)
    tvSync(getContext, coroutineScope)
    settingsBackup(getContext)
    tvRemote(getContext, coroutineScope)
    // 换人之前给对方垫上首页轮播那几部 (热度榜手上那份; 没有就算了, 不为这个等网络)
    single<UserProfileSeeder> {
        UserProfileSeeder(
            currentDatabase = get(),
            deviceDatabase = get(),
            openDatabase = { fileName -> buildAniDatabase(getContext(), fileName) },
            subjectIds = {
                withTimeoutOrNull(500.milliseconds) {
                    get<TrendsRepository>().getTrendsInfo().subjects
                        .take(TrendsRepository.HERO_CAROUSEL_SIZE)
                        .map { it.bangumiId }
                }.orEmpty()
            },
        )
    }

    // Bound even without media cache: SettingsViewModel, which TV also uses, injects it lazily.
    single<PikPakEngine> {
        val settings = get<SettingsRepository>()

        // Cache restoration reads isSupported synchronously; a default placeholder could discard valid records.
        val savedConfig = runBlocking { settings.pikpakConfig.flow.first() }
        val configState = settings.pikpakConfig.flow
            .stateIn(coroutineScope, SharingStarted.Eagerly, savedConfig)
        fun PikPakConfig.toCredentials() = takeIf {
            it.enabled && it.username.isNotEmpty() && (it.password.isNotEmpty() || it.refreshToken.isNotEmpty())
        }?.let { PikPakCredentials(it.username, it.password) }
        val credentials = configState
            .map { it.toCredentials() }
            .stateIn(coroutineScope, SharingStarted.Eagerly, savedConfig.toCredentials())

        PikPakEngine(
            config = configState,
            credentials = credentials,
            sessionStore = PikPakSessionStoreAdapter(
                readRefreshToken = { account ->
                    configState.value.takeIf { it.username == account }?.refreshToken.orEmpty()
                },
                // A request started before an account switch must not replace the new account's token.
                writeRefreshToken = { account, rt ->
                    settings.pikpakConfig.update {
                        if (username == account) copy(refreshToken = rt) else this
                    }
                },
            ),
            client = get<HttpClientProvider>().get(ScopedHttpClientUserAgent.NONE),
            saveDir = Path(get<MediaSaveDirProvider>().saveDir, TorrentEngineType.PikPak.id).inSystem,
            parentCoroutineContext = coroutineScope.coroutineContext,
        )
    }

    single {
        DownloadOperations(
            downloadManager = get(),
            deleteCache = get(),
            executionScope = coroutineScope.childScope(),
        )
    }

    // 正在播放什么: 播放页上报, 缓存下载据此给播放让路
    single { PlaybackActivity() }

    if (enableMediaCache) {
        single<HttpDownloader> {
            KtorPersistentHttpDownloader(
                dao = deviceDatabase.httpCacheDownloadStateDao(),
                // 同时下的几段各开一条连接: 网盘下载节点按连接限速, 共享的 client 会把它们挤进一条 HTTP/2 连接;
                // 每 host 的并发放到容得下全部分段, OkHttp 默认只放行 5 个
                get<HttpClientProvider>().get(maxRequestsPerHost = downloaderRequestsPerHost(cacheMaxGlobalSegments), separateConnections = true),
                maxGlobalSegments = cacheMaxGlobalSegments,
                minStartSegments = cacheMinStartSegments,
                segmentClient = get<HttpClientProvider>().separateConnectionLanes(), // iOS 上每路一个 client 才各是一条连接
                fileSystem = SystemFileSystem,
                baseSaveDir = get<MediaSaveDirProvider>().saveDir
                    .let { Path(it).resolve(HttpMediaCacheEngine.MEDIA_CACHE_DIR) },
                // 专用低优先级线程, 不与驱动界面的数据流抢协程池 (见 createCacheDownloadDispatcher)
                ioDispatcher = createCacheDownloadDispatcher(),
                scope = coroutineScope,
                // 播放时按缓冲余量给播放让路
                throughputGate = get<PlaybackActivity>().let { activity -> PlaybackYieldingGate(activity.current) { activity.currentValue } },
                locationRoot = mediaCacheLocations().let { locations -> { locations.httpCacheDirOf(it) } },
            )
        }

        single<MediaDownloadManager> {
            val id = MediaDownloadManager.LOCAL_FS_MEDIA_SOURCE_ID
            val engines = get<TorrentManager>().engines
            val metadataStore = getContext().dataStores.mediaCacheMetadataStore

            MediaDownloadManager(
                storages = buildList(capacity = engines.size) {
                    /*if (currentAniBuildConfig.isDebug) {
                        // 注意, 这个必须要在第一个, 见 [DefaultTorrentManager.engines] 注释
                        add(
                            @Suppress("DEPRECATION")
                            TorrentMediaCacheStorage(
                                mediaSourceId = "test-in-memory",
                                store = metadataStore,
                                engine = DummyMediaCacheEngine("test-in-memory"),
                                "[debug]dummy",
                                coroutineScope.childScopeContext(),
                            ),
                        )
                    }*/
                    for (engine in engines) {
                        val isPikPak = engine.type == TorrentEngineType.PikPak
                        add(
                            @Suppress("DEPRECATION")
                            TorrentMediaCacheStorage(
                                mediaSourceId = id,
                                store = metadataStore,
                                torrentEngine = TorrentMediaCacheEngine(
                                    mediaSourceId = id,
                                    engineKey = MediaCacheEngineKey(engine.type.id),
                                    torrentEngine = engine,
                                    // PikPak runs in-process and must not start Android's BT foreground service.
                                    engineAccess = if (isPikPak) AlwaysUseTorrentEngineAccess else get(),
                                    dao = deviceDatabase.torrentCacheInfoDao(),
                                    baseSaveDirProvider = get(),
                                    locations = mediaCacheLocations(),
                                ),
                                displayName = "LocalTorrent",
                                parentCoroutineContext = coroutineScope.childScopeContext(),
                                engineAvailability = (engine as? PikPakEngine)?.availability ?: flowOf(true),
                                shareRatioLimitFlow = if (isPikPak) flowOf(0f)
                                else settingsRepository.anitorrentConfig.flow.map { it.shareRatioLimit },
                            ),
                        )
                    }
                    add(
                        @Suppress("DEPRECATION")
                        HttpMediaCacheStorage(
                            mediaSourceId = id,
                            store = metadataStore,
                            dao = deviceDatabase.httpCacheDownloadStateDao(),
                            httpEngine = get<HttpMediaCacheEngine>(),
                            displayName = "LocalWebM3u",
                            coroutineScope.childScopeContext(),
                        ),
                    )
                    add(mediaLibraryStorage(id, metadataStore, getContext().files.dataDir.resolve("media-library-index.json"), coroutineScope.childScopeContext()))
                },
                backgroundScope = coroutineScope.childScope(),
                playbackActivity = get(),
            )
        }
        // 缓存目录快满时暂停全部下载, 见 DownloadSpaceGuard
        single(createdAtStart = true) {
            val locations = mediaCacheLocations()
            DownloadSpaceGuard(
                get(), rootOf = { locations.rootOf(it) }, scope = coroutineScope,
                // 不放缓存目录: 空间不足时系统会清掉那里的文件
                pausedFile = getContext().files.dataDir.resolve("space-paused-downloads.txt"),
            ).also { it.start() }
        }
        mediaCacheLocationRefresher(coroutineScope) { getContext().files.dataDir.resolve("cache-move-waiting.json") }
    } else {
        single<MediaDownloadManager> {
            MediaDownloadManager(
                storages = emptyList(),
                backgroundScope = coroutineScope.childScope(),
            )
        }
    }
    single<TorrentFileListing> { TorrentFileListing.of { get<MediaDownloadManager>() } }

    // Media source services
    single<MediaSourceCodecManager> {
        MediaSourceCodecManager()
    }
    single<CloudDriveRegistry> {
        val settings = get<SettingsRepository>()
        CloudDriveRegistry(
            instances = get<MediaSourceInstanceRepository>(),
            accounts = settings.cloudDriveAccounts,
            addedShares = settings.cloudDriveAddedShares,
            legacyPreferences = object : LegacyPreferences {
                override suspend fun read(key: String): String? = settings.readLegacyPreference(key)
                override suspend fun remove(key: String) = settings.removeLegacyPreference(key)
            },
            tmdbSubjectMap = get<TmdbSubjectMapRepository>(),
            parentCoroutineContext = coroutineScope.childScopeContext(),
            seriesGraph = get<SeriesGraphTableRepository>(),
            shareIndexStore = DriveShareIndexFileStore(getContext().files.cacheDir.resolve("drive-share-indexes.json"), coroutineScope.childScopeContext()),
            playbackLineages = { get<PlaybackLineageRepository>().lineageOf(it) ?: getOrNull<BorrowedLineages>()?.lineageOf(it) },
            localFolderRoots = localFolderRoots(),
        )
    }
    single<EpisodeCacheRecords> { EpisodeCacheRecords.of(getContext().dataStores.mediaCacheMetadataStore) }
    single<MediaSourceManager> {
        MediaSourceManagerImpl(
            additionalSources = {
                get<MediaDownloadManager>().storages.map { it.cacheMediaSource }
            },
            pairedTvSources = { get<TvRemoteLink>().downloadSources() },
        )
    }
    single<MediaSourceSubscriptionUpdater> {
        val settings = koin.get<ProxyProvider>()
        val client = get<HttpClientProvider>().get(ScopedHttpClientUserAgent.ANI)
        MediaSourceSubscriptionUpdater(
            get<MediaSourceSubscriptionRepository>(),
            get<MediaSourceManager>(),
            get<MediaSourceCodecManager>(),
            requester = MediaSourceSubscriptionRequesterImpl(client) { url ->
                // GitHub 上的订阅大陆直连常常不通, 带上加速镜像
                if (url.startsWith("https://raw.githubusercontent.com/") || url.startsWith("https://github.com/")) {
                    get<GitHubDownloadMirrors>().sourcesOf(url)
                } else {
                    listOf(url)
                }
            },
            restoreOrder = { get<SettingsRepository>().mediaSelectorSettings.flow.first().restoreSubscriptionOrder },
        )
    }

    // Caching
    single<MeteredNetworkDetector> { createMeteredNetworkDetector(getContext()) }
    single<SubjectDetailsStateFactory> { DefaultSubjectDetailsStateFactory() }
}

/**
 * 会在非 preview 环境调用. 用来初始化一些模块
 */
fun KoinApplication.startCommonKoinModule(
    context: Context,
    coroutineScope: CoroutineScope,
): KoinApplication {
    // Start the proxy provider very soon (before initialization of any other components)
    runBlocking {
        koin.get<SessionManager>().clearLegacySessionOnStartup()
        koin.get<SessionManager>().clearSessionIfAccessTokenExpired()
        // We have to block here to read the saved proxy settings
        when (val proxyProvider = koin.get<HttpClientProvider>()) {
            // compile-safe type cast
            is DefaultHttpClientProvider -> proxyProvider.startProxyListening(holdingInstanceMatrixSequence())
        }
    }
    // Now, the proxy settings is ready. Other components can use http clients.

    coroutineScope.launch {
        // Without media cache (TV) there is no HttpDownloader, and nothing below applies.
        val httpDownloader = koin.getOrNull<HttpDownloader>() ?: return@launch
        val startupLogger = logger("ani-startup")
        httpDownloader.init() // restore http download states first

        // Migration changes engine ownership and must finish before cache restoration dispatches
        // records. A migration failure is isolated so records remain restorable by their current engine.
        try {
            PikPakWebM3uCacheMigration(
                metadataStore = context.dataStores.mediaCacheMetadataStore,
                httpDao = koin.get<AniDatabase>().httpCacheDownloadStateDao(),
                torrentDao = koin.get<AniDatabase>().torrentCacheInfoDao(),
                baseSaveDirProvider = koin.get(),
                pikpakSaveDir = koin.get<PikPakEngine>().saveDir,
            ).migrate()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            startupLogger.warn(e) { "Failed to migrate legacy PikPak caches; restoring them as they are." }
        }

        try {
            koin.get<PikPakEngine>().sweepLeftoversOnStartup()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            startupLogger.warn(e) { "Failed to sweep leftover PikPak cloud objects on startup." }
        }

        val manager = koin.get<MediaDownloadManager>()
        for (storage in manager.storages) {
            storage.restorePersistedCaches()
        }
    }

    startSubscriptions(koin, coroutineScope)

    coroutineScope.launch {
        SourceProfiles.load(koin.get<SettingsRepository>())
        BundledSubscriptions.reconcile(
            koin.get<MediaSourceSubscriptionRepository>(),
            koin.get<MediaSourceManager>(),
            koin.get<SettingsRepository>(),
        )
        val subscriptionUpdater = koin.get<MediaSourceSubscriptionUpdater>()
        while (currentCoroutineContext().isActive) {
            val nextDelay = subscriptionUpdater.updateAllOutdated()
            // updateAllOutdated 失败后会返回很短的重试间隔 (启动头几秒网络还没就绪是常态), 这里只兜底防止空转
            delay(nextDelay.coerceAtLeast(10.seconds))
        }
    }

    coroutineScope.launch {
        val currentSaves = context.dataStores.mediaSourceSaveStore.data.first()
        val defaultInstanceIds = MediaSourceSaves.Default.instances.map { it.instanceId }
        // 如果当前的数据源列表的 instance ids 都在默认列表里, 说明用户没有自定义过数据源, 直接写入默认源
        if (currentSaves.instances.all { it.instanceId in defaultInstanceIds }) {
            context.dataStores.mediaSourceSaveStore.updateData { MediaSourceSaves.Default }
        }
    }

    coroutineScope.launch {
        val peerFilterRepo = koin.get<PeerFilterSubscriptionRepository>()
        peerFilterRepo.updateOrLoadAll(reuseRecent = true)
    }

    coroutineScope.launch { koin.get<TrackerSubscriptionRepository>().keepUpdated() }

    // 作品是不是 NSFW 的登记表 (见 SubjectNsfw): 读回落盘的、从收藏库补齐, 跟上设置
    SubjectNsfw.attach(
        coroutineScope,
        store = context.dataStores.subjectNsfwStore,
        modeFlow = koin.get<SettingsRepository>().uiSettings.flow.map { it.searchSettings.nsfwMode }.distinctUntilChanged(),
        seed = { koin.get<AniDatabase>().subjectCollection().nsfwSubjectIds() },
    )

    // 选人页上显示各人的 Bangumi 头像: 本进程的用户登录状态一变就记下来
    coroutineScope.launch {
        val profiles = koin.get<UserProfileManager>()
        koin.get<UserRepository>().selfInfoFlow
            .map { it?.avatarUrl }
            .distinctUntilChanged()
            .collect { profiles.updateAvatar(it) }
    }

    coroutineScope.launchPendingLocalCollectionsRestore(koin)
    koin.get<SessionManager>().startBackgroundJob()
    return this
}

private fun buildAniDatabase(context: Context, fileName: String): AniDatabase =
    context.createDatabaseBuilder(fileName)
        .withAniUpgradePolicy()
        // 旧版评分把标签列写成了纯文本, 那样的行一读就抛异常: 打开时修掉 (见 SelfRatingTagsRepair)
        .addCallback(SelfRatingTagsRepair)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO_.forRoomQueries())
        .build()

/** 删用户: 他的库 (连同 SQLite 旁边的几个文件与 Room 的文件锁)、按人的配置与设置、每部番的播放线索、推荐快照、改成 Bangumi 用户时留下的本地收藏、重温与通知的记录、与电视同步的账本. */
private suspend fun deleteUserProfileFiles(context: Context, profile: UserProfile) = withContext(Dispatchers.IO_) {
    for (suffix in listOf("", "-wal", "-shm", "-journal", ".lck")) {
        context.databaseFile(profile.databaseFileName + suffix).delete()
    }
    for (name in UserProfile.SCOPED_DATASTORE_NAMES) {
        context.dataStores.resolveDataStoreFile(profile.scopedFileName(name)).delete()
    }
    context.files.cacheDir.resolve(profile.scopedFileName(UserProfile.RECOMMENDATION_COLLECTIONS_FILE_NAME)).delete()
    pendingLocalCollectionsFile(context, profile).delete()
    subjectRewatchFile(context, profile).delete()
    tvSyncLedgerFile(context, profile).delete()
    tvSyncShelfFile(context, profile).delete()
    tvSyncItemsFiles(context, profile).let { it.ledger.delete(); it.shelf.delete() }
    context.dataStores.removeUserPreferences(profile)
    context.files.dataDir.resolve(profile.scopedFileName(SubjectSourceTable.FILE_NAME)).delete()
    profileNoticesFile(context, profile).delete()
    subscriptionProfileFile(context, profile).delete()
}

/**
 * 需要一直持有的 http client 实例列表
 */
private fun holdingInstanceMatrixSequence() = sequence {
    for (userAgent in ScopedHttpClientUserAgent.entries) {
        yield(
            HoldingInstanceMatrix(
                setOf(
                    UserAgentFeature.withValue(userAgent),
                    ServerListFeature.withValue(ServerListFeatureConfig.Default),
                    BangumiRoutingFeature.withValue(true),
                    BangumiEchFeature.withValue(true),
                    AlternativeEndpointsFeature.withValue(true),
                    ConvertSendCountExceedExceptionFeature.withValue(true),
                ),
            ),
        )
    }

    yield(
        HoldingInstanceMatrix(
            setOf(
                UserAgentFeature.withValue(ScopedHttpClientUserAgent.ANI),
                ServerListFeature.withValue(ServerListFeatureConfig.Default),
                BangumiRoutingFeature.withValue(true),
                BangumiEchFeature.withValue(true),
                AlternativeEndpointsFeature.withValue(true),
                ConvertSendCountExceedExceptionFeature.withValue(true),
            ),
        ),
    )
}

fun createAppRootCoroutineScope(): CoroutineScope {
    val logger = logger("ani-root")
    return CoroutineScope(
        CoroutineExceptionHandler { coroutineContext, throwable ->
            logger.warn(throwable) {
                "Uncaught exception in coroutine $coroutineContext"
            }
        } + SupervisorJob() + Dispatchers.Default,
    )
}
