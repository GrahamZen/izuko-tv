package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.preference.MediaPreference
import me.him188.ani.app.data.models.preference.MediaSelectorSettings
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.CacheCreateRejectedException
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.DownloadTestCache
import me.him188.ani.app.domain.media.fetch.batchedSizedSource
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.FoundMedia
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.TestPick
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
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
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * 一部早就播完的作品, 各集在用的那一路上都没有, 在所有来源里替你挑的每一条都下不成 (J2.4、J6.5): 数各源真取了几次、建下载 (在线源要先取播放地址) 试了几次.
 * 形状照 12-13 夜里的加速世界: 两个 BT 整季包建不成, 各集另有零到三条单集的 BT 也建不成 (各集换到下一条的时刻因此错开);
 * 一个在线源每集四条线路, 线路一普通失败、线路二三地区不允许、线路六拒绝访问.
 */
class ElsewhereRequestsTest {
    private val createdAt = 19.days.inWholeMilliseconds
    private val episodes = 1..12

    private val info = CoordinatorBench.info.let { base ->
        base.copy(
            episodes = episodes.map { n ->
                val date = LocalDate(1969, 10, 2).plus((n - 1) * 7, DateTimeUnit.DAY)
                EpisodeCollectionInfo(
                    EpisodeInfo(1000 + n, EpisodeType.MainStory, sort = EpisodeSort(n), ep = EpisodeSort(n), airDate = PackedDate(date.year, date.monthNumber, date.dayOfMonth)),
                    UnifiedCollectionType.WISH,
                )
            },
        )
    }

    private fun pack(id: String, alliance: String, range: EpisodeRange = EpisodeRange.range(1, 12)): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + id.hashCode().toUInt().toString(16).padStart(40, '0')),
        originalTitle = "[$alliance] 孤独摇滚 $range [1080P]",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = alliance, resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = range,
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    private fun line(line: String, episode: Int): Media = createTestDefaultMedia(
        mediaId = "web.$line-$episode",
        mediaSourceId = "web",
        originalUrl = "https://example.com/web/$line/$episode",
        download = ResourceLocation.HttpStreamingFile("https://example.com/web/$line/$episode.m3u8"),
        originalTitle = "孤独摇滚 第${episode}集",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = line, resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.single(EpisodeSort(episode)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.WEB,
    )

    private class Counts {
        var webFetches = 0
        val creates = mutableMapOf<String, Int>()
        val createdMedia = mutableListOf<String>()
        override fun toString() = "creates $creates"
    }

    /** 各条资源建下载时的错 (null = 建得成): BT 包与线路一一时建不成, 线路二三地区不允许, 线路六拒绝访问 */
    private fun failureOf(media: Media): Throwable? = when {
        media.mediaSourceId == "dmhy" -> IllegalStateException("no torrent info")
        media.properties.alliance == "线路一" -> IllegalStateException("server error")
        media.properties.alliance == "线路二" || media.properties.alliance == "线路三" ->
            CacheCreateRejectedException(DownloadRejection.REGION_DENIED, "region denied")

        media.properties.alliance == "线路六" -> CacheCreateRejectedException(DownloadRejection.FORBIDDEN, "forbidden")
        else -> null
    }

    private suspend fun TestScope.night(
        hours: Duration,
        failure: (Media) -> Throwable? = ::failureOf,
        memoryFile: CoordinatorBench.MemoryFile = CoordinatorBench.MemoryFile(),
        records: Map<Int, EpisodeRecord> = episodes.associate { 1000 + it to episodeRecord(state = EpisodeState.WANT) },
        /** 建起来的那一份当场下好 (正常的一部) */
        finish: Boolean = false,
        download: DownloadSwitch = DownloadSwitch(on = true, onAtMillis = createdAt),
    ): Pair<CoordinatorBench, Counts> {
        val counts = Counts()
        val nowhere = PickedVersion(TorrentLineage("dmhy", null, "不存在的组", "1080P", listOf("CHS")), "不存在的组 1080P 简中", pickedAtMillis = createdAt)
        val bench = coordinatorBench(
            RecordedSubject(
                1, subscribedAtMillis = createdAt,
                version = SubscribedVersion(mode = VersionMode.PINNED, pinned = nowhere, createdAtMillis = createdAt),
                download = download,
                episodes = records,
            ),
            preferences = {
                SelectionPreferences(
                    MediaPreference.Empty, MediaPreference.PlatformDefault,
                    MediaSelectorSettings.AllVisible.withKindOrder(listOf(SourceCategory.BT, SourceCategory.WEB)),
                )
            },
            sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), QuerySource("web", "在线", SourceCategory.WEB, webView = false)),
            createFailure = { media ->
                val key = if (media.mediaSourceId == "dmhy") "bt" else media.properties.alliance.orEmpty()
                counts.creates[key] = (counts.creates[key] ?: 0) + 1
                counts.createdMedia += media.mediaId
                failure(media)
            },
            airingOf = { AiringState.FINISHED },
            info = info,
            supervisorTick = 1.minutes,
            memoryFile = memoryFile,
        )
        bench.fixture.results = listOf(pack("pack-a", "甲组"), pack("pack-b", "乙组")) +
            episodes.flatMap { n -> (0 until n % 4).map { k -> pack("single-$n-$k", "丙组$k", EpisodeRange.single(EpisodeSort(n))) } }
        val web = TestHttpMediaSource(
            mediaSourceId = "web",
            fetch = {
                counts.webFetches++
                val matches = episodes.flatMap { n -> listOf("线路一", "线路二", "线路三", "线路六").map { MediaMatch(line(it, n), MatchKind.EXACT) } }
                batchedSizedSource(flowOf(matches), flowOf(true), flowOf(matches.size))
            },
        )
        bench.fixture.others = listOf(createTestMediaSourceInstance(web, instanceId = "web"))
        bench.coordinator.start()
        repeat(hours.inWholeMinutes.toInt()) {
            if (finish) {
                for (cache in bench.storage.listFlow.value.filterIsInstance<DownloadTestCache>()) {
                    cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 1000.bytes)
                    cache.state.value = MediaCacheState.COMPLETED
                }
            }
            advanceTimeBy(1.minutes)
            runCurrent()
        }
        return bench to counts
    }

    // 验收 A150、A151
    @Test
    fun `J3_2 J6_5 J6_7 a work whose every candidate fails asks each source once a slot and leaves denied lines alone`() = runTest {
        val (bench, counts) = night(12.hours)
        println("ELSEWHERE dmhy fetches ${bench.fixture.fetches}, web fetches ${counts.webFetches}, $counts")
        // 改之前 (每次再挑都要比那一刻新的结果、被拒的线路每集都试): dmhy 9 次、在线源 9 次, 线路二三六各 24 次
        // 再挑照这一段存着的那一份接着挑 (J3.2): 各源只在要找的那一段开头取
        assertEquals(3, bench.fixture.fetches)
        assertEquals(2, counts.webFetches)
        // 被拒的线路这台设备上不再拿别的集试 (J6.7): 第一轮里同时挑到它的那几集以外不再碰; 普通失败、BT 照单条算, 不变
        assertEquals(mapOf("bt" to 126, "线路一" to 36, "线路二" to 6, "线路三" to 6, "线路六" to 6), counts.creates)
    }

    // 验收 A151
    @Test
    fun `J6_7 a denied line is tried again once after a day`() = runTest {
        val (bench, counts) = night(30.hours)
        println("ELSEWHERE30 dmhy fetches ${bench.fixture.fetches}, web fetches ${counts.webFetches}, $counts")
        // 改之前 30 小时: 线路二三六各 24 次; 过了一天每条线路只放一集再试一次 (各多建两回: 头一回被拒当场换新地址再建一次)
        assertEquals(mapOf("bt" to 126, "线路一" to 36, "线路二" to 8, "线路三" to 8, "线路六" to 8), counts.creates)
    }

    @Test
    fun `J6_7 a line denied here is still tried for an episode the user picked on it`() = runTest {
        val memoryFile = CoordinatorBench.MemoryFile().apply {
            saved = CoordinatorMemoryState(deniedLines = mapOf("web::线路二" to DeniedLine(FailWhy.REGION_DENIED, createdAt, createdAt + 365.days.inWholeMilliseconds)))
        }
        val records = episodes.associate { 1000 + it to episodeRecord(state = EpisodeState.WANT) } +
            (1005 to episodeRecord(state = EpisodeState.WANT, media = TestPick("web.线路二-5", "web", createdAt, byUser = true)))
        val (_, counts) = night(1.hours, memoryFile = memoryFile, records = records)
        // 你挑的照旧去试; 应用挑的不碰这条线路
        assertEquals(setOf("web.线路二-5"), counts.createdMedia.filter { it.startsWith("web.线路二") }.toSet())
    }

    private val lineTwo = "web::线路二"

    /** 线路二被拒、已经到了再试时刻 */
    private fun lineTwoDue() = CoordinatorBench.MemoryFile().apply {
        saved = CoordinatorMemoryState(deniedLines = mapOf(lineTwo to DeniedLine(FailWhy.REGION_DENIED, createdAt - 2.days.inWholeMilliseconds, createdAt - 1.hours.inWholeMilliseconds)))
    }

    /** 线路二上建得起来 (建起来不动, 没下到字节), 别的照 [failureOf] */
    private fun lineTwoOpens(media: Media): Throwable? = if (media.properties.alliance == "线路二") null else failureOf(media)

    /** 此刻各条被拒线路上在试的那几集 (照下载那边此刻的请求现算, 同协调器) */
    private fun CoordinatorBench.lineTries(memoryFile: CoordinatorBench.MemoryFile, now: Long) =
        DeniedLines.tries(memoryFile.saved?.deniedLines.orEmpty(), supervisor.requests.value.orEmpty(), supervisor.downloads.value, now)

    /** 别的作品 (第 2 部) 的一集此刻挑来下载时不要的线路 */
    private fun CoordinatorBench.blockedForOtherWork(memoryFile: CoordinatorBench.MemoryFile, now: Long) =
        DeniedLines.blockedFor(memoryFile.saved?.deniedLines.orEmpty(), lineTries(memoryFile, now), 2, 2001, now)

    /** 只有第 5 集要下: 推着时间等它挑到线路二、交给下载那边 (在试) */
    private suspend fun TestScope.episodeFiveTryingLineTwo(memoryFile: CoordinatorBench.MemoryFile): CoordinatorBench {
        val (bench, _) = night(1.minutes, failure = ::lineTwoOpens, memoryFile = memoryFile, records = mapOf(1005 to episodeRecord(state = EpisodeState.WANT)))
        repeat(180) {
            if (bench.lineTries(memoryFile, testScheduler.currentTime)[lineTwo] != null) {
                assertEquals(setOf(LineTry(1, 1005)), bench.lineTries(memoryFile, testScheduler.currentTime)[lineTwo])
                assertEquals(setOf(lineTwo), bench.blockedForOtherWork(memoryFile, testScheduler.currentTime), "another work waits while it tries")
                return bench
            }
            advanceTimeBy(1.minutes)
            runCurrent()
        }
        error("episode 5 never tried line two")
    }

    private fun TestScope.letGo(bench: CoordinatorBench, memoryFile: CoordinatorBench.MemoryFile) {
        advanceTimeBy(2.minutes)
        runCurrent()
        assertEquals(emptySet(), bench.blockedForOtherWork(memoryFile, testScheduler.currentTime))
    }

    // 验收 A158: 试这条线路的那一集单集取消 (记跳过、清请求), 这一部之后再没有别的变化: 别的作品能试
    @Test
    fun `J6_7 cancelling the episode trying a line lets other works try it`() = runTest {
        val memory = lineTwoDue()
        val bench = episodeFiveTryingLineTwo(memory)
        bench.records.userEdit { it.copy(episodes = it.episodes + (1005 to episodeRecord(state = EpisodeState.SKIP))) }
        letGo(bench, memory)
    }

    // 验收 A158: 试这条线路的那一部关掉了下载 (这一集不再要): 别的作品能试
    @Test
    fun `J6_7 turning the download off for the show trying a line lets other works try it`() = runTest {
        val memory = lineTwoDue()
        val bench = episodeFiveTryingLineTwo(memory)
        bench.records.userEdit { it.copy(download = DownloadSwitch(on = false), episodes = it.episodes - 1005) }
        letGo(bench, memory)
    }

    // 验收 A158: 试这条线路的那一部取消订阅: 别的作品能试
    @Test
    fun `J6_7 unsubscribing the show trying a line lets other works try it`() = runTest {
        val memory = lineTwoDue()
        val bench = episodeFiveTryingLineTwo(memory)
        bench.records.gone = true
        bench.records.changesFlow.tryEmit(Unit)
        letGo(bench, memory)
    }

    // 验收 A158: 只跟着不下的集 (只收通知) 查到的在线路二上: 不拿去试, 别的作品照常能试
    @Test
    fun `J6_7 an episode only tracked for its notice never holds a line`() = runTest {
        val memory = lineTwoDue()
        val found = FoundMedia("web.线路二-5", "nowhere", createdAt)
        val (bench, counts) = night(
            2.hours, failure = ::lineTwoOpens, memoryFile = memory, records = mapOf(1005 to episodeRecord(found = found)), download = DownloadSwitch(on = false),
        )
        assertTrue(counts.createdMedia.none { it.startsWith("web.线路二") })
        assertEquals(emptySet(), bench.blockedForOtherWork(memory, testScheduler.currentTime))
    }

    // 验收 A150 (不该变的那一半)
    @Test
    fun `a work whose first candidates download asks each source once`() = runTest {
        val (bench, counts) = night(12.hours, failure = { null }, finish = true)
        println("ELSEWHERE_OK dmhy fetches ${bench.fixture.fetches}, web fetches ${counts.webFetches}, $counts")
        // 同改之前一样: 各源取一次, 每集建一份
        assertEquals(1, bench.fixture.fetches)
        assertEquals(1, counts.webFetches)
        assertEquals(mapOf("bt" to 12), counts.creates)
        assertEquals(episodes.map { 1000 + it }.toSet(), bench.storage.listFlow.value.mapTo(HashSet()) { it.metadata.episodeId.toInt() })
    }
}
