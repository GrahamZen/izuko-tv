/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.player.EpisodeHistory
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectProgressInfo
import me.him188.ani.app.data.models.subject.hasNewEpisodeToPlay
import me.him188.ani.app.data.models.subject.toTmdbMatchHints
import me.him188.ani.app.data.network.TmdbImageService
import me.him188.ani.app.data.network.newestAiredDateStringOrNull
import me.him188.ani.app.data.repository.user.SettingsRepository
import me.him188.ani.app.domain.episode.EpisodeTimeline
import me.him188.ani.app.domain.episode.episodeTimeline
import me.him188.ani.app.ui.foundation.tv.getTvEpisodeMedia
import me.him188.ani.app.ui.subject.collection.isHiddenNsfw
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.PackedDate
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * 「继续观看」的一张 (探索页那一行与系统主屏频道共用, 见 [tvContinueWatchingPicks]).
 *
 * @property episode 接着看的那一集, 同 hero 与播放键 ([SubjectProgressInfo.nextEpisodeIdToPlay], 按标过的看过算): 看到中间是后面那一集,
 *   还没开始看是第一集; 追平了 (下一集还没播)、正片全看完、还没开播时为 null
 * @property resume [episode] 看到一半的播放记录 (卡上的进度条、从哪续播), 从头看为 null
 * @property airedAt 排序用的播出时刻: 有 [episode] 时是它的, 否则是最近播出的那一集的; 都算不出来为 null
 * @property origins [tvContinueWatchingPicks] 收到的番里带出这张卡的: 一般是它自己; 接上的下一季是看完的那一部 (几部接到同一季时都在)
 */
data class TvContinueWatchingPick(
    val info: SubjectCollectionInfo,
    val episode: EpisodeCollectionInfo?,
    val resume: EpisodeHistory?,
    val airedAt: Instant?,
    val origins: Set<Int> = setOf(info.subjectId),
)

/**
 * 「继续观看」放哪几部、按什么先后 (探索页那一行与系统主屏频道). 接着看哪一集同 hero 与播放键 ([TvContinueWatchingPick.episode]),
 * 卡上写的和按下去播的、hero 里写的是同一集.
 *
 * - [onlyWatchable] (订阅那两种): 只留有下一集能看的 ([TvContinueWatchingPick.episode] 不为 null), 一部都不剩就是空的; 否则 (在看) 全留.
 * - 按播出日排, 新的在前 ([TvContinueWatchingPick.airedAt]): 刚出了新集的在最前, 补老番、追平了的往后; 算不出时刻的排最后, 同一时刻保持 [infos] 的先后.
 * - 给了 [nextSeasonOf] (订阅的下一集那一种) 时跨季: 正片看完了的番接上下一季能看的那一集 (见 [nextSeasonPick]), 不管下一季订没订;
 *   同一部只放一张 (下一季本来就在里面的, 看完的那部不再另放), 带出它的几部都记在 [TvContinueWatchingPick.origins].
 * - 观看进度照 [now] 重算 ([withProgressAt]): 库里那份是读出来那一刻算的, 新的一集到点播出时库没变, 不重算的话卡还停在追平的样子.
 *   只用本地的分集与放送时刻, 不发请求; 调用方到点再调一次 (见 [tvContinueWatchingTicks]).
 * - NSFW 设为隐藏的不放.
 * @param historyByEpisode 播放记录 (含墓碑), 按分集 id.
 * @param nextSeasonOf 一部的下一季 (系列主线上的下一部 TV / WEB, 见 [TvContinueWatchingNextSeasons]); 不知道为 null
 */
fun tvContinueWatchingPicks(
    infos: List<SubjectCollectionInfo>,
    historyByEpisode: Map<Int, EpisodeHistory>,
    now: Instant,
    onlyWatchable: Boolean,
    nextSeasonOf: ((Int) -> SubjectCollectionInfo?)? = null,
): List<TvContinueWatchingPick> = infos.asSequence()
    .map { it.continueWatchingPick(historyByEpisode, now) }
    .map { pick -> nextSeasonOf?.let { pick.nextSeasonPick(historyByEpisode, now, it)?.copy(origins = pick.origins) } ?: pick }
    // NSFW 设为隐藏的不放 (在看的来自收藏列表, 已经去掉了; 订阅那两种直接读本地库, 接上来的下一季也可能是)
    .filter { !it.info.isHiddenNsfw() }
    .filter { !onlyWatchable || it.episode != null }
    .sortedWith(compareBy(nullsLast(reverseOrder())) { it.airedAt })
    .groupBy { it.info.subjectId }.values
    .map { same -> same.first().copy(origins = same.flatMapTo(LinkedHashSet()) { it.origins }) }

/**
 * 看完了的番接上的下一季: 这部看完了 ([seasonWatched]: 正片都标了看过, 或整部标了看过 —— 分集没逐集标全的也算) 时换成下一季接着看的那一集
 * (同 hero, 见 [continueWatchingPick]); 下一季也看完了就接着往后找. 下一季抛弃了、还没有能看的集 (没开播)、或这部没看完为 null.
 */
private fun TvContinueWatchingPick.nextSeasonPick(
    historyByEpisode: Map<Int, EpisodeHistory>,
    now: Instant,
    nextSeasonOf: (Int) -> SubjectCollectionInfo?,
): TvContinueWatchingPick? {
    var current = info
    repeat(NEXT_SEASON_MAX_HOPS) {
        if (!current.seasonWatched()) return null
        val next = nextSeasonOf(current.subjectId) ?: return null
        when (next.collectionType) {
            UnifiedCollectionType.DROPPED -> return null
            UnifiedCollectionType.DONE -> current = next
            else -> {
                val pick = next.continueWatchingPick(historyByEpisode, now)
                if (pick.episode != null) return pick
                current = next
            }
        }
    }
    return null
}

/** 这部看完了: 整部标了看过, 或正片都标了看过 */
internal fun SubjectCollectionInfo.seasonWatched(): Boolean {
    if (collectionType == UnifiedCollectionType.DONE) return true
    val mains = episodes.filter { it.episodeInfo.type == EpisodeType.MainStory }
    return mains.isNotEmpty() && mains.all { it.collectionType == UnifiedCollectionType.DONE }
}

/** 跨季最多往后接几季 */
private const val NEXT_SEASON_MAX_HOPS = 5

/**
 * 一部番横图的材料 (见 [continueWatchingArt]): 各集的 TMDB 剧照 (原图档, 按分集 id) 与整部的背景图. 整部一次取全: 看完一集换到下一集时
 * 当场就有那一集的图 (卡不先空一下).
 */
data class TvContinueWatchingArt(
    val stills: Map<Int, String>,
    val backdrop: String?,
) {
    /** [episodeId] 那一集的横图: 剧照 ([stillSize] 换成要的那一档), 没有就整部背景图; 都没有为 null, 调用方退回竖海报. */
    fun imageOf(episodeId: Int, stillSize: (String) -> String): String? = stills[episodeId]?.let(stillSize) ?: backdrop
}

/** 一部番横图的材料. 剧照与背景图都有永久缓存, 只有第一次见到的条目会走网络; 这次没取到的那一样是空的. */
suspend fun TmdbImageService.continueWatchingArt(settingsRepository: SettingsRepository, info: SubjectCollectionInfo): TvContinueWatchingArt {
    val stills = try {
        getTvEpisodeMedia(info.subjectId, info.subjectInfo, info.episodes, settingsRepository)
            ?.mapNotNull { (episodeId, media) -> media.stillUrl?.let { episodeId to it } }?.toMap()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    val backdrop = peekBackdropUrl(info.subjectId) ?: try {
        getBackdropUrl(
            info.subjectId,
            info.subjectInfo.name,
            activeAsOfDate = info.episodes.newestAiredDateStringOrNull(),
            hints = info.subjectInfo.toTmdbMatchHints(),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    return TvContinueWatchingArt(stills.orEmpty(), backdrop)
}

/**
 * 接着看的那一集 ([episodeId]) 的横图 (见 [TvContinueWatchingArt.imageOf]); 都没有 (或这次没取到) 为 null, 调用方退回竖海报
 * (探索页的横版卡居中裁封面, 主屏写竖海报).
 */
suspend fun TmdbImageService.continueWatchingLandscapeImage(
    settingsRepository: SettingsRepository,
    info: SubjectCollectionInfo,
    episodeId: Int,
    stillSize: (String) -> String,
): String? = continueWatchingArt(settingsRepository, info).imageOf(episodeId, stillSize)

private fun SubjectCollectionInfo.continueWatchingPick(historyByEpisode: Map<Int, EpisodeHistory>, now: Instant): TvContinueWatchingPick =
    withProgressAt(now).continueWatchingPickNow(historyByEpisode, now)

/**
 * 观看进度照 [now] 重算 (同库里算的那份, 只是「这一集播没播出」照 [now] 看): 只用本地的分集与放送时刻. 没有分集而整部标了看过的照原样.
 */
internal fun SubjectCollectionInfo.withProgressAt(now: Instant): SubjectCollectionInfo {
    if (episodes.isEmpty()) return this
    val timeline = episodeTimeline()
    val today = now.toLocalDateTime(BANGUMI_TIME_ZONE).let { PackedDate(it.year, it.month.number, it.day) }
    val progress = SubjectProgressInfo.compute(
        subjectStarted = today > subjectInfo.airDate,
        episodes = episodes.map {
            SubjectProgressInfo.Episode(
                it.episodeId, it.collectionType, it.episodeInfo.ep, it.episodeInfo.sort, timeline.airDateOf(it.episodeInfo),
                isKnownCompleted = timeline.isReleased(it.episodeId, now),
            )
        },
        subjectAirDate = subjectInfo.airDate,
    )
    return if (progress == progressInfo) this else copy(progressInfo = progress)
}

/** 这一集的首发时刻, 不知道为 null */
private fun EpisodeTimeline.releasedAt(episode: EpisodeCollectionInfo): Instant? =
    this[episode.episodeId]?.let { Instant.fromEpochMilliseconds(it.releaseMillis) }

/** 放送日期按 Bangumi 的时区 (同 PackedDate.now) */
private val BANGUMI_TIME_ZONE = TimeZone.of("UTC+8")

/**
 * [infos] 里接下来最早首发的一集的时刻 (晚于 [now]); 都播完了、算不出时为 null. 「继续观看」到这一刻重算 ([tvContinueWatchingTicks]).
 */
internal fun tvNextAirAfter(infos: Collection<SubjectCollectionInfo>, now: Instant): Instant? =
    infos.asSequence()
        .flatMap { info ->
            val timeline = info.episodeTimeline()
            info.episodes.asSequence().mapNotNull { timeline.releasedAt(it) }
        }
        .filter { it > now }
        .minOrNull()

/**
 * 「继续观看」重算的时刻: 现在一次, 之后到 [infos] 里下一集播出的时刻 (只用本地的放送时刻, 不发请求), 最长隔 [atMost]
 * (「新集」过期这类只随时间变的也跟上).
 */
fun tvContinueWatchingTicks(infos: Collection<SubjectCollectionInfo>, atMost: Duration): Flow<Instant> = flow {
    while (true) {
        val now = Clock.System.now()
        emit(now)
        val untilNext = tvNextAirAfter(infos, now)?.let { it - now + AIR_TICK_MARGIN }
        delay(if (untilNext != null && untilNext < atMost) untilNext else atMost)
    }
}

/** 到点重算时多等一会儿: 播出那一刻刚过再算 */
private val AIR_TICK_MARGIN = 5.seconds

private fun SubjectCollectionInfo.continueWatchingPickNow(historyByEpisode: Map<Int, EpisodeHistory>, now: Instant): TvContinueWatchingPick {
    // 下一集同 hero 与播放键: 还没开始看 (Start) 或看到中间、后面一集播出了 (Continue) 时的那一集; 追平了 / 全看完 / 还没开播的没有
    // (nextEpisodeIdToPlay 这时指回看过的最新一集, 不能拿来用)
    val episode = progressInfo.nextEpisodeIdToPlay?.takeIf { progressInfo.hasNewEpisodeToPlay }
        ?.let { id -> episodes.firstOrNull { it.episodeId == id } }
    // 播放记录只给这一集续播的位置: 看到一半 (没看完、没删) 的才算
    val resume = episode?.let { historyByEpisode[it.episodeId] }?.takeIf { !it.isDeleted && !it.isFinished && it.positionMillis > 0 }
    val timeline = episodeTimeline()
    val airedAt = episode?.let { timeline.releasedAt(it) }
        ?: episodes.filter { it.episodeInfo.sort is EpisodeSort.Normal }
            .mapNotNull { timeline.releasedAt(it) }.filter { it <= now }.maxOrNull()
    return TvContinueWatchingPick(this, episode, resume, airedAt)
}
