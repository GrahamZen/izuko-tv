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
import kotlinx.coroutines.launch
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
import me.him188.ani.app.domain.media.selection.SelectionPreferences
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.SubscriptionOrigin
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.schedule.VersionListing
import me.him188.ani.app.domain.subscription.schedule.VersionPreviewState
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * 回归: 自动选版对照 (审查第九轮). 开关下载 (J1.2, 用的那套偏好跟着换) 时自动的版本照新那套重挑:
 * 起点分已经有版本 / 上次没挑到两种, 开关那一刻存着的结果分没有 / 有但不满足新那套 / 有满足的三种, 打开、关掉两个方向都测;
 * 每种记逐部查看的预览挑的、最后定下的版本、第一份实际建的下载是哪一路的. 新那套只要桜都 (不要喵萌); 外站此刻两组都有第 2 集.
 */
class AutoVersionSwitchMatrixTest {
    private enum class Start { HAS_VERSION, NO_MATCH }

    private enum class Stored { NONE, NOT_MATCHING, MATCHING }

    private data class Outcome(val preview: String?, val version: String?, val firstDownload: String?)

    private val meow = TorrentLineage("dmhy", null, "喵萌", "1080P", listOf("CHS"))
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

    private val m2 = media("m2", "喵萌")
    private val s2 = media("s2", "桜都")

    private fun excluding(vararg titles: String) = CoordinatorBench.btOnly.copy(default = CoordinatorBench.btOnly.default.copy(excludedTitlePatterns = titles.toList()))

    /** 新那套: 只要桜都 */
    private val wanted = excluding("喵萌")

    private suspend fun TestScope.until(limit: Duration = 2.hours, condition: suspend () -> Boolean): Boolean {
        var waited = Duration.ZERO
        while (!condition()) {
            if (waited >= limit) return false
            advanceTimeBy(1.seconds)
            runCurrent()
            waited += 1.seconds
        }
        return true
    }

    private suspend fun TestScope.run(on: Boolean, start: Start, stored: Stored): Outcome {
        // 原来那套: 已经有版本的挑的是喵萌; 上次没挑到的那套两组都不要
        val old = if (start == Start.HAS_VERSION) CoordinatorBench.btOnly else excluding("喵萌", "桜都")
        val version = when (start) {
            Start.HAS_VERSION -> SubscribedVersion(auto = PickedVersion(meow, "喵萌 1080P 简中", pickedAtMillis = createdAt), createdAtMillis = createdAt)
            Start.NO_MATCH -> SubscribedVersion(miss = VersionMiss(createdAt), createdAtMillis = createdAt)
        }
        // 打开下载: 下载那套是新的; 关掉: 播放那套是新的
        var switched = false
        val preferences: () -> SelectionPreferences = { if (switched) wanted else old }
        val bench = coordinatorBench(
            RecordedSubject(
                1, subscribedAtMillis = createdAt, version = version,
                download = if (on) DownloadSwitch() else DownloadSwitch(on = true, onAtMillis = createdAt),
                episodes = if (on) emptyMap() else mapOf(1002 to episodeRecord(state = EpisodeState.WANT)),
            ),
            preferences = preferences,
        )
        // 开关那一刻查询中心里存着的第 2 集的结果
        val storedResults = when (stored) {
            Stored.NONE -> null
            Stored.NOT_MATCHING -> listOf(m2)
            Stored.MATCHING -> listOf(m2, s2)
        }
        if (storedResults != null) {
            bench.fixture.results = storedResults
            val query = Query("dmhy", QueryWhat.Search(QueryCenterFixture.request(1, 2)), testScheduler.currentTime, Urgency.Interactive)
            bench.fixture.center.submit(query)
            check(until { bench.fixture.center.states().any { (key, state) -> key.sourceId == "dmhy" && state is QueryState.Done } })
        }
        bench.fixture.results = listOf(m2, s2)

        // 在逐部查看里开关下载并保存 (命令照 O3 / O4 改集、记下 R9): 打开时第 2 集勾着记「要」; 关掉时还没交付的「要」清掉
        val at = testScheduler.currentTime
        switched = true
        bench.records.userEdit {
            it.copy(
                download = if (on) DownloadSwitch(on = true, onAtMillis = at) else DownloadSwitch(),
                episodes = if (on) mapOf(1002 to episodeRecord(state = EpisodeState.WANT)) else emptyMap(),
                request = SelectionRequest(SubscriptionOrigin.User, at),
            )
        }
        bench.coordinator.start()
        until(limit = 1.hours) { bench.records.subject.request == null }
        var firstDownload: String? = null
        until(limit = 1.hours) {
            firstDownload = bench.supervisor.downloads.filterNotNull().first().firstOrNull { it.episodeId == 1002 }?.mediaId
            firstDownload != null
        }
        val chosen = (bench.records.subject.version.auto?.lineage as? TorrentLineage)?.alliance

        // 逐部查看用的那份预览 (同一个查询中心、同一份结果, 照新那套)
        val listing = VersionListing(
            queries = bench.fixture.center,
            selection = bench.selector,
            facts = bench.facts,
            preferences = { wanted },
            versionInfo = { emptyMap<String, Long>() to null },
            airing = { AiringState.AIRING },
            scope = backgroundScope,
        )
        var preview: VersionPreviewState = VersionPreviewState.Pending
        val previewJob = backgroundScope.launch { listing.preview(1, wanted).collect { preview = it } }
        until(limit = 1.hours) { preview !is VersionPreviewState.Pending }
        previewJob.cancel()
        val previewed = ((preview as? VersionPreviewState.Ready)?.preview?.picked?.lineage as? TorrentLineage)?.alliance
        return Outcome(previewed, chosen, firstDownload)
    }

    /** 新那套满足的是桜都: 有满足的 (存着的或这一次查回来的) 就挑桜都; 存着的只有不满足的照「暂无符合偏好的版本」, 不沿用喵萌 */
    private fun expected(on: Boolean, stored: Stored): Outcome {
        val version = if (stored == Stored.NOT_MATCHING) null else "桜都"
        // 只有开着下载才建; 定下的那一路才下, 不拿原来那一路先下
        val download = if (on && version != null) "s2" else null
        return Outcome(preview = version, version = version, firstDownload = download)
    }

    private fun check(on: Boolean, start: Start, stored: Stored) = runTest {
        assertEquals(expected(on, stored), run(on, start, stored), "on=$on start=$start stored=$stored")
    }

    @Test
    fun `turning on with a version and nothing stored`() = check(on = true, Start.HAS_VERSION, Stored.NONE)

    @Test
    fun `turning on with a version and stored results not meeting the new set`() = check(on = true, Start.HAS_VERSION, Stored.NOT_MATCHING)

    @Test
    fun `turning on with a version and stored results meeting the new set`() = check(on = true, Start.HAS_VERSION, Stored.MATCHING)

    @Test
    fun `turning on without a match and nothing stored`() = check(on = true, Start.NO_MATCH, Stored.NONE)

    @Test
    fun `turning on without a match and stored results not meeting the new set`() = check(on = true, Start.NO_MATCH, Stored.NOT_MATCHING)

    @Test
    fun `turning on without a match and stored results meeting the new set`() = check(on = true, Start.NO_MATCH, Stored.MATCHING)

    @Test
    fun `turning off with a version and nothing stored`() = check(on = false, Start.HAS_VERSION, Stored.NONE)

    @Test
    fun `turning off with a version and stored results not meeting the new set`() = check(on = false, Start.HAS_VERSION, Stored.NOT_MATCHING)

    @Test
    fun `turning off with a version and stored results meeting the new set`() = check(on = false, Start.HAS_VERSION, Stored.MATCHING)

    @Test
    fun `turning off without a match and nothing stored`() = check(on = false, Start.NO_MATCH, Stored.NONE)

    @Test
    fun `turning off without a match and stored results not meeting the new set`() = check(on = false, Start.NO_MATCH, Stored.NOT_MATCHING)

    @Test
    fun `turning off without a match and stored results meeting the new set`() = check(on = false, Start.NO_MATCH, Stored.MATCHING)
}
