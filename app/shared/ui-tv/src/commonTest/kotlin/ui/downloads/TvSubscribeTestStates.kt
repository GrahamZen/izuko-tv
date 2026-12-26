/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.domain.media.continuation.PlaybackLineage
import me.him188.ani.app.domain.media.continuation.TorrentLineage
import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.media.selector.SourceCategory
import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeRecord
import me.him188.ani.app.domain.subscription.TroubleKind
import me.him188.ani.app.domain.media.selection.VersionMismatch
import me.him188.ani.app.domain.subscription.MissReason
import me.him188.ani.app.domain.subscription.NewEpisodeMark
import me.him188.ani.app.domain.subscription.PickedVersion
import me.him188.ani.app.domain.subscription.SubjectSelection
import me.him188.ani.app.domain.subscription.SubscribedSubject
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.Subscription
import me.him188.ani.app.domain.subscription.VersionMiss
import me.him188.ani.app.domain.subscription.VersionMode
import me.him188.ani.app.domain.media.download.supervisor.DeviceHold
import me.him188.ani.app.domain.subscription.schedule.CopyOwner
import me.him188.ani.app.domain.subscription.schedule.EpisodeCopy
import me.him188.ani.app.domain.subscription.schedule.LateSource
import me.him188.ani.app.domain.subscription.schedule.EpisodeProblem
import me.him188.ani.app.domain.subscription.schedule.OtherVersion
import me.him188.ani.app.domain.subscription.schedule.SearchState
import me.him188.ani.app.domain.subscription.schedule.EpisodeDownload
import me.him188.ani.app.domain.subscription.schedule.EpisodeStage
import me.him188.ani.app.domain.subscription.schedule.EpisodeStatus
import me.him188.ani.app.domain.subscription.schedule.FailWhy
import me.him188.ani.app.domain.subscription.schedule.LookHold
import me.him188.ani.app.domain.subscription.schedule.SubjectStatus
import me.him188.ani.app.domain.subscription.schedule.SubscriptionStatus
import me.him188.ani.app.domain.subscription.view.VersionFit
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.httpdownloader.DownloadRejection

/*
 * 订阅界面测试里摆数据用的简便写法: 调度的每集状态、一部的状态、订阅记录, 没给的照最常见的 (要下的、等待更新、开着下载).
 */

/** 领域层给的一集 */
internal fun testEpisode(
    id: Int,
    sort: String = id.toString(),
    stage: EpisodeStage = EpisodeStage.WAITING,
    dueMillis: Long? = null,
    download: EpisodeDownload? = null,
    wanted: Boolean = true,
    lookHold: LookHold? = null,
    problem: EpisodeProblem? = null,
    hold: DeviceHold? = null,
    unplugged: Boolean = false,
    userPicked: Boolean = false,
    tracked: Boolean = false,
    availableAtMillis: Long? = null,
    watchableAtMillis: Long? = testWatchableAt(stage, availableAtMillis),
    deadMediaIds: Set<String> = emptySet(),
    deadHashes: Set<String> = emptySet(),
    expectedAtMillis: Long? = null,
    copies: List<EpisodeCopy> = emptyList(),
    lateAtMillis: Long? = null,
): EpisodeStatus = EpisodeStatus(
    episodeId = id,
    sort = sort,
    stage = stage,
    problem = problem,
    hold = hold,
    download = download,
    unplugged = unplugged,
    wanted = wanted,
    userPicked = userPicked,
    dueMillis = dueMillis,
    expectedAtMillis = expectedAtMillis,
    lateAtMillis = lateAtMillis,
    lookHold = lookHold,
    tracked = tracked,
    availableAtMillis = availableAtMillis,
    watchableAtMillis = watchableAtMillis,
    deadMediaIds = deadMediaIds,
    deadHashes = deadHashes,
    copies = copies,
)

/** 一集的问题 (阶段出了问题时): 断更 [TroubleKind.LATE] / 下不成 [TroubleKind.FAILED] 与它的几样 */
internal fun testProblem(
    kind: TroubleKind = TroubleKind.FAILED,
    failWhy: FailWhy? = if (kind == TroubleKind.FAILED) FailWhy.FAILED else null,
    sinceMillis: Long = 0,
    stalledAfterHours: Int? = null,
    userPicked: Boolean = false,
    keptCopy: Boolean = false,
    leftDownloading: Boolean = false,
    lateSource: LateSource? = null,
    search: SearchState = SearchState.NOT_SEARCHED,
    elsewhere: OtherVersion? = null,
): EpisodeProblem = EpisodeProblem(
    kind = kind, sinceMillis = sinceMillis, failWhy = failWhy, stalledAfterHours = stalledAfterHours, userPicked = userPicked, keptCopy = keptCopy,
    leftDownloading = leftDownloading, lateSource = lateSource, search = search, elsewhere = elsewhere,
)

/** 出了问题的一集 (阶段 [EpisodeStage.PROBLEM], 问题 [problem]) */
internal fun testProblemEpisode(id: Int, problem: EpisodeProblem = testProblem(), sort: String = id.toString(), wanted: Boolean = true): EpisodeStatus =
    testEpisode(id, sort, stage = EpisodeStage.PROBLEM, problem = problem, wanted = wanted, userPicked = problem.userPicked)

/** 本机这一集的一份 (谁建的 [owner]) */
internal fun testCopy(cacheId: String, owner: CopyOwner = CopyOwner.THIS_SUBSCRIPTION, finished: Boolean = true, totalBytes: Long = 0, mediaId: String = cacheId): EpisodeCopy =
    EpisodeCopy(cacheId, owner, mediaId, finished, if (finished) 1f else 0f, totalBytes, readable = true)

/**
 * 摆数据时这一集能看的时刻 (同领域层的算法, 见 [EpisodeStatus.watchableAtMillis]): 下好了的从用的那一路上找到它的时刻算 (不知道为 0);
 * 不下而用的那一路上有了的从找到的时刻算; 别的不能看.
 */
internal fun testWatchableAt(stage: EpisodeStage, availableAtMillis: Long?): Long? = when (stage) {
    EpisodeStage.DOWNLOADED -> availableAtMillis ?: 0L
    EpisodeStage.AVAILABLE -> availableAtMillis ?: 0L
    else -> null
}

/** 订阅下的那一份 */
internal fun testDownload(
    mediaId: String = "m",
    progress: Float = 0f,
    totalBytes: Long = 0,
    finished: Boolean = false,
    bt: Boolean = false,
    awaitingInfo: Boolean = false,
    pausedForSpace: Boolean = false,
    lineageKey: String? = null,
    pausedByUser: Boolean = false,
): EpisodeDownload = EpisodeDownload(
    mediaId, progress, totalBytes, finished, bt, awaitingInfo, pausedForSpace, pausedByUser = pausedByUser, lineageKey = lineageKey,
)

/** 领域层给的一部 (照常跑着: 这个进程里对过看过进度, [progressSynced]; 自动下载要下几集 [toDownload]) */
internal fun testSubject(subjectId: Int, vararg episodes: EpisodeStatus, progressSynced: Boolean = true, toDownload: Int = 0): SubjectStatus =
    SubjectStatus(subjectId, episodes.toList(), toDownload = toDownload, nextLookMillis = null, progressSynced = progressSynced)

/** 领域层给的一部, 各集照 [episodes] (分集 id → 状态; 状态里的分集 id 换成键; 对过看过进度照 [progressSynced]) */
internal fun testSubjectOf(
    episodes: Map<Int, EpisodeStatus> = emptyMap(),
    subjectId: Int = 1,
    progressSynced: Boolean = true,
): SubjectStatus =
    SubjectStatus(subjectId, episodes.map { (id, episode) -> episode.copy(episodeId = id) }, nextLookMillis = null, progressSynced = progressSynced)

/**
 * [subjectId] 这一部在订阅界面里的全貌 ([TvSubscribeSnapshot.of] 拼的, 同正式的): 订阅 [subscription], 调度给的 [state], 本地条目 [info].
 */
internal fun testSubscribed(
    subscription: SubscribedSubject,
    state: SubjectStatus? = null,
    info: SubjectCollectionInfo? = null,
    subjectId: Int = 1,
    mark: NewEpisodeMark? = null,
): TvSubscribed = TvSubscribeSnapshot(
    mapOf(subjectId to subscription),
    SubscriptionStatus(subjects = state?.let { mapOf(subjectId to it.copy(subjectId = subjectId)) }.orEmpty()),
    subjects = mapOf(subjectId to TvSubscribeSubject("t$subjectId", null, info)),
    newEpisodeMarks = mark?.let { mapOf(subjectId to it) }.orEmpty(),
).of(subjectId)!!

/** 调度给的整个状态 */
internal fun testStatus(vararg subjects: SubjectStatus): SubscriptionStatus = SubscriptionStatus(subjects = subjects.associateBy { it.subjectId })

/** 一路在线的版本 (在线源 [sourceId] 上的一部 [subject]): 键照线索 */
internal fun testLineage(sourceId: String = "web", subject: String = "s1"): PlaybackLineage =
    WebSourceLineage(mediaSourceId = sourceId, subjectName = subject, channel = "1")

/** 一路 BT 的版本 (字幕组 [alliance] 的单集) */
internal fun testBtLineage(alliance: String = "ANi", sourceId: String = "bt"): PlaybackLineage =
    TorrentLineage(mediaSourceId = sourceId, packMediaId = null, alliance = alliance, resolution = "1080P", subtitleLanguageIds = emptyList())

/** 选中的一路 */
internal fun testPicked(label: String = "Group A", sourceId: String = "web", subject: String = label, lagMillis: Long = 0): PickedVersion =
    PickedVersion(testLineage(sourceId, subject), label, lagMillis)

/** 一条资源 (BT 站 [sourceId] 上的, 原名 [title], 磁力链接的种子 [hash], 字幕组 [alliance]) */
internal fun testMedia(mediaId: String, title: String = mediaId, sourceId: String = "dmhy", hash: String = mediaId, alliance: String? = null): Media = createTestDefaultMedia(
    mediaId = mediaId, mediaSourceId = sourceId, originalUrl = "https://example.com/$mediaId",
    download = ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$hash"), originalTitle = title, publishedTime = 0,
    properties = alliance?.let { createTestMediaProperties(alliance = it) } ?: createTestMediaProperties(), episodeRange = null, location = MediaSourceLocation.Online, kind = MediaSourceKind.BitTorrent,
)

/** 版本列表里的一个版本 (键照线索 [lineage]); 没给的是满足偏好、单集发布、不知道大小与早晚的. 对偏好的结论: 给了 [excludedBy] 是已排除, [otherKind] 是偏好以外的类别, 否则照 [matches] */
internal fun testVersion(
    label: String,
    kind: SourceCategory = SourceCategory.BT,
    lineage: PlaybackLineage = if (kind == SourceCategory.BT) testBtLineage(label) else testLineage(kind.name.lowercase(), label),
    sourceId: String = lineage.mediaSourceId,
    sourceName: String = sourceId,
    latestSort: String = "",
    delayHours: Double? = null,
    matches: Boolean = true,
    otherKind: Boolean = false,
    excludedBy: MediaExclusionReason? = null,
    episodeSizeBytes: Long? = null,
    batch: Boolean = false,
    count: Int = 1,
    faster: Boolean = false,
    item: Media? = null,
): TvSubscribeVersion = TvSubscribeVersion(
    key = PickedVersion(lineage, label).key, lineage = lineage, label = label, kind = kind, sourceId = sourceId, sourceName = sourceName,
    latestSort = latestSort, delayHours = delayHours,
    fit = when {
        excludedBy != null -> VersionFit.EXCLUDED
        otherKind -> VersionFit.OTHER_KIND
        matches -> VersionFit.PREFERRED
        else -> VersionFit.NOT_PREFERRED
    },
    excludedBy = excludedBy, episodeSizeBytes = episodeSizeBytes,
    batch = batch, count = count, faster = faster, item = item,
)

/**
 * 一部订阅 (读法给界面的那一份, [SubscribedSubject]): 版本 [mode] (自动用 [auto], 指定用 [pinned]; 查完了也定不下的给 [miss]; 整机记的那一份),
 * 下载开关 [downloading], 订上时定的类 [finished], 每集记录 [episodes].
 */
internal fun testSubscription(
    mode: VersionMode = VersionMode.AUTO,
    auto: PickedVersion? = null,
    pinned: PickedVersion? = null,
    miss: VersionMiss? = null,
    downloading: Boolean = true,
    subscribedAtMillis: Long = 0,
    subjectId: Int = 1,
    finished: Boolean = false,
    episodes: Map<Int, EpisodeRecord> = emptyMap(),
): SubscribedSubject = SubscribedSubject(
    subjectId = subjectId,
    subscription = Subscription(subscribedAtMillis = subscribedAtMillis, finished = finished, download = DownloadSwitch(on = downloading), episodes = episodes),
    selection = SubjectSelection(SubscribedVersion(mode = mode, auto = auto, pinned = pinned, miss = miss)),
)

/** 订阅详情的字: 每一句写成认得出的英文短句 (阶段写阶段名的小写), 测试照它对行上的字 */
internal val testHeroTexts = TvSubscribeHeroTexts(
    versionLabel = "version", noVersionAuto = "auto", picking = TvSubscribePickingTexts(checking = "checking", queued = "queued %1\$d/%2\$d"),
    modes = mapOf(VersionMode.AUTO to "auto pick", VersionMode.PINNED to "pinned"),
    versionMiss = "no match",
    miss = TvSubscribeMissTexts(
        others = TvCountText("%1\$d not fit"), none = "nothing", reason = "%1\$s (%2\$s)",
        mismatch = mapOf(VersionMismatch.RESOLUTION to "resolution"), resolutionFound = "res %1\$s",
    ),
    versionUnlisted = "can't look", unlisted = mapOf(MissReason.UNDATED to "no dates"),
    update = TvSubscribeUpdateTexts(
        label = "update", episode = "ep %1\$s %2\$s",
        usualDays = TvCountText("usually %1\$d day", "usually %1\$d days"), usualHours = TvCountText("usually %1\$d h"),
        searches = mapOf(SearchState.LOOKING to "looking", SearchState.FOUND to "switched", SearchState.NONE to "none", SearchState.OUTSIDE_PREFERENCE to "outside"),
        downloadsAfter = "downloads after",
    ),
    lateEpisode = TvCountText("ep %1\$s %2\$d day late", "ep %1\$s %2\$d days late"), lateEpisodeHours = TvCountText("ep %1\$s %2\$d hour late", "ep %1\$s %2\$d hours late"), lateEpisodePlain = "ep %1\$s late", preferenceLabel = "pref",
    anyHeight = "any", heightAtLeast = "%1\$s+", include = "want %1\$s", exclude = "not %1\$s", keywordsMore = "%1\$s and %2\$d",
    customHeight = "custom", anyKind = "any kind",
    weeklyAt = TvCountText("every %1\$s %2\$s · %3\$d"), weeklyOn = TvCountText("every %1\$s · %2\$d"), nextOn = TvCountText("next %1\$s · %2\$d"), nextUnknown = TvCountText("next unknown · %1\$d"),
    premiere = TvCountText("%1\$s premiere · %2\$d"), completed = TvCountText("done · %1\$d"), noEpisodes = "no episodes",
    date = "%1\$d/%2\$d %3\$s", weekdays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
    play = "play %1\$s", playSpecial = "play special %1\$s", notAiredYet = "not aired", playLocal = "local", awaitingNewCopy = "waiting for the current version", doneStorageMissing = "done · no storage", playOnline = "online", episodesHeader = "episodes",
    downloaded = "downloaded %1\$d", downloadedSize = "downloaded %1\$d · %2\$s", downloading = "downloading %1\$d",
    episode = "ep %1\$s",
    stages = EpisodeStage.entries.associateWith { it.name.lowercase() },
    downloadingPercent = "downloading %1\$s", pausedAt = "paused %1\$s", awaitingInfo = "fetching torrent info",
    searchInDays = TvCountText("search in %1\$d day", "search in %1\$d days"), searchInHours = TvCountText("search in %1\$d h"),
    alertInDays = TvCountText("alert in %1\$d day", "alert in %1\$d days"), alertInHours = TvCountText("alert in %1\$d h"),
    usualLagDays = TvCountText("usually %1\$d day after", "usually %1\$d days after"), usualLagHours = TvCountText("usually %1\$d h after"),
    searchNote = "searches after %1\$s", alertNote = "alerts after %1\$s",
    airsAt = "airs %1\$s", airedHours = "aired %1\$d h", airedDays = TvCountText("aired %1\$d day", "aired %1\$d days"),
    remainingMinutes = "%1\$d min left", remainingHours = "%1\$d h left", sizeOf = "%1\$s of %2\$s",
    watched = "watched", missingOnRoute = "not on this version", followStats = "aired %1\$d · unwatched %2\$d",
    otherVersions = "%1\$d others", attempts = TvCountText("tried %1\$d time", "tried %1\$d"),
    lookLimit = "limit until %1\$s", lookBlocked = "blocked until %1\$s", lookLimitNote = "limit note %1\$s", lookBlockedNote = "blocked note %1\$s",
    hintPlay = "OK play",
    kinds = mapOf(SourceCategory.BT to "BT", SourceCategory.DRIVE to "Drive", SourceCategory.WEB to "Web"),
    listSeparator = "、",
    failNoInfo = "no info", failStalledHours = TvCountText("stalled %1\$d hour", "stalled %1\$d hours"), failStalled = "stalled", failFailed = "failed", failReleaseGone = "release gone", failNoFile = "no file", failNotOnVersion = "not on version",
    failRejected = mapOf(DownloadRejection.REGION_DENIED to "region denied", DownloadRejection.NOT_FOUND to "link gone"),
    lateReason = "late",
    holdReasons = mapOf(DeviceHold.LOW_SPACE to "low space", DeviceHold.DRIVE_LOGIN to "drive login"),
    hintDetails = "OK details",
)
