/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind

/**
 * 请求怎么排队 (纯函数, 见 [DownloadSupervisor]): 此刻该建哪几条.
 *
 * - 整机挡着 (缓存位置用不了、空间不够) 时都不建;
 * - 建时报过挡的那一类 ([CreateHolds]: BT 服务连不上只挡 BT, 网盘没登录、空间满只挡那个网盘) 到点再试以前不建, 别的类照建;
 * - 要的人暂停着 (订阅关着) 时不建;
 * - 要起网页内核的 ([DownloadRequest.webView]) 播放页在眼前时不建, 一次至多放一条 (建完一份再建下一份, 同一时刻至多开一个网页内核);
 * - 订阅的、在下的占名额: BT 按种子数 (同一个种子的几集算一个, 至多 [MAX_ACTIVE_TORRENTS] 个), 网盘与在线按集数 (至多 `maxOthers` 集).
 *   跟在下的同一个种子的不占新名额. 读不到的 (盘拔着, 记录留着)、用户暂停着的不占 (继续以后照常占: 名额满着时不再放新的, 已经在下的不停);
 *   刚建、下载列表还没同步的照旧占; 重启后存储还在从记录里恢复、列表里还没有的 ([SupervisedDownload.restoring]) 照旧占 (不然恢复完一下超出名额).
 *   停滞着的 (没进度、拿不到种子信息) 还在接着下, 照占; 下到一半出错的不占. 接替停滞那一份的请求 ([DownloadRequest.handsOver]) 用那一份
 *   实际释放的名额: 名额满着也放 (不然替换的排不上、旧的也删不掉), 建起来以后旧的删掉, 名额回到原数; 一个旧名额 (同一个种子的几集算一个)
 *   只借给一条: 借走的那一份没下完、旧名额还有人占着 ([SupervisedDownload.borrowedSlot]) 时, 接替同一个旧名额的其余请求照常等名额; 别的请求照旧等名额.
 */
internal object DownloadQueue {
    /** BT 至多同时下几个种子 (同一个种子的几集算一个; 「同时下几集」只管网盘与在线) */
    const val MAX_ACTIVE_TORRENTS = 6

    /**
     * [waiting] (照先后) 里此刻放行的. [active] 是各份下载 (只数订阅的、在下的: 在下载列表里或刚建还没列出来、没下完、没因空间停着、
     * 用户没暂停、没出错的; 停滞着的也算).
     */
    fun admitted(
        waiting: List<DownloadRequest>,
        active: List<SupervisedDownload>,
        maxOthers: Int,
        hold: DeviceHold?,
        createHolds: Map<String, CreateHold>,
        paused: Boolean,
        playing: Boolean,
        now: Long,
    ): List<Admission> {
        if (hold != null || paused) return emptyList()
        val running = active.filter {
            it.owner is DownloadOwner.Subscription &&
                    (it.presence == Presence.PRESENT || it.presence == Presence.PENDING || it.presence == Presence.UNREADABLE && it.restoring) &&
                    !it.finished && !it.pausedForSpace && !it.pausedByUser && it.problem !is DownloadProblem.Failed
        }
        val torrents = running.filter { it.slotKey.startsWith(TORRENT_SLOT) }.mapTo(HashSet()) { it.slotKey }
        var others = running.count { !it.slotKey.startsWith(TORRENT_SLOT) }
        // 已经借出去的旧名额: 借的那一份还在下、旧名额还有人占着
        val lent = running.mapNotNullTo(HashSet()) { it.borrowedSlot }.filterTo(HashSet()) { slot -> running.any { it.slotKey == slot } }
        var webView = false
        val admitted = ArrayList<Admission>()
        for (request in waiting) {
            val media = request.media
            if (CreateHolds.heldFor(createHolds, media, now) != null) continue
            if (request.webView && (playing || webView)) continue
            val bt = media.kind == MediaSourceKind.BitTorrent
            val slot = if (bt) slotOf(media, media.mediaId) else null
            val fits = if (slot != null) slot in torrents || torrents.size < MAX_ACTIVE_TORRENTS else others < maxOthers.coerceAtLeast(1)
            // 名额满着: 接替还占着名额、名额还没借出去的那一份, 借它的名额
            val borrowed = if (fits) null else running.firstOrNull { it.cacheId in request.handsOver && it.slotKey !in lent }?.slotKey ?: continue
            if (borrowed != null) lent += borrowed
            if (slot != null) torrents += slot else others++
            if (request.webView) webView = true
            admitted += Admission(request, borrowed)
        }
        return admitted
    }

    /** 放行的一条 [request]; [borrowedSlot] = 名额满着、借了它接替的那一份的名额 (那一份的名额键), 没借为 null */
    data class Admission(val request: DownloadRequest, val borrowedSlot: String?)

    /**
     * [media] 那一份占的名额键 ([SupervisedDownload.slotKey]; 排队的请求与建好的那一份照同一个算): BT 是它的种子 (解析不出哈希的照资源 id),
     * 别的是这一份自己 ([id]).
     */
    fun slotOf(media: Media, id: String): String = when {
        media.kind != MediaSourceKind.BitTorrent -> id
        else -> TORRENT_SLOT + (torrentHashOf(media) ?: media.mediaId)
    }

    /** 名额键里种子那一种的前缀 */
    const val TORRENT_SLOT = "torrent:"
}
