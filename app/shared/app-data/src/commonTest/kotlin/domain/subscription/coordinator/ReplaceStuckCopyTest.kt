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
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubjectSelection
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.SubscriptionAiring
import me.him188.ani.app.domain.subscription.SubscriptionCommands
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.SubscriptionStoreState
import me.him188.ani.app.domain.subscription.TestRecordFiles
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * 验收 A188 (O10 / D1, 外部审查 #50): 订阅这一集手上那一份卡着 (停滞) 时你换成另一条 BT 资源: 当场交给下载那边的请求带上卡着的那一份 ——
 * 先接替再撤回: 新的建不成它留着, 新的建起来以后才删它. 真的命令、记录与下载监督, 存储在内存里
 */
class ReplaceStuckCopyTest {
    private val lineage = TorrentLineage("dmhy", null, "喵萌", "1080P", listOf("CHS"))
    private val createdAt = 19.days.inWholeMilliseconds
    private val version = SubscribedVersion(auto = PickedVersion(lineage, "喵萌 1080P 简中", pickedAtMillis = createdAt), createdAtMillis = createdAt)

    private fun media(id: String): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = "dmhy",
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + id.hashCode().toUInt().toString(16).padStart(40, '0')),
        originalTitle = "[喵萌] 孤独摇滚 - 02 [1080P]",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = "喵萌", resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.single(EpisodeSort(2)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    /** 一分钟一分钟推着虚拟时间等 [condition] 成立, 至多 [limit] */
    private suspend fun TestScope.until(limit: Duration, condition: suspend () -> Boolean) {
        var waited = Duration.ZERO
        while (!condition()) {
            check(waited < limit) { "the condition did not hold in $limit" }
            advanceTimeBy(1.minutes)
            runCurrent()
            waited += 1.minutes
        }
    }

    private suspend fun copies(bench: CoordinatorBench) =
        bench.supervisor.downloads.filterNotNull().first().filter { it.episodeId == 1002 && it.presence != Presence.GONE }

    @Test
    fun `A188 D1 picking another resource for a stalled episode deletes the stalled copy only once the new one is created`() = runTest {
        var broken = true
        val subject = RecordedSubject(
            1, subscribedAtMillis = createdAt, version = version, download = DownloadSwitch(on = true, onAtMillis = createdAt),
            episodes = mapOf(1002 to EpisodeRecord(state = EpisodeState.WANT)),
        )
        val bench = coordinatorBench(
            subject,
            supervisorTick = 1.minutes,
            createFailure = { media -> IllegalStateException("bad link").takeIf { broken && media.mediaId == "n2" } },
        )
        val owner = DownloadOwner.Subscription(1, createdAt)
        bench.supervisor.submit(DownloadRequest(owner, 1, 1002, media("m2")))
        until(5.minutes) { copies(bench).isNotEmpty() }
        until(3.hours) { copies(bench).single().problem is DownloadProblem.Stalled }
        val stalled = copies(bench).single().cacheId

        val files = TestRecordFiles()
        files.deviceFile.saved = SubscriptionStoreState(
            subjects = mapOf(1 to Subscription(createdAt, download = subject.download, episodes = subject.episodes)),
            selections = mapOf(1 to SubjectSelection(subject.version)),
        )
        val store = files.store(1) { testScheduler.currentTime }
        val airing = SubscriptionAiring({ ids -> ids.associateWith { AiringState.AIRING } }, { null }, { testScheduler.currentTime })
        val commands = SubscriptionCommands(store, airing, { null }, bench.supervisor, profileId = { 1 })

        assertTrue(commands.replaceEpisode(1, 1002, media("n2"), SubscriptionOrigin.User))
        runCurrent()
        val handed = assertNotNull(bench.supervisor.requests.value.orEmpty().singleOrNull { it.request.owner == owner && it.request.episodeId == 1002 })
        assertEquals("n2", handed.request.media.mediaId)
        assertEquals(setOf(stalled), handed.request.handsOver, "新请求带上卡着的那一份")

        // n2 建不成: 卡着的那一份留着
        until(2.days) { bench.supervisor.requests.value.orEmpty().any { it.request.media.mediaId == "n2" && it.attempts > 0 } }
        assertEquals(listOf("m2"), copies(bench).map { it.mediaId })
        // n2 建起来了才删 m2
        broken = false
        until(1.days) {
            val ids = copies(bench).map { it.mediaId }
            check("m2" in ids || "n2" in ids) { "m2 was deleted before n2 was created" }
            ids == listOf("n2")
        }
    }
}
