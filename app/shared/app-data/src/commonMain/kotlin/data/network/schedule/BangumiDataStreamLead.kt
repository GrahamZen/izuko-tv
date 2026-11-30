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
 * 配信站点比电视首播早多久: bangumi-data 每部番记了电视首播 ([BangumiDataItem.begin]) 和各配信站点的开始时刻
 * ([BangumiDataSite.begin]), 取最早的那个站点. 早于 [MAX_STREAM_LEAD] 的不算; 站点都不比电视早或没写时刻时为 0.
 *
 * 只说站点什么时候播, 不说字幕组跟不跟 (U-NEXT 早两三周的, 字幕组多半照电视发).
 */
internal fun BangumiDataItem.streamLead(): Duration {
    val tv = begin?.let(::instantOrNull) ?: return Duration.ZERO
    return sites.mapNotNull { site -> site.begin?.let(::instantOrNull)?.let { tv - it } }
        .filter { it > Duration.ZERO && it <= MAX_STREAM_LEAD }
        .maxOrNull() ?: Duration.ZERO
}

private fun instantOrNull(text: String): Instant? = try {
    Instant.parse(text)
} catch (_: IllegalArgumentException) {
    null
}
