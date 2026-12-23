/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.network.schedule

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/** 比这还早的站点时刻当填错不算: 沿用了上一季的站点条目, 算出来早好几年. */
internal val MAX_STREAM_LEAD = 28.days

/**
 * 早上线而没有资源跟着它发的站点. U-NEXT 常早两三周, 2026 年四季 296 部里只有它早的 15 部, 各站的资源都照电视或别的站点的日期发;
 * 算上它就会提前几周白查, 一集都没人发时也当成已经有了.
 */
private val NOT_FOLLOWED = setOf("unext")

/**
 * 配信站点比电视首播早多久: bangumi-data 每部番记了电视首播 ([BangumiDataItem.begin]) 和各配信站点的开始时刻
 * ([BangumiDataSite.begin]), 取最早的那个站点. 早于 [MAX_STREAM_LEAD] 的不算; 站点都不比电视早或没写时刻时为 0.
 * 只算资源会跟着提前的站点: [NOT_FOLLOWED] 里的不算.
 */
internal fun BangumiDataItem.streamLead(): Duration {
    val tv = begin?.let(::instantOrNull) ?: return Duration.ZERO
    return sites.filter { it.site !in NOT_FOLLOWED }.mapNotNull { site -> site.begin?.let(::instantOrNull)?.let { tv - it } }
        .filter { it > Duration.ZERO && it <= MAX_STREAM_LEAD }
        .maxOrNull() ?: Duration.ZERO
}

/**
 * 资源常跟着它们发的海外与港台站点. 不算 Netflix 与 ABEMA: 只有它们早的那几部, 资源照电视发.
 * 这几个站点与 [MAX_SITE_DELAY] 照 2026 年 10 月季 (719 集各站第一条的发布时刻) 定.
 */
private val FOLLOWED = setOf(
    "gamer", "gamer_hk", "crunchyroll", "ani_one", "ani_one_asia", "prime", "viu", "muse_tw", "muse_hk", "mytv", "mighty", "disneyplus",
)

/** 比电视晚这么久以上的站点不算: 资源不等它们 (同一部总有别的来源先发) */
private val MAX_SITE_DELAY = 3.hours

/**
 * 资源跟着发的站点 ([FOLLOWED]) 里最早开播的那个比电视首播晚多久 (早的是负数): 还没记下这部的资源平常晚多久时照它估.
 * 早于 [MAX_STREAM_LEAD]、晚于 [MAX_SITE_DELAY] 的不算; 一个都没有为 null.
 */
internal fun BangumiDataItem.siteOffset(): Duration? {
    val tv = begin?.let(::instantOrNull) ?: return null
    return sites.filter { it.site in FOLLOWED }.mapNotNull { site -> site.begin?.let(::instantOrNull)?.let { it - tv } }
        .filter { it >= -MAX_STREAM_LEAD && it <= MAX_SITE_DELAY }
        .minOrNull()
}

/**
 * 各配信站点的开播时刻与电视首播差多少 (bangumi-data 写明的).
 *
 * @property streamLead 有平台比电视早多久上线 ([BangumiDataItem.streamLead]); 没有、不知道为 0
 * @property siteOffset 资源跟着发的站点里最早的那个比电视晚多久 ([BangumiDataItem.siteOffset]); 没有、不知道为 null
 */
data class SiteTimes(val streamLead: Duration = Duration.ZERO, val siteOffset: Duration? = null)

/** 读过的各部作品的 [SiteTimes] */
fun AnimeScheduleCache.siteTimes(): Map<Int, SiteTimes> = streamLeads.keys.associateWith(::siteTimesOf)

internal fun AnimeScheduleCache.siteTimesOf(subjectId: Int): SiteTimes =
    SiteTimes(streamLeads[subjectId]?.milliseconds ?: Duration.ZERO, siteOffsets[subjectId]?.milliseconds)

private fun instantOrNull(text: String): Instant? = try {
    Instant.parse(text)
} catch (_: IllegalArgumentException) {
    null
}
