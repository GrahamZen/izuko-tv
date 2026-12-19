/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.library

import kotlinx.coroutines.flow.first
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.engine.TorrentMediaCacheEngine
import me.him188.ani.app.domain.media.cache.storage.MediaCacheStorage
import me.him188.ani.app.domain.media.download.MediaDownloadManager

/**
 * [cache] 取的种子里的完整路径: 本机和 PikPak 的 BT 缓存照引擎记录，其他来源为 `null`。
 * 搬进片库时记进说明文件与片库索引 (见 [LibrarySidecar]), 片库那份以后照它认是种子里的哪个文件.
 */
internal suspend fun recordedPathInTorrent(storage: MediaCacheStorage, cache: MediaCache): String? {
    val engine = storage.engine as? TorrentMediaCacheEngine ?: return null
    return engine.recordedFileOf(cache.origin.mediaId, cache.metadata.episodeId)
}

/**
 * 片库里第 [episodeId] 集 [mediaId] 那一份从种子搬进来时它在种子里的完整路径 (照片库索引, 见 [MediaLibraryIndexEntry.pathInTorrent]);
 * 片库里没有这一份、不是从种子搬来的为 `null`: 当外面放进片库的, 不认是种子里的哪个文件
 */
suspend fun MediaDownloadManager.libraryPathInTorrentOf(mediaId: String, episodeId: String): String? {
    for (storage in storages.filterIsInstance<LibraryMediaCacheStorage>()) {
        val copy = storage.listFlow.first().firstOrNull { it.origin.mediaId == mediaId && it.metadata.episodeId == episodeId } ?: continue
        return storage.publishedEntry(mediaId, copy.metadata)?.pathInTorrent
    }
    return null
}
