/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.selection.LatestEpisodeOrder
import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.subscription.AiringState
import me.him188.ani.datasources.api.EpisodeSort
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * 选版本的附加规则 (产品设计「选版本」): 只在选源器认为一样好的版本 ([tiedWith]: 都满足偏好、同类别、在偏好里同一档) 里分先后, 不进设置.
 * 一样好的里有这部作品在看的那一路 (自己的播放线索上的那个版本, 见 [pick] 的 `followed`) 就挑它, 订阅跟播放走同一路; 没有时照下面分先后.
 * 偏好里排得靠前的字幕组出得再慢也先于排在后面的; 出得快只在同一档里比:
 * 1. 连载中有最新一集的在前 (出到第几集都是这部作品的集号, 见 [Version.latestEpisode]); 已完结的不看这一条, 照第 2 条比集数
 *    (没列集号的整季包没有最新一集, 却多半是全的);
 * 2. 连载中出得快的在前 ([fasterThan]; 界面上的「更新更快」也照它); 已完结的集数全的在前 ([coverageOf]);
 * 3. 在线源阶级高的在前 (没有发布时间、出得一样快时);
 * 4. 每集大得出格的去掉 ([oversized]: 720P 及以下 2 GB、1080P 4 GB、更高 12 GB), 都大得出格时照留;
 * 5. 出现次数多的在前.
 * 连载中挑版本时还没发最新一集的版本也算 ([Version.behind], 同订在这一集播出之前); 晚没晚交给挑定以后的断更判断.
 * 一路平常晚多久 (订阅记过的除外) 照它最近几集的发布时刻比播出算 ([recentLagsOf], 中位数见 LookTimes.usualLagOf).
 */
internal object VersionRules {
    private const val GB = 1024L * 1024 * 1024

    /** 比另一路平常早这么多才算「更新更快」 */
    val FASTER_BY: Duration = 1.hours

    /** 一集正常的大小上限: 720P 及以下 2 GB, 1080P 4 GB, 更高 12 GB; 认不出分辨率的照 1080P */
    fun episodeSizeCapOf(resolution: String): Long {
        val height = heightOf(resolution)
        return when {
            height != null && height <= 720 -> 2 * GB
            height == null || height <= 1080 -> 4 * GB
            else -> 12 * GB
        }
    }

    /**
     * 已完结的作品里一个版本集数全不全, 小的在前: 写明的集数够这部的正片集数 [mainEpisodes] 的整包 0; 标题没写集数的整包 1 (多半是全的, 真有几集要拿到种子信息
     * 才知道, 也可能是同一部作品的演唱会、总集篇); 一集一集发、每集都有的 2 (完结作品优先整季); 不够的 3. 不知道正片集数 (0) 时写明的都算够.
     */
    private fun coverageOf(version: Version, mainEpisodes: Int): Int {
        // 同一路上既有没写集数的整包、也有写明的 (episodesCovered 是「全有」): 写明的那些够不够照 coveredEpisodes
        val unmarked = version.episodesCovered == Int.MAX_VALUE
        val stated = if (unmarked) version.coveredEpisodes.size else version.episodesCovered
        return when {
            version.batch && stated > 0 && stated >= mainEpisodes -> 0
            unmarked -> 1
            stated > 0 && stated >= mainEpisodes -> 2
            else -> 3
        }
    }

    /** 每集大得出格 (不知道大小的不算) */
    fun oversized(version: Version): Boolean =
        version.episodeSizeBytes?.let { it > episodeSizeCapOf(version.best.properties.resolution) } == true

    /** [a] 比 [b] 更新更快: 都知道平常晚多久, [a] 早至少 [FASTER_BY] */
    fun fasterThan(aLagMillis: Long?, bLagMillis: Long?): Boolean =
        aLagMillis != null && bLagMillis != null && aLagMillis + FASTER_BY.inWholeMilliseconds <= bLagMillis

    /**
     * 选源器认为与 [chosen] 一样好的 (含它自己): 都满足偏好、同类别、在偏好里同一档 ([Version.preferenceRank]: 分辨率、字幕语言、字幕组排在同一位).
     * 选源器在同一档里只照数据源的先后挑, 这里换成附加规则.
     */
    fun tiedWith(chosen: Version, versions: List<Version>): List<Version> = versions.filter {
        it.standing == VersionStanding.PREFERRED && it.category == chosen.category && it.preferenceRank == chosen.preferenceRank
    }.ifEmpty { listOf(chosen) }

    /**
     * 在一样好的 [tied] 里照附加规则排先后 (见类说明). [airing] 连载中; [mainEpisodes] 这部的正片集数; [lagOf] 一个版本平常晚多久 (毫秒), 不知道为 null.
     */
    fun ranked(tied: List<Version>, airing: Boolean, mainEpisodes: Int, lagOf: (Version) -> Long?): List<Version> {
        val latest = tied.mapNotNull { it.latestEpisode }.maxWithOrNull(LatestEpisodeOrder)
        val kept = tied.filterNot(::oversized).ifEmpty { tied }
        return kept.sortedWith(
            compareBy<Version> { if (!airing || latest == null || it.latestEpisode != null && LatestEpisodeOrder.compare(it.latestEpisode, latest) >= 0) 0 else 1 }
                .thenBy { if (airing) lagOf(it) ?: Long.MAX_VALUE else 0L }
                .thenBy { if (airing) 0 else coverageOf(it, mainEpisodes) }
                .thenByDescending { if (airing) 0 else it.episodesCovered }
                .thenBy { it.tier?.value ?: UInt.MAX_VALUE }
                .thenByDescending { it.occurrences },
        )
    }

    /**
     * 选源器挑出 [chosen] 之后, 照附加规则定下的那一个: 跟它一样好的 ([tiedWith]) 里有 [followed] (这部作品在看的那一路, 没有为 null) 就是它;
     * 不在最好那一档 (不满足偏好、类别排在后面、偏好里低一档) 的不迁就, 照常排.
     */
    fun pick(chosen: Version, versions: List<Version>, airing: Boolean, mainEpisodes: Int, followed: Version? = null, lagOf: (Version) -> Long?): Version {
        val tied = tiedWith(chosen, versions)
        tied.firstOrNull { it.key == followed?.key }?.let { return it }
        return ranked(tied, airing, mainEpisodes, lagOf).firstOrNull() ?: chosen
    }

    /**
     * 一路最近几集各比播出晚多久 (毫秒, 旧的在前, 至多 [LookTimes.RECENT_LAGS] 集): 结果里有发布时刻 ([Version.releasedAt])、[airMillisOf] 知道播出时刻的;
     * 比播出早的 (先行配信) 按 0 算, 晚得再多也照算 (慢的组就是慢). 平常晚多久是它们的中位数 ([LookTimes.usualLagOf]).
     */
    fun recentLagsOf(version: Version, airMillisOf: (EpisodeSort) -> Long?): List<Long> =
        version.releasedAt.entries.sortedBy { it.key }.mapNotNull { (sort, releasedAt) ->
            airMillisOf(sort)?.let { air -> (releasedAt - air).coerceAtLeast(0) }
        }.takeLast(LookTimes.RECENT_LAGS)

    private fun heightOf(resolution: String): Int? {
        val v = resolution.uppercase()
        if ("4K" in v || "2160" in v) return 2160
        return v.filter { it.isDigit() }.take(4).toIntOrNull()
    }
}

/**
 * 挑版本时最新的那一集 ([episodeId]) 与它的上一集 (还没发最新一集的版本照上一集认, 见 [Version.behind]): 只有连载中的、两集都知道播出时刻、
 * 上一集首发了才有 (电视还没首播、照平台认最新一集的时候也有, 同版本列表); 没有为 null
 */
internal fun RuleInput.latestAndPrevious(episodeId: Int): Pair<ScheduledEpisode, ScheduledEpisode>? {
    if (airing != AiringState.AIRING) return null
    val index = episodes.indexOfFirst { it.episodeId == episodeId }
    val latest = episodes.getOrNull(index)?.takeIf { it.airMillis != 0L } ?: return null
    val previous = episodes.getOrNull(index - 1)?.takeIf { it.released && it.airMillis != 0L } ?: return null
    return latest to previous
}
