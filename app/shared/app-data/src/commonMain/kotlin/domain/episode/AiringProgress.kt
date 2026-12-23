/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.episode

import me.him188.ani.app.data.models.episode.EpisodeCollectionInfo
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.datasources.api.topic.UnifiedCollectionType
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** 最后一集播完多久以内、还没看完的仍算在播. */
val AIRING_JUST_COMPLETED_WINDOW: Duration = 14.days

/** 下一集日期未定时, 最近一集多久以内播过才算还在连载. */
val AIRING_STALE_WINDOW: Duration = 30.days

/**
 * 一部番按分集算出来的放送进度, 继续观看与订阅页的卡片、订阅下载共用一套判断.
 *
 * @property mains 正片, 按集序
 * @property times 与 [mains] 一一对应的各集时刻 (见 [EpisodeTimeline]); 日期未定的为 null
 * @property airedIndex 已播的最后一集在 [mains] 里的下标 (照首发, 见 [EpisodeTimes.releaseMillis]); 还没开播为 -1
 * @property watchedIndex 看过的最后一集在 [mains] 里的下标; 没看过为 -1
 */
class AiringProgress(
    val mains: List<EpisodeCollectionInfo>,
    val times: List<EpisodeTimes?>,
    val airedIndex: Int,
    val watchedIndex: Int,
    private val now: Instant,
) {
    /** 与 [mains] 一一对应的电视播出时刻; 日期未定的为 null */
    val airTimes: List<EpisodeAirTime?> = times.map { it?.tvAir }

    /** 已播出还没看的集数 */
    val unwatched: Int get() = (airedIndex - watchedIndex).coerceAtLeast(0)

    /** 正片都已播出 (订阅里判播到哪, 见 SubjectAiring.kt 的 airing) */
    val allAired: Boolean get() = mains.isNotEmpty() && airedIndex == mains.lastIndex

    /**
     * 算不算在播: 开播了, 而且还有下一集; 下一集日期未定时最近一个月播过; 播完了的要最后一集两周内还没看完.
     * 还没开播的为 false.
     */
    val isAiring: Boolean
        get() {
            if (airedIndex < 0) return false
            val latest = times[airedIndex] ?: return false
            val sinceLatest = now - Instant.fromEpochMilliseconds(latest.releaseMillis)
            return when {
                // 播完了: 最后一集刚播 (两周内) 还没看完的仍算 —— 这周播完的番照样是「有新集」
                airedIndex == mains.lastIndex -> sinceLatest <= AIRING_JUST_COMPLETED_WINDOW && unwatched > 0
                airTimes.getOrNull(airedIndex + 1) != null -> true
                // 下一集日期未定: 最近一个月还在播才算连载中 (bgm 列了没日期的集, 而番早就停了)
                else -> sinceLatest <= AIRING_STALE_WINDOW
            }
        }
}

/** 这部番的放送进度; 没有正片分集 (想看的番, 收藏列表只给条目) 时为 null. */
fun SubjectCollectionInfo.airingProgress(now: Instant, hints: SubjectTimeHints = timeHints): AiringProgress? {
    val mains = episodes.filter { it.isMainStory() }.sortedBy { it.episodeInfo.sort }
    if (mains.isEmpty()) return null
    val timeline = episodeTimeline(hints)
    val times = mains.map { timeline[it.episodeInfo.episodeId] }
    return AiringProgress(
        mains = mains,
        times = times,
        airedIndex = times.indexOfLast { it?.isReleased(now) == true },
        watchedIndex = mains.indexOfLast {
            it.collectionType == UnifiedCollectionType.DONE || it.collectionType == UnifiedCollectionType.DROPPED
        },
        now = now,
    )
}

/** 正片 (见 [EpisodeInfo.isMainStory]) */
fun EpisodeCollectionInfo.isMainStory(): Boolean = episodeInfo.isMainStory()
