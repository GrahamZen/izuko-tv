/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import me.him188.ani.app.domain.media.cache.mediaCacheKey
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.data.network.DoublePremiereTableRepository
import me.him188.ani.app.data.network.TmdbSubjectMapRepository
import me.him188.ani.app.data.repository.media.PlaybackLineageRepository
import me.him188.ani.app.data.repository.subject.BroadcastTimesSync
import me.him188.ani.app.domain.foundation.get
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.media.cache.engine.TorrentEngineAccess
import me.him188.ani.app.domain.media.cache.engine.UnsafeTorrentEngineAccessApi
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.localCopiesOf
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequestPolicy
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.query.QueryCenter
import me.him188.ani.app.domain.media.selection.SourceSelectionService
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveRegistry
import me.him188.ani.app.domain.mediasource.clouddrive.accountFlow
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.coordinator.CoordinatorMemory
import me.him188.ani.app.domain.subscription.coordinator.CoordinatorRecords
import me.him188.ani.app.domain.subscription.coordinator.SubscriptionCoordinator
import me.him188.ani.app.domain.subscription.coordinator.coordinatorMemory
import me.him188.ani.app.domain.subscription.facts.DriveSignIns
import me.him188.ani.app.domain.subscription.facts.SubscriptionFacts
import me.him188.ani.app.domain.subscription.facts.SubscriptionFactsImpl
import me.him188.ani.app.domain.subscription.startSubscriptionRecords
import me.him188.ani.app.domain.subscription.subscriptionRecordsModule
import me.him188.ani.app.domain.subscription.view.SubscriptionLiveView
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.files
import me.him188.ani.utils.io.resolve
import org.koin.core.Koin
import org.koin.core.KoinApplication
import org.koin.core.qualifier.named
import org.koin.dsl.module

/**
 * 订阅 (整机一份) 的 Koin 登记: 记录那一层 ([subscriptionRecordsModule])、协调器与它自己记的、事实、版本列表.
 * 文件都在数据目录顶层 (按用户档的那份加用户后缀). 应用起来时调 [startSubscriptions].
 */
@Suppress("UnusedReceiverParameter")
fun KoinApplication.subscriptionModule(getContext: () -> Context, scope: CoroutineScope) = module {
    includes(subscriptionRecordsModule(getContext))

    /** 协调器自己记的 (整机一份, 换电视不搬) */
    single<CoordinatorMemory> { coordinatorMemory(getContext().files.dataDir.resolve(CoordinatorMemory.FILE_NAME)) }
    single<DeviceMigrationFileRules>(named("subscriptionCoordinator")) { CoordinatorMemory.deviceMigrationRules }

    /** 协调器: 照记录与事实算规则, 对齐查询与下载 */
    single<SubscriptionCoordinator> {
        val koin = getKoin()
        SubscriptionCoordinator(
            records = get<CoordinatorRecords>(),
            facts = get<SubscriptionFacts>(),
            queries = get<QueryCenter>(),
            selector = get<SourceSelectionService>(),
            downloads = get<DownloadSupervisor>(),
            memory = get<CoordinatorMemory>(),
            preferences = { subjectId -> koin.get<SubscriptionVersionPreferences>().selectionPreferencesFor(subjectId) },
            airing = { subjectIds -> koin.get<SubscriptionAiring>().airingAmong(subjectIds) },
            seriesAirDate = { subjectId -> koin.get<SubscriptionAiring>().seriesAirDateOf(subjectId) },
            routeListed = { subjectId, key -> koin.get<VersionListing>().routeEpisodes(subjectId, key) },
            otherListed = { subjectId, key, sort -> koin.get<VersionListing>().otherVersionWith(subjectId, key, sort) },
            listingChanges = flow { emitAll(koin.get<VersionListing>().listedChanges) },
            routeSitesListed = { subjectId, route -> koin.get<VersionListing>().routeSites(subjectId, route) },
            preferenceChanges = preferenceChangesOf(koin),
            scope = scope,
        )
    }

    /**
     * 订阅交给下载那边的请求怎么排队: 网盘与在线同时下几集照设置; 订阅建的 BT 多久没进度算下不成照设置
     */
    single<DownloadRequestPolicy> {
        val reads = get<SubscriptionReads>()
        DownloadRequestPolicy(
            maxActiveOthers = reads.settingsFlow.map { it.maxActiveDownloads }.distinctUntilChanged(),
            btStalledAfter = reads.settingsFlow.map { it.btStalledAfter }.distinctUntilChanged(),
        )
    }

    /** 手机与 iPad 的基础订阅提醒: 该排、该清的定时通知 (产品设计 4a) */
    single {
        val memory = get<CoordinatorMemory>()
        BasicReminders(get(), get(), feedSeen = { subjectId -> memory.state().subjects[subjectId]?.feedSeen.orEmpty() })
    }

    /** 订阅要的事实: 条目与分集、看过的集、提前量、能查的源、查一集的请求 */
    single<SubscriptionFacts> {
        val koin = getKoin()
        SubscriptionFactsImpl(
            collections = get(),
            schedule = get(),
            scheduleSource = get(),
            sources = get(),
            infoBundles = get(),
            tmdbMap = getOrNull<TmdbSubjectMapRepository>(),
            episodePreferences = get(),
            downloads = get<DownloadSupervisor>(),
            finished = { subjectId -> koin.get<SubscriptionAiring>().airingOf(subjectId) == AiringState.FINISHED },
            playbackLineages = { subjectId -> koin.get<PlaybackLineageRepository>().lineageOf(subjectId) },
            answeredSince = { since, except -> koin.get<QueryCenter>().answeredSince(since, except) },
            watchedHere = get(),
            doublePremiere = { subjectId -> koin.get<DoublePremiereTableRepository>().contains(subjectId) },
            signIns = DriveSignIns(
                accounts = { driveId -> koin.get<CloudDriveRegistry>().accountFlow(driveId) },
                expired = flow { emitAll(koin.get<QueryCenter>().holds.drivesNeedingLogin) },
            ),
            timesRevision = get<BroadcastTimesSync>().revision,
        )
    }

    single<SubscriptionVersionPreferences> {
        val koin = getKoin()
        val settings = get<SettingsRepository>()
        SubscriptionVersionPreferences(
            reads = { koin.get<SubscriptionReads>() },
            commands = { koin.get<SubscriptionCommands>() },
            settings.defaultMediaPreference.flow,
            settings.mediaSelectorSettings.flow,
        )
    }

    /** 版本列表 (订阅详情「版本」、单集「更换资源…」) */
    single<VersionListing> {
        val koin = getKoin()
        VersionListing(
            queries = get<QueryCenter>(),
            selection = get<SourceSelectionService>(),
            facts = get<SubscriptionFacts>(),
            preferences = { subjectId -> koin.get<SubscriptionVersionPreferences>().selectionPreferencesFor(subjectId) },
            versionInfo = { subjectId ->
                val version = koin.get<SubscriptionReads>().subscriptions()[subjectId]?.version
                val lags = listOfNotNull(version?.auto, version?.pinned).filter { it.lagMillis != 0L }.associate { it.key to it.lagMillis }
                lags to version?.inUse?.key
            },
            airing = { subjectId -> koin.get<SubscriptionAiring>().airingOf(subjectId) },
            onPreferredListed = { subjectId -> koin.get<SubscriptionCommands>().preferredListed(subjectId) },
            waitingForVersion = { subjectId ->
                koin.get<SubscriptionReads>().subscriptions()[subjectId]?.version?.let { it.mode == VersionMode.AUTO && it.auto == null } == true
            },
            localCopies = { subjectId, episodeId -> koin.get<MediaDownloadManager>().localCopiesOf(subjectId.toString(), episodeId.toString()) },
            scope = scope,
            localRoutes = get<LocalRoutes>().routes,
        )
    }

    /** 各部本机那一路 (J1): 照本机各存储的下载列表现算 */
    single<LocalRoutes> {
        val koin = getKoin()
        val storages = get<MediaDownloadManager>().storages
        LocalRoutes(
            preferenceChanges = merge(
                preferenceChangesOf(koin).map { },
                get<SubscriptionReads>().subscriptionsFlow
                    .map { subjects -> subjects.filterValues { it.autoDownload }.keys }
                    .distinctUntilChanged()
                    .map { },
            ),
            copies = combine(storages.map { it.listFlow }) { lists -> lists.flatMap { it }.distinctBy { it.mediaCacheKey } },
            selection = get<SourceSelectionService>(),
            preferences = { subjectId -> koin.get<SubscriptionVersionPreferences>().selectionPreferencesFor(subjectId) },
            episode = { subjectId, episodeId -> koin.get<SubscriptionFacts>().episode(subjectId, episodeId) },
            scope = scope,
        )
    }

    /** 订阅在做什么的读模型 (界面与控制台读它) */
    single<SubscriptionLiveView> { SubscriptionLiveView(get(), get(), get(), get(), get()) }
}

/**
 * 应用起来时调一次: 起记录那一层 ([startSubscriptionRecords]) 与协调器; 订阅有没下完的 BT 时后台要着 BT 服务.
 */
fun startSubscriptions(koin: Koin, scope: CoroutineScope) {
    startSubscriptionRecords(koin, scope)
    val coordinator = koin.get<SubscriptionCoordinator>()
    coordinator.start()
    followUnfinishedBt(koin.get(), coordinator, scope) { koin.getOrNull<TorrentServiceRevive>()?.revive() == true }
}

/** 两套版本偏好哪一套变了 (见 [versionPreferenceChanges]) */
private fun preferenceChangesOf(koin: Koin): Flow<VersionPreferenceKind> {
    val settings = koin.get<SettingsRepository>()
    return versionPreferenceChanges(settings.mediaSelectorSettings.flow, settings.defaultMediaPreference.flow, koin.get<SubscriptionVersionPreferences>().download)
}

/**
 * 订阅有没下完的 BT 下载 (在下、没因空间停着) 而且开着后台运行时, 一直要着 BT 服务 (应用不在前台也起); 没有了、关了后台运行就放开.
 * 应用在后台被系统杀掉、又被后台运行拉起来时, BT 缓存要等服务连上才恢复得出来, 不要着的话在下的 BT 一直不动.
 * 要着却一直没连上 (BT 进程冷启动超时被系统杀掉, 连接停在等它起来) 时照 [BtRevivePolicy] 经 [revive] 自己再起一次服务 ([reviveBtWhileStuck]);
 * BT 连接那边自己停下的 (用户按了停止、系统限时、一遍遍被杀) 不起 (订阅设计 P2).
 */
@OptIn(UnsafeTorrentEngineAccessApi::class)
private fun followUnfinishedBt(torrent: TorrentEngineAccess, coordinator: SubscriptionCoordinator, scope: CoroutineScope, revive: () -> Boolean) {
    val wanted = MutableStateFlow(false)
    scope.launch {
        var holding = false
        coordinator.status.collect { status ->
            val want = coordinator.backgroundAllowed() && status.subjects.values.any { subject ->
                subject.episodes.any { episode -> episode.download?.let { it.bt && !it.finished && !it.pausedForSpace } == true }
            }
            if (want || holding) torrent.requestServiceInBackground(BT_TOKEN, want)
            holding = want
            wanted.value = want
        }
    }
    scope.launch { reviveBtWhileStuck(wanted, torrent.isServiceConnected, torrent.connectsInBackground, revive) }
}

private const val BT_TOKEN = "Subscription-unfinished-bt"

