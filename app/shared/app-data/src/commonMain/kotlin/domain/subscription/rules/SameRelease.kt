/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind

/**
 * 为一集找资源时不要的: 失效的 [ids] (R6.5, 按 mediaId) 与记下的它们的种子 [hashes] (infohash); 应用挑的还不要这台设备上下不了的在线线路 [lines]
 * (见 [lineKeyOf], J6.7)
 */
internal data class DeadMedia(val ids: Set<String>, val hashes: Set<String> = emptySet(), val lines: Set<String> = emptySet()) {
    companion object {
        val None = DeadMedia(emptySet())
    }
}

/**
 * 同一个种子 (下载监督的名额键) 上的资源算同一条: 几个站收了同一个发布, 或两路线索认到同一个种子时, 排掉了其中一条, 别的也不要.
 * 认不出种子的 (在线、网盘) 只按它自己. 种子照记下的 ([DeadMedia.hashes], 原来那个站这一次没答上来也认得出) 与这一次结果里失效那几条的.
 */
internal object SameRelease {
    /** [excluded] 的 mediaId 加上 [results] 里跟它们同一个种子的那几条, 与在 [DeadMedia.lines] 那几条线路上的 */
    fun excludedMedia(excluded: DeadMedia, results: List<Media>): Set<String> {
        val onLines = if (excluded.lines.isEmpty()) emptySet() else results.filter { lineKeyOf(it) in excluded.lines }.mapTo(HashSet()) { it.mediaId }
        val hashes = excluded.hashes + results.filter { it.mediaId in excluded.ids }.mapNotNull(::torrentHashOf)
        if (hashes.isEmpty()) return excluded.ids + onLines
        return excluded.ids + onLines + results.filter { it.isOneOf(hashes) }.map { it.mediaId }
    }

    private fun Media.isOneOf(hashes: Set<String>): Boolean = torrentHashOf(this)?.let { it in hashes } == true
}

/** [media] 所在的在线线路 (源 + 线路名, J6.7); 不是在线源的为 null */
internal fun lineKeyOf(media: Media): String? = media.takeIf { it.kind == MediaSourceKind.WEB }?.let { "${it.mediaSourceId}::${it.properties.alliance}" }

/** 为 [view] 那一集找资源时不要的 (还没算这一次结果里同一个种子的): 下不成的与记下的它们的种子 */
internal fun RuleInput.excludedMediaOf(view: EpisodeView): DeadMedia = DeadMedia(view.record.dead, view.record.deadHashes)
