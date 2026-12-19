/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import me.him188.ani.app.data.models.subject.SubjectCollectionInfo
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.data.network.SeriesNode
import me.him188.ani.app.domain.episode.AiringProgress
import me.him188.ani.app.domain.episode.EpisodeAirTime
import me.him188.ani.app.domain.episode.EpisodeCompletionContext
import me.him188.ani.app.domain.episode.airingProgress
import me.him188.ani.datasources.api.toLocalDateOrNull
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** 一部作品播到哪 (产品设计「概念」的播到哪, T2) */
enum class AiringState { NOT_AIRED, AIRING, FINISHED }

/** 不知道集数的 TV 按几集算播多久 (一季) */
const val AIRING_ESTIMATE_UNKNOWN_EPISODES: Int = 13

/**
 * 没有写了日期的正片分集时, 按首播日期 [start] 推算到 [today] 播到哪: 首播日期未定或在 [today] 以后的未开播; 类型 [format] 是 TV 的按集数 [episodes]
 * 一周一集推到最后一集 (不知道集数的按一季), 那以后一周内还算连载中, 再往后算完结; 剧场版、其他播了就算完结.
 */
fun estimateAiring(start: LocalDate?, episodes: Int?, format: SeriesWorkFormat, today: LocalDate): AiringState {
    if (start == null || start > today) return AiringState.NOT_AIRED
    if (format != SeriesWorkFormat.TV) return AiringState.FINISHED
    val weeks = (episodes ?: AIRING_ESTIMATE_UNKNOWN_EPISODES).coerceAtLeast(1)
    return if (today <= start.plus(DatePeriod(days = weeks * 7))) AiringState.AIRING else AiringState.FINISHED
}

/** 本地条目按自己的首播日期、集数与类型推算的播到哪 ([estimateAiring]); 集数 0 当不知道 */
fun SubjectInfo.estimateAiring(today: LocalDate): AiringState {
    @Suppress("DEPRECATION")
    return estimateAiring(airDate.toLocalDateOrNull(), totalEpisodes.takeIf { it > 0 }, workFormat, today)
}

/** 系列关系图里一部作品按首播日期、集数与类型推算的播到哪 ([estimateAiring]): 本地没有它的条目时 (没收藏过的作品) 用它 */
fun SeriesNode.estimateAiring(today: LocalDate): AiringState =
    estimateAiring(airDate.toLocalDateOrNull(), episodes, workFormat, today)

/**
 * 一部作品播到哪 [state], 正片一共几集 [total] (分集表里没有为 null)、已播几集 [aired]、下一集是第几集 [nextSort] (分集表里没有、已全部播出为 null).
 * 订阅里凡是要看播到哪的都读它: 订阅弹窗是哪一种、标题下那一行、订阅页的分格.
 */
data class SubjectAiring(val state: AiringState, val total: Int? = null, val aired: Int = 0, val nextSort: String? = null)

/**
 * 条目播到哪: 有写了播出时刻的正片分集照分集 (一集都没播是未开播, 都播了是完结; 哪几集播了见 [subscriptionAiredIndex]); 没有正片分集
 * (收藏列表只给在看、搁置的补分集, 别的没打开过详情页的没有) 或正片都没写日期的照条目信息推算 ([estimateAiring]): 首播日期还没到的、
 * 没写的 (公布了还没定档的续作) 都是未开播.
 */
fun SubjectCollectionInfo.airing(now: Instant, today: LocalDate): SubjectAiring {
    val progress = subscriptionProgress(now)
    val airedIndex = progress?.airedIndex ?: -1
    val total = progress?.mains?.size
    val aired = airedIndex + 1
    val nextSort = progress?.mains?.getOrNull(aired)?.episodeInfo?.sort?.toString()
    val state = when {
        progress != null && progress.airTimes.any { it != null } -> when {
            progress.mains.isNotEmpty() && airedIndex == progress.mains.lastIndex -> AiringState.FINISHED
            airedIndex < 0 -> AiringState.NOT_AIRED
            else -> AiringState.AIRING
        }

        else -> subjectInfo.estimateAiring(today)
    }
    return SubjectAiring(state, total, aired, nextSort)
}

/**
 * 订阅里算播到第几集 (正片的下标, 一集都没播为 -1): 有播出时刻的照时刻; 只知道日期的 (没有每周播出时刻, 记的是日本时间那天 0 点) 过了那一天才算播出,
 * 同下载范围 ([subscribedEpisodesOf]): 当天的深夜档多半还没播, 最后一集当天订阅时这部作品还没完结.
 */
internal fun AiringProgress.subscriptionAiredIndex(now: Instant): Int = airTimes.indexOfLast { it != null && now >= it.airedAt() }

/**
 * 订阅里的放送进度: 同 [airingProgress], 播到第几集 ([AiringProgress.airedIndex]) 照订阅的算法 ([subscriptionAiredIndex]: 只知道日期的集那天结束才算播出).
 * 订阅的界面 (卡片、订阅详情、下载管理、播放键) 读它, 跟引擎一个算法; 没有正片分集为 null
 */
fun SubjectCollectionInfo.subscriptionProgress(now: Instant): AiringProgress? =
    subscriptionAiringProgress(now)?.let { AiringProgress(it.mains, it.airTimes, it.subscriptionAiredIndex(now), it.watchedIndex, now) }

/**
 * 订阅里各正片的播出时刻: 同 [airingProgress]; 只有一集正片 (剧场版、单集) 而它没写日期、条目写了首播日期的, 这一集照首播日期 (只知道日期: 日本时间那天,
 * 那天过完算播出, 见 [airedAt]). 订阅里凡是看各集播出时刻的 (播到哪、查与补查的时刻、J2.5 打开下载以后播出的) 都照它.
 */
internal fun SubjectCollectionInfo.subscriptionAiringProgress(now: Instant): AiringProgress? {
    val progress = airingProgress(now) ?: return null
    if (progress.mains.size != 1 || progress.airTimes.firstOrNull() != null) return progress
    @Suppress("DEPRECATION")
    val premiere = EpisodeCompletionContext.resolveEpisodeAirTime(subjectInfo.airDate, recurrence = null) ?: return progress
    val airTimes = listOf(premiere)
    return AiringProgress(progress.mains, airTimes, airTimes.indexOfLast { now >= it.instant }, progress.watchedIndex, now)
}

/** 这一集从哪一刻起算播出了: 有播出时刻的就是那一刻, 只知道日期的是日本时间那天结束 (订阅里「已播出 N 小时」也从它算) */
fun EpisodeAirTime.airedAt(): Instant = if (exact) instant else instant + 1.days
