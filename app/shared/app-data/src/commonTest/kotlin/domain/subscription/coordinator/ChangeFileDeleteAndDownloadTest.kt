/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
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
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeFileChange
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubjectSelection
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionCoordinatorRecords
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionStoreState
import me.him188.ani.app.domain.subscription.TestRecordFiles
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * 验收 A181 (O10b, 外部审查 #44): 一集下好的那一份不能改指 (网盘、片库), 换文件按「删除并下载」: 确认、删掉、记下、下一轮调度连着跑,
 * 照挑的文件建出下载 —— 刚删的那份还在下载列表里也不算这次的文件到手; 原站不再列出那条资源也建得了 (本机那一行有完整的资源);
 * 本机还有别的旧版本也不算. 真的命令、记录、协调器与下载监督, 存储在内存里 (同网盘一样不能改指)
 */
class ChangeFileDeleteAndDownloadTest {
    private val lineage = TorrentLineage("dmhy", null, "喵萌", "1080P", listOf("CHS"))
    private val createdAt = 19.days.inWholeMilliseconds
    private val version = SubscribedVersion(auto = PickedVersion(lineage, "喵萌 1080P 简中", pickedAtMillis = createdAt), createdAtMillis = createdAt)

    private fun media(id: String, alliance: String = "喵萌", torrent: String = id): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + torrent.hashCode().toUInt().toString(16).padStart(40, '0')),
        originalTitle = "[$alliance] 孤独摇滚 - 02 [1080P]",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = alliance, resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.single(EpisodeSort(2)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    /** 推着虚拟时间等 [condition] 成立, 至多 [limit] */
    private suspend fun TestScope.until(limit: Duration, condition: suspend () -> Boolean) {
        var waited = Duration.ZERO
        while (!condition()) {
            check(waited < limit) { "the condition did not hold in $limit" }
            advanceTimeBy(1.seconds)
            runCurrent()
            waited += 1.seconds
        }
    }

    /**
     * 第 2 集交付过、订阅下的那一份 (资源 k2) 下好了; [listed] 原站此刻还列着 k2; [otherOld] 本机还有这一集别的资源的一份下好的 (你自己缓存的).
     * 在 k2 那一行上换成 Video02.mkv: 先回「要删」, 红字确认以后删掉、记下, 协调器接着一轮一轮跑
     */
    private fun deleteAndDownload(listed: Boolean, otherOld: Boolean) = runTest {
        val subject = RecordedSubject(1, subscribedAtMillis = createdAt, version = version, download = DownloadSwitch(on = true, onAtMillis = createdAt),
            episodes = mapOf(1002 to EpisodeRecord(state = EpisodeState.DELIVERED)))
        val bench = coordinatorBench(subject, supervisorTick = 1.minutes)
        val owner = DownloadOwner.Subscription(1, createdAt)
        val k2 = media("k2")
        bench.fixture.results = if (listed) listOf(k2) else emptyList()
        bench.supervisor.submit(DownloadRequest(owner, 1, 1002, k2))
        until(5.minutes) { copies(bench).isNotEmpty() }
        (bench.storage.listFlow.value.single() as DownloadTestCache).state.value = MediaCacheState.COMPLETED
        until(5.minutes) { copies(bench).single().finished }
        bench.supervisor.withdraw(owner)
        if (otherOld) {
            val other = media("u2", alliance = "别的组")
            val metadata = bench.storage.listFlow.value.single().metadata
            bench.storage.listFlow.value += DownloadTestCache(CachedMedia(other, bench.storage.mediaSourceId, ResourceLocation.LocalFile("/cache/u2")), metadata)
                .apply { state.value = MediaCacheState.COMPLETED }
            bench.cacheRecords.value += MediaCacheSave(other, metadata, MediaCacheEngineKey("test"))
        }
        advanceTimeBy(1.minutes)
        runCurrent()

        val files = TestRecordFiles()
        files.deviceFile.saved = SubscriptionStoreState(
            subjects = mapOf(1 to Subscription(createdAt, download = subject.download, episodes = subject.episodes)),
            selections = mapOf(1 to SubjectSelection(subject.version)),
        )
        val store = files.store(1) { testScheduler.currentTime }
        val records = SubscriptionCoordinatorRecords(store)
        val coordinator = SubscriptionCoordinator(
            records = records, facts = bench.facts, queries = bench.fixture.center, selector = bench.selector, downloads = bench.supervisor,
            memory = CoordinatorMemory(CoordinatorBench.MemoryFile()), preferences = { CoordinatorBench.btOnly },
            airing = { ids -> ids.associateWith { AiringState.AIRING } }, scope = backgroundScope, clock = { testScheduler.currentTime },
            profileId = { 1 }, preferenceChanges = flowOf(),
        )
        val airing = SubscriptionAiring({ ids -> ids.associateWith { AiringState.AIRING } }, { null }, { testScheduler.currentTime })
        val commands = SubscriptionCommands(store, airing, { null }, bench.supervisor, profileId = { 1 })
        coordinator.start()
        advanceTimeBy(1.minutes)
        runCurrent()

        assertEquals(EpisodeFileChange.NEEDS_DELETE, commands.changeEpisodeFile(1, 1002, k2, "Video02.mkv", SubscriptionOrigin.User))
        assertEquals(EpisodeFileChange.CHANGED, commands.changeEpisodeFile(1, 1002, k2, "Video02.mkv", SubscriptionOrigin.User, deleteCopy = true))
        // 下载那边的请求列表是它记的那份照算出来的, 让它算一下 (不推时间, 协调器的下一轮不在这里)
        runCurrent()
        val recorded = records.snapshot().subjects.getValue(1).episode(1002)
        assertNotEquals(EpisodeState.DELIVERED, recorded.state, "刚删掉还列着的那份、别的旧版本都不算这次的文件到手")
        val requestId = assertNotNull(recorded.request, "记下的请求还在").id
        // 下载那边当场接住了挑的这条资源与文件, 跟记下的是同一条请求
        val handed = assertNotNull(requestOf(bench, owner), "下载那边当场接住了挑的这条资源")
        assertEquals(k2.mediaId, handed.request.media.mediaId)
        assertEquals("Video02.mkv", handed.request.fileInTorrent)
        assertEquals(requestId, handed.request.requestId)

        // 下一轮、几小时以后: 没被旧成片结清, 照挑的文件建出了一份
        for (wait in listOf(10.seconds, 2.minutes, 3.hours)) {
            advanceTimeBy(wait)
            runCurrent()
            val episode = records.snapshot().subjects.getValue(1).episode(1002)
            assertNotEquals(EpisodeState.DELIVERED, episode.state, "after $wait")
            assertEquals("Video02.mkv", episode.request?.pick?.fileInTorrent, "after $wait")
        }
        val request = assertNotNull(requestOf(bench, owner), "几小时以后这条请求还在")
        assertEquals("Video02.mkv", request.request.fileInTorrent)
        assertTrue(request.cacheId != null, "建出了这一回的那一份")
        assertTrue(copies(bench).any { it.mediaId == k2.mediaId && !it.finished }, "照挑的文件在下")
    }

    private fun requestOf(bench: CoordinatorBench, owner: DownloadOwner) =
        bench.supervisor.requests.value.orEmpty().singleOrNull { it.request.episodeId == 1002 && it.request.owner == owner }

    private suspend fun copies(bench: CoordinatorBench) =
        bench.supervisor.downloads.filterNotNull().first().filter { it.episodeId == 1002 && it.presence != Presence.GONE }

    @Test
    fun `deleting the copy to download the picked file builds it on the next round`() = deleteAndDownload(listed = true, otherOld = false)

    @Test
    fun `deleting the copy to download the picked file builds it when the site no longer lists the resource`() =
        deleteAndDownload(listed = false, otherOld = false)

    @Test
    fun `deleting the copy to download the picked file builds it while another old version stays here`() =
        deleteAndDownload(listed = false, otherOld = true)
}
