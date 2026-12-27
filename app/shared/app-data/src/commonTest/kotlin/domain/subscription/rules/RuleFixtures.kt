/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.episode.EpisodeTimes
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.CopyFileState
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.media.download.supervisor.DownloadOwner
import me.him188.ani.app.domain.media.download.supervisor.DownloadProblem
import me.him188.ani.app.domain.media.download.supervisor.DownloadRequest
import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.RequestStatus
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.EpisodeState
import me.him188.ani.app.domain.subscription.LateWaits
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SelectionRequest
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.SubscriptionSettings
import me.him188.ani.app.domain.subscription.VersionNews
import me.him188.ani.app.domain.subscription.coordinator.RecordedSubject
import me.him188.ani.app.domain.subscription.episodeRecord
import me.him188.ani.app.domain.subscription.facts.QuerySource
import me.him188.ani.app.domain.subscription.found
import me.him188.ani.app.domain.subscription.media
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.httpdownloader.DownloadRejection
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * 规则测试共用的场景: 作品 1 三集正片, 第 1 集 11-20、第 2 集 11-27 15:00Z、第 3 集 12-04 播出 (都按当天结束算);
 * 版本是喵萌 (BT, 在 dmhy 上, 第 1 集播出时挑定; 断更等待时间照出厂 BT 1 天); 错峰的数 42; 「现在」11-28 12:00Z;
 * 下载在第 2 集播出前一小时打开 (第 2、3 集照 J2.5 下, 第 1 集没记要).
 */
internal object RuleFixtures {
    const val SUBJECT = 1
    val hour = 1.hours.inWholeMilliseconds
    val day = 1.days.inWholeMilliseconds

    /** 第 [episode] 集播出的时刻 (按日本那天结束算的那一刻) */
    fun airOf(episode: Int): Long = Instant.parse("2026-11-20T15:00:00Z").toEpochMilliseconds() + (episode - 1) * 7 * day
    val now: Long = Instant.parse("2026-11-28T12:00:00Z").toEpochMilliseconds()

    /** 断更等待 BT 6 小时: 第 2 集在 [now] 已过预计更新时刻 (出厂 1 天时还没到, 判过的断更不显示, J4.8) */
    val shortWait = SubscriptionSettings(lateWait = LateWaits(btHours = 6))

    val meow = PickedVersion(TorrentLineage("dmhy", null, "喵萌", "1080P", listOf("CHS")), "喵萌 1080P 简中", pickedAtMillis = airOf(1))

    /** 照版本取、编号 0 的当前请求 (默认那一路 [meow], 7.1b): 规则测试里给引擎的改动认 */
    val bareRef = RequestRef(0, meow.pickedAtMillis)
    val sakura = PickedVersion(TorrentLineage("dmhy", null, "桜都", "1080P", listOf("CHS")), "桜都 1080P 简中", pickedAtMillis = airOf(1))

    val sources = listOf(
        QuerySource("dmhy", "动漫花园", SourceCategory.BT, webView = false),
        QuerySource("mikan", "蜜柑", SourceCategory.BT, webView = false),
        QuerySource("web", "在线站", SourceCategory.WEB, webView = true),
    )

    /** 第 [episode] 集 (只知道播出日期, 配信站点比电视早 [lead]), 在 [at] 这一刻的样子 */
    fun episode(
        episode: Int,
        at: Long = now,
        tracked: Boolean = false,
        watched: Boolean = false,
        lead: Duration = Duration.ZERO,
    ): ScheduledEpisode {
        val air = EpisodeAirTime(Instant.fromEpochMilliseconds(airOf(episode) - day), exact = false)
        val times = EpisodeTimes(air, lead)
        val lookFrom = lookFromOf(times)
        val release = times.releaseMillis
        return ScheduledEpisode(
            episodeId = 1000 + episode,
            sort = "$episode",
            airMillis = airOf(episode),
            lookFromMillis = lookFrom,
            aired = at >= airOf(episode),
            inRange = at >= airOf(episode) || at >= lookFrom,
            watched = watched,
            tracked = tracked,
            releaseMillis = release,
            released = at >= release,
            streamLead = times.streamLead,
            siteLag = times.siteLag,
        )
    }

    /** 第 [episode] 集的集号 */
    fun id(episode: Int): Int = 1000 + episode

    /** 一集的记录 */
    fun record(state: EpisodeState? = null) = episodeRecord(state = state)

    fun subject(
        version: SubscribedVersion = SubscribedVersion(auto = meow, createdAtMillis = airOf(1)),
        download: DownloadSwitch = DownloadSwitch(on = true, onAtMillis = airOf(2) - hour),
        episodes: Map<Int, EpisodeRecord> = emptyMap(),
        news: VersionNews? = null,
        request: SelectionRequest? = null,
    ) = RecordedSubject(SUBJECT, subscribedAtMillis = airOf(1), version = version, download = download, episodes = episodes, request = request, news = news)

    fun input(
        subject: RecordedSubject = subject(),
        episodes: List<ScheduledEpisode> = (1..3).map { episode(it) },
        downloads: List<SupervisedDownload> = emptyList(),
        memory: SubjectMemory = SubjectMemory(subscribedAtMillis = airOf(1)),
        settings: SubscriptionSettings = SubscriptionSettings(),
        airing: AiringState = AiringState.AIRING,
        requests: List<RequestStatus> = emptyList(),
        downloadsRead: Boolean = true,
        looks: Map<Int, LookAnswer> = emptyMap(),
        searches: Map<Int, SearchAnswer> = emptyMap(),
        othersAnswered: Boolean = true,
        deviceHold: DeviceHold? = null,
        media: List<Media> = emptyList(),
        sources: List<QuerySource> = this.sources,
        disabledSources: Set<String> = emptySet(),
    ) = RuleInput(
        subject = subject,
        settings = settings,
        airing = airing,
        title = "作品",
        episodes = episodes,
        sources = sources,
        disabledSources = disabledSources,
        downloads = downloads,
        downloadsRead = downloadsRead,
        deviceHold = deviceHold,
        memory = memory,
        salt = 42,
        foregroundAtMillis = 0,
        othersAnswered = othersAnswered,
        looks = looks,
        searches = searches,
        media = media.associateBy { it.mediaId },
        // 没写编号的 (0) 当作当前请求交的: 照这一集当前请求的编号 (7.1b, 交给下载那边时带着它)
        requests = requests.map { status ->
            val current = subject.episode(status.episodeId).request
            if (status.request.requestId != 0L || current == null) status else status.copy(request = status.request.copy(requestId = current.id))
        }.associateBy { it.episodeId },
    )

    /** 第 [episode] 集在 [version] 那一路上查到的: 查到了 [found] (没有为 null), 那次查询在 [at] */
    fun look(episode: Int, found: Media?, at: Long = now, version: PickedVersion = meow): Pair<Int, LookAnswer> =
        id(episode) to LookAnswer(version.key, at, found?.let { LookOutcome.Found(it, at) } ?: LookOutcome.NotFound(at))

    /** 这一路平时问的那个站没答上来以后问的别的 BT 站 (mikan) 在 [at] 那一次也没答上来 */
    fun RuleInput.otherSitesDown(episode: Int, at: Long) = copy(
        looksElsewhere = mapOf(id(episode) to mapOf("mikan" to LookAnswer(checkNotNull(subject.version.inUse).key, at, LookOutcome.Unanswered("down too")))),
    )

    /** 第 [episode] 集在 [version] 那一路上没答上来 */
    fun unanswered(
        episode: Int,
        at: Long = now,
        version: PickedVersion = meow,
        blocked: Boolean = false,
        coolingUntil: Long? = null,
        hold: DeviceHold? = null,
    ): Pair<Int, LookAnswer> =
        id(episode) to LookAnswer(version.key, at, LookOutcome.Unanswered("down", coolingUntil = coolingUntil, blocked = blocked, hold = hold))

    /** 选源服务分出的一个版本: [picked] 那一路, 这一集的资源 [media] (第一条最好), 都满足偏好; 各集的发布时刻照这几条 (同选源服务) */
    fun version(picked: PickedVersion, vararg media: Media, occurrences: Int = 1) = Version(
        lineage = picked.lineage,
        key = picked.key,
        name = picked.label,
        category = SourceCategory.BT,
        mediaSourceId = picked.lineage.mediaSourceId,
        tier = null,
        media = media.toList(),
        best = media.first(),
        standing = VersionStanding.PREFERRED,
        excludedBy = null,
        kindListed = true,
        episodeSizeBytes = null,
        batch = false,
        latestEpisode = EpisodeSort(2),
        occurrences = occurrences,
        releasedAt = media.filter { it.publishedTime > 0 }
            .mapNotNull { m -> m.episodeRange?.knownSorts?.singleOrNull()?.let { it to m.publishedTime } }.toMap(),
    )

    fun media(
        id: String,
        alliance: String = "喵萌",
        episode: Int = 2,
        published: Long = 0,
        sourceId: String = "dmhy",
        hash: String = id,
        kind: MediaSourceKind = MediaSourceKind.BitTorrent,
    ): Media =
        createTestDefaultMedia(
            mediaId = id,
            mediaSourceId = sourceId,
            originalUrl = "https://example.com/$id",
            download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$hash"),
            originalTitle = "[$alliance] 作品 - 0$episode [1080P]",
            publishedTime = published,
            properties = createTestMediaProperties(alliance = alliance, resolution = "1080P", subtitleLanguageIds = listOf("CHS")),
            episodeRange = EpisodeRange.single(EpisodeSort(episode)),
            location = MediaSourceLocation.Online,
            kind = kind,
        )

    fun copy(
        cacheId: String,
        episode: Int = 2,
        mediaId: String = "m$episode",
        owner: DownloadOwner = DownloadOwner.Subscription(SUBJECT, airOf(1)),
        presence: Presence = Presence.PRESENT,
        finished: Boolean = false,
        problem: DownloadProblem? = null,
        createdAt: Long? = now - day,
        slotKey: String = "torrent:$mediaId",
        generation: Long? = null,
        uncertain: Boolean = false,
        lineageKey: String? = null,
        pausedByUser: Boolean = false,
        restoring: Boolean = false,
        picked: Boolean = false,
        borrowedSlot: String? = null,
        torrentHash: String? = null,
        file: CopyFileState? = null,
    ) = SupervisedDownload(
        cacheId = cacheId,
        owner = owner,
        subjectId = SUBJECT,
        episodeId = 1000 + episode,
        mediaId = mediaId,
        slotKey = slotKey,
        presence = presence,
        progress = 0.5f,
        totalBytes = 100,
        finished = finished,
        awaitingTorrentInfo = false,
        pausedForSpace = false,
        problem = problem,
        createdAtMillis = createdAt,
        generation = generation,
        uncertain = uncertain,
        lineageKey = lineageKey,
        pausedByUser = pausedByUser,
        restoring = restoring,
        picked = picked,
        borrowedSlot = borrowedSlot,
        torrentHash = torrentHash,
        file = file,
    )

    /**
     * 这一次订阅交给下载那边的第 [episode] 集的请求: 照 [media] 下, 第 [generation] 回; 这一回建的那一份 [cacheId], 连着建不成 [attempts] 次,
     * 那一份没了没有 [copyGone].
     */
    fun request(
        media: Media,
        episode: Int = 2,
        generation: Long = now - day,
        cacheId: String? = null,
        attempts: Int = 0,
        copyGone: Boolean = false,
        picked: Boolean = false,
        rejection: DownloadRejection? = null,
    ) = RequestStatus(
        request = DownloadRequest(DownloadOwner.Subscription(SUBJECT, airOf(1)), SUBJECT, 1000 + episode, media, picked = picked),
        generation = generation,
        cacheId = cacheId,
        attempts = attempts,
        lastFailure = if (attempts > 0) "bad link" else null,
        hold = null,
        copyGone = copyGone,
        rejection = rejection,
    )
}
