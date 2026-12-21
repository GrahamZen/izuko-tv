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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.DownloadTestCache
import me.him188.ani.app.domain.media.download.testMetadata
import me.him188.ani.app.domain.media.fetch.batchedSizedSource
import me.him188.ani.app.domain.media.selection.GroupingEvent
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.media.selection.SelectionScope
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.schedule.VersionListing
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MatchKind
import me.him188.ani.datasources.api.source.MediaMatch
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.source.TestHttpMediaSource
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * A193 后台挑版本与版本列表共用分好的版本: 同一部、同一个范围、同一套偏好、同一份上一集、同一批结果, 谁先分了另一边直接拿, 不再交选源器分.
 * 装配见 [CoordinatorBench]; 版本列表照真的建, 跟协调器用同一个选源服务、同一个查询中心.
 */
class VersionGroupingSharedTest {
    private val createdAt = 19.days.inWholeMilliseconds

    private fun media(id: String, alliance: String): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + id.hashCode().toUInt().toString(16).padStart(40, '0')),
        originalTitle = "[$alliance] 孤独摇滚 - 02 [1080P]",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = alliance, resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.single(EpisodeSort(2)),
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

    /**
     * 还没有版本的一部 (订上就选, 照只要 BT 的那套) 与它整部的版本列表 (同一个选源服务、同一个查询中心; 列表照 [listPreferences]);
     * 真分了一次记进 [events]
     */
    private fun TestScope.benchAndListing(
        events: MutableList<GroupingEvent>,
        listPreferences: SelectionPreferences = CoordinatorBench.btOnly,
    ): Pair<CoordinatorBench, VersionListing> {
        val bench = coordinatorBench(
            RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(createdAtMillis = createdAt)),
            onGrouped = { events += it },
        )
        bench.fixture.results = listOf(media("m2", "喵萌"), media("s2", "桜都"))
        val listing = VersionListing(
            queries = bench.fixture.center,
            selection = bench.selector,
            facts = bench.facts,
            preferences = { listPreferences },
            versionInfo = { emptyMap<String, Long>() to null },
            airing = { AiringState.AIRING },
            scope = backgroundScope,
        )
        return bench to listing
    }

    private fun List<GroupingEvent>.whole(): List<GroupingEvent> = filter { it.scope is SelectionScope.WholeSubject && it.versions != null }

    @Test
    fun `A193 the version list opened after the subscription picked a version does not group the same results again`() = runTest {
        val events = mutableListOf<GroupingEvent>()
        val (bench, listing) = benchAndListing(events)
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        val picked = events.whole().size
        assertEquals(1, picked, "挑版本时分了一次: $events")

        val view = listing.versions(1).first { !it.listing && it.rows.isNotEmpty() }
        assertEquals(setOf("喵萌", "桜都"), view.rows.mapTo(HashSet()) { (it.version.lineage as TorrentLineage).alliance })
        assertEquals(picked, events.whole().size, "版本列表照挑版本分好的那一份出行: $events")
    }

    @Test
    fun `A193 the subscription picking a version after the list grouped the same results does not group them again`() = runTest {
        val events = mutableListOf<GroupingEvent>()
        val (bench, listing) = benchAndListing(events)
        listing.versions(1).first { !it.listing && it.refreshedAtMillis != null && it.rows.isNotEmpty() }
        val listed = events.whole().size
        assertEquals(1, listed, "版本列表分了一次: $events")

        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        assertEquals(listed, events.whole().size, "挑版本照版本列表分好的那一份挑: $events")
    }

    @Test
    fun `A197 a new subscription with a finished episode of another route here picks by the preference and asks the sources`() = runTest {
        val bench = coordinatorBench(RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(createdAtMillis = createdAt)))
        bench.fixture.results = listOf(media("m2", "喵萌"), media("s2", "桜都"))
        // 本机第 1 集有北宇治那一路下好的一份 (查回来的里没有它, 照偏好会挑喵萌)
        val k1 = media("k1", "北宇治")
        val here = DownloadTestCache(CachedMedia(k1, bench.storage.mediaSourceId, ResourceLocation.LocalFile("/cache/k1")), testMetadata(1001))
        here.state.value = MediaCacheState.COMPLETED
        bench.cacheRecords.value += MediaCacheSave(k1, here.metadata, MediaCacheEngineKey("test"))
        bench.storage.listFlow.value += here
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance, "自动只照偏好, 不看本机有什么")
        assertTrue(bench.fixture.fetches > 0, "照常查")
    }

    @Test
    fun `A200 the first batch of a list opened while the subscription picked from the leading kind is the batch it grouped`() = runTest {
        val events = mutableListOf<GroupingEvent>()
        val bench = coordinatorBench(
            RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(createdAtMillis = createdAt)),
            sources = listOf(QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false), QuerySource("web", "在线", SourceCategory.WEB, webView = false)),
            onGrouped = { events += it },
        )
        bench.fixture.results = listOf(media("m2", "喵萌"), media("s2", "桜都"))
        // 在线那个源一直不答, 等放行
        val web = CompletableDeferred<Unit>()
        val webMedia = media("w2", "在线线路")
        bench.fixture.others = listOf(
            createTestMediaSourceInstance(
                TestHttpMediaSource(mediaSourceId = "web", fetch = { _ ->
                    val matches = listOf(MediaMatch(webMedia, MatchKind.EXACT))
                    batchedSizedSource(flow { web.await(); emit(matches) }, flowOf(true), flowOf(matches.size))
                }),
                instanceId = "web",
            ),
        )
        // 只要 BT 的那套: BT 答完、挑得出就先定下, 不等在线的
        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals("喵萌", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        val picked = events.whole().size
        assertEquals(1, picked, "$events")

        val listing = VersionListing(
            queries = bench.fixture.center,
            selection = bench.selector,
            facts = bench.facts,
            preferences = { CoordinatorBench.btOnly },
            versionInfo = { emptyMap<String, Long>() to null },
            airing = { AiringState.AIRING },
            scope = backgroundScope,
        )
        // 照存着的答的 BT 那一批正好是挑版本时分过的那一批: 约 1 秒出行, 不再分
        val opened = testScheduler.currentTime
        val first = listing.versions(1).first { it.rows.isNotEmpty() }
        assertTrue(first.listing)
        assertTrue(testScheduler.currentTime - opened <= 2_000, "${testScheduler.currentTime - opened} ms")
        assertEquals(picked, events.whole().size, "$events")
        // 对照: 在线的答了, 结果多了一条, 照新的一批分
        web.complete(Unit)
        listing.versions(1).first { view -> !view.listing && view.rows.any { (it.version.lineage as TorrentLineage).alliance == "在线线路" } }
        assertEquals(picked + 1, events.whole().size, "$events")
    }

    // 对照: 输入不一样 (列表照的是另一套偏好) 照旧各分各的
    @Test
    fun `A193 the subscription groups by itself when the list grouped with another preference set`() = runTest {
        val events = mutableListOf<GroupingEvent>()
        val webOnly = CoordinatorBench.btOnly.copy(settings = CoordinatorBench.btOnly.settings.withKindOrder(listOf(SourceCategory.WEB)))
        val (bench, listing) = benchAndListing(events, listPreferences = webOnly)
        listing.versions(1).first { !it.listing && it.refreshedAtMillis != null && it.rows.isNotEmpty() }
        assertEquals(1, events.whole().size)

        bench.coordinator.start()
        until { bench.records.subject.version.auto != null }
        assertEquals(2, events.whole().size, "偏好不一样, 挑版本自己分: $events")
    }
}
