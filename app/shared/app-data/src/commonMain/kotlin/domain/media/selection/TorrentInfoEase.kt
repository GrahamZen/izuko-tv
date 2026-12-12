/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.ResourceLocation

/**
 * 一条 BT 资源拿种子信息 (文件列表) 有多容易, 从易到难:
 * 带 .torrent 文件的 ([ResourceLocation.HttpTorrentFile]) 下载种子文件就有; 磁力链接带 tracker (`tr=`) 的能从 tracker 找到别人要;
 * 只有 btih 的裸磁力只能靠 DHT 找人要, 连不上境外节点的网络常一直拿不到.
 */
enum class TorrentInfoEase {
    TORRENT_FILE,
    MAGNET_WITH_TRACKERS,
    BARE_MAGNET,
}

/** [media] 拿种子信息有多容易; 不是 BT 资源为 null */
fun torrentInfoEaseOf(media: Media): TorrentInfoEase? {
    if (media.kind != MediaSourceKind.BitTorrent) return null
    return when (val download = media.download) {
        is ResourceLocation.HttpTorrentFile -> TorrentInfoEase.TORRENT_FILE
        is ResourceLocation.MagnetLink ->
            if (TRACKER.containsMatchIn(download.uri)) TorrentInfoEase.MAGNET_WITH_TRACKERS else TorrentInfoEase.BARE_MAGNET
        else -> null
    }
}

/**
 * 自动选上 [media] 时用的那一条: 它是 BT 时换成 [candidates] 里同一个种子 (同 infohash, 几个站各收录了一条) 最好拿种子信息的那条
 * (带 .torrent > 磁力带 tracker > 裸磁力, 见 [TorrentInfoEase]); 一样好的留着 [media] 本身. 不是 BT、认不出种子的照旧是 [media].
 * 只换取种子的那一条, 版本 (同一个发布) 不变.
 */
fun easiestTorrentOf(media: Media, candidates: List<Media>): Media {
    val ease = torrentInfoEaseOf(media) ?: return media
    if (ease == TorrentInfoEase.TORRENT_FILE) return media
    val hash = torrentHashOf(media) ?: return media
    return candidates
        .filter { it.mediaId != media.mediaId && torrentHashOf(it) == hash }
        .mapNotNull { other -> torrentInfoEaseOf(other)?.let { other to it } }
        .filter { (_, otherEase) -> otherEase < ease }
        .minByOrNull { (_, otherEase) -> otherEase }
        ?.first ?: media
}

/** 磁力链接里的 tracker 参数 */
private val TRACKER = Regex("""(?i)[?&]tr=""")
