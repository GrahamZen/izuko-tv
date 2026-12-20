/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadChoice
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.SubjectSelection
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionCoordinatorRecords
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionRecordStore
import me.him188.ani.app.domain.subscription.SubscriptionStoreState
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.TestRecordFiles
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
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
 * 验收 A4 (J1.2): 开关下载 (真的命令 setDownload) 时自动的版本一律当场照新那一套重挑, 看没看过不管; 照存着的结果挑, 不联网.
 * 真的命令、记录、协调器与下载监督, 存储在内存里
 */
class DownloadSwitchRepickTest {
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

    private suspend fun SubscriptionRecordStore.alliance(): String? =
        (state().subjects[1]?.selection?.version?.auto?.lineage as? TorrentLineage)?.alliance

    @Test
    fun `A4 J1_2 switching the download off after the version was seen picks again with the playback set`() = runTest {
        // 下载那套挑喵萌; 播放那套不要喵萌
        var downloading = true
        val download = CoordinatorBench.btOnly
        val playing = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = listOf("喵萌")))
        val switch = DownloadSwitch(on = true, onAtMillis = createdAt)
        val bench = coordinatorBench(RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(createdAtMillis = createdAt), download = switch))
        bench.fixture.results = listOf(media("m2", "喵萌"), media("s2", "桜都"))

        val files = TestRecordFiles()
        files.deviceFile.saved = SubscriptionStoreState(
            subjects = mapOf(1 to Subscription(createdAt, download = switch)),
            selections = mapOf(1 to SubjectSelection(SubscribedVersion(createdAtMillis = createdAt))),
            settings = SubscriptionSettings(advanced = true),
        )
        val store = files.store(1) { testScheduler.currentTime }
        val airing = SubscriptionAiring({ ids -> ids.associateWith { AiringState.AIRING } }, { null }, { testScheduler.currentTime })
        val coordinator = SubscriptionCoordinator(
            records = SubscriptionCoordinatorRecords(store), facts = bench.facts, queries = bench.fixture.center, selector = bench.selector, downloads = bench.supervisor,
            memory = CoordinatorMemory(CoordinatorBench.MemoryFile()), preferences = { if (downloading) download else playing },
            airing = { ids -> ids.associateWith { AiringState.AIRING } }, scope = backgroundScope, clock = { testScheduler.currentTime },
            profileId = { 1 }, preferenceChanges = flowOf(),
        )
        val commands = SubscriptionCommands(store, airing, { null }, bench.supervisor, profileId = { 1 })
        coordinator.start()
        until { store.alliance() == "喵萌" }
        assertTrue(commands.markSeen(setOf(1), SubscriptionOrigin.User))
        val fetches = bench.fixture.fetches

        // 看过以后在下载管理里关掉下载: 照播放那套在存着的结果里重挑
        downloading = false
        assertTrue(commands.setDownload(1, DownloadChoice.Off, SubscriptionOrigin.User))
        until { store.alliance() == "桜都" }
        assertEquals(fetches, bench.fixture.fetches, "照存着的结果重挑, 不联网")
    }
}
