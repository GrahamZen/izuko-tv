/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.view

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.query.Query
import me.him188.ani.app.domain.media.query.QueryCenterFixture
import me.him188.ani.app.domain.media.query.QueryState
import me.him188.ani.app.domain.media.query.QueryWhat
import me.him188.ani.app.domain.media.query.Urgency
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.SubscriptionBorrowedLineages
import me.him188.ani.app.domain.subscription.SubscriptionReads
import me.him188.ani.app.domain.subscription.TestRecordFiles
import me.him188.ani.app.domain.subscription.coordinator.CoordinatorBench
import me.him188.ani.app.domain.subscription.coordinator.RecordedSubject
import me.him188.ani.app.domain.subscription.coordinator.coordinatorBench
import me.him188.ani.app.domain.subscription.schedule.LocalRoute
import me.him188.ani.app.domain.subscription.schedule.VersionListing
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * 读模型的选版本进度只从协调器来: 别处交给查询中心的查询 (版本列表里按刷新, 也是一次查很多源) 不算进来, 动作面板的任务格不会把它当成订阅在选版本.
 * 装配见 [CoordinatorBench] (真的查询中心与协调器); 版本列表与记录的读法照真的建, 这里不用它们.
 */
class SubscriptionLiveViewTest {
    private val createdAt = 19 * 24 * 3_600_000L

    private fun TestScope.liveView(
        bench: CoordinatorBench,
        localRoutes: StateFlow<Map<Int, LocalRoute>> = MutableStateFlow(emptyMap()),
    ): SubscriptionLiveView {
        val now = { testScheduler.currentTime }
        val airing = SubscriptionAiring(local = { ids -> ids.associateWith { AiringState.AIRING } }, series = { null }, clock = now)
        val reads = SubscriptionReads(TestRecordFiles().store(clock = now), clock = now)
        val borrowed = SubscriptionBorrowedLineages(reads)
        val listing = VersionListing(
            queries = bench.fixture.center,
            selection = bench.selector,
            facts = bench.facts,
            preferences = { CoordinatorBench.btOnly },
            versionInfo = { emptyMap<String, Long>() to null },
            airing = { AiringState.AIRING },
            scope = backgroundScope,
            localRoutes = localRoutes,
        )
        return SubscriptionLiveView(bench.coordinator, listing, reads, bench.facts, borrowed)
    }

    /** 别处交的一批 Bulk 查询 (同一部的各集, 同版本列表里按刷新) */
    private fun TestScope.submitElsewhere(bench: CoordinatorBench) {
        for (episode in 1..3) {
            bench.fixture.center.submit(Query("dmhy", QueryWhat.Search(QueryCenterFixture.request(1, episode)), testScheduler.currentTime, Urgency.Bulk))
        }
    }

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

    @Test
    fun `queries submitted elsewhere are not shown as picking versions`() = runTest {
        // 版本已经定下的一部: 协调器没有要选版本的
        val auto = PickedVersion(TorrentLineage("dmhy", null, "喵萌", "1080P", listOf("CHS")), "喵萌 1080P 简中", pickedAtMillis = createdAt)
        val bench = coordinatorBench(RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(auto = auto, createdAtMillis = createdAt)))
        val view = liveView(bench)
        bench.coordinator.start()
        runCurrent()
        submitElsewhere(bench)
        runCurrent()
        // 查询中心里确实有这几个 Bulk 查询在走
        assertTrue(bench.fixture.center.states().values.any { it !is QueryState.Idle })
        assertTrue(view.picking.first().subjects.isEmpty())
        assertTrue(view.picking.first().progress.current.isEmpty() && view.picking.first().progress.queued.isEmpty())
    }

    @Test
    fun `a subscription being picked shows and queries elsewhere add nothing to it`() = runTest {
        // 还没有版本的一部: 协调器给它选版本
        val bench = coordinatorBench(RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(createdAtMillis = createdAt)))
        val view = liveView(bench)
        // 结果一直不回来 (查询卡在门上), 选版本停在「正在查」
        bench.fixture.results = emptyList()
        bench.fixture.gate = CompletableDeferred()
        bench.coordinator.start()
        until { view.picking.first().subjects.isNotEmpty() }
        submitElsewhere(bench)
        runCurrent()
        assertTrue(view.picking.first().subjects.keys == setOf(1), "只有订阅的那一部")
    }

    @Test
    fun `A195 an opened list shows at once what was listed before`() = runTest {
        val bench = coordinatorBench(RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(createdAtMillis = createdAt)))
        bench.fixture.results = listOf(
            createTestDefaultMedia(
                mediaId = "m2",
                mediaSourceId = "dmhy",
                originalUrl = "https://example.com/m2",
                download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + "m2".hashCode().toUInt().toString(16).padStart(40, '0')),
                originalTitle = "[喵萌] 孤独摇滚 - 02 [1080P]",
                publishedTime = 0,
                properties = createTestMediaProperties(alliance = "喵萌", resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
                episodeRange = EpisodeRange.single(EpisodeSort(2)),
                location = MediaSourceLocation.Online,
                kind = MediaSourceKind.BitTorrent,
            ),
        )
        val view = liveView(bench)
        assertNull(view.versionsNow(1, 1002), "这个进程里还没列过")
        val listed = view.versions(1, 1002).first { !it.listing.listing && it.listing.refreshedAtMillis != null }
        // 再打开: 第一帧当场就是上次列到的 (不等 flow)
        val now = assertNotNull(view.versionsNow(1, 1002))
        assertEquals(listed, now)
        assertEquals(1, now.listing.rows.size)
    }

    @Test
    fun `A198 the whole list read for the screen offers the local route below automatic`() = runTest {
        val bench = coordinatorBench(RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(createdAtMillis = createdAt)))
        bench.fixture.results = listOf(media("m2", "喵萌"))
        val here = assertNotNull(bench.selector.ungradedVersionOf(media("k1", "北宇治"), CoordinatorBench.btOnly))
        val view = liveView(bench, MutableStateFlow(mapOf(1 to LocalRoute(1, here, setOf(1001)))))
        val listed = view.versions(1).first { !it.listing.listing && it.listing.refreshedAtMillis != null }
        assertEquals(here.key, listed.choices.local?.key, "界面拿到的选项里有本机那一路")
        assertEquals(here.key, assertNotNull(view.versionsNow(1)).choices.local?.key, "当场那一帧也有")
        // 对照: 单集的列表没有
        assertNull(view.versions(1, 1002).first { !it.listing.listing && it.listing.refreshedAtMillis != null }.choices.local)
    }

    private fun media(id: String, alliance: String) = createTestDefaultMedia(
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
}
