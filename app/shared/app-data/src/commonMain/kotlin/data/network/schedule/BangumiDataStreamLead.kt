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

private fun instantOrNull(text: String): Instant? = try {
    Instant.parse(text)
} catch (_: IllegalArgumentException) {
    null
}
