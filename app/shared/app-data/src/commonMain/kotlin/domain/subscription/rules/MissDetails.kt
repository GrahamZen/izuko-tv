/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.selection.Version
import me.him188.ani.app.domain.media.selection.VersionStanding
import me.him188.ani.app.domain.media.selector.MediaExclusionReason
import me.him188.ani.app.domain.subscription.MissExclusion
import me.him188.ani.app.domain.subscription.VersionMiss

/*
 * 查完了没有满足偏好的版本时记下为什么 (产品设计「暂时没有版本」: 每一部写清楚是哪一种), 见 [VersionMiss] 的几样.
 * 连载中的上一集有、这一集还没发的版本也在挑的里面 (见 VersionRules), 满足偏好的会被挑上; 所以到这里的是最新一集与上一集都没有满足偏好的.
 */

/**
 * 没有挑出版本时记下的: 这一次的版本 [versions] (不选的已去掉; 连载中的连同还没发最新一集的) 分成不满足偏好的 (几个、差在哪) 与
 * 整个被排除的 (几个、为什么). [waiting] 见 [VersionMiss.waiting].
 */
internal fun missOf(now: Long, waiting: Boolean, versions: List<Version>): VersionMiss {
    val others = versions.filter { it.standing == VersionStanding.NOT_PREFERRED }
    val excluded = versions.filter { it.standing == VersionStanding.EXCLUDED }
    return VersionMiss(
        atMillis = now,
        found = others.map { it.best.properties.resolution.ifBlank { it.name } }.distinct().take(3),
        waiting = waiting,
        others = others.size,
        mismatches = others.flatMapTo(LinkedHashSet()) { it.mismatches },
        excluded = excluded.size,
        excludedBy = excluded.mapNotNullTo(LinkedHashSet()) { it.excludedBy?.let(::missExclusionOf) },
    )
}

/** 选源器排除的原因合成给人看的几种 */
internal fun missExclusionOf(reason: MediaExclusionReason): MissExclusion = when (reason) {
    MediaExclusionReason.MediaWithoutSubtitle -> MissExclusion.NO_SUBTITLE
    MediaExclusionReason.ExcludedAlliance -> MissExclusion.GROUP
    MediaExclusionReason.ExcludedTitle -> MissExclusion.TITLE
    MediaExclusionReason.FromSequelSeason, MediaExclusionReason.FromSeriesSeason, MediaExclusionReason.SubjectNameMismatch,
    MediaExclusionReason.PublishedBeforeAiring -> MissExclusion.OTHER_WORK

    else -> MissExclusion.OTHER
}

/** 决定日志里写的那一段: 不满足偏好的 (差在哪)、被排除的 */
internal fun missSummaryOf(miss: VersionMiss): String = buildList {
    if (miss.others > 0) add("${miss.others} not preferred ${miss.mismatches.map { it.name.lowercase() }} ${miss.found}")
    if (miss.excluded > 0) add("${miss.excluded} excluded ${miss.excludedBy.map { it.name.lowercase() }}")
}.ifEmpty { listOf("nothing") }.joinToString(", ")
