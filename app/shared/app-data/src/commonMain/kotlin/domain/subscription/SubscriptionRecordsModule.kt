/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import me.him188.ani.app.data.models.preference.NsfwMode
import me.him188.ani.app.data.network.SeriesGraphTableRepository
import me.him188.ani.app.data.persistent.JsonUserDataFile
import me.him188.ani.app.data.persistent.database.AniDatabase
import me.him188.ani.app.data.repository.episode.EpisodeWatchedSink
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.data.repository.subject.SubjectNsfw
import me.him188.ani.app.data.repository.user.AccessTokenSession
import me.him188.ani.app.domain.devicemigration.DeviceMigrationFileRules
import me.him188.ani.app.domain.media.continuation.BorrowedLineages
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.notice.Notices
import me.him188.ani.app.domain.profile.UserProfiles
import me.him188.ani.app.domain.session.SessionEvent
import me.him188.ani.app.domain.session.SessionManager
import me.him188.ani.app.domain.subscription.coordinator.CoordinatorRecords
import me.him188.ani.app.domain.subscription.coordinator.SubscriptionCoordinator
import me.him188.ani.app.domain.subscription.facts.SubscriptionFacts
import me.him188.ani.app.domain.subscription.schedule.VersionListing
import me.him188.ani.app.domain.tvremote.TvCastSource
import me.him188.ani.app.platform.Context
import me.him188.ani.app.platform.files
import me.him188.ani.utils.io.resolve
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

/**
 * 订阅记录这一层的 Koin 登记: 存与锁 ([SubscriptionRecordStore])、放送判法、命令、读法、引导、新作通知、收藏联动、
 * 后台对系列、通知来源、协调器读写记录的那一层、换电视的规则. 文件在数据目录顶层 (按用户档的那份加用户后缀).
 * 订阅的模块 (`subscriptionModule`) 收进来; 应用起来时调 [startSubscriptionRecords].
 */
internal fun subscriptionRecordsModule(getContext: () -> Context): Module = module {
    val clock = { Clock.System.now().toEpochMilliseconds() }

    single<SubscriptionRecordStore> {
        val context = getContext()
        SubscriptionRecordStore(
            deviceFile = recordFileOf(JsonUserDataFile(context.files.dataDir.resolve(SubscriptionRecordStore.DEVICE_FILE_NAME), SubscriptionStoreState.serializer())),
            profileFile = recordFileOf(JsonUserDataFile(subscriptionProfileFile(context, UserProfiles.current), SubscriptionProfileState.serializer())),
            clock = clock,
        )
    }
    single<SubscriptionAiring> {
        val koin = getKoin()
        SubscriptionAiring(
            local = { subjectIds ->
                val repository = koin.get<SubjectCollectionRepository>()
                val now = Clock.System.now()
                val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
                buildMap {
                    for (id in subjectIds) repository.subjectCollectionOffline(id)?.let { put(id, it.airing(now, today).state) }
                }
            },
            // 已经读进来的那张表, 不等下载: 订阅是用户眼前的操作
            series = { koin.get<SeriesGraphTableRepository>().loaded()?.asLookup() },
            clock = clock,
        )
    }
    single<SubscriptionReads> {
        val koin = getKoin()
        // 协调器用到时再取 (它不在这个模块里建, 也不在建的时候互相要)
        SubscriptionReads(get(), clock, selection = flow { emitAll(koin.get<SubscriptionCoordinator>().selection) })
    }
    single<SubscriptionWatchedHere> { SubscriptionWatchedHere(get()) }
    single<EpisodeWatchedSink> { get<SubscriptionWatchedHere>() }
    single<SubscriptionBorrowedLineages> { SubscriptionBorrowedLineages(get()) }
    single<TvCastSource> { TvCastSource.create(getKoin(), subscribed = get<SubscriptionBorrowedLineages>()) }
    single<BorrowedLineages> { get<TvCastSource>() }
    single<SubscriptionCommands> {
        val koin = getKoin()
        SubscriptionCommands(
            get(), get(),
            airedFacts = { subjectId -> koin.get<SubscriptionFacts>().aired(subjectId) },
            supervisor = get<DownloadSupervisor>(),
            // 用到时再取 (版本列表列完会叫订阅重挑, 不在建的时候互相要)
            pinnable = { subjectId, versionKey -> koin.get<VersionListing>().pinnable(subjectId, versionKey) },
        )
    }
    single<SubscriptionNewWorks> {
        val koin = getKoin()
        SubscriptionNewWorks(get(), series = { koin.get<SeriesGraphTableRepository>().loaded()?.asLookup() })
    }
    single<SubscriptionFollowSeries> { SubscriptionFollowSeries(get(), get(), get()) }
    /** 手机与电视同步订阅时读写这台的 (同步本身见 tvremote) */
    single<SubscriptionSync> {
        val koin = getKoin()
        SubscriptionSync(
            get(), get(), get(),
            nameOf = { subjectId -> koin.get<AniDatabase>().subjectCollection().getById(subjectId)?.let { it.nameCn.ifEmpty { it.name } } },
        )
    }
    single<SubscriptionOnboarding> {
        val koin = getKoin()
        SubscriptionOnboarding(
            get(), get(),
            collectedSubjects = {
                koin.get<AniDatabase>().subjectCollection().collectedNames()
                    .map { rows -> rows.map { CollectedSubject(it.subjectId, it.nameCn.ifEmpty { it.name }, it.collectionType) } }
            },
            series = { koin.get<SeriesGraphTableRepository>().current()?.asLookup() },
            hideNsfw = { SubjectNsfw.mode.map { it == NsfwMode.HIDE } },
        )
    }
    /** 收藏联动 (照这个进程的用户档的收藏) */
    single<CollectionBindings> {
        val koin = getKoin()
        CollectionBindings(
            get(), get(), get(), get(),
            recentCollections = {
                koin.get<AniDatabase>().subjectCollection().mostRecentUpdated(BINDING_RECENT_COLLECTIONS)
                    .map { rows -> rows.map { CollectionStatus(it.subjectId, it.collectionType, it.lastUpdated, it.nameCn.ifEmpty { it.name }) } }
            },
            collectionsFetched = { koin.get<SubjectCollectionRepository>().collectionsFetched },
            subjectName = { subjectId -> koin.get<AniDatabase>().subjectCollection().getById(subjectId)?.let { it.nameCn.ifEmpty { it.name } } },
        )
    }
    /** 订阅这边后台发生的事, 最近几条记着给控制台看 */
    single<SubscriptionEventLog> { SubscriptionEventLog(clock = clock) }
    /** 应用替用户盯着的系列: 新作通知 */
    single<SubscriptionAutomation> {
        val koin = getKoin()
        SubscriptionAutomation(
            get(), get(),
            // 后台对系列可以等表读进来
            seriesGraph = { koin.get<SeriesGraphTableRepository>().current()?.asLookup() },
            hideNsfw = { SubjectNsfw.mode.value == NsfwMode.HIDE },
            events = get<SubscriptionEventLog>(),
        )
    }
    /** 订阅这边从订阅记录算出来、给通知列表的来源 (新作通知) */
    single<SubscriptionNotices> { SubscriptionNotices(get()) }
    /** 协调器读写订阅记录的那一层 */
    single<CoordinatorRecords> { SubscriptionCoordinatorRecords(get()) }
    single<DeviceMigrationFileRules>(named("subscription")) {
        val koin = getKoin()
        subscriptionDeviceMigrationRules(
            existing = { get<SubscriptionRecordStore>().state().device },
            // E15 导出那一刻还在的、这一次订阅自己下好的那几集 (下载列表读不出时不带, 新电视上一集都不重下)
            ownFinished = {
                val subscribedAt = koin.get<SubscriptionRecordStore>().state().subjects.mapValues { (_, it) -> it.subscribedAtMillis }
                withTimeoutOrNull(OWN_FINISHED_TIMEOUT) { koin.get<DownloadSupervisor>().downloads.filterNotNull().first() }?.let { ownFinishedOf(subscribedAt, it) }
            },
        )
    }
}

/**
 * 应用起来时调一次: 起收藏联动与后台对系列, 接上新作通知、换账号.
 */
internal fun startSubscriptionRecords(koin: Koin, scope: CoroutineScope) {
    val bindings = koin.get<CollectionBindings>()
    koin.get<SubscriptionAutomation>().start(scope)
    // 排着队的订阅 (导入、批量订阅) 在后台办, 上一次没办完的接着办
    koin.get<SubscriptionCommands>().startImports(scope)
    bindings.start(scope)
    // 从订阅记录算出来的通知 (所有用户档看到的一样; 看过、读过照各档自己的记录)
    koin.get<Notices>().addSource(koin.get<SubscriptionNotices>().newWorksNotices())
    // 换了 Bangumi 账号: 新账号的第一次同步不当成别的设备上改的收藏
    koin.getOrNull<SessionManager>()?.let { session -> scope.launch { session.accountChanges().collect { bindings.accountChanged() } } }
}

/**
 * 这个用户档换了 Bangumi 账号: 新登录 (本地档登录、换账号; [SessionEvent.NewLogin]) 或退出登录 (会话从有到没有). 续期不算.
 */
private fun SessionManager.accountChanges(): Flow<Unit> = merge(
    stateProvider.eventFlow.filterIsInstance<SessionEvent.NewLogin>().map { },
    sessionFlow.map { it is AccessTokenSession }.distinctUntilChanged().drop(1).filter { loggedIn -> !loggedIn }.map { },
)

/** 绑定看最近改过的这么多部收藏 */
private const val BINDING_RECENT_COLLECTIONS = 200

/** E15 导出时等下载列表读出来至多多久 */
private val OWN_FINISHED_TIMEOUT = 10.seconds
