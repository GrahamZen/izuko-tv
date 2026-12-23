/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.DownloadSwitch
import me.him188.ani.app.domain.subscription.EpisodeState

/** 产品设计 §7.2 J2 一集要不要下: 哪一行定的 ([row]), 下不下 ([download]) */
internal enum class Want(val row: String, val download: Boolean) {
    /** J2.1 记录是「跳过」 */
    SKIPPED("J2.1", false),

    /** J2.2 记录是「交付」 */
    DELIVERED("J2.2", false),

    /** J2.3 本机有这一集下好的一份 (谁的都算), 记录不是「要 (换)」: 不下, 写成交付 (E7) */
    LOCAL("J2.3", false),

    /** J2.4 记录是「要」或「要 (换)」 */
    ASKED("J2.4", true),

    /** J2.5 下载开着, 这一集在打开下载之后播出 */
    AFTER_ON("J2.5", true),

    /** J2.6 其余 (打开下载那一刻没勾的已播出集、没开下载的作品) */
    OTHER("J2.6", false),
}

/**
 * J2 第 [episode] 那一集 (记录的状态 [state]) 要不要下 (这部打开了自动下载 ([download], R5)、或这一集有「要」的记录时才问, 不然 J2.6),
 * 从上往下第一条成立的. [hasFinishedCopy] = 本机有这一集下好的一份 (谁的都算).
 */
internal fun wantOf(state: EpisodeState?, episode: ScheduledEpisode, download: DownloadSwitch, hasFinishedCopy: Boolean): Want {
    val asked = state == EpisodeState.WANT || state == EpisodeState.REPLACE
    if (!download.on && !asked) return Want.OTHER // J2.6
    return when {
        state == EpisodeState.SKIP -> Want.SKIPPED // J2.1
        state == EpisodeState.DELIVERED -> Want.DELIVERED // J2.2
        hasFinishedCopy && state != EpisodeState.REPLACE -> Want.LOCAL // J2.3
        asked -> Want.ASKED // J2.4
        download.on && episode.airMillis != 0L && episode.airMillis >= download.onAtMillis -> Want.AFTER_ON // J2.5
        else -> Want.OTHER // J2.6
    }
}
