/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.library.LibraryMediaCacheStorage
import me.him188.ani.app.domain.media.cache.library.libraryPathInTorrentOf
import me.him188.ani.app.domain.media.cache.library.recordedPathInTorrent
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheStorage
import me.him188.ani.app.domain.media.cache.storage.TorrentMediaCacheStorage
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.selection.torrentHashOf
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata

/**
 * [a] 与 [b] 是不是同一条资源: 同一个资源编号, 或同一个种子 ([torrentHashOf]: 几个站列出的同一个种子编号不同); 认不出种子的 (在线、网盘) 只照编号.
 * 只管「是不是同一条」: 每一份下载的身份 ([MediaCacheKey]) 照旧是它自己的编号; 两个站给的种子链接写法不同时本机是两个种子文件夹, 数据不共用
 */
fun isSameResource(a: Media, b: Media): Boolean {
    if (a.mediaId == b.mediaId) return true
    val hash = torrentHashOf(a) ?: return false
    return torrentHashOf(b) == hash
}

/**
 * 第 [episodeId] 集本机 [media] 这条资源的一份: 先照资源编号, 再照种子 ([isSameResource]); [subjectId] 为 null 时不看作品 (剧集编号本来就不重).
 * 更换资源列表里别的站列出的同一个种子那一行, 长按列文件、换文件、认集都落到本机这一份
 */
suspend fun MediaDownloadManager.localCopyOf(media: Media, subjectId: String?, episodeId: String): MediaCache? {
    val copies = localCopiesOf(subjectId, episodeId)
    return copies.firstOrNull { it.origin.mediaId == media.mediaId } ?: copies.firstOrNull { isSameResource(it.origin, media) }
}

/** 同 [localCopyOf], 给它的身份; 本机没有时为 [media] 自己的 (换文件、认集的命令照它办) */
suspend fun MediaDownloadManager.localCopyKeyOf(media: Media, subjectId: String, episodeId: String): MediaCacheKey =
    localCopyOf(media, subjectId, episodeId)?.mediaCacheKey ?: MediaCacheKey(media.mediaId, subjectId, episodeId)

/**
 * 第 [episodeId] 集本机的每一份 (种子目录、片库、网盘、在线源的缓存; 同一份在几个存储里都有时只算一次). [MediaCache.origin] 是当初那条资源;
 * 更换资源列表里这次没查到的照它补一行. [subjectId] 为 null 时不看作品
 */
suspend fun MediaDownloadManager.localCopiesOf(subjectId: String?, episodeId: String): List<MediaCache> =
    storages.flatMap { it.listFlow.first() }
        .filter { it.metadata.episodeId == episodeId && (subjectId == null || it.metadata.subjectId == subjectId) }
        .distinctBy { it.mediaCacheKey }

/**
 * 建 [media] 第 [metadata] 集的下载时, 本机已有同一个种子 (别的站列出的, 编号不同, 见 [isSameResource]) 的那一份: 就是它, 不另建、不从头下.
 * 照它自己的资源交给它所在的存储 (同一份时存储直接给回它; 显式加的会清掉自动缓存的标记). 指定了种子里的文件的 ([EpisodeMetadata.fileInTorrent])
 * 还得是同一个文件 (那一份照 BT 缓存的记录、片库记下的路径认; 认不出的不算), 不是就照常另建一份 (它自己的编号与种子文件夹).
 * 本机有同一个编号的那一份、没有同一个种子的为 null
 */
internal suspend fun MediaDownloadManager.sameTorrentCopyFor(media: Media, metadata: MediaCacheMetadata, episodeMetadata: EpisodeMetadata): MediaCache? {
    val hash = torrentHashOf(media) ?: return null
    val sameEpisode = { cache: MediaCache -> cache.metadata.subjectId == metadata.subjectId && cache.metadata.episodeId == metadata.episodeId }
    if (storages.any { storage -> storage.listFlow.first().any { sameEpisode(it) && it.origin.mediaId == media.mediaId } }) return null
    val pinned = episodeMetadata.fileInTorrent
    for (storage in storages) {
        val copy = storage.listFlow.first().firstOrNull { sameEpisode(it) && torrentHashOf(it.origin) == hash } ?: continue
        if (pinned != null && recordedFileOf(storage, copy) != pinned) return null
        return storage.cache(copy.origin, metadata, episodeMetadata)
    }
    return null
}

/** [copy] (在 [storage] 里) 取的是种子里的哪个文件: BT 缓存照引擎的记录, 片库照搬进来时记下的路径; 认不出为 null */
private suspend fun MediaDownloadManager.recordedFileOf(storage: MediaCacheStorage, copy: MediaCache): String? =
    if (storage is LibraryMediaCacheStorage) libraryPathInTorrentOf(copy.origin.mediaId, copy.metadata.episodeId)
    else recordedPathInTorrent(storage, copy)

/**
 * [media] 这个种子 (照种子认, 哪一集的都算) 在本机或 PikPak 缓存的一份当初那条资源, 本机优先。列文件时由它所属的引擎读取种子信息
 * (别的站列出的同一个种子合并成一行时, 那个站可能此刻取不到). 没有为 null
 */
suspend fun MediaDownloadManager.torrentHeldHereOf(media: Media): Media? =
    storages.filterIsInstance<TorrentMediaCacheStorage>()
        .sortedBy { it.engine.engineKey.isCloud }
        .firstNotNullOfOrNull { storage -> storage.listFlow.first().firstOrNull { isSameResource(it.origin, media) }?.origin }
