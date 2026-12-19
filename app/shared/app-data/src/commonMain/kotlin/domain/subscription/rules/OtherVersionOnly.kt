/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.download.supervisor.Presence
import me.him188.ani.app.domain.media.download.supervisor.SupervisedDownload
import me.him188.ani.app.domain.subscription.PickedVersion

/**
 * O5a 第 [subjectId] 部第 [episodeId] 集本机有下好的一份, 而下好的各份 ([downloads] 里这一集的, 谁建的都算, 盘没接上的也算) 都不是此刻用的那一路 [inUse] 的:
 * 下载管理里勾上它按「下载」照当前版本再下一份 (见 [wantedNewCopy]). 一份是用的那一路的: 建它的请求记的那一路就是它 ([SupervisedDownload.lineageKey]),
 * 或它就是用的那一路上查到的那一条 [currentMediaId]. 认不出从哪一路下的 (你自己缓存的、片库里放进来的) 算别的版本;
 * 真是同一条的, 再要以后查到那一条时 E7 照「要换成的那一条本机已经有一份」当场交付, 不另下. 还没有用的那一路、本机没有下好的为 `false`.
 */
internal fun otherVersionOnly(
    subjectId: Int,
    episodeId: Int,
    downloads: List<SupervisedDownload>,
    inUse: PickedVersion?,
    currentMediaId: String?,
): Boolean {
    val key = inUse?.key ?: return false
    val finished = downloads.filter { it.subjectId == subjectId && it.episodeId == episodeId && it.finished && it.presence != Presence.GONE }
    return finished.isNotEmpty() && finished.none { it.lineageKey == key || currentMediaId != null && it.mediaId == currentMediaId }
}
