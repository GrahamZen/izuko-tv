/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.facts

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectRecurrence
import me.him188.ani.app.data.network.TmdbSubjectMapRepository
import me.him188.ani.app.data.network.schedule.BangumiScheduleSource
import me.him188.ani.app.data.network.schedule.SiteTimes
import me.him188.ani.app.data.repository.episode.AnimeScheduleRepository
import me.him188.ani.app.data.repository.media.EpisodePreferencesRepository
import me.him188.ani.app.data.repository.subject.CollectionFetchedAt
import me.him188.ani.app.data.repository.subject.SubjectCollectionRepository
import me.him188.ani.app.domain.episode.EpisodeTimeHints
import me.him188.ani.app.domain.episode.GetSubjectEpisodeInfoBundleFlowUseCase
import me.him188.ani.app.domain.episode.SubjectTimeHints
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.download.supervisor.DownloadSupervisor
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.fetch.episodeFetchRequest
import me.him188.ani.app.domain.media.query.driveIdOf
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.mediasource.MediaSourceTags
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.subscription.AiredFacts
import me.him188.ani.app.domain.subscription.SubscriptionWatchedHere
import me.him188.ani.app.domain.subscription.rules.airedAtOf
import me.him188.ani.app.domain.subscription.rules.airedEpisodesOf
import me.him188.ani.app.domain.subscription.withWatchedHere
import me.him188.ani.datasources.api.source.SiteWideFeedMediaSource
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger
import me.him188.ani.utils.platform.currentTimeMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * [SubscriptionFacts] 的实现: 条目与分集读 [SubjectCollectionRepository] 本地的 (没有分集补取一次, 没有每周几点播出的从时间表查一次),
 * 提前量读 bangumi-data, 查一集的请求与选源输入照播放建的那一份 ([episodeFetchRequest]), 本机有哪几集读下载监督.
 *
 * @param finished [subjectId] 此刻算已完结 (订阅的放送判法)
 */
internal class SubscriptionFactsImpl(
    private val collections: SubjectCollectionRepository,
    private val schedule: AnimeScheduleRepository,
    private val scheduleSource: BangumiScheduleSource,
    private val sources: MediaSourceManager,
    private val infoBundles: GetSubjectEpisodeInfoBundleFlowUseCase,
    private val tmdbMap: TmdbSubjectMapRepository?,
    private val episodePreferences: EpisodePreferencesRepository,
    private val downloads: DownloadSupervisor,
    private val finished: suspend (subjectId: Int) -> Boolean,
    private val playbackLineages: suspend (subjectId: Int) -> PlaybackLineage? = { null },
    private val answeredSince: (sinceMillis: Long, except: Set<String>) -> Boolean = { _, _ -> false },
    /** R11 本机记的看过 (没收藏的作品): 条目与分集、看过的集都并上它; null = 只照收藏 (测试) */
    private val watchedHere: SubscriptionWatchedHere? = null,
    /** 首周连播了两集 (见 [SubjectTimeHints.doublePremiere]) */
    private val doublePremiere: suspend (subjectId: Int) -> Boolean = { false },
    /** 网盘登录着没有 (见 [QuerySource.signedOut]) */
    private val signIns: DriveSignIns = DriveSignIns({ flowOf(null) }, flowOf(emptySet())),
    private val clock: () -> Long = { currentTimeMillis() },
    private val zone: () -> TimeZone = { TimeZone.currentSystemDefault() },
) : SubscriptionFacts {
    override fun now(): Long = clock()

    override fun timeZone(): TimeZone = zone()

    override suspend fun playbackLineage(subjectId: Int): PlaybackLineage? = playbackLineages(subjectId)

    override fun answeredSince(sinceMillis: Long, except: Set<String>): Boolean = answeredSince.invoke(sinceMillis, except)

    // ---------------------------------------------------------------- 条目与分集

    private val lock = Mutex()
    private val backfilled = HashSet<Int>()
    private val recurrences = HashMap<Int, SubjectRecurrence?>()
    private val siteTimes = HashMap<Int, SiteTimes>()

    override suspend fun collection(subjectId: Int): SubjectCollectionInfo? {
        var info = collections.subjectCollectionOffline(subjectId)
        // 本地连条目都没有的 (别的设备同步来的、搬过来的): 当场补取一次 (要名字); 有条目没分集的 (多半还没开播): 上次取过的一天内不取, 交给每天的刷新
        val due = info == null || info.episodes.isEmpty() && collections.collectionFetchedAtOffline(subjectId)?.let { clock() - it.subjectMillis >= BACKFILL_AGAIN.inWholeMilliseconds } != false
        if (due && lock.withLock { backfilled.add(subjectId) }) {
            refreshCollection(subjectId)
            info = collections.subjectCollectionOffline(subjectId)
        }
        return info?.let { withRecurrence(it) }?.withWatchedHere(watchedHere?.current()?.get(subjectId))
    }

    override suspend fun refreshCollection(subjectId: Int): Boolean {
        val refreshed = refreshing(subjectId, "subject") { collections.refreshSubjectCollection(subjectId); true }
        synchronized(unreadLock) { if (refreshed) unread -= subjectId else unread += subjectId }
        return refreshed
    }

    /** 最近一次取条目与分集没取成的 (见 [unread]); 协调器的循环与每天的刷新都读写, 经 [unreadLock] */
    private val unread = HashSet<Int>()
    private val unreadLock = SynchronizedObject()

    override fun unread(subjectId: Int): Boolean = synchronized(unreadLock) { subjectId in unread }

    override suspend fun refreshProgress(subjectId: Int): Boolean =
        refreshing(subjectId, "progress") { collections.refreshEpisodeProgress(subjectId) }

    override suspend fun refreshSubject(subjectId: Int): Boolean =
        refreshing(subjectId, "subject alone") { collections.refreshSubjectOnly(subjectId); true }

    override suspend fun fetchedAt(subjectId: Int): CollectionFetchedAt? = collections.collectionFetchedAtOffline(subjectId)

    /** 从 bgm 取一次 ([what] 写进日志); 超时、出错算没取成. 取成了以后这一部的查询输入重新读 */
    private suspend fun refreshing(subjectId: Int, what: String, fetch: suspend () -> Boolean): Boolean {
        val refreshed = try {
            withTimeoutOrNull(REFRESH_TIMEOUT) { fetch() } == true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.info { "Subscription facts: refreshing the $what of subject $subjectId failed: ${reasonOf(e)}" }
            false
        }
        if (refreshed) lock.withLock { inputs.keys.removeAll { it.first == subjectId } }
        return refreshed
    }

    /** 条目表里还没补上每周几点播出的, 从时间表查一次 (每个进程每部一次): 知道时刻就从播出那一刻起算, 不用按日期多等 */
    private suspend fun withRecurrence(info: SubjectCollectionInfo): SubjectCollectionInfo {
        if (info.recurrence != null) return info
        val subjectId = info.subjectInfo.subjectId
        val known = lock.withLock { if (subjectId in recurrences) Result.success(recurrences[subjectId]) else null }
        val recurrence = known?.getOrNull() ?: if (known != null) null else {
            val fetched = try {
                withTimeoutOrNull(LOOKUP_TIMEOUT) { schedule.getSubjectRecurrence(subjectId, info.firstAirDateText()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.info { "Subscription facts: no broadcast time for subject $subjectId: ${reasonOf(e)}" }
                null
            }
            lock.withLock { recurrences[subjectId] = fetched }
            fetched
        }
        return recurrence?.let { info.copy(recurrence = it) } ?: info
    }

    override suspend fun timeHints(subjectId: Int, info: SubjectCollectionInfo): SubjectTimeHints =
        EpisodeTimeHints.hintsOf(siteTimesOf(subjectId, info), doublePremiere(subjectId))

    private suspend fun siteTimesOf(subjectId: Int, info: SubjectCollectionInfo): SiteTimes {
        lock.withLock { siteTimes[subjectId] }?.let { return it }
        val times = try {
            withTimeoutOrNull(LOOKUP_TIMEOUT) { scheduleSource.siteTimesOf(subjectId, info.firstAirDateText()) } ?: SiteTimes()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.info { "Subscription facts: no streaming site times for subject $subjectId: ${reasonOf(e)}" }
            SiteTimes()
        }
        lock.withLock { siteTimes[subjectId] = times }
        return times
    }

    private fun SubjectCollectionInfo.firstAirDateText(): String? = subjectInfo.airDate.takeIf { it.isValid }
        ?.let { "${it.year}-${it.month.toString().padStart(2, '0')}-${it.day.toString().padStart(2, '0')}" }

    override fun watchedFlow(subjectIds: Set<Int>): Flow<Map<Int, Set<Int>>> =
        combine(collections.subjectCollectionsOfflineFlow(subjectIds), watchedHere?.flow ?: flowOf(emptyMap())) { list, here ->
            list.associate { info ->
                info.subjectInfo.subjectId to info.episodes.filter { it.collectionType == UnifiedCollectionType.DONE }
                    .mapTo(HashSet()) { it.episodeInfo.episodeId } + here[info.subjectInfo.subjectId].orEmpty()
            }
        }.distinctUntilChanged()

    // ---------------------------------------------------------------- 源与请求

    override suspend fun sources(): List<QuerySource> {
        val webView = sources.mediaSourceTiersFlow().first().webViewSources
        val instances = sources.allInstances.first()
        val signedOut = signIns.signedOut(enabledDrives(instances)).first()
        return instances
            .filter { it.isEnabled }
            // 本机各个缓存存储的「本地缓存」源共用一个 id; 查询中心按 id 查, 一个 id 一个源
            .distinctBy { it.mediaSourceId }
            .map {
                QuerySource(
                    it.mediaSourceId, it.source.info.displayName, SourceCategory.of(it.source), it.mediaSourceId in webView,
                    background = MediaSourceTags.NO_BACKGROUND_QUERY !in it.config.tags,
                    siteFeed = (it.source as? SiteWideFeedMediaSource)?.siteWideFeedUrl != null,
                    signedOut = driveIdOf(it) in signedOut,
                )
            }
    }

    /** 启用着的源里的网盘 */
    private fun enabledDrives(instances: List<MediaSourceInstance>): Set<String> = instances.filter { it.isEnabled }.mapNotNullTo(HashSet()) { driveIdOf(it) }

    @OptIn(ExperimentalCoroutinesApi::class)
    override val sourcesChanged: Flow<Unit>
        get() = sources.allInstances.flatMapLatest { list ->
            val enabled = list.mapTo(HashSet()) { it.mediaSourceId to it.isEnabled }
            signIns.signedOut(enabledDrives(list)).map { enabled to it }
        }.distinctUntilChanged().drop(1).map { }

    @OptIn(ExperimentalCoroutinesApi::class)
    override val signedInToDrive: Flow<Unit>
        get() = sources.allInstances.map { enabledDrives(it) }.distinctUntilChanged().flatMapLatest { signIns.signIns(it) }

    override suspend fun disabledSources(): Set<String> {
        val instances = sources.allInstances.first()
        val enabled = instances.filter { it.isEnabled }.mapTo(HashSet()) { it.mediaSourceId }
        return instances.filter { !it.isEnabled && it.mediaSourceId !in enabled }.mapTo(HashSet()) { it.mediaSourceId }
    }

    /** 建好的输入 (按条目、分集), 带建的时刻: 每次重算都要, 建一次要读条目、系列与搜索名 */
    private val inputs = HashMap<Pair<Int, Int>, Pair<Long, EpisodeQueryInput>>()

    override suspend fun episode(subjectId: Int, episodeId: Int): EpisodeQueryInput? {
        val key = subjectId to episodeId
        val now = clock()
        lock.withLock { inputs[key]?.takeIf { now - it.first < INPUT_TTL.inWholeMilliseconds }?.second }?.let { return it }
        val input = try {
            withTimeoutOrNull(LOOKUP_TIMEOUT) {
                val bundle = infoBundles(flowOf(GetSubjectEpisodeInfoBundleFlowUseCase.SubjectIdAndEpisodeId(subjectId, episodeId))).first()
                EpisodeQueryInput(bundle, episodeFetchRequest(bundle, tmdbMap, episodePreferences, forAllUsers = true))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.info { "Subscription facts: episode $episodeId of subject $subjectId is not readable: ${reasonOf(e)}" }
            null
        } ?: return null
        lock.withLock { inputs[key] = now to input }
        return input
    }

    // ---------------------------------------------------------------- 本机有的

    override suspend fun aired(subjectId: Int): AiredFacts? {
        val info = collection(subjectId) ?: return null
        val now = Instant.fromEpochMilliseconds(clock())
        val aired = airedEpisodesOf(info, now, finished(subjectId)) ?: return null
        val local = withTimeoutOrNull(LOOKUP_TIMEOUT) { downloads.downloads.filterNotNull().first() }.orEmpty()
            .filter { it.subjectId == subjectId && it.presence != Presence.GONE && it.finished }
            .mapNotNullTo(HashSet()) { it.episodeId }
        return AiredFacts(aired, local, airedAtOf(info, now))
    }

    private fun reasonOf(e: Throwable): String = (e.message?.takeIf { it.isNotBlank() }?.take(120) ?: e::class.simpleName).orEmpty()

    private companion object {
        /** 有条目没分集的 (多半还没开播) 上次取过这么久以后才再补取 (首播、刷新间隔由协调器与每天的刷新管) */
        val BACKFILL_AGAIN: Duration = 1.days

        private val logger = logger<SubscriptionFactsImpl>()
        private val REFRESH_TIMEOUT = 30.seconds
        private val LOOKUP_TIMEOUT = 10.seconds

        /** 建好的请求留多久 (改了搜索名、分集变了, 至多这么久后照新的建; 刷新了条目当场作废) */
        private val INPUT_TTL = 10.minutes
    }
}
