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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.fetch.batchedSizedSource
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.schedule.SearchState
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
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * J3a 启用着、却没登录的网盘: 选版本、在所有来源里另找都不问它、不等它 (其余外站都答了没有就算没有); 登录上了当场补查一次, 只多问它.
 * 规则只看 [QuerySource.signedOut], 这里拿站点 mikan 当那个网盘
 */
class DriveSignedOutTest {
    private val createdAt = 19.days.inWholeMilliseconds
    private val auto = PickedVersion(TorrentLineage("dmhy", null, "喵萌", "1080P", listOf("CHS")), "喵萌 1080P 简中", pickedAtMillis = createdAt)

    private var signedOut = true
    private var driveFetches = 0
    private val signIns = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private fun media(id: String, alliance: String, source: String): Media = createTestDefaultMedia(
        mediaId = id,
        mediaSourceId = source,
        originalUrl = "https://example.com/$id",
        download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:" + id.hashCode().toUInt().toString(16).padStart(40, '0')),
        originalTitle = "[$alliance] 孤独摇滚 - 02 [1080P]",
        publishedTime = 0,
        properties = createTestMediaProperties(alliance = alliance, resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
        episodeRange = EpisodeRange.single(EpisodeSort(2)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.BitTorrent,
    )

    /** 动漫花园什么都没有, 网盘上有第 2 集 */
    private fun TestScope.benchOf(version: SubscribedVersion, onAt: Duration): CoordinatorBench {
        val subject = RecordedSubject(1, subscribedAtMillis = createdAt, version = version, download = DownloadSwitch(on = true, onAtMillis = createdAt + onAt.inWholeMilliseconds))
        val bench = coordinatorBench(
            subject,
            sourcesOf = {
                listOf(
                    QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false),
                    QuerySource("mikan", "网盘", SourceCategory.BT, webView = false, signedOut = signedOut),
                )
            },
            driveSignIns = signIns,
        )
        val drive = TestHttpMediaSource(
            mediaSourceId = "mikan",
            fetch = {
                driveFetches++
                val matches = listOf(MediaMatch(media("k2", "桜都", "mikan"), MatchKind.EXACT))
                batchedSizedSource(flowOf(matches), flowOf(true), flowOf(matches.size))
            },
        )
        bench.fixture.others = listOf(createTestMediaSourceInstance(drive, instanceId = "mikan"))
        bench.fixture.results = emptyList()
        return bench
    }

    private fun TestScope.signIn() {
        // 登录晚于上一次查完的那一刻
        advanceTimeBy(1.seconds)
        signedOut = false
        signIns.tryEmit(Unit)
    }

    private suspend fun TestScope.until(limit: Duration, condition: suspend () -> Boolean) {
        var waited = Duration.ZERO
        while (!condition()) {
            check(waited < limit) { "the condition did not hold in $limit" }
            advanceTimeBy(1.seconds)
            runCurrent()
            waited += 1.seconds
        }
    }

    @Test
    fun `A288 J3a a show is recorded as without a version while a drive is signed out and is checked again after signing in`() = runTest {
        val bench = benchOf(SubscribedVersion(createdAtMillis = createdAt), onAt = 9.days)
        bench.coordinator.start()
        until(limit = 5.minutes) { bench.records.subject.version.miss != null }
        assertEquals(0, driveFetches)
        // 登录了: 不等下一个补查的时刻, 动漫花园照存着的答
        val fetches = bench.fixture.fetches
        signIn()
        until(limit = 5.minutes) { bench.records.subject.version.auto != null }
        assertEquals("桜都", (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance)
        assertEquals(1, driveFetches)
        assertEquals(fetches, bench.fixture.fetches)
    }

    @Test
    fun `A288 J3a J5_1 a late episode is on no other version while a drive is signed out and is looked for again after signing in`() = runTest {
        val bench = benchOf(SubscribedVersion(auto = auto, createdAtMillis = createdAt), onAt = 3.days)
        bench.coordinator.start()
        fun problem() = bench.coordinator.status.value.subjects[1]?.episodes?.singleOrNull { it.episodeId == 1002 }?.problem
        until(limit = 2.days) { problem()?.search == SearchState.NONE }
        assertEquals(0, driveFetches)
        signIn()
        until(limit = 5.minutes) { bench.supervisor.downloads.filterNotNull().first().any { it.mediaId == "k2" } }
        assertEquals(auto, bench.records.subject.version.auto, "版本不换")
    }

    @Test
    fun `J3a a drive signed in while a version is being picked is asked before anything is recorded as missing`() = runTest {
        val bench = benchOf(SubscribedVersion(createdAtMillis = createdAt), onAt = 9.days)
        val gate = CompletableDeferred<Unit>()
        bench.fixture.gate = gate
        bench.coordinator.start()
        until(limit = 5.minutes) { bench.fixture.fetches > 0 }
        signIn()
        runCurrent()
        gate.complete(Unit)
        until(limit = 1.hours) { bench.records.subject.version.auto != null || bench.records.subject.version.miss != null }
        assertNull(bench.records.subject.version.miss)
    }
}
