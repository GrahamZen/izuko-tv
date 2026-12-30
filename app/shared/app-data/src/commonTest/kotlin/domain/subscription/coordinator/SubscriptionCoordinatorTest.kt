/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.data.repository.subject.CollectionFetchedAt
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.CacheCreateRejectedException
import me.him188.ani.app.domain.media.cache.engine.DummyMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.location.UnavailableMediaCache
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.WebSourceContinuation
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.DownloadTestCache
import me.him188.ani.app.domain.media.download.supervisor.CreateHolds
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblems
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.fetch.SiteCooldown
import me.him188.ani.app.domain.media.fetch.SiteCoolingState
import me.him188.ani.app.domain.media.fetch.batchedSizedSource
import me.him188.ani.app.domain.media.query.Query
import me.him188.ani.app.domain.media.query.QueryCenterFixture
import me.him188.ani.app.domain.media.query.QueryState
import me.him188.ani.app.domain.media.query.QueryWhat
import me.him188.ani.app.domain.media.query.SiteBudget
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveAuthException
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.app.domain.subscription.AiredBy
import me.him188.ani.app.domain.subscription.AiredFacts
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeMedia
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeRequest
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.EpisodeTrouble
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.LateAction
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubjectSelection
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.SubscriptionCoordinatorRecords
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.SubscriptionStoreState
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.TestRecordFiles
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.subscription.VersionChoice
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.VersionNews
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.app.domain.subscription.rules.LONG_DOWN_AFTER
import me.him188.ani.app.domain.subscription.rules.SelectionQueue
import me.him188.ani.app.domain.subscription.rules.SelectionRun
import me.him188.ani.app.domain.subscription.rules.SubjectMemory
import me.him188.ani.app.domain.subscription.rules.failedPicksReopened
import me.him188.ani.app.domain.subscription.rules.replacedWith
import me.him188.ani.app.domain.subscription.rules.versionAfter
import me.him188.ani.app.domain.subscription.rules.withAutoPick
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LateSource
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.domain.subscription.schedule.SelectionKind
import me.him188.ani.app.domain.subscription.schedule.VersionPreferenceKind
import me.him188.ani.app.domain.subscription.search
import me.him188.ani.app.domain.subscription.trouble
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.source.MatchKind
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.source.TestHttpMediaSource
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import me.him188.ani.utils.httpdownloader.DownloadRejection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 协调器: 装配见 [CoordinatorBench] (真的查询中心、选源服务与下载监督, 记录给假的; 条目三集, 日期在 1970 年, 测试的虚拟时间先推到「现在」1970-01-28 12:00Z).
 * 第 2 集 1970-01-27 播出 (按那天结束算), 断更等待时间照出厂 (BT 1 天).
 */
class SubscriptionCoordinatorTest {
    private val meow = TorrentLineage("dmhy", null, "喵萌", "1080P", listOf("CHS"))

    /** 一条 BT 资源; 同 [torrent] 的是同一个种子 (几个站收了同一个发布) */
    private fun media(id: String, alliance: String = "喵萌", episode: Int = 2, source: String = "dmhy", torrent: String = id): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = source,
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + torrent.hashCode().toUInt().toString(16).padStart(40, '0')),
        originalTitle = "[$alliance] 孤独摇滚 - 0$episode [1080P]",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = alliance, resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.single(EpisodeSort(episode)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    /** 推着虚拟时间等 [condition] 成立, 至多 [limit] */
    private suspend fun TestScope.until(limit: Duration = 2.hours, condition: suspend () -> Boolean) {
        var waited = Duration.ZERO
        while (!condition()) {
            check(waited < limit) { "the condition did not hold in $limit" }
            advanceTimeBy(1.seconds)
            runCurrent()
            waited += 1.seconds
        }
    }

    private val createdAt = 19.days.inWholeMilliseconds

    private val auto = PickedVersion(meow, "喵萌 1080P 简中", pickedAtMillis = createdAt)
    private val onMeow = SubscribedVersion(auto = auto, createdAtMillis = createdAt)

    /** 订上时还没有版本, 下载在第 2 集播出以后打开、第 2 集记了要 */
    private fun subject(
        version: SubscribedVersion = SubscribedVersion(createdAtMillis = createdAt),
        download: DownloadSwitch = DownloadSwitch(on = true, onAtMillis = createdAt + 9.days.inWholeMilliseconds),
        episodes: Map<Int, EpisodeRecord> = mapOf(1002 to episodeRecord(state = EpisodeState.WANT)),
        news: VersionNews? = null,
    ) = RecordedSubject(1, subscribedAtMillis = createdAt, version = version, download = download, episodes = episodes, news = news)

    /** 断更等待时间拉长 (BT 7 天): 不想看到断更的测试用 */
    private val patient = SubscriptionSettings(lateWait = LateWaits(btHours = 168))

    // ---------------------------------------------------------------- 选版本

    @Test
    fun `A2 a new subscription gets its version and the wanted episode is downloaded`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        // E3: 第一次有了版本, 记没看过
        assertNotNull(bench.records.subject.news)
        until { bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 } }
        val copy = bench.supervisor.downloads.filterNotNull().first().single { it.episodeId == 1002 }
        assertEquals(DownloadOwner.Subscription(1, createdAt), copy.owner)
        assertEquals("m2", copy.mediaId)
        assertTrue(bench.coordinator.decisions.value.any { it.action == "pick" })
    }

    @Test
    fun `J1_3 a changed preference leaves the version of a show already seen alone`() = runTest {
        var preferences = CoordinatorBench.btOnly
        val changes = MutableSharedFlow<VersionPreferenceKind>(extraBufferCapacity = 4)
        val bench = coordinatorBench(subject(), preferences = { preferences }, preferenceChanges = changes)
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        bench.records.userEdit { it.copy(news = null) }
        val picked = bench.records.subject.version.auto
        advanceTimeBy(1.minutes)
        preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌")))
        changes.emit(VersionPreferenceKind.DOWNLOAD)
        advanceTimeBy(1.hours)
        assertEquals(picked, bench.records.subject.version.auto)
        assertTrue(bench.coordinator.decisions.value.none { it.action == "select" && "preference" in it.reason })
    }

    @Test
    fun `A5 J1_3 a changed preference keeps the version a show already has whether seen or not`() = runTest {
        var preferences = CoordinatorBench.btOnly
        val changes = MutableSharedFlow<VersionPreferenceKind>(extraBufferCapacity = 4)
        val bench = coordinatorBench(subject(), preferences = { preferences }, preferenceChanges = changes)
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        val fetches = bench.fixture.fetches
        // 标题里有「喵萌」的不要了: 已经有版本的自动不动 (之后新订的照新偏好), 不重挑、不发请求
        advanceTimeBy(1.minutes)
        preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌")))
        changes.emit(VersionPreferenceKind.DOWNLOAD)
        advanceTimeBy(1.hours)
        runCurrent()
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        assertEquals(fetches, bench.fixture.fetches)
    }

    @Test
    fun `J1_3 a show that does not read when the preference changes selects again once it reads`() = runTest {
        // 一开始两个组都排除了: 查完没有满足偏好的 (还没有版本)
        var preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌", "桜都")))
        val changes = MutableSharedFlow<VersionPreferenceKind>(extraBufferCapacity = 4)
        var readable = true
        val bench = coordinatorBench(subject(), preferences = { preferences }, preferenceChanges = changes, collectionOf = { if (readable) CoordinatorBench.info else null })
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.miss != null }
        advanceTimeBy(1.minutes)
        // 偏好变的那一轮这一部读不出来: 先不补, 也不丢
        readable = false
        preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌")))
        changes.emit(VersionPreferenceKind.DOWNLOAD)
        advanceTimeBy(10.minutes)
        assertNull(bench.records.subject.version.auto)
        // 读出来了: 照存着的结果重挑
        readable = true
        bench.records.changesFlow.tryEmit(Unit)
        until { (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance == "桜都" }
    }

    // 验收 A174 (第十四轮审查 #19): 偏好变了照存着的结果重挑, 那一刻这一集的查询资料一时读不出: 不当没存着、不丢, 读得出了照存着的重挑, 不为重挑问各站
    @Test
    fun `A174 J1_3 a regroup whose episode details cannot be read yet picks again from the stored results once they read`() = runTest {
        var preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌", "桜都")))
        val changes = MutableSharedFlow<VersionPreferenceKind>(extraBufferCapacity = 4)
        var readable = true
        val bench = coordinatorBench(subject(), preferences = { preferences }, preferenceChanges = changes, episodeReadable = { readable }, sources = twoSources)
        // mikan 答了没有 (外站都答了才记查完没有, J3a); 挑定的那一路在 dmhy 上, 挑定以后顺着它看这一集只问 dmhy
        var mikanCalls = 0
        val mikan = TestHttpMediaSource(
            mediaSourceId = "mikan",
            fetch = {
                mikanCalls++
                batchedSizedSource(flowOf(emptyList()), flowOf(true), flowOf(0))
            },
        )
        bench.fixture.others = listOf(createTestMediaSourceInstance(mikan, instanceId = "mikan"))
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.miss != null }
        val calls = mikanCalls
        advanceTimeBy(1.minutes)
        readable = false
        preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌")))
        changes.emit(VersionPreferenceKind.DOWNLOAD)
        advanceTimeBy(20.minutes)
        runCurrent()
        assertNull(bench.records.subject.version.auto)
        readable = true
        until(limit = 2.hours) { (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance == "桜都" }
        assertEquals(calls, mikanCalls, "picked again from the stored results without asking the sites again")
        assertTrue(bench.coordinator.decisions.value.none { it.action == "regroup-unstored" }, "not taken as nothing stored")
    }

    /** 同时订着的三部 (1、2、3, 都还没有版本、都等着选): 记录是真的订阅记录; [broken] 里的作品算版本时出错 (读它的偏好时抛, 同偏好写错、选源抛出) */
    private class ThreeWorks(val coordinator: SubscriptionCoordinator, val records: SubscriptionCoordinatorRecords) {
        suspend fun picked(): Map<Int, Boolean> = records.snapshot().subjects.mapValues { it.value.version.auto != null }
        fun unanswered(subjectId: Int): Int = coordinator.decisions.value.count { it.subjectId == subjectId && it.action == "pick-unreachable" }
    }

    private fun TestScope.threeWorks(broken: () -> Set<Int>): ThreeWorks {
        val one = subject(episodes = emptyMap())
        val bench = coordinatorBench(one)
        bench.fixture.results = listOf(media("m2"))
        val ids = listOf(1, 2, 3)
        val files = TestRecordFiles()
        files.deviceFile.saved = SubscriptionStoreState(
            subjects = ids.associateWith { Subscription(one.subscribedAtMillis, download = one.download, episodes = one.episodes) },
            selections = ids.associateWith { SubjectSelection(one.version, SelectionRequest(SubscriptionOrigin.User, one.subscribedAtMillis + it)) },
        )
        val records = SubscriptionCoordinatorRecords(files.store(1) { testScheduler.currentTime })
        val coordinator = SubscriptionCoordinator(
            records = records,
            facts = bench.facts,
            queries = bench.fixture.center,
            selector = bench.selector,
            downloads = bench.supervisor,
            memory = CoordinatorMemory(CoordinatorBench.MemoryFile()),
            preferences = { id -> if (id in broken()) error("the preference of subject $id does not compile") else CoordinatorBench.btOnly },
            airing = { subjects -> subjects.associateWith { AiringState.AIRING } },
            preferenceChanges = emptyFlow(),
            scope = backgroundScope,
            clock = { testScheduler.currentTime },
            profileId = { 1 },
            profileExists = { true },
        )
        coordinator.start()
        return ThreeWorks(coordinator, records)
    }

    // 验收 A176 (第十五轮审查 #41): 一部作品算版本出错不挡后面的: 那一部照没答上来到头 (放开名额, 隔 30 分钟再来, 不每一轮都卡在它上面), 别的作品照常选;
    // 偏好改好了, 到了再来的时刻照常挑上
    @Test
    fun `A176 J3_3 a work whose versions cannot be worked out does not hold up the works after it`() = runTest {
        var sound = false
        val works = threeWorks(broken = { if (sound) emptySet() else setOf(1) })
        repeat(61) {
            advanceTimeBy(1.minutes)
            runCurrent()
        }
        assertEquals(mapOf(1 to false, 2 to true, 3 to true), works.picked())
        assertTrue(works.unanswered(1) in 1..3, "tried again every 30 minutes, not every round: ${works.unanswered(1)}")
        sound = true
        until(limit = 31.minutes) { works.picked().getValue(1) }
    }

    // 验收 A176 对照: 偏好都没问题时三部一部接一部挑上, 没有没答上来的
    @Test
    fun `A176 J3_3 with sound preferences the three works are picked one after another`() = runTest {
        val works = threeWorks(broken = { emptySet() })
        until(limit = 10.minutes) { works.picked().values.all { it } }
        assertEquals(0, (1..3).sumOf { works.unanswered(it) })
    }

    @Test
    fun `A5 J1_3 a changed preference picks a show without a version from the stored results without trying a site that just failed again`() = runTest {
        // 一开始两个组都排除了: 查完没有满足偏好的 (还没有版本)
        var preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌", "桜都")))
        val changes = MutableSharedFlow<VersionPreferenceKind>(extraBufferCapacity = 4)
        val mikan = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        val bench = coordinatorBench(
            subject(), preferences = { preferences }, preferenceChanges = changes,
            sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikan),
        )
        // mikan 先答了没有 (外站都答了才记查完没有, J3a), 之后打不开
        var mikanCalls = 0
        var mikanDown = false
        val down = TestHttpMediaSource(
            mediaSourceId = "mikan",
            fetch = {
                mikanCalls++
                if (mikanDown) throw IOException("site down")
                batchedSizedSource(flowOf(emptyList()), flowOf(true), flowOf(0))
            },
        )
        bench.fixture.others = listOf(createTestMediaSourceInstance(down, instanceId = "mikan"))
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.miss != null }
        mikanDown = true
        val calls = mikanCalls
        advanceTimeBy(1.minutes)
        // 偏好变了, 还没有版本的照新偏好在存着的里重挑 (只用存着的): 不为它去问那个站 (挑定以后顺着新的一路看这一集照常查)
        preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌")))
        changes.emit(VersionPreferenceKind.DOWNLOAD)
        until { (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance == "桜都" }
        assertEquals(calls, mikanCalls)
        assertTrue(bench.coordinator.decisions.value.any { it.action == "select" && "stored results" in it.reason })
    }

    @Test
    fun `A3 J1_2 picking again on a download switch uses the stored results only and asks no site again`() = runTest {
        var preferences = CoordinatorBench.btOnly
        val changes = MutableSharedFlow<VersionPreferenceKind>(extraBufferCapacity = 4)
        val mikan = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        val bench = coordinatorBench(
            subject(), preferences = { preferences }, preferenceChanges = changes,
            sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikan),
        )
        var mikanCalls = 0
        val down = TestHttpMediaSource(mediaSourceId = "mikan", fetch = { mikanCalls++; throw IOException("site down") })
        bench.fixture.others = listOf(createTestMediaSourceInstance(down, instanceId = "mikan"))
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        val fetches = bench.fixture.fetches
        // 刚连不上的记忆过了; 开关了下载 (R9), 那一套不要「喵萌」: 照存着的结果重挑, 不为重挑去问那个站 (它没存着结果, 当没答上来)
        advanceTimeBy(10.minutes)
        preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌")))
        bench.records.userEdit { it.copy(request = SelectionRequest(SubscriptionOrigin.User, testScheduler.currentTime)) }
        until { (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance == "桜都" }
        assertEquals(fetches, bench.fixture.fetches)
        assertEquals(1, mikanCalls)
    }

    @Test
    fun `a version is picked once the leading kind has answered without waiting for a slower later kind`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val preferences = CoordinatorBench.btOnly.copy(settings = MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.BT, SourceCategory.WEB)))
        val sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), QuerySource("web", "在线站", SourceCategory.WEB, webView = false))
        val bench = coordinatorBench(subject(), preferences = { preferences }, sources = sources)
        val slow = TestHttpMediaSource(
            mediaSourceId = "web",
            fetch = { batchedSizedSource(flow { gate.await(); emit(emptyList<MediaMatch>()) }, flowOf(true), flowOf(0)) },
        )
        bench.fixture.others = listOf(createTestMediaSourceInstance(slow, instanceId = "web"))
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until(limit = 2.minutes) { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        gate.complete(Unit)
        until(limit = 2.minutes) { bench.fixture.center.states().any { (key, state) -> key.sourceId == "web" && state is QueryState.Done } }
    }

    @Test
    fun `A6 J1_5 a preference change no version meets keeps the version a show already has`() = runTest {
        var preferences = CoordinatorBench.btOnly
        val changes = MutableSharedFlow<VersionPreferenceKind>(extraBufferCapacity = 4)
        val bench = coordinatorBench(subject(), preferences = { preferences }, preferenceChanges = changes)
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        advanceTimeBy(1.minutes)
        // 新偏好下哪个都不满足: 已经有版本的不动 (J1.3), 不写「暂无符合偏好的版本」, 不再选
        val selects = bench.coordinator.decisions.value.count { it.action == "select" }
        preferences = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌", "桜都")))
        changes.emit(VersionPreferenceKind.DOWNLOAD)
        advanceTimeBy(2.hours)
        runCurrent()
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        assertNull(bench.records.subject.version.miss)
        assertEquals(selects, bench.coordinator.decisions.value.count { it.action == "select" })
    }

    @Test
    fun `A3 J1_2 switching the download on before the version is seen picks again with the download set from the stored results`() = runTest {
        // 不下载、还没看过: 用播放那套 (挑喵萌); 下载那套不要喵萌
        var downloading = false
        val playing = CoordinatorBench.btOnly
        val download = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌")))
        val bench = coordinatorBench(subject(download = DownloadSwitch(), episodes = emptyMap()), preferences = { if (downloading) download else playing })
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        val fetches = bench.fixture.fetches
        // 在逐部查看里打开下载并保存 (命令记下 R9): 照存着的结果用下载那套重挑, 不再发请求
        advanceTimeBy(1.minutes)
        downloading = true
        val at = testScheduler.currentTime
        bench.records.userEdit {
            it.copy(download = DownloadSwitch(on = true, onAtMillis = at), news = null, request = SelectionRequest(SubscriptionOrigin.User, at))
        }
        until { (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance == "桜都" }
        assertEquals(fetches, bench.fixture.fetches)
        until { bench.records.subject.request == null }
    }

    // ---------------------------------------------------------------- 进度与从 bgm 取的

    @Test
    fun `progress watched elsewhere wakes the coordinator from the start`() = runTest {
        val watched = MutableStateFlow(emptyMap<Int, Set<Int>>())
        val bench = coordinatorBench(subject(version = onMeow), watched = watched)
        bench.records.settings = patient
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until { bench.fixture.fetches > 0 && bench.coordinator.status.value.subjects[1] != null }
        runCurrent()
        val rounds = bench.coordinator.status.value.roundsRun
        watched.value = mapOf(1 to setOf(1001))
        runCurrent()
        assertTrue(bench.coordinator.status.value.roundsRun > rounds)
    }

    /** 第 1 集看过、追平了 (第 2 集在盯, 不下载) 的条目 */
    private val firstWatched = CoordinatorBench.info.copy(
        episodes = CoordinatorBench.info.episodes.map { if (it.episodeInfo.episodeId == 1001) it.copy(collectionType = UnifiedCollectionType.DONE) else it },
    )

    private val trackingSecond = RecordedSubject(1, subscribedAtMillis = createdAt, version = onMeow)

    /** 下载开着、第 2 集在打开以后播出, 照 J2.5 自己要 (没记「要」): 用的那一路没有就等它, 断更照 J4 */
    private fun autoNew() = subject(version = onMeow, download = DownloadSwitch(on = true, onAtMillis = createdAt + 3.days.inWholeMilliseconds), episodes = emptyMap())

    /** 下载关着、只在盯第 2 集 (配 [firstWatched]: 第 1 集看过, 没记「要」): 断更只提醒 (J5.2) */
    private fun trackingOnly() = subject(version = onMeow, download = DownloadSwitch(), episodes = emptyMap())

    // 验收 B13
    @Test
    fun `the progress of a work that may notify a new episode is synced in the background before the notice`() = runTest {
        val gate = CompletableDeferred<Boolean>()
        val synced = mutableListOf<Int>()
        val watched = MutableStateFlow(emptyMap<Int, Set<Int>>())
        val bench = coordinatorBench(trackingSecond, watched = watched, info = firstWatched, refreshProgressOf = { synced += it; gate.await() })
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { synced.isNotEmpty() }
        until { bench.coordinator.status.value.subjects[1]?.episodes?.any { it.episodeId == 1002 && it.availableAtMillis != null } == true }
        assertFalse(bench.coordinator.status.value.subjects[1]!!.progressSynced)
        val rounds = bench.coordinator.status.value.roundsRun
        watched.value = mapOf(1 to setOf(1001))
        runCurrent()
        assertTrue(bench.coordinator.status.value.roundsRun > rounds)
        gate.complete(true)
        until { bench.coordinator.status.value.subjects[1]?.progressSynced == true }
        advanceTimeBy(1.hours)
        assertEquals(listOf(1), synced)
    }

    @Test
    fun `progress continue watching already fetched in this process is not synced again`() = runTest {
        val calls = mutableListOf<Int>()
        val bench = coordinatorBench(
            trackingSecond, info = firstWatched,
            fetchedAtOf = { CollectionFetchedAt(testScheduler.currentTime, testScheduler.currentTime) },
            refreshProgressOf = { calls += it; true },
        )
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.coordinator.status.value.subjects[1]?.episodes?.any { it.episodeId == 1002 && it.availableAtMillis != null } == true }
        until { bench.coordinator.status.value.subjects[1]?.progressSynced == true }
        advanceTimeBy(1.hours)
        assertEquals(emptyList(), calls)
    }

    @Test
    fun `a show on air fetched within the hour is not read again until the next hour`() = runTest {
        val calls = mutableListOf<String>()
        var fetched = 0L
        val bench = coordinatorBench(
            subject(),
            fetchedAtOf = { CollectionFetchedAt(fetched, fetched) },
            refreshCollectionOf = { calls += "all"; fetched = testScheduler.currentTime; true },
            refreshSubjectOf = { calls += "subject"; true },
            refreshProgressOf = { calls += "progress"; true },
        )
        fetched = testScheduler.currentTime - 30.minutes.inWholeMilliseconds
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.coordinator.status.value.subjects[1] != null }
        assertEquals(emptyList(), calls)
        advanceTimeBy(1.hours + 1.minutes)
        assertEquals(listOf("all"), calls)
    }

    @Test
    fun `a show on air is read from bangumi once at start and then hourly without syncing progress again`() = runTest {
        val calls = mutableListOf<String>()
        var fetched = 0L
        val bench = coordinatorBench(
            trackingSecond, info = firstWatched,
            fetchedAtOf = { CollectionFetchedAt(fetched, fetched) },
            refreshCollectionOf = { calls += "all"; fetched = testScheduler.currentTime; true },
            refreshSubjectOf = { calls += "subject"; fetched = testScheduler.currentTime; true },
            refreshProgressOf = { calls += "progress"; fetched = testScheduler.currentTime; true },
        )
        fetched = testScheduler.currentTime - 2.days.inWholeMilliseconds
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.coordinator.status.value.subjects[1]?.episodes?.any { it.episodeId == 1002 && it.availableAtMillis != null } == true }
        until { bench.coordinator.status.value.subjects[1]?.progressSynced == true }
        assertEquals(listOf("all"), calls)
        advanceTimeBy(10.hours)
        assertTrue(calls.all { it == "all" }, "$calls")
        assertTrue(calls.size in 10..12, "每小时一次: $calls")
    }

    @Test
    fun `A216 a show that just finished is read from bangumi once a day from the last read`() = runTest {
        val reads = mutableListOf<Long>()
        val start = 27.days.inWholeMilliseconds + 12.hours.inWholeMilliseconds
        var fetched = start - 5.hours.inWholeMilliseconds
        val bench = coordinatorBench(
            subject(), airingOf = { AiringState.FINISHED }, fetchedAtOf = { CollectionFetchedAt(fetched, fetched) },
            refreshCollectionOf = { fetched = testScheduler.currentTime; reads += (fetched - start) / 3_600_000; true },
        )
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        advanceTimeBy(18.hours)
        assertEquals(emptyList(), reads)
        advanceTimeBy(2.days + 8.hours)
        assertEquals(listOf(19L, 43L, 67L), reads)
    }

    @Test
    fun `the progress of a work that cannot notify a new episode is not synced`() = runTest {
        val synced = mutableListOf<Int>()
        val bench = coordinatorBench(subject(), refreshProgressOf = { synced += it; true })
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 } }
        advanceTimeBy(1.hours)
        assertEquals(emptyList(), synced)
        assertFalse(bench.coordinator.status.value.subjects[1]!!.progressSynced)
    }

    @Test
    fun `a work whose new episode notice is still kept has its progress synced even when it cannot notify again`() = runTest {
        // 11.1: 当前用户档还留着新剧集通知 (完结了、没有在盯的集也一样): 这个进程里对一次进度, 在别的设备上看过了的通知照进度清
        val synced = mutableListOf<Int>()
        val bench = coordinatorBench(subject(), refreshProgressOf = { synced += it; true })
        bench.records.noticed = true
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { synced.isNotEmpty() }
        assertEquals(listOf(1), synced)
        until { bench.coordinator.status.value.subjects[1]?.progressSynced == true }
    }

    @Test
    fun `the selection progress is given as soon as a selection starts without waiting for the round to settle`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var reads = 0
        val sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false))
        val bench = coordinatorBench(subject(), sourcesOf = { if (reads++ > 0) gate.await(); sources })
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { reads > 1 }
        assertEquals(listOf(1), bench.coordinator.selection.value.current.map { it.subjectId })
        gate.complete(Unit)
        until { bench.records.subject.version.auto != null }
    }

    @Test
    fun `the daily refresh from bangumi does not hold up the loop`() = runTest {
        val gate = CompletableDeferred<Boolean>()
        var refreshes = 0
        val bench = coordinatorBench(subject(), refreshCollectionOf = { refreshes++; gate.await() })
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals(1, refreshes)
        gate.complete(true)
    }

    @Test
    fun `a work subscribed later is prepared outside the loop and joins once ready`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var loads = 0
        var loading = false
        val bench = coordinatorBench(subject(), collectionOf = { if (loading) { loads++; gate.await() }; CoordinatorBench.info })
        bench.fixture.results = listOf(media("m2"))
        bench.records.gone = true
        bench.coordinator.start()
        until { bench.coordinator.status.value.lastRoundAtMillis != null }
        loading = true
        bench.records.gone = false
        bench.records.changesFlow.tryEmit(Unit)
        until { loads == 1 }
        loading = false
        val rounds = bench.coordinator.status.value.roundsRun
        bench.records.changesFlow.tryEmit(Unit)
        until { bench.coordinator.status.value.roundsRun > rounds }
        assertNull(bench.coordinator.status.value.subjects[1])
        gate.complete(Unit)
        until { bench.records.subject.version.auto != null }
        assertEquals(1, loads)
    }

    // 验收 A299
    @Test
    fun `A299 T2a an episode whose broadcast time moved earlier is looked for as soon as the new times arrive`() = runTest {
        fun airing(day: Int) = CoordinatorBench.info.copy(
            episodes = CoordinatorBench.info.episodes.map {
                if (it.episodeInfo.episodeId == 1003) it.copy(episodeInfo = it.episodeInfo.copy(airDate = PackedDate(1970, 1, day))) else it
            },
        )
        var info = airing(day = 31)
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val bench = coordinatorBench(
            subject(version = onMeow, episodes = mapOf(1003 to episodeRecord(state = EpisodeState.WANT))),
            info = info, collectionOf = { info }, timesChanges = changes,
        )
        bench.fixture.results = listOf(media("m3", episode = 3))
        bench.coordinator.start()
        advanceTimeBy(1.minutes)
        suspend fun downloading() = bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1003 }
        // 改早到昨天: 没有别的事叫醒时照旧等着
        info = airing(day = 27)
        advanceTimeBy(2.minutes)
        runCurrent()
        assertFalse(downloading())
        changes.emit(Unit)
        until(limit = 1.minutes) { downloading() }
    }

    /** dmhy 以外再有一个源 mikan, 它所在的站这一小时后台的次数用完了: 后台的查询被它自己的挡拦着 */
    private suspend fun TestScope.benchWithHeldSource(subject: RecordedSubject): CoordinatorBench {
        val mikan = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        val bench = coordinatorBench(subject, sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikan))
        val held = TestHttpMediaSource(mediaSourceId = "mikan", fetch = { error("the site is held, nothing is sent") })
        bench.fixture.others = listOf(createTestMediaSourceInstance(held, instanceId = "mikan"))
        repeat(SiteBudget.PER_HOUR - SiteBudget.RESERVE) { bench.fixture.budget.recordSent("mikan") }
        return bench
    }

    @Test
    fun `a source held by its own hold does not keep the selection waiting`() = runTest {
        val bench = benchWithHeldSource(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until(limit = 2.minutes) { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
    }

    // 第十一轮审查 P1-4: 已完结作品第 2 集没写播出日期, 用的那一路没有、别的组有; 读资料带一点延迟、每轮时钟都往前走:
    // 几轮之内建起下载, 对外不反复取 (一次查找的有效那一段照开始找的那一刻定, 不每轮重算)
    @Test
    fun `J3_2 an undated episode asked for is searched once and downloaded without spinning`() = runTest {
        val undated = CoordinatorBench.info.copy(
            episodes = CoordinatorBench.info.episodes.map {
                if (it.episodeInfo.episodeId == 1002) it.copy(episodeInfo = it.episodeInfo.copy(airDate = PackedDate.Invalid)) else it
            },
        )
        val pinned = SubscribedVersion(mode = VersionMode.PINNED, pinned = auto, createdAtMillis = createdAt)
        val bench = coordinatorBench(
            subject(version = pinned), airingOf = { AiringState.FINISHED }, info = undated,
            collectionOf = {
                delay(10)
                undated
            },
        )
        bench.fixture.results = listOf(media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until(limit = 10.minutes) { bench.copies().any { it.mediaId == "s2" } }
        val rounds = bench.coordinator.status.value.roundsRun
        assertTrue(rounds < 100, "the coordinator ran $rounds rounds")
        assertTrue(bench.fixture.fetches <= 2, "fetched ${bench.fixture.fetches} times")
    }

    // 第十一轮审查 #7: 亲手要下的老集, 用的那一路上那一条建不成、这一路上没别的了, 别的组有: 照这一段的结果当场在所有组里挑, 不等到下一段
    @Test
    fun `J6_2 an asked old episode whose route has nothing else takes another group at once`() = runTest {
        val pinned = SubscribedVersion(mode = VersionMode.PINNED, pinned = auto, createdAtMillis = createdAt)
        val bench = coordinatorBench(
            subject(version = pinned),
            createFailure = { media -> IllegalStateException("bad link").takeIf { media.mediaId == "m2" } },
            supervisorTick = 1.minutes,
        )
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until(limit = 2.hours) { bench.copies().any { it.mediaId == "s2" } }
    }

    // 第十一轮审查 #9: 播放时后台的选版本被挡着, 你又按了重选 (或导入): 后台那一次让出名额, 照你按的当场选
    @Test
    fun `J3_3 a background selection held by playback gives way to one the user asks for`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.fixture.playing.value = true
        bench.coordinator.start()
        until(limit = 2.minutes) { bench.coordinator.selection.value.current.isNotEmpty() }
        advanceTimeBy(5.minutes)
        runCurrent()
        assertNull(bench.records.subject.version.auto, "the background selection waits while playing")
        bench.records.userEdit { it.copy(request = SelectionRequest(SubscriptionOrigin.User, testScheduler.currentTime)) }
        until(limit = 2.minutes) { bench.records.subject.version.auto != null }
    }

    @Test
    fun `J3_3 a selection with every source held by its own hold ends without waiting`() = runTest {
        val bench = coordinatorBench(subject())
        repeat(SiteBudget.PER_HOUR - SiteBudget.RESERVE) { bench.fixture.budget.recordSent("dmhy") }
        bench.coordinator.start()
        until(limit = 2.minutes) { bench.coordinator.selection.value.current.isEmpty() && bench.coordinator.selection.value.queued.isNotEmpty() }
        assertNull(bench.records.subject.version.auto)
        assertNull(bench.records.subject.version.miss)
        assertTrue(bench.coordinator.selection.value.queued.single().retryAtMillis > testScheduler.currentTime)
    }

    @Test
    fun `J3a a selection where one outside site fails and the others have nothing is tried again and not recorded as missing`() = runTest {
        val mikan = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        val bench = coordinatorBench(subject(), sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikan))
        val down = TestHttpMediaSource(mediaSourceId = "mikan", fetch = { throw IOException("site down") })
        bench.fixture.others = listOf(createTestMediaSourceInstance(down, instanceId = "mikan"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = SelectionQueue.TIMEOUT + 2.minutes) { bench.coordinator.selection.value.current.isEmpty() && bench.coordinator.selection.value.queued.isNotEmpty() }
        assertNull(bench.records.subject.version.miss, "not recorded as nothing meeting the preference")
        assertTrue(bench.coordinator.selection.value.queued.single().retryAtMillis > testScheduler.currentTime)
    }

    @Test
    fun `A221 J3_3 a source of a kind outside the version preference that fails does not keep the selection waiting`() = runTest {
        // 偏好只要 BT: 在线站打不开, 动漫花园答了没有 —— 在线站答不答都挑不出满足偏好的, 当场记查完没有, 不等 30 分钟再选
        val sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), QuerySource("web", "在线站", SourceCategory.WEB, webView = false))
        val bench = coordinatorBench(subject(), preferences = { CoordinatorBench.btOnly }, sources = sources)
        val down = TestHttpMediaSource(mediaSourceId = "web", fetch = { throw IOException("site down") })
        bench.fixture.others = listOf(createTestMediaSourceInstance(down, instanceId = "web"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = SelectionQueue.TIMEOUT + 2.minutes) { bench.records.subject.version.miss != null }
        assertEquals(0, bench.coordinator.decisions.value.count { it.action == "pick-unreachable" })
    }

    @Test
    fun `A94 J3a a site failing for over a day is not waited for and the others answering nothing is recorded`() = runTest {
        // mikan 一直打不开, 动漫花园答了没有: 头一天照没答上来 30 分钟后再选; 连着一天以上不通以后不等它, 记查完没有
        val mikan = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        val bench = coordinatorBench(subject(), sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikan))
        val down = TestHttpMediaSource(mediaSourceId = "mikan", fetch = { throw IOException("site down") })
        bench.fixture.others = listOf(createTestMediaSourceInstance(down, instanceId = "mikan"))
        bench.fixture.results = emptyList()
        val startedAt = testScheduler.currentTime
        bench.coordinator.start()
        until(limit = 3.days) { bench.records.subject.version.miss != null }
        assertTrue(testScheduler.currentTime - startedAt >= LONG_DOWN_AFTER.inWholeMilliseconds, "not before the site is down for a day")
    }

    @Test
    fun `a premiere date changed in the series table is re-read once even when another round runs meanwhile`() = runTest {
        // 重读还没回来时又算了一轮: 同一个改期不再排一遍
        var reads = 0
        val gate = CompletableDeferred<Boolean>()
        val bench = coordinatorBench(
            subject(), airingOf = { AiringState.NOT_AIRED }, seriesAirDate = { PackedDate(1970, 3, 1) },
            refreshCollectionOf = { reads++; gate.await() },
        )
        bench.coordinator.start()
        until { reads == 1 }
        repeat(3) {
            bench.coordinator.recomputeNow(null)
            advanceTimeBy(2.seconds)
            runCurrent()
        }
        gate.complete(true)
        advanceTimeBy(1.minutes)
        runCurrent()
        assertEquals(1, reads)
    }

    @Test
    fun `A210 J3_2 J3_3 while one site stays down the sites that answered nothing are asked again at the next check`() = runTest {
        // mikan 一直打不开, 动漫花园刚播时答了没有 (还没人发), 一小时后发了: 到下一个补查点照样重问动漫花园, 不等 mikan 满一天
        val mikan = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        val bench = coordinatorBench(subject(), sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikan))
        val down = TestHttpMediaSource(mediaSourceId = "mikan", fetch = { throw IOException("site down") })
        bench.fixture.others = listOf(createTestMediaSourceInstance(down, instanceId = "mikan"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        advanceTimeBy(1.hours)
        bench.fixture.results = listOf(media("m2"))
        // 最近一集播出后 1 天的那个点在 3 小时处
        until(limit = 3.hours) { bench.records.subject.version.auto != null }
    }

    @Test
    fun `A300 J3_3 a selection started without network picks as soon as the sources answer after it is back`() = runTest {
        // 断网时开始选, 25 分钟后网络回来: 动漫花园先答 (还没人发), 蜜柑慢 10 秒、有满足偏好的. 第一个答了时不当成过了 10 分钟, 等蜜柑答了选上
        val mikan = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        val bench = coordinatorBench(subject(), sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), mikan))
        val slow = TestHttpMediaSource(
            mediaSourceId = "mikan",
            fetch = {
                delay(10.seconds)
                val matches = listOf(MediaMatch(media("m2"), MatchKind.EXACT))
                batchedSizedSource(flowOf(matches), flowOf(true), flowOf(matches.size))
            },
        )
        bench.fixture.others = listOf(createTestMediaSourceInstance(slow, instanceId = "mikan"))
        bench.fixture.results = emptyList()
        bench.fixture.online.value = false
        bench.coordinator.start()
        advanceTimeBy(25.minutes)
        runCurrent()
        assertTrue(bench.coordinator.selection.value.current.isNotEmpty(), "still choosing while there is no network")
        bench.fixture.online.value = true
        until(limit = 1.minutes) { bench.records.subject.version.auto != null }
        assertEquals(0, bench.coordinator.decisions.value.count { it.action == "pick-unreachable" })
    }

    @Test
    fun `J3_3 a selection whose episode cannot be read ends and frees the slot for the next show`() = runTest {
        // 要查的那一集读不出来 (分集资料一直读不到): 这一轮当场到头, 放开名额, 隔 30 分钟再来 (那时重新定查哪一集)
        val bench = coordinatorBench(subject(), episodeReadable = { false })
        bench.coordinator.start()
        until(limit = SelectionQueue.TIMEOUT + 2.minutes) { bench.coordinator.selection.value.current.isEmpty() && bench.coordinator.selection.value.queued.isNotEmpty() }
        assertNull(bench.records.subject.version.miss, "not recorded as nothing meeting the preference")
        assertTrue(bench.coordinator.selection.value.queued.single().retryAtMillis > testScheduler.currentTime)
    }

    @Test
    fun `J3_3 a selection stuck on an unreadable episode before a restart ends after it too`() = runTest {
        // 重启前正在选的那一次 (记在协调器的文件里) 查的那一集已经读不出来了
        val memory = CoordinatorBench.MemoryFile()
        val startedAt = 27.days.inWholeMilliseconds
        memory.saved = CoordinatorMemoryState(
            subjects = mapOf(1 to SubjectMemory(subscribedAtMillis = createdAt, selection = SelectionRun(startedAt, SelectionKind.NEW, userAsked = false, episodeId = 1002, fetchedAfter = 0, sources = setOf("dmhy")))),
        )
        val bench = coordinatorBench(subject(), memoryFile = memory, episodeReadable = { false })
        bench.coordinator.start()
        until(limit = SelectionQueue.TIMEOUT + 2.minutes) { memory.saved?.subjects?.get(1)?.selection?.startedAtMillis != startedAt }
        assertTrue(bench.coordinator.selection.value.current.none { it.startedAtMillis == startedAt })
    }

    @Test
    fun `the selection batch is gone once its subjects are done`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        until { bench.coordinator.selection.value.current.isEmpty() }
        assertTrue(bench.coordinator.selection.value.batches.isEmpty())
    }

    // ---------------------------------------------------------------- 顺着用的那一路看

    @Test
    fun `J1_3 J1_4 after the preference excludes the route in use an automatic and a pinned version look up the same`() = runTest {
        // 用的那一路是喵萌, 之后在选源时把喵萌加进了排除的字幕组: 指定的、自动挑定的都只核对作品、季、集, 照样取到第 2 集
        val excluding = SelectionPreferences(
            MediaPreference.Empty,
            MediaPreference.PlatformDefault.copy(excludedAlliancePatterns = listOf("喵萌")),
            MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.BT)),
        )
        val pinned = SubscribedVersion(mode = VersionMode.PINNED, pinned = auto, createdAtMillis = createdAt)
        val bench = coordinatorBench(subject(version = pinned), preferences = { excluding })
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.records.subject.episode(1002).found != null }
        assertEquals("m2", bench.records.subject.episode(1002).found?.mediaId)
        val automatic = coordinatorBench(subject(version = onMeow), preferences = { excluding })
        automatic.fixture.results = listOf(media("m2"))
        automatic.coordinator.start()
        until { automatic.records.subject.episode(1002).found != null }
        assertEquals("m2", automatic.records.subject.episode(1002).found?.mediaId)
    }
    @Test
    fun `J1_3 an automatic version still skips another episode of its route`() = runTest {
        // 不套偏好里的排除也照常核对集: 这一路只有第 1 集时不当成第 2 集
        val excluding = SelectionPreferences(
            MediaPreference.Empty,
            MediaPreference.PlatformDefault.copy(excludedAlliancePatterns = listOf("喵萌")),
            MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.BT)),
        )
        val automatic = coordinatorBench(subject(version = onMeow), preferences = { excluding })
        automatic.fixture.results = listOf(media("m1", episode = 1))
        automatic.coordinator.start()
        until { automatic.coordinator.snapshot().needs.any { it.episodeId == 1002 } && automatic.fixture.fetches > 0 }
        advanceTimeBy(1.minutes)
        runCurrent()
        assertNull(automatic.records.subject.episode(1002).found)
    }

    @Test
    fun `a query finished elsewhere for the same key is judged again`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until { bench.coordinator.snapshot().needs.any { it.episodeId == 1002 } && bench.fixture.fetches > 0 }
        assertNull(bench.records.subject.episode(1002).found)
        // 别处 (版本列表里按刷新) 交了同一个查询, 这一次喵萌有了: 协调器拿新结果重判
        bench.fixture.results = listOf(media("m2"))
        advanceTimeBy(1.hours)
        bench.fixture.center.submit(Query("dmhy", QueryWhat.Search(QueryCenterFixture.request(1, 2)), testScheduler.currentTime, Urgency.Interactive))
        until { bench.records.subject.episode(1002).found != null }
        assertEquals("m2", bench.records.subject.episode(1002).found?.mediaId)
    }

    @Test
    fun `A56 E16 an episode not downloaded shows on the version once a look for another episode brings it back`() = runTest {
        val memoryFile = CoordinatorBench.MemoryFile()
        val bench = coordinatorBench(subject(version = onMeow), memoryFile = memoryFile)
        bench.fixture.results = listOf(media("m1", episode = 1), media("m2"))
        bench.coordinator.start()
        until { bench.coordinator.status.value.subjects[1]?.episodes?.singleOrNull { it.episodeId == 1001 }?.stage == EpisodeStage.AVAILABLE }
        // 只记进协调器的存档 (R10), 不是查到的 (R6.6); 不另发请求
        assertNull(bench.records.subject.episode(1001).found)
        assertEquals(setOf(1001), memoryFile.saved?.subjects?.get(1)?.onRoute?.episodes)
        assertEquals(1, bench.fixture.fetches)
    }

    @Test
    fun `A56a E16 an episode the site of the version no longer lists shows on the version through another site`() = runTest {
        val memoryFile = CoordinatorBench.MemoryFile()
        val bench = coordinatorBench(subject(), memoryFile = memoryFile, sources = twoSources)
        // 平时问的站只列出最近的第 2 集, 同一字幕组同规格的第 1 集在另一个站上
        bench.fixture.results = listOf(media("m2"))
        bench.mikanAnswers(media("k2", source = "mikan", torrent = "m2"), media("k1", episode = 1, source = "mikan"))
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals("dmhy", bench.records.subject.version.auto?.lineage?.mediaSourceId)
        until { bench.coordinator.status.value.subjects[1]?.episodes?.singleOrNull { it.episodeId == 1001 }?.stage == EpisodeStage.AVAILABLE }
        assertEquals(setOf(1001), memoryFile.saved?.subjects?.get(1)?.onRoute?.episodes)
        // 只用来算阶段: 不算查到、不下
        assertNull(bench.records.subject.episode(1001).found)
        assertTrue(bench.copies(1001).isEmpty())
    }

    @Test
    fun `episodes sharing one query are each judged on their own`() = runTest {
        val wanted = mapOf(1001 to episodeRecord(state = EpisodeState.WANT), 1002 to episodeRecord(state = EpisodeState.WANT))
        val bench = coordinatorBench(subject(version = onMeow, episodes = wanted))
        bench.fixture.results = listOf(media("m1", episode = 1), media("m2"))
        bench.coordinator.start()
        until { bench.records.subject.episode(1001).found != null && bench.records.subject.episode(1002).found != null }
        assertEquals(1, bench.fixture.fetches)
        assertEquals("m1", bench.records.subject.episode(1001).found?.mediaId)
        assertEquals("m2", bench.records.subject.episode(1002).found?.mediaId)
    }

    @Test
    fun `a change of the query holds is shown at once`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow))
        bench.records.settings = patient
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        fun episode2() = bench.coordinator.status.value.subjects[1]?.episodes?.singleOrNull { it.episodeId == 1002 }
        until { bench.fixture.fetches > 0 && episode2() != null }
        runCurrent()
        assertNull(episode2()?.lookHold)
        bench.fixture.online.value = false
        runCurrent()
        assertIs<LookHold.Busy>(episode2()?.lookHold)
        bench.fixture.online.value = true
        runCurrent()
        assertNull(episode2()?.lookHold)
    }

    // ---------------------------------------------------------------- 断更与另找

    /** dmhy 与 mikan 两个源 */
    private val twoSources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false))

    /** 另一个源 mikan (另一个站), 搜索照 [found] 答 */
    private fun CoordinatorBench.mikanAnswers(vararg found: Media) {
        val mikan = TestHttpMediaSource(
            mediaSourceId = "mikan",
            fetch = {
                val matches = found.map { MediaMatch(it, MatchKind.EXACT) }
                batchedSizedSource(flowOf(matches), flowOf(true), flowOf(matches.size))
            },
        )
        fixture.others = listOf(createTestMediaSourceInstance(mikan, instanceId = "mikan"))
    }

    /** 第 2 集此刻在协调器眼里的样子; 协调器还没算出这一部时为 null */
    private fun CoordinatorBench.episode2OrNull() = coordinator.status.value.subjects[1]?.episodes?.singleOrNull { it.episodeId == 1002 }

    private fun CoordinatorBench.episode2() = assertNotNull(episode2OrNull())

    private suspend fun CoordinatorBench.copies(episodeId: Int = 1002) =
        supervisor.downloads.filterNotNull().first().filter { it.episodeId == episodeId && it.presence != Presence.GONE }

    /** O7 换成 [lineage] 那一路 ([label]): 只改版本 (各集照 7.1a 从这一刻重新判) */
    private fun TestScope.versionChanged(bench: CoordinatorBench, lineage: TorrentLineage, label: String) {
        bench.records.userEdit { subject ->
            val now = testScheduler.currentTime
            val version = versionAfter(subject.version, VersionChoice.Pinned(lineage, label), now)
            // 同 O7: 你挑的判过下不成的当场开新请求照新的一路 (7.1b)
            subject.copy(version = version, episodes = subject.episodes.failedPicksReopened(version.inUse?.pickedAtMillis ?: 0, now))
        }
    }

    /** 原来那一路 (喵萌) 后来出了第 2 集: 照它答, 推着时间等协调器到点再看到它 */
    private suspend fun TestScope.originalReleases(bench: CoordinatorBench) {
        bench.fixture.results = listOf(media("m2"))
        until(limit = 2.days) { bench.records.subject.episode(1002).found?.mediaId == "m2" }
        runCurrent()
    }

    @Test
    fun `A21 J4_1 J5_1 a late episode on the automatic version is downloaded from another version for that episode only`() = runTest {
        val bench = coordinatorBench(autoNew(), sources = twoSources)
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = 2.days) { bench.copies().isNotEmpty() }
        assertEquals("k2", bench.copies().single().mediaId)
        val record = bench.records.subject.episode(1002)
        assertEquals(TroubleKind.LATE, record.trouble?.kind)
        assertEquals(TestPick("k2", "mikan", record.media!!.atMillis, byUser = false), record.media)
        assertEquals(SearchState.FOUND, bench.episode2().problem?.search)
        // 版本不换, 也不重挑
        assertEquals(auto, bench.records.subject.version.auto)
        assertEquals(1, bench.coordinator.decisions.value.count { it.action == "late" })
        assertTrue(bench.coordinator.decisions.value.none { it.action == "select" || it.action == "pick" })
    }

    @Test
    fun `A290 J5_2 with only notify set a late episode waits for the version and is downloaded once it is out`() = runTest {
        val bench = coordinatorBench(autoNew(), sources = twoSources)
        bench.records.settings = SubscriptionSettings(lateAction = LateAction.NOTIFY)
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = listOf(media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until(limit = 2.days) { bench.episode2OrNull()?.problem != null }
        advanceTimeBy(1.days)
        runCurrent()
        val problem = bench.episode2().problem!!
        assertEquals(TroubleKind.LATE, problem.kind)
        assertEquals(SearchState.NOT_SEARCHED, problem.search)
        assertEquals("桜都", (problem.elsewhere?.lineage as? TorrentLineage)?.alliance)
        assertTrue(bench.copies().isEmpty(), "只通知, 不换别的版本下")
        // 原来那一路出了: 断更解除, 照它下
        originalReleases(bench)
        assertNull(bench.episode2().problem)
        until { bench.copies().isNotEmpty() }
        assertEquals("m2", bench.copies().single().mediaId)
    }

    // 验收 A134 (第十轮审查 #12): 已有版本时选源器没准备好, 顺着版本取集不算这一路没有
    @Test
    fun `A134 J3a a selector not ready while following the version is not late and the episode is taken once it is ready`() = runTest {
        var ready = false
        val bench = coordinatorBench(autoNew(), sources = twoSources, contextReady = { ready })
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        // 用的那一路 (喵萌) 已经答回第 2 集
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        advanceTimeBy(2.days)
        runCurrent()
        // 没准备好: 不判断更、不另找、不下
        assertNull(bench.records.subject.episode(1002).trouble)
        assertTrue(bench.coordinator.decisions.value.none { it.action == "late" || it.action == "search" })
        assertTrue(bench.copies().isEmpty())
        // 准备好了: 照这一路取到、下
        ready = true
        until(limit = 2.hours) { bench.copies().isNotEmpty() }
        assertEquals("m2", bench.copies().single().mediaId)
        assertNull(bench.records.subject.episode(1002).trouble)
    }

    /** 在线源 web 上第 [episode] 集的一条, 在 [line] 那条线路上 */
    private fun webLine(line: String, episode: Int = 2): Media = createTestDefaultMedia(
        mediaId = "web.$line-$episode",
        mediaSourceId = "web",
        originalUrl = "https://example.com/web/$line/$episode",
        download = ResourceLocation.HttpStreamingFile("https://example.com/web/$line/$episode.m3u8"),
        originalTitle = "孤独摇滚 第${episode}集",
        publishedTime = 0,
        properties = createTestMediaProperties(subjectName = "孤独摇滚", alliance = line, resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.single(EpisodeSort(episode)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.WEB,
    )

    // 验收 A158 (第十三轮审查 #31): 用的那一路 (在线线路二) 在这台设备上被拒、还在等, 第 2 集线路一上也有: 照线路一下, 线路二不回来接管, 之后同样的输入不再改记录
    @Test
    fun `J6_7 a denied route does not take back an episode picked elsewhere and the records stop changing`() = runTest {
        val start = (27.days + 12.hours).inWholeMilliseconds
        val memory = CoordinatorBench.MemoryFile().apply {
            saved = CoordinatorMemoryState(deniedLines = mapOf("web::线路二" to DeniedLine(FailWhy.REGION_DENIED, start - 1.hours.inWholeMilliseconds, start + 1.days.inWholeMilliseconds)))
        }
        val route = PickedVersion(WebSourceLineage("web", "孤独摇滚", "线路二"), "线路二", pickedAtMillis = createdAt)
        val prefs = CoordinatorBench.btOnly.copy(settings = MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.WEB)))
        val bench = coordinatorBench(
            subject(version = SubscribedVersion(mode = VersionMode.PINNED, pinned = route, createdAtMillis = createdAt)),
            preferences = { prefs },
            sources = listOf(QuerySource("web", "在线", SourceCategory.WEB, webView = false)),
            airingOf = { AiringState.FINISHED },
            info = CoordinatorBench.info.copy(episodes = CoordinatorBench.info.episodes.drop(1).take(1)),
            memoryFile = memory,
            continuation = WebSourceContinuation(flowOf(emptyList())),
        )
        val web = TestHttpMediaSource(
            mediaSourceId = "web",
            fetch = {
                val matches = listOf(MediaMatch(webLine("线路二"), MatchKind.EXACT), MediaMatch(webLine("线路一"), MatchKind.EXACT))
                batchedSizedSource(flowOf(matches), flowOf(true), flowOf(matches.size))
            },
        )
        bench.fixture.others = listOf(createTestMediaSourceInstance(web, instanceId = "web"))
        bench.coordinator.start()
        until(limit = 10.minutes) { bench.copies().isNotEmpty() }
        assertEquals(listOf("web.线路一-2"), bench.copies().map { it.mediaId })
        val writes = bench.records.writes
        repeat(10) {
            advanceTimeBy(1.minutes)
            runCurrent()
        }
        assertEquals(writes, bench.records.writes, "the same inputs do not change the records round after round")
        assertEquals(listOf("web.线路一-2"), bench.copies().map { it.mediaId })
    }

    // 验收 A166: 连载第 2 集刚播、站上只有第 1 集 (照上一集认版本), 读第 1 集的查询资料一时失败: 不写「暂无符合偏好的版本」, 读得出了照上一集挑定
    @Test
    fun `A166 J3a a selection that needs the previous episode waits for its details and records no miss`() = runTest {
        var readable = false
        val bench = coordinatorBench(subject(), episodeReadable = { it != 1001 || readable })
        bench.fixture.results = listOf(media("m1", episode = 1))
        bench.coordinator.start()
        advanceTimeBy(2.hours)
        runCurrent()
        assertNull(bench.records.subject.version.miss, "not recorded as nothing meeting the preference")
        assertNull(bench.records.subject.version.auto)
        readable = true
        until(limit = 2.hours) { bench.records.subject.version.auto != null }
        assertNull(bench.records.subject.version.miss)
    }

    // 验收 A166: 另找时这一集的查询资料一时读不出, 读得出了回到前台: 还没发出去的查询不当成没答上来, 不往后推 30 分钟
    @Test
    fun `A166 J3a a search whose details come back on returning to the foreground is not pushed back half an hour`() = runTest {
        var readable = false
        val mikanOnly = listOf(QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false))
        val bench = coordinatorBench(
            subject(version = onMeow, episodes = mapOf(1002 to episodeRecord(state = EpisodeState.WANT))),
            sources = mikanOnly, disabledSourcesOf = { setOf("dmhy") }, episodeReadable = { it != 1002 || readable },
        )
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.coordinator.start()
        advanceTimeBy(10.minutes)
        runCurrent()
        assertTrue(bench.copies().isEmpty())
        readable = true
        bench.coordinator.foregrounded()
        until(limit = 10.minutes) { bench.copies().isNotEmpty() }
        assertEquals("k2", bench.copies().single().mediaId)
    }

    // 验收 A163: 本机有分集表、这一集的查询资料一时读不出 (没问到站): 不算站没答上来, 不判断更、不另找; 读得出了照这一路取到、下
    @Test
    fun `A163 J3a an episode whose details cannot be read for a while is not late and is taken once they are back`() = runTest {
        var readable = false
        val bench = coordinatorBench(autoNew(), sources = twoSources, episodeReadable = { it != 1002 || readable })
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        advanceTimeBy(2.days)
        runCurrent()
        assertNull(bench.records.subject.episode(1002).trouble)
        assertTrue(bench.coordinator.decisions.value.none { it.action == "late" || it.action == "search" })
        assertTrue(bench.copies().isEmpty())
        readable = true
        until(limit = 2.hours) { bench.copies().isNotEmpty() }
        assertEquals("m2", bench.copies().single().mediaId)
        assertNull(bench.records.subject.episode(1002).trouble)
    }

    // 验收 A163: 重启后只剩替你挑的那条 (手里没有), 这一集的查询资料一时读不出: 取回不算没取成、不记失效; 读得出了照它取回来下
    @Test
    fun `A163 J3a a picked media is not judged gone while the episode details cannot be read`() = runTest {
        var readable = false
        // 替你挑的是别的组的 m2 (不在用的那一路上)
        val picked = episodeRecord(state = EpisodeState.WANT, chosenAt = createdAt, media = TestPick("m2", "dmhy", createdAt + 1, byUser = false))
        val bench = coordinatorBench(
            subject(version = onMeow, download = DownloadSwitch(on = true, onAtMillis = createdAt), episodes = mapOf(1002 to picked)),
            episodeReadable = { readable },
        )
        bench.fixture.results = listOf(media("m2", alliance = "Other"))
        bench.coordinator.start()
        advanceTimeBy(3.hours)
        runCurrent()
        assertTrue("m2" !in bench.records.subject.episode(1002).dead)
        assertNull(bench.records.subject.episode(1002).trouble)
        readable = true
        until(limit = 2.hours) { bench.copies().isNotEmpty() }
        assertEquals("m2", bench.copies().single().mediaId)
    }

    @Test
    fun `A26 J4_6 the original version releasing a late episode after the copy from the other version is created does not switch back`() = runTest {
        val bench = coordinatorBench(autoNew(), sources = twoSources)
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = 2.days) { bench.copies().any { it.mediaId == "k2" } }
        bench.fixture.results = listOf(media("m2"))
        advanceTimeBy(2.days)
        runCurrent()
        assertEquals(setOf("k2"), bench.copies().mapTo(HashSet()) { it.mediaId }, "不换回去")
        assertEquals("k2", bench.supervisor.requests.value.orEmpty().single { it.episodeId == 1002 }.request.media.mediaId)
        assertEquals(EpisodeStage.PROBLEM, bench.episode2().stage, "通知里这一集照旧")
        assertNull(bench.episode2().watchableAtMillis)
        // 另找的那一份下好了: 交付, 能看了, 通知里去掉
        (bench.storage.listFlow.value.single { it.metadata.episodeId == "1002" } as DownloadTestCache).state.value = MediaCacheState.COMPLETED
        until { bench.episode2().watchableAtMillis != null }
        assertEquals(EpisodeState.DELIVERED, bench.records.subject.episode(1002).state)
        assertNull(bench.episode2().problem)
        assertEquals(setOf("k2"), bench.copies().mapTo(HashSet()) { it.mediaId })
    }

    @Test
    fun `A25 J4_5 the original version releasing a late episode while nothing else has it is downloaded from it`() = runTest {
        val bench = coordinatorBench(autoNew(), sources = twoSources)
        bench.mikanAnswers()
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = 2.days) { bench.episode2OrNull()?.problem?.search == SearchState.NONE }
        originalReleases(bench)
        assertNull(bench.records.subject.episode(1002).trouble)
        assertNull(bench.episode2().problem)
        until { bench.copies().isNotEmpty() }
        assertEquals("m2", bench.copies().single().mediaId)
    }

    @Test
    fun `A27 J5_2 a show not downloading is not searched when late and the other version on the version list is shown`() = runTest {
        // 不下载的作品只在盯第 2 集; dmhy 上搜回来的只有桜都的 (喵萌还没出)
        val bench = coordinatorBench(trackingOnly(), sources = twoSources, info = firstWatched)
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = listOf(media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until(limit = 2.days) { bench.episode2OrNull()?.problem != null }
        val problem = bench.episode2().problem!!
        assertEquals(SearchState.NOT_SEARCHED, problem.search)
        assertEquals("桜都", (problem.elsewhere?.lineage as? TorrentLineage)?.alliance)
        assertTrue(bench.copies().isEmpty(), "只显示, 不替他下")
        // 原来那一路出了: 断更解除、记下查到的 (只在盯, 下载关着不下)
        originalReleases(bench)
        assertNull(bench.episode2().problem)
        assertEquals("m2", bench.records.subject.episode(1002).found?.mediaId)
        assertTrue(bench.copies().isEmpty())
    }

    @Test
    fun `A27 J5_2 an episode counted as late from the console keeps showing the other version`() = runTest {
        // 等很久才算断更: 只有控制台拨的那一下算
        val bench = coordinatorBench(trackingOnly(), sources = twoSources, info = firstWatched)
        bench.records.settings = patient
        bench.mikanAnswers()
        bench.fixture.results = listOf(media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.fixture.fetches > 0 && bench.episode2OrNull() != null }
        advanceTimeBy(1.minutes)
        assertNull(bench.episode2().problem)
        assertNull(bench.coordinator.debugMarkLate(1, 1002))
        repeat(3) {
            advanceTimeBy(1.minutes)
            runCurrent()
            bench.coordinator.recomputeNow(null)
            runCurrent()
            assertEquals("桜都", (bench.episode2().problem?.elsewhere?.lineage as? TorrentLineage)?.alliance)
        }
    }

    @Test
    fun `A27 J5_2 the other version stays shown when the version does not answer the next time`() = runTest {
        val bench = coordinatorBench(trackingOnly(), sources = twoSources, info = firstWatched)
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = listOf(media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until(limit = 2.days) { bench.episode2OrNull()?.problem?.elsewhere != null }
        val fetches = bench.fixture.fetches
        // 下一次平时那个站打不开: 照这个查询存着的上一份结果看 (不另发请求), 照旧写其他版本已有、给播放
        bench.fixture.error = IOException("site down")
        until(limit = 3.days) { bench.fixture.fetches > fetches }
        advanceTimeBy(1.minutes)
        assertEquals("桜都", (bench.episode2().problem?.elsewhere?.lineage as? TorrentLineage)?.alliance)
    }

    // 验收 B24
    @Test
    fun `T13 an episode only tracked counts as watchable once the original version releases it`() = runTest {
        val bench = coordinatorBench(
            subject(version = onMeow, download = DownloadSwitch(), episodes = emptyMap()),
            sources = twoSources,
            info = firstWatched,
        )
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = 2.days) { bench.episode2OrNull()?.problem != null }
        assertTrue(bench.episode2().tracked)
        assertNull(bench.episode2().watchableAtMillis)
        originalReleases(bench)
        assertNull(bench.episode2().problem)
        val found = assertNotNull(bench.records.subject.episode(1002).found)
        assertEquals(found.atMillis, bench.episode2().watchableAtMillis)
        assertTrue(bench.copies().isEmpty(), "不下载的不下")
    }

    @Test
    fun `a late episode is looked for elsewhere without waiting for a cooling or unreachable site`() = runTest {
        val sources = twoSources + listOf(QuerySource("cool", "冷却站", SourceCategory.BT, webView = false), QuerySource("down", "连不上的站", SourceCategory.BT, webView = false))
        val bench = coordinatorBench(subject(version = onMeow), sources = sources)
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        val cooling = TestHttpMediaSource(mediaSourceId = "cool", fetch = { error("the site is cooling, nothing is sent") })
        val down = TestHttpMediaSource(mediaSourceId = "down", fetch = { throw IOException("site down") })
        bench.fixture.others += listOf(createTestMediaSourceInstance(cooling, instanceId = "cool"), createTestMediaSourceInstance(down, instanceId = "down"))
        bench.fixture.coolingStore.state = SiteCoolingState(mapOf("cool" to SiteCooldown(1, createdAt + 30.days.inWholeMilliseconds)))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = 2.days) { bench.copies().isNotEmpty() }
        assertEquals("k2", bench.copies().single().mediaId)
    }

    @Test
    fun `an episode marked late from the console is looked for elsewhere and downloaded`() = runTest {
        val bench = coordinatorBench(autoNew(), sources = twoSources)
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = emptyList()
        assertEquals(null, bench.coordinator.debugMarkLate(1, 1002))
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        assertEquals("k2", bench.copies().single().mediaId)
        assertEquals(1, bench.coordinator.decisions.value.count { it.action == "late" })
    }

    @Test
    fun `a late episode is looked for elsewhere when two sources share one id`() = runTest {
        val sources = twoSources + QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        val bench = coordinatorBench(subject(version = onMeow), sources = sources)
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = 2.days) { bench.copies().isNotEmpty() }
        assertEquals("k2", bench.copies().single().mediaId)
    }

    @Test
    fun `A22 J4_2 the version not answering while other sources do is late with its source unreachable`() = runTest {
        val bench = coordinatorBench(trackingOnly(), answeredSinceOf = { _, _ -> true }, info = firstWatched)
        bench.fixture.error = IOException("site down")
        bench.coordinator.start()
        until(limit = 2.days) { bench.records.subject.episode(1002).trouble != null }
        assertEquals(true, bench.records.subject.episode(1002).trouble?.unreachable)
        assertEquals(LateSource.UNREACHABLE, bench.episode2().problem?.lateSource)
    }

    @Test
    fun `A24 J4_4 the source of the version disabled is late and told as disabled`() = runTest {
        sourceOffIsLate(disabled = setOf("dmhy"), expected = LateSource.DISABLED)
    }

    @Test
    fun `A24 J4_4 the source of the version removed is late and told as removed`() = runTest {
        sourceOffIsLate(disabled = emptySet(), expected = LateSource.REMOVED)
    }

    @Test
    fun `A24 J4_4 turning the source of the version off is judged at once and turning it back on clears the line at once`() = runTest {
        val dmhy = QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false)
        val mikan = QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false)
        var enabled = listOf(dmhy, mikan)
        var disabled = emptySet<String>()
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        // 用的那一路的站打不开, 别的源也没答上来 (J4.3): 过了预计更新时刻也不判
        val bench = coordinatorBench(
            trackingOnly(), info = firstWatched, answeredSinceOf = { _, _ -> false },
            sourcesOf = { enabled }, disabledSourcesOf = { disabled }, sourceChanges = changes,
        )
        bench.fixture.error = IOException("site down")
        bench.coordinator.start()
        advanceTimeBy(2.days)
        runCurrent()
        assertNull(bench.records.subject.episode(1002).trouble)
        // 停用动漫花园: 不等下一次查, 当场重算判 J4.4
        enabled = listOf(mikan)
        disabled = setOf("dmhy")
        changes.emit(Unit)
        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(TroubleKind.LATE, bench.records.subject.episode(1002).trouble?.kind)
        assertEquals(LateSource.DISABLED, bench.episode2().problem?.lateSource)
        // 启用回来: 那句当场去掉 (断更照旧, 等这一路查到)
        enabled = listOf(dmhy, mikan)
        disabled = emptySet()
        changes.emit(Unit)
        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(TroubleKind.LATE, bench.records.subject.episode(1002).trouble?.kind)
        assertNull(bench.episode2().problem?.lateSource)
    }

    @Test
    fun `J5_2 a late episode of a work not downloading tells another listed version that has it`() = runTest {
        val sakura = OtherVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中")
        // 用的那一路的站打不开 (别的源答上来过, J4.2): 顺着这一路没查回来什么; 版本列表列着桜都出到了第 2 集
        val bench = coordinatorBench(
            trackingOnly(), info = firstWatched, answeredSinceOf = { _, _ -> true },
            otherListed = { _, key, sort -> sakura.takeIf { key == auto.key && sort == EpisodeSort(2) } },
        )
        bench.fixture.error = IOException("site down")
        bench.coordinator.start()
        until(limit = 2.days) { bench.records.subject.episode(1002).trouble != null }
        until { bench.episode2().problem?.elsewhere != null }
        assertEquals(sakura, bench.episode2().problem?.elsewhere)
    }

    @Test
    fun `J5_2 J4_4 a late episode whose source is disabled still tells another listed version that has it`() = runTest {
        val sakura = OtherVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中")
        // 用的那一路在动漫花园上、动漫花园停用着: 这一路一个查询都没问, 版本列表列着桜都出到了第 2 集
        val mikanOnly = listOf(QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false))
        val bench = coordinatorBench(
            trackingOnly(), info = firstWatched, sources = mikanOnly, disabledSourcesOf = { setOf("dmhy") },
            otherListed = { _, key, sort -> sakura.takeIf { key == auto.key && sort == EpisodeSort(2) } },
        )
        bench.coordinator.start()
        until(limit = 2.days) { bench.records.subject.episode(1002).trouble != null }
        until { bench.episode2().problem?.elsewhere != null }
        assertEquals(sakura, bench.episode2().problem?.elsewhere)
        assertEquals(LateSource.DISABLED, bench.episode2().problem?.lateSource)
    }

    /** 用的那一路在动漫花园上, 开着的只剩蜜柑 (动漫花园停用着: [disabled] 里有它; 删掉了: 没有): J4.4 判断更, 问题写 [expected] */
    private suspend fun TestScope.sourceOffIsLate(disabled: Set<String>, expected: LateSource) {
        val mikanOnly = listOf(QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false))
        val bench = coordinatorBench(trackingOnly(), info = firstWatched, sources = mikanOnly, disabledSourcesOf = { disabled })
        bench.coordinator.start()
        until(limit = 2.days) { bench.records.subject.episode(1002).trouble != null }
        assertEquals(TroubleKind.LATE, bench.records.subject.episode(1002).trouble?.kind)
        until { bench.episode2().problem?.lateSource != null }
        assertEquals(expected, bench.episode2().problem?.lateSource)
    }

    @Test
    fun `E11 sources that keep failing still count as unreachable while waiting to try again`() = runTest {
        // 还没有版本, 要下; 唯一的源一直连不上, 一小时里没有一个源答上来过
        val bench = coordinatorBench(subject(), answeredSinceOf = { _, _ -> false })
        bench.fixture.error = IOException("no network")
        bench.coordinator.start()
        until(limit = 2.hours) { bench.coordinator.status.value.unreachableSinceMillis != 0L }
        // 之后几轮选版本没答上来、隔 30 分钟再来: 等着再试的那段也照旧算连不上
        repeat(30) {
            advanceTimeBy(5.minutes)
            runCurrent()
            assertNotEquals(0L, bench.coordinator.status.value.unreachableSinceMillis, "at ${testScheduler.currentTime}")
        }
    }

    @Test
    fun `A91 J3a E11 only the local cache answering still counts as unreachable`() = runTest {
        // 外站一直连不上, 本机缓存每轮都答 (最近一小时里答上来过的只有它)
        val local = QuerySource("local", "本机缓存", category = null, webView = false)
        val bench = coordinatorBench(
            subject(), sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), local),
            answeredSinceOf = { _, except -> "local" !in except },
        )
        bench.fixture.others = listOf(
            createTestMediaSourceInstance(
                TestHttpMediaSource(mediaSourceId = "local", fetch = { _ -> batchedSizedSource(flowOf(emptyList()), flowOf(true), flowOf(0)) }),
                instanceId = "local",
            ),
        )
        bench.fixture.error = IOException("no network")
        bench.coordinator.start()
        until(limit = 2.hours) { bench.coordinator.status.value.unreachableSinceMillis != 0L }
    }

    @Test
    fun `A23 J4_3 nothing answering is not late`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow, download = DownloadSwitch()), answeredSinceOf = { _, _ -> false })
        bench.fixture.error = IOException("no network")
        bench.coordinator.start()
        advanceTimeBy(3.days)
        runCurrent()
        assertNull(bench.records.subject.episode(1002).trouble)
    }

    @Test
    fun `A54 the late episode and how far the search went survive a restart`() = runTest {
        val memory = CoordinatorBench.MemoryFile()
        val bench = coordinatorBench(autoNew(), sources = twoSources, memoryFile = memory)
        bench.mikanAnswers()
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until(limit = 2.days) { bench.episode2OrNull()?.problem?.search == SearchState.NONE }
        val record = bench.records.subject.episode(1002)
        // 应用被收掉重启: 照存下的接着算
        val restarted = coordinatorBench(bench.records.subject, sources = twoSources, memoryFile = memory)
        restarted.mikanAnswers()
        restarted.fixture.results = emptyList()
        restarted.coordinator.start()
        until { restarted.episode2OrNull() != null }
        assertEquals(record.trouble, restarted.records.subject.episode(1002).trouble, "断更起点、来源打不开没有照存下的")
        assertEquals(record.search?.sinceMillis, restarted.records.subject.episode(1002).search?.sinceMillis, "另找不从头算")
        assertEquals(SearchState.NONE, restarted.episode2().problem?.search)
    }

    // ---------------------------------------------------------------- 下载

    @Test
    fun `E11 a hold while creating stops only its own kind and is tried again later`() = runTest {
        // 第 1 集你挑了 mikan 上的一条, 建它时报登录过期; 第 2 集在喵萌 (dmhy) 上
        val episodes = mapOf(
            1001 to episodeRecord(state = EpisodeState.WANT, media = TestPick("k1", "mikan", createdAt, byUser = true)),
            1002 to episodeRecord(state = EpisodeState.WANT),
        )
        var loginExpired = true
        val bench = coordinatorBench(
            subject(version = onMeow, episodes = episodes),
            sources = twoSources,
            createFailure = { media -> CloudDriveAuthException("login expired").takeIf { loginExpired && media.mediaSourceId == "mikan" } },
            supervisorTick = 1.minutes,
        )
        bench.mikanAnswers(media("k1", alliance = "桜都", episode = 1, source = "mikan"))
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        suspend fun episodes() = bench.supervisor.downloads.filterNotNull().first().map { it.episodeId }
        until { 1002 in episodes() }
        assertTrue(1001 !in episodes())
        until { bench.coordinator.status.value.deviceHold == DeviceHold.DRIVE_LOGIN }
        loginExpired = false
        until(limit = CreateHolds.RETRY + 1.minutes) { 1001 in episodes() }
    }

    /** 已有已交付的旧版本，在下载管理里勾上第 2 集，照当前版本另下一份。 */
    private suspend fun TestScope.requestAnotherVersion(vararg results: Media): CoordinatorBench {
        val old = media("old", alliance = "旧组")
        val request = EpisodeRequest(id = createdAt + 1, chosenAt = auto.pickedAtMillis)
        val replacing = EpisodeRecord(state = EpisodeState.REPLACE, request = request)
        val bench = coordinatorBench(subject(onMeow, DownloadSwitch(), episodes = mapOf(1002 to replacing)))
        val owner = DownloadOwner.Subscription(1, createdAt)
        bench.supervisor.submit(DownloadRequest(owner, 1, 1002, old))
        until { bench.copies().isNotEmpty() }
        (bench.storage.listFlow.value.single() as DownloadTestCache).state.value = MediaCacheState.COMPLETED
        until { bench.copies().single().finished }
        bench.supervisor.withdraw(owner)
        runCurrent()
        bench.fixture.results = results.toList()
        bench.coordinator.start()
        return bench
    }

    @Test
    fun `A204 a search returning only the old copy waits for the requested version`() = runTest {
        val bench = requestAnotherVersion(media("old", alliance = "旧组"))
        advanceTimeBy(5.minutes)
        runCurrent()
        assertEquals(EpisodeState.REPLACE, bench.records.subject.episode(1002).state)
        assertEquals("old", bench.copies().single().mediaId)
        bench.fixture.results = listOf(media("new"))
        until(2.days) { bench.copies().any { it.mediaId == "new" } }
        assertEquals(setOf("old", "new"), bench.copies().map { it.mediaId }.toSet())
    }

    @Test
    fun `A204 a fallback skips the old torrent even under another id`() = runTest {
        val bench = requestAnotherVersion(
            media("alias", alliance = "旧组", torrent = "old"),
            media("alternative", alliance = "另一组"),
        )
        until { bench.copies().any { it.mediaId == "alternative" } }
        assertEquals(setOf("old", "alternative"), bench.copies().map { it.mediaId }.toSet())
    }

    @Test
    fun `A204 the requested version itself may reuse the same torrent`() = runTest {
        val bench = requestAnotherVersion(media("same", torrent = "old"))
        until { bench.records.subject.episode(1002).state == EpisodeState.DELIVERED }
        assertEquals("old", bench.copies().single().mediaId)
    }

    @Test
    fun `A19 J2_4 an episode aired before the version was in use is picked for you on all sources and picked again when it fails`() = runTest {
        // 不下载的作品里要了第 2 集; 喵萌是第 2 集播出以后才用上的, 上面没有; mikan 上桜都有
        val later = SubscribedVersion(auto = auto.copy(pickedAtMillis = createdAt + 8.days.inWholeMilliseconds), createdAtMillis = createdAt)
        val bench = coordinatorBench(subject(version = later, download = DownloadSwitch()), sources = twoSources)
        bench.records.settings = patient
        bench.mikanAnswers(media("k2", alliance = "桜都", source = "mikan"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        val picked = assertNotNull(bench.records.subject.episode(1002).media)
        assertEquals("k2", picked.mediaId)
        assertFalse(picked.byUser, "记成替你挑的, 不是你挑的")
        // J6.5 下不成: 记失效, 再挑 (没有别的了): 提醒下载失败 (不下载的作品, J6.3)
        (bench.storage.listFlow.value.single() as DownloadTestCache).state.value = MediaCacheState.FAILED
        until { bench.records.subject.episode(1002).trouble != null }
        assertTrue("k2" in bench.records.subject.episode(1002).dead)
        assertEquals(TroubleKind.FAILED, bench.records.subject.episode(1002).trouble?.kind)
        until { bench.copies().isEmpty() }
    }

    @Test
    fun `J3a a search on all sources where one outside site fails comes back in 30 minutes`() = runTest {
        // 同 A19, 只是 mikan 这会儿打不开: 动漫花园答了没有, 不算所有来源里都没有, 30 分钟后再来
        val later = SubscribedVersion(auto = auto.copy(pickedAtMillis = createdAt + 8.days.inWholeMilliseconds), createdAtMillis = createdAt)
        val bench = coordinatorBench(subject(version = later, download = DownloadSwitch()), sources = twoSources)
        bench.records.settings = patient
        var mikanDown = true
        val mikan = TestHttpMediaSource(
            mediaSourceId = "mikan",
            fetch = {
                if (mikanDown) throw IOException("site down")
                val matches = listOf(MediaMatch(media("k2", alliance = "桜都", source = "mikan"), MatchKind.EXACT))
                batchedSizedSource(flowOf(matches), flowOf(true), flowOf(matches.size))
            },
        )
        bench.fixture.others = listOf(createTestMediaSourceInstance(mikan, instanceId = "mikan"))
        bench.fixture.results = emptyList()
        bench.coordinator.start()
        until { bench.records.subject.episode(1002).search?.retryAtMillis?.let { it > testScheduler.currentTime } == true }
        val retryAt = assertNotNull(bench.records.subject.episode(1002).search?.retryAtMillis)
        assertTrue(retryAt - testScheduler.currentTime <= SelectionQueue.RETRY.inWholeMilliseconds)
        mikanDown = false
        until(limit = SelectionQueue.RETRY + 10.minutes) { bench.copies().isNotEmpty() }
        assertEquals("k2", bench.records.subject.episode(1002).media?.mediaId)
    }

    // 验收 A177 (第十五轮: 删除只是用户当场的捷径): 订阅在下的那一份在别处删了, 这一集记跳过, 不再自动下
    @Test
    fun `A177 E9 an unfinished download deleted elsewhere is skipped and not downloaded again`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        bench.deletedElsewhere(1002)
        until { bench.records.subject.episode(1002).state == EpisodeState.SKIP }
        advanceTimeBy(2.hours)
        assertTrue(bench.copies().isEmpty())
        assertEquals(1, bench.coordinator.decisions.value.count { it.action == "download" })
        assertTrue(bench.supervisor.requests.filterNotNull().first().none { it.episodeId == 1002 }, "跳过的撤回")
    }

    @Test
    fun `A10 A17 a delivered episode deleted afterwards is not downloaded again`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        (bench.storage.listFlow.value.single() as DownloadTestCache).state.value = MediaCacheState.COMPLETED
        until { bench.records.subject.episode(1002).state == EpisodeState.DELIVERED }
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        bench.deletedElsewhere(1002)
        until { bench.episode2().stage == EpisodeStage.DELETED }
        advanceTimeBy(1.hours)
        assertTrue(bench.copies().isEmpty())
        assertEquals(1, bench.coordinator.decisions.value.count { it.action == "download" })
    }

    /**
     * 订阅在下第 2 集 (大小已知、已经下到数据、刚建的那一会儿过了), 进度连着跳 10 次: 协调器一轮都不算. 返回在下的那一份
     */
    private suspend fun TestScope.progressWithoutRounds(bench: CoordinatorBench): DownloadTestCache {
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 && it.presence == Presence.PRESENT } }
        val cache = bench.storage.listFlow.value.single() as DownloadTestCache
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 10.bytes)
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        val rounds = bench.coordinator.status.value.roundsRun
        repeat(10) { i ->
            cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = ((i + 1) * 50).bytes)
            advanceTimeBy(1100)
        }
        val copy = bench.supervisor.downloads.value.orEmpty().single { it.episodeId == 1002 }
        assertTrue(copy.progress >= 0.4f, "下载那边看到了进度: ${copy.progress}")
        assertEquals(rounds, bench.coordinator.status.value.roundsRun, "只是进度变了不重算")
        return cache
    }

    @Test
    fun `the first data of a download wakes the coordinator once`() = runTest {
        // 开始下到数据那一下叫醒一次 (「新集通知时间」选「开始下载时」照这一轮的状态判), 之后的进度不算
        val bench = coordinatorBench(subject(), supervisorTick = 1.seconds)
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 && it.presence == Presence.PRESENT } }
        val cache = bench.storage.listFlow.value.single() as DownloadTestCache
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 0.bytes)
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        assertEquals(0f, bench.episode2().download?.progress)
        val rounds = bench.coordinator.status.value.roundsRun
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 50.bytes)
        advanceTimeBy(2.seconds)
        assertTrue(bench.coordinator.status.value.roundsRun > rounds, "下到数据叫醒")
        assertTrue((bench.episode2().download?.progress ?: 0f) > 0f)
        val after = bench.coordinator.status.value.roundsRun
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 500.bytes)
        advanceTimeBy(2.seconds)
        assertEquals(after, bench.coordinator.status.value.roundsRun, "之后的进度不算")
    }

    @Test
    fun `progress alone does not wake the coordinator and a finished download does at once`() = runTest {
        val bench = coordinatorBench(subject(), supervisorTick = 1.seconds)
        val cache = progressWithoutRounds(bench)
        val rounds = bench.coordinator.status.value.roundsRun
        cache.state.value = MediaCacheState.COMPLETED
        advanceTimeBy(2.seconds)
        assertTrue(bench.coordinator.status.value.roundsRun > rounds)
        assertEquals(EpisodeStage.DOWNLOADED, bench.episode2().stage)
    }

    @Test
    fun `A31 progress alone does not wake the coordinator and a failed download does at once`() = runTest {
        val bench = coordinatorBench(subject(), supervisorTick = 1.seconds)
        val cache = progressWithoutRounds(bench)
        val rounds = bench.coordinator.status.value.roundsRun
        cache.state.value = MediaCacheState.FAILED
        advanceTimeBy(2.seconds)
        assertTrue(bench.coordinator.status.value.roundsRun > rounds)
        assertTrue(bench.coordinator.decisions.value.any { it.action == "replace" }, "下不成的那一份当场换 (J6.1)")
        assertTrue("m2" in bench.records.subject.episode(1002).dead)
    }

    @Test
    fun `A11 a downloaded episode stays watchable while its disk is unplugged and after it is back`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 && it.presence == Presence.PRESENT } }
        val cache = bench.storage.listFlow.value.single() as DownloadTestCache
        cache.state.value = MediaCacheState.COMPLETED
        until { bench.episode2().watchableAtMillis != null }
        val watchable = bench.episode2().watchableAtMillis
        bench.storage.listFlow.value = listOf(UnavailableMediaCache(cache.origin, cache.metadata, location = "usb", deleteRows = {}))
        until { bench.supervisor.downloads.value.orEmpty().any { it.episodeId == 1002 && it.presence == Presence.UNREADABLE } }
        advanceTimeBy(1.hours)
        assertEquals(watchable, bench.episode2().watchableAtMillis)
        assertEquals(EpisodeStage.DOWNLOADED, bench.episode2().stage)
        assertEquals(true, bench.episode2().unplugged)
        assertEquals(EpisodeState.DELIVERED, bench.records.subject.episode(1002).state)
        assertEquals(1, bench.coordinator.decisions.value.count { it.action == "download" })
        bench.storage.listFlow.value = listOf(cache)
        until { bench.supervisor.downloads.value.orEmpty().any { it.episodeId == 1002 && it.presence == Presence.PRESENT } }
        advanceTimeBy(1.minutes)
        assertEquals(watchable, bench.episode2().watchableAtMillis)
        assertEquals(1, bench.coordinator.decisions.value.count { it.action == "download" })
    }

    // 验收 B20
    @Test
    fun `A7 O7 changing the version leaves the download in progress alone`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.copies().any { it.mediaId == "m2" } }
        val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = testScheduler.currentTime)
        bench.records.userEdit {
            it.copy(
                version = it.version.copy(mode = VersionMode.PINNED, pinned = sakura, auto = null),
                episodes = it.episodes.mapValues { (_, record) -> record.withRequest(record.request?.copy(found = null)) },
            )
        }
        advanceTimeBy(1.hours)
        assertEquals(listOf("m2"), bench.copies().map { it.mediaId })
    }

    @Test
    fun `O7 a picked episode whose download could not be created follows the new version once the version changes`() = runTest {
        // 用的是桜都那一路; 第 2 集你挑了另一个组的 c2, 视频地址拒绝本机所在地区, 建不成
        val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = createdAt)
        val picked = mapOf(1002 to episodeRecord(state = EpisodeState.WANT, media = TestPick("c2", "dmhy", createdAt, byUser = true)))
        val bench = coordinatorBench(
            subject(version = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura, createdAtMillis = createdAt), episodes = picked),
            createFailure = { media -> CacheCreateRejectedException(DownloadRejection.REGION_DENIED, "region denied").takeIf { media.mediaId == "c2" } },
        )
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"), media("c2", alliance = "别的组"))
        bench.coordinator.start()
        // J6.4: 你挑的建不成, 提醒
        until { bench.records.subject.episode(1002).trouble?.failWhy == FailWhy.REGION_DENIED }
        assertTrue(bench.copies().isEmpty())
        // O7 换成喵萌 (照换版本那一步改记录)
        versionChanged(bench, meow, "喵萌 1080P 简中")
        // 不再判 J6.4 (你挑的判过下不成、之后换了版本, 不再用它, 7.1a), 照新的一路下喵萌那一条; 提醒不再显示
        until { bench.copies().singleOrNull()?.mediaId == "m2" }
        until { bench.episode2().problem == null }
        assertEquals("m2", bench.copies().single().mediaId)
        assertFalse(bench.episode2().userPicked)
    }

    @Test
    fun `O7 a picked download stuck without progress is dropped and the episode follows the new version`() = runTest {
        stuckPickFollowsNewVersion(FailWhy.STUCK, DummyMediaCacheEngine("test-storage")) {}
    }

    @Test
    fun `O7 a picked torrent without its info is dropped and the episode follows the new version`() = runTest {
        stuckPickFollowsNewVersion(FailWhy.NO_INFO, DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent)) { cache ->
            cache.isAwaitingTorrentInfo.value = true
        }
    }

    /**
     * 用的是桜都那一路, 第 2 集你挑了另一个组的 c2, 那一份建起来以后卡住 ([stuck] 让它卡住, 判成 [why] 的 J6.4) → 换成喵萌 (O7):
     * 卡着的那份停下删掉, 不再判 J6.4, 照新的一路下喵萌那一条
     */
    private suspend fun TestScope.stuckPickFollowsNewVersion(why: FailWhy, engine: MediaCacheEngine, stuck: (DownloadTestCache) -> Unit) {
        val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = createdAt)
        val picked = mapOf(1002 to episodeRecord(state = EpisodeState.WANT, media = TestPick("c2", "dmhy", createdAt, byUser = true)))
        val bench = coordinatorBench(
            subject(version = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura, createdAtMillis = createdAt), episodes = picked),
            supervisorTick = 1.minutes,
            storageEngine = engine,
        )
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"), media("c2", alliance = "别的组"))
        bench.coordinator.start()
        until { bench.copies().any { it.mediaId == "c2" } }
        stuck(bench.storage.listFlow.value.single { it.origin.mediaId == "c2" } as DownloadTestCache)
        until(limit = 3.hours) { bench.records.subject.episode(1002).trouble?.failWhy == why }
        // O7 换成喵萌 (照换版本那一步改记录: 订阅那一份在, 没下完)
        versionChanged(bench, meow, "喵萌 1080P 简中")
        until { bench.copies().map { it.mediaId } == listOf("m2") }
        assertTrue(bench.storage.listFlow.value.none { it.origin.mediaId == "c2" }, "卡着的那份删掉了")
        until { bench.episode2().problem == null }
        assertFalse(bench.episode2().userPicked, "不再判 J6.4, 不再用你挑的那一条")
    }

    @Test
    fun `O10 picking another media after the picked one failed is not judged as a failure of the version`() = runTest {
        // 用的是桜都那一路, 这一路上没有第 2 集; 第 2 集你挑了 c2, 下到一半出错 (J6.4)
        val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = createdAt)
        val picked = mapOf(1002 to episodeRecord(state = EpisodeState.WANT, media = TestPick("c2", "dmhy", createdAt, byUser = true)))
        val memoryFile = CoordinatorBench.MemoryFile()
        val bench = coordinatorBench(
            subject(version = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura, createdAtMillis = createdAt), episodes = picked),
            memoryFile = memoryFile,
        )
        bench.fixture.results = listOf(media("m2"), media("c2", alliance = "别的组"), media("d2", alliance = "第三组"))
        bench.coordinator.start()
        until { bench.copies().any { it.mediaId == "c2" } }
        (bench.storage.listFlow.value.single { it.origin.mediaId == "c2" } as DownloadTestCache).state.value = MediaCacheState.FAILED
        until { bench.records.subject.episode(1002).trouble?.failWhy == FailWhy.FAILED }
        // O10 换成 d2 (照换资源那一步改记录)
        bench.records.userEdit { subject ->
            val now = testScheduler.currentTime
            subject.copy(episodes = subject.episodes + (1002 to subject.episode(1002).replacedWith(EpisodeMedia("d2", "dmhy", now), hasFinishedCopy = false, chosenAt = subject.version.inUse?.pickedAtMillis ?: 0)))
        }
        until { bench.copies().map { it.mediaId } == listOf("d2") }
        // c2 不当成这一路取的下不成 (J6.1 会记「正在这一路上换」)
        assertNull(memoryFile.saved?.subjects?.get(1)?.replacing?.get(1002))
        // 之后这一路照时刻表查 (没有第 2 集): 也不因此判 J6.2 / J6.3
        advanceTimeBy(2.days)
        runCurrent()
        val record = bench.records.subject.episode(1002)
        until { bench.episode2().problem == null }
        assertEquals("d2", record.media?.mediaId)
        assertEquals(listOf("d2"), bench.copies().map { it.mediaId })
    }

    @Test
    fun `O10a choosing automatic after the picked media failed looks on all sources instead of a false failure`() = runTest {
        // 用的是桜都那一路, 这一路上没有第 2 集; 第 2 集你挑了 c2, 下到一半出错 (J6.4)
        val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = createdAt)
        val picked = mapOf(1002 to episodeRecord(state = EpisodeState.WANT, media = TestPick("c2", "dmhy", createdAt, byUser = true)))
        val memoryFile = CoordinatorBench.MemoryFile()
        val bench = coordinatorBench(
            subject(version = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura, createdAtMillis = createdAt), episodes = picked),
            memoryFile = memoryFile,
        )
        bench.fixture.results = listOf(media("m2"), media("c2", alliance = "别的组"))
        bench.coordinator.start()
        until { bench.copies().any { it.mediaId == "c2" } }
        (bench.storage.listFlow.value.single { it.origin.mediaId == "c2" } as DownloadTestCache).state.value = MediaCacheState.FAILED
        until { bench.records.subject.episode(1002).trouble?.failWhy == FailWhy.FAILED }
        // O10a 自动选择 (照它那一步改记录)
        bench.records.userEdit { subject -> subject.copy(episodes = subject.episodes + (1002 to subject.episode(1002).withAutoPick(testScheduler.currentTime))) }
        // 这一路上没有: 在所有来源里替你挑 (J2.4), 照挑到的下; 不当成这一路取的下不成 (不记「正在换」), 不弹下不成
        until { bench.copies().map { it.mediaId } == listOf("m2") }
        assertNull(memoryFile.saved?.subjects?.get(1)?.replacing?.get(1002))
        until { bench.episode2().problem == null }
        val record = bench.records.subject.episode(1002)
        assertEquals("m2", record.media?.mediaId)
        assertEquals(false, record.media?.byUser)
    }

    @Test
    fun `A32 J6_2 an episode with nothing left on the pinned version is downloaded from another version for that episode`() = runTest {
        val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = createdAt)
        val version = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura, createdAtMillis = createdAt)
        val bench = coordinatorBench(subject(version = version))
        bench.records.settings = patient
        bench.fixture.results = listOf(media("s2", alliance = "桜都"), media("m2"))
        bench.coordinator.start()
        until { bench.copies().singleOrNull()?.mediaId == "s2" }
        (bench.storage.listFlow.value.single() as DownloadTestCache).state.value = MediaCacheState.FAILED
        // 这一集在这一路上没别的了: 只为它另找, 照找到的喵萌那一条下; 版本不换
        until { bench.copies().singleOrNull()?.mediaId == "m2" }
        val record = bench.records.subject.episode(1002)
        assertEquals(TroubleKind.FAILED, record.trouble?.kind)
        assertEquals("m2", record.media?.mediaId)
        assertEquals(version, bench.records.subject.version)
    }

    @Test
    fun `A208 a pack without the episode is given up for that episode only`() = runTest {
        // 应用照版本取的: 这一集换别的版本下, 版本不换
        val auto = coordinatorBench(subject(version = onMeow))
        auto.records.settings = patient
        auto.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        auto.coordinator.start()
        until { auto.copies().singleOrNull()?.mediaId == "m2" }
        (auto.storage.listFlow.value.single() as DownloadTestCache).let {
            it.isEpisodeMissing.value = true
            it.state.value = MediaCacheState.FAILED
        }
        until { auto.copies().singleOrNull()?.mediaId == "s2" }
        assertTrue("m2" in auto.records.subject.episode(1002).dead)
        assertEquals(FailWhy.NO_FILE, auto.records.subject.episode(1002).trouble?.failWhy)
        assertEquals(onMeow, auto.records.subject.version)
    }

    @Test
    fun `A208 a picked pack without the episode is only reported`() = runTest {
        val picked = coordinatorBench(subject(version = onMeow, episodes = pickedSecond))
        picked.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        picked.coordinator.start()
        until { picked.copies().isNotEmpty() }
        (picked.storage.listFlow.value.single() as DownloadTestCache).let {
            it.isEpisodeMissing.value = true
            it.state.value = MediaCacheState.FAILED
        }
        until { picked.records.subject.episode(1002).trouble?.failWhy == FailWhy.NO_FILE }
        advanceTimeBy(1.hours)
        assertEquals("m2", picked.copies().single().mediaId)
        assertTrue(picked.records.subject.episode(1002).dead.isEmpty())
    }

    @Test
    fun `J6_1 a stalled download is deleted only once the download replacing it is created`() = runTest {
        var replacementFails = true
        val bench = coordinatorBench(
            subject(version = onMeow),
            supervisorTick = 1.minutes,
            createFailure = { media -> IllegalStateException("bad link").takeIf { replacementFails && media.mediaId == "n2" } },
        )
        bench.records.settings = patient
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("m2") }
        // 照版本取的 m2 没进度: 记失效, 那一份接着下
        until(limit = 3.hours) { "m2" in bench.records.subject.episode(1002).dead }
        assertEquals(listOf("m2"), bench.copies().map { it.mediaId })
        // 这一路上出了 n2: 接替它; n2 建不成时旧的留着
        bench.fixture.results = listOf(media("m2"), media("n2"))
        until(limit = 2.days) { bench.supervisor.requests.value.orEmpty().any { it.mediaId == "n2" && it.attempts > 0 } }
        assertEquals(listOf("m2"), bench.copies().map { it.mediaId })
        // n2 建起来了才删 m2
        replacementFails = false
        until {
            val ids = bench.copies().map { it.mediaId }
            check("m2" in ids || "n2" in ids) { "m2 was deleted before n2 was created" }
            ids == listOf("n2")
        }
    }

    @Test
    fun `J6_1 R6_5 a stalled torrent is not taken again from another site when the failed media is not among the results`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow), supervisorTick = 1.minutes)
        bench.records.settings = patient
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("m2") }
        until(limit = 3.hours) { "m2" in bench.records.subject.episode(1002).dead }
        // 原来那条这一次没查回来 (原来的站没答上来), 查回来的是别的站上同一个种子 g2: 不挑回它, 旧的那份接着下
        bench.fixture.results = listOf(media("g2", torrent = "m2"))
        advanceTimeBy(2.days)
        runCurrent()
        assertEquals(listOf("m2"), bench.copies().map { it.mediaId })
        val record = bench.records.subject.episode(1002)
        assertTrue(record.found?.mediaId != "g2" && record.media?.mediaId != "g2")
    }

    @Test
    fun `J6_1 J6_2 a stalled download with nothing to replace it goes on and is delivered once it moves`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow), supervisorTick = 1.minutes)
        bench.records.settings = patient
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("m2") }
        // 没进度, 这一路上、所有来源里都没别的: 提醒下载失败, 那一份一直留着接着下
        until(limit = 3.hours) { bench.episode2OrNull()?.problem?.leftDownloading == true }
        assertEquals(FailWhy.STUCK, bench.episode2().problem?.failWhy)
        advanceTimeBy(2.days)
        runCurrent()
        assertEquals(listOf("m2"), bench.copies().map { it.mediaId })
        assertEquals(true, bench.episode2().problem?.leftDownloading)
        // 有了进度、下好了: 照常交付, 提醒去掉
        (bench.storage.listFlow.value.single() as DownloadTestCache).state.value = MediaCacheState.COMPLETED
        until { bench.records.subject.episode(1002).state == EpisodeState.DELIVERED }
        assertEquals(listOf("m2"), bench.copies().map { it.mediaId })
        until { bench.episode2().problem == null }
    }

    @Test
    fun `J6_1 J6_2 the reminder goes once the version releases another media and its download is created`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow), supervisorTick = 1.minutes)
        bench.records.settings = patient
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("m2") }
        // 没进度, 这一路上、所有来源里都没别的: 提醒下载失败
        until(limit = 3.hours) { bench.episode2OrNull()?.problem?.leftDownloading == true }
        // 这一路又出了 n2: 它那份建起来以后提醒去掉, m2 那份删掉
        bench.fixture.results = listOf(media("m2"), media("n2"))
        until(limit = 2.days) { bench.copies().map { it.mediaId } == listOf("n2") }
        until { bench.episode2().problem == null }
        assertEquals("n2", bench.records.subject.episode(1002).found?.mediaId)
    }

    private val sakuraRoute = TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS"))

    @Test
    fun `A7 O7 J6_2 a stalled download the app took follows the new version and is deleted once the new download is created`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow), supervisorTick = 1.minutes)
        bench.records.settings = patient
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("m2") }
        // 没进度, 这一路上、所有来源里都没别的: 提醒下载失败, 那一份接着下
        until(limit = 3.hours) { bench.episode2OrNull()?.problem?.leftDownloading == true }
        // O7 换成桜都: 提醒当场去掉, 照新的一路下; 卡着的那一份等新的那一份建起来才删
        versionChanged(bench, sakuraRoute, "桜都 1080P 简中")
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        until { bench.episode2().problem == null }
        until {
            val ids = bench.copies().map { it.mediaId }
            check("m2" in ids || "s2" in ids) { "m2 was deleted before s2 was created" }
            ids == listOf("s2")
        }
        assertTrue("m2" in bench.records.subject.episode(1002).dead)
        assertNull(bench.episode2().problem)
    }

    @Test
    fun `A7 O7 J2_4 a stalled episode the new version does not have is picked on all sources and replaces the old copy`() = runTest {
        // 开着下载, 第 2 集照版本取的 m2 卡着、提醒过; 换成桜都, 桜都没有第 2 集, 别的组有
        val bench = coordinatorBench(subject(version = onMeow, download = DownloadSwitch(on = true, onAtMillis = createdAt), episodes = emptyMap()), supervisorTick = 1.minutes)
        bench.records.settings = patient
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("m2") }
        until(limit = 3.hours) { bench.episode2OrNull()?.problem?.leftDownloading == true }
        versionChanged(bench, sakuraRoute, "桜都 1080P 简中")
        bench.fixture.results = listOf(media("m2"), media("c2", alliance = "别的组"))
        // 7.1a: 开着下载自己要的第 2 集早于新的一路成了用的那一路, 新的一路确实没有 → 照 J2.4 在所有来源里挑 (不用先记「要」)
        until(limit = 2.days) {
            val ids = bench.copies().map { it.mediaId }
            check("m2" in ids || "c2" in ids) { "m2 was deleted before c2 was created" }
            ids == listOf("c2")
        }
        val record = bench.records.subject.episode(1002)
        assertEquals("c2", record.media?.mediaId)
        assertEquals(false, record.media?.byUser)
    }

    @Test
    fun `A7 O7 an episode the app picked again after a failure follows the new version once the version changes`() = runTest {
        // 第 2 集替你挑的 x2 卡着判过下不成 (提醒还在), 再挑到了 y2, 还没判
        val repicked = mapOf(
            1002 to episodeRecord(
                state = EpisodeState.WANT,
                media = TestPick("y2", "dmhy", createdAt, byUser = false),
                dead = setOf("x2"),
                trouble = EpisodeTrouble(TroubleKind.FAILED, createdAt, mediaId = "x2", failWhy = FailWhy.STUCK),
            ),
        )
        val bench = coordinatorBench(subject(version = onMeow, episodes = repicked), supervisorTick = 1.minutes)
        bench.records.settings = patient
        bench.fixture.results = listOf(media("y2", alliance = "别的组"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("y2") }
        // O7 换成桜都: 以前替你挑的 y2 不再用, 提醒不再显示; y2 那一份 (还没动) 等桜都那一份建起来才删
        versionChanged(bench, sakuraRoute, "桜都 1080P 简中")
        bench.fixture.results = listOf(media("y2", alliance = "别的组"), media("s2", alliance = "桜都"))
        until { bench.episode2().problem == null }
        until {
            val ids = bench.copies().map { it.mediaId }
            check("y2" in ids || "s2" in ids) { "y2 was deleted before s2 was created" }
            ids == listOf("s2")
        }
    }

    @Test
    fun `A63 O7 an episode the app picked again whose download is moving keeps it and only drops the reminder`() = runTest {
        // 第 2 集替你挑的 x2 卡着判过下不成 (提醒还在), 再挑到的 y2 在动
        val repicked = mapOf(
            1002 to episodeRecord(
                state = EpisodeState.WANT,
                media = TestPick("y2", "dmhy", createdAt, byUser = false),
                dead = setOf("x2"),
                trouble = EpisodeTrouble(TroubleKind.FAILED, createdAt, mediaId = "x2", failWhy = FailWhy.STUCK),
            ),
        )
        val bench = coordinatorBench(subject(version = onMeow, episodes = repicked), supervisorTick = 1.minutes)
        bench.records.settings = patient
        bench.fixture.results = listOf(media("y2", alliance = "别的组"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("y2") }
        val cache = bench.storage.listFlow.value.single() as DownloadTestCache
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 100.bytes)
        until { bench.copies().single().progress > 0f }
        // O7 换成桜都: 提醒不再显示, y2 在动: 不换、不记失效, 接着下
        versionChanged(bench, sakuraRoute, "桜都 1080P 简中")
        bench.fixture.results = listOf(media("y2", alliance = "别的组"), media("s2", alliance = "桜都"))
        until { bench.episode2().problem == null }
        val changed = bench.records.subject.episode(1002)
        assertEquals("y2", changed.media?.mediaId)
        assertEquals(setOf("x2"), changed.dead)
        // 新的一路查过一轮 (还没到判停滞的时限): 那一份没撤, 提醒没回来
        advanceTimeBy(10.minutes)
        runCurrent()
        assertEquals(listOf("y2"), bench.copies().map { it.mediaId })
        assertNull(bench.episode2().problem)
    }

    @Test
    fun `A7 O7 a download the app picked that goes well is left alone when the version changes`() = runTest {
        val picked = mapOf(1002 to episodeRecord(state = EpisodeState.WANT, media = TestPick("y2", "dmhy", createdAt, byUser = false)))
        val bench = coordinatorBench(subject(version = onMeow, episodes = picked), supervisorTick = 1.minutes)
        bench.records.settings = patient
        bench.fixture.results = listOf(media("y2", alliance = "别的组"))
        bench.coordinator.start()
        until { bench.copies().map { it.mediaId } == listOf("y2") }
        versionChanged(bench, sakuraRoute, "桜都 1080P 简中")
        bench.fixture.results = listOf(media("y2", alliance = "别的组"), media("s2", alliance = "桜都"))
        // 新的一路查过一轮 (还没到判停滞的时限)
        advanceTimeBy(10.minutes)
        runCurrent()
        assertEquals(listOf("y2"), bench.copies().map { it.mediaId })
        val record = bench.records.subject.episode(1002)
        assertEquals("y2", record.media?.mediaId)
        assertTrue(record.dead.isEmpty())
    }

    /** 第 2 集你挑了喵萌的 m2 */
    private val pickedSecond = mapOf(1002 to episodeRecord(state = EpisodeState.WANT, media = TestPick("m2", "dmhy", createdAt, byUser = true)))

    @Test
    fun `A34 J6_4 J6_6 a picked download that fails is kept and only reported until it moves again`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow, episodes = pickedSecond))
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        val cache = bench.storage.listFlow.value.single() as DownloadTestCache
        cache.state.value = MediaCacheState.FAILED
        until { bench.records.subject.episode(1002).trouble?.failWhy == FailWhy.FAILED }
        assertEquals("m2", bench.copies().single().mediaId)
        assertTrue(bench.records.subject.episode(1002).dead.isEmpty())
        until { bench.episode2().stage == EpisodeStage.PROBLEM }
        assertEquals(true, bench.episode2().problem?.userPicked)
        cache.state.value = MediaCacheState.IN_PROGRESS
        until { bench.records.subject.episode(1002).trouble == null }
        assertEquals("m2", bench.copies().single().mediaId)
        until { bench.episode2().stage == EpisodeStage.DOWNLOADING }
    }

    @Test
    fun `a picked download without progress is reported and goes back to downloading once it moves`() = runTest {
        val bench = coordinatorBench(subject(version = onMeow, episodes = pickedSecond), supervisorTick = 1.minutes)
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        val cache = bench.storage.listFlow.value.single() as DownloadTestCache
        until { bench.episode2().stage == EpisodeStage.PROBLEM }
        assertEquals(FailWhy.STUCK, bench.episode2().problem?.failWhy)
        assertEquals("m2", bench.copies().single().mediaId)
        assertNotNull(bench.episode2().download)
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 100.bytes)
        until { bench.episode2().stage == EpisodeStage.DOWNLOADING }
        assertNull(bench.episode2().problem)
    }

    @Test
    fun `A36 A38 a picked torrent stays reported while its state is uncertain and is cleared once it moves`() = runTest {
        val bench = coordinatorBench(
            subject(version = onMeow, episodes = pickedSecond),
            supervisorTick = 1.minutes,
            storageEngine = DummyMediaCacheEngine("test-storage", engineKey = MediaCacheEngineKey.Anitorrent),
        )
        bench.fixture.results = listOf(media("m2"), media("s2", alliance = "桜都"))
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        val cache = bench.storage.listFlow.value.single() as DownloadTestCache
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 100.bytes)
        until(limit = 3.hours) { bench.episode2().stage == EpisodeStage.PROBLEM }
        assertEquals(FailWhy.STUCK, bench.episode2().problem?.failWhy)
        fun stillReported() {
            assertEquals(EpisodeStage.PROBLEM, bench.episode2().stage)
            assertEquals(FailWhy.STUCK, bench.records.subject.episode(1002).trouble?.failWhy)
        }
        // 你在 BT 通知里停了几个小时 (服务没连上): 说不准, 照旧
        cache.isAwaitingTorrentService.value = true
        advanceTimeBy(5.hours)
        runCurrent()
        assertTrue(bench.copies().single().uncertain)
        stillReported()
        cache.isAwaitingTorrentService.value = false
        cache.isAwaitingTorrentInfo.value = true
        advanceTimeBy(10.minutes)
        runCurrent()
        stillReported()
        cache.isAwaitingTorrentInfo.value = false
        advanceTimeBy(5.minutes)
        runCurrent()
        assertFalse(bench.copies().single().uncertain)
        stillReported()
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 200.bytes)
        until { bench.episode2().stage == EpisodeStage.DOWNLOADING }
        assertNull(bench.records.subject.episode(1002).trouble)
    }

    @Test
    fun `A48 E14 the aired episodes not read when downloading started are read later and downloaded`() = runTest {
        val unread = subject(download = DownloadSwitch(on = true, onAtMillis = createdAt + 9.days.inWholeMilliseconds, airedUnread = true), episodes = emptyMap())
        val bench = coordinatorBench(unread, airedOf = { AiredFacts(listOf(1001 to true, 1002 to false), emptySet()) })
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        assertEquals(EpisodeState.WANT, bench.records.subject.episode(1002).state)
        assertNull(bench.records.subject.episode(1001).state, "看过的不记")
        assertFalse(bench.records.subject.download.airedUnread)
    }

    @Test
    fun `A48 E14 the aired episodes wait for the profile that switched the download on`() = runTest {
        val by = AiredBy(profileId = 2, includeWatched = false)
        val unread = subject(download = DownloadSwitch(on = true, onAtMillis = createdAt + 9.days.inWholeMilliseconds, airedUnread = true, airedBy = by), episodes = emptyMap())
        val bench = coordinatorBench(unread, airedOf = { AiredFacts(listOf(1001 to false, 1002 to false), emptySet()) }, profileId = 1)
        bench.coordinator.start()
        until { bench.coordinator.status.value.roundsRun >= 1 }
        assertTrue(bench.records.subject.download.airedUnread, "另一个档里不定")
        assertNull(bench.records.subject.episode(1001).state)
    }

    @Test
    fun `A48 E14 the aired episodes of a removed profile are settled here and only those aired before the switch`() = runTest {
        val on = createdAt + 9.days.inWholeMilliseconds
        val by = AiredBy(profileId = 2, includeWatched = true)
        val unread = subject(download = DownloadSwitch(on = true, onAtMillis = on, airedUnread = true, airedBy = by), episodes = emptyMap())
        val aired = AiredFacts(listOf(1001 to true, 1002 to false), emptySet(), airedAt = mapOf(1001 to on - 1.days.inWholeMilliseconds, 1002 to on + 1.hours.inWholeMilliseconds))
        val bench = coordinatorBench(unread, airedOf = { aired }, profileId = 1, profileExists = { it == 1 })
        bench.coordinator.start()
        until { !bench.records.subject.download.airedUnread }
        // 那一刻勾着「下载已看剧集」: 看过的也记; 打开以后播出的照 J2.5, 不在这一批里
        assertEquals(EpisodeState.WANT, bench.records.subject.episode(1001).state)
        assertNull(bench.records.subject.episode(1002).state)
    }

    @Test
    fun `A42 the unfinished downloads of the last subscription stop once it is gone`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 && !it.finished } }
        bench.records.gone = true
        bench.records.changesFlow.tryEmit(Unit)
        until(limit = 10.minutes) { bench.copies().isEmpty() }
    }

    @Test
    fun `B25 nothing is withdrawn while the records do not read and the round goes on once they read again`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 && !it.finished } }
        bench.records.readFailed = true
        bench.records.changesFlow.tryEmit(Unit)
        advanceTimeBy(10.minutes)
        runCurrent()
        assertTrue(bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 && !it.finished && it.presence == Presence.PRESENT })
        assertEquals(setOf(1002), bench.supervisor.requests.filterNotNull().first().mapTo(HashSet()) { it.episodeId })
        bench.records.readFailed = false
        val rounds = bench.coordinator.status.value.roundsRun
        until(limit = 5.minutes) { bench.coordinator.status.value.roundsRun > rounds && bench.coordinator.status.value.subjects[1] != null }
        assertEquals(setOf(1002), bench.supervisor.requests.filterNotNull().first().mapTo(HashSet()) { it.episodeId })
    }

    @Test
    fun `B25 downloads of a work the records no longer mention are not withdrawn`() = runTest {
        val bench = coordinatorBench(subject())
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        until { bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 && !it.finished } }
        bench.records.lost = true
        bench.records.changesFlow.tryEmit(Unit)
        advanceTimeBy(10.minutes)
        runCurrent()
        assertTrue(bench.supervisor.downloads.filterNotNull().first().any { it.episodeId == 1002 && !it.finished && it.presence == Presence.PRESENT })
        assertEquals(setOf(1002), bench.supervisor.requests.filterNotNull().first().mapTo(HashSet()) { it.episodeId })
    }

    @Test
    fun `the media you picked is kept after a restart`() = runTest {
        val picked = mapOf(1002 to episodeRecord(state = EpisodeState.WANT, media = TestPick("x2", "dmhy", createdAt, byUser = true)))
        val bench = coordinatorBench(subject(version = onMeow, episodes = picked))
        // 你挑的 x2 不是喵萌的; 喵萌上的 m2 不选
        bench.fixture.results = listOf(media("x2", alliance = "别的组"), media("m2"))
        bench.coordinator.start()
        until { bench.copies().isNotEmpty() }
        assertEquals("x2", bench.copies().single().mediaId)
    }

    // 验收 A113 (审查第九轮 #3)
    @Test
    fun `A113 O10 picking again the media whose download could not be created opens a new request and makes it again`() = runTest {
        val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = createdAt)
        val picked = mapOf(1002 to episodeRecord(state = EpisodeState.WANT, media = TestPick("c2", "dmhy", createdAt, byUser = true)))
        var broken = true
        val bench = coordinatorBench(
            subject(version = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura, createdAtMillis = createdAt), episodes = picked),
            supervisorTick = 1.minutes,
            createFailure = { media -> IllegalStateException("bad link").takeIf { broken && media.mediaId == "c2" } },
        )
        bench.fixture.results = listOf(media("c2", alliance = "别的组"))
        bench.coordinator.start()
        // 建了 3 次建不成: 照 J6.4 记下不成 (失败真的写回记录)
        until(limit = 1.hours) { bench.records.subject.episode(1002).trouble?.failWhy == FailWhy.FAILED }
        assertTrue(bench.copies().isEmpty())
        // 链接好了, 你再挑同一条: 新请求 (编号是挑的那一刻), 下载那边照新的一回建 (次数从头数); 那一回的下不成不再算
        broken = false
        val again = testScheduler.currentTime
        bench.records.userEdit { subject ->
            subject.copy(episodes = subject.episodes + (1002 to subject.episode(1002).replacedWith(EpisodeMedia("c2", "dmhy", again), hasFinishedCopy = false, chosenAt = createdAt)))
        }
        until(limit = 1.hours) { bench.copies().any { it.mediaId == "c2" } }
        assertEquals(again, bench.records.subject.episode(1002).request?.id)
        assertNull(bench.records.subject.episode(1002).trouble)
        until { bench.episode2().problem == null }
    }

    // 验收 A114 (审查第九轮 #4、回归「完整替换流程」)
    @Test
    fun `A114 a finished episode replaced by a pick that stalls follows a version change and the old copy stays`() = runTest {
        val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = createdAt)
        val wanted = mapOf(1002 to episodeRecord(state = EpisodeState.WANT))
        val bench = coordinatorBench(
            subject(version = SubscribedVersion(mode = VersionMode.PINNED, pinned = sakura, createdAtMillis = createdAt), episodes = wanted),
            supervisorTick = 1.minutes,
        )
        bench.fixture.results = listOf(media("s2", alliance = "桜都"), media("c2", alliance = "别的组"), media("m2"))
        bench.coordinator.start()
        // 照桜都下好了 s2, 记交付 (能播)
        until { bench.copies().any { it.mediaId == "s2" } }
        val s2 = bench.copies().single { it.mediaId == "s2" }.cacheId
        (bench.storage.listFlow.value.single { it.origin.mediaId == "s2" } as DownloadTestCache).state.value = MediaCacheState.COMPLETED
        until { bench.records.subject.episode(1002).state == EpisodeState.DELIVERED }
        // 换资源成 c2 (要 (换): 再下一份, s2 不动); c2 一直没进度, 判下不成 (J6.4, 失败真的写回记录)
        bench.records.userEdit { subject ->
            val now = testScheduler.currentTime
            subject.copy(episodes = subject.episodes + (1002 to subject.episode(1002).replacedWith(EpisodeMedia("c2", "dmhy", now), hasFinishedCopy = true, chosenAt = createdAt)))
        }
        until { bench.copies().any { it.mediaId == "c2" } }
        until(limit = 3.hours) { bench.records.subject.episode(1002).trouble?.failWhy == FailWhy.STUCK }
        assertTrue(s2 in bench.storage.listFlow.value.map { it.cacheId }, "s2 一直能播")
        // 整部换成有这一集的喵萌: 开新请求照新的一路; 本机的 s2 不算满足这次要 (换), 照新的一路查、下 m2
        versionChanged(bench, meow, "喵萌 1080P 简中")
        until(limit = 2.hours) { bench.copies().any { it.mediaId == "m2" } }
        until { bench.storage.listFlow.value.none { it.origin.mediaId == "c2" } }
        assertTrue(s2 in bench.storage.listFlow.value.map { it.cacheId }, "m2 下好以前 s2 留着")
        // m2 下好: 记交付; 本机的 s2 不动 (要删在缓存页或「删除下载」里删)
        (bench.storage.listFlow.value.single { it.origin.mediaId == "m2" } as DownloadTestCache).state.value = MediaCacheState.COMPLETED
        until { bench.records.subject.episode(1002).state == EpisodeState.DELIVERED }
        advanceTimeBy(10.minutes)
        assertEquals(setOf("s2", "m2"), bench.storage.listFlow.value.mapTo(HashSet()) { it.origin.mediaId })
    }

    // 验收 A116 (审查第九轮 #10、回归「查询结果恢复」)
    @Test
    fun `A116 J3a a selector not ready is not recorded as no version and picks again once it is ready`() = runTest {
        var ready = false
        val bench = coordinatorBench(subject(), contextReady = { ready })
        bench.fixture.results = listOf(media("m2"))
        bench.coordinator.start()
        advanceTimeBy(10.minutes)
        runCurrent()
        // 没准备好: 不记查完没有 (不写 NO_MATCH), 版本还空着
        assertNull(bench.records.subject.version.miss)
        assertNull(bench.records.subject.version.auto)
        // 准备好了: 30 分钟后再选, 选到
        ready = true
        until(limit = 1.hours) { bench.records.subject.version.auto != null }
    }
}
