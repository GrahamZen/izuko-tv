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
import me.him188.ani.app.domain.media.cache.MediaCacheKey
import me.him188.ani.app.domain.media.cache.engine.TorrentMediaCacheEngine
import me.him188.ani.app.domain.media.cache.library.LibraryMediaCacheStorage
import me.him188.ani.app.domain.media.cache.library.libraryPathInTorrentOf
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.TorrentMediaCacheStorage

/**
 * 本机一份下载此刻取的种子里的文件 [path], 与这个文件是不是真下完了 [downloaded] (能完整播放; 下完以后还在做种、分享率没到的也算).
 * 换文件、认集、交付照它认「是不是这次要的那个文件、到手没有」, 见 [copyFileStateOf]
 */
data class CopyFileState(val path: String, val downloaded: Boolean)

/**
 * 本机 [key] 那一份此刻取的种子里的文件与它下完没有; 只读本机, 不联网:
 * - 由 BT 引擎下载的 (本机或 PikPak): 文件照它的记录 (换文件时当场改的那个; 还没挑出文件为 null); 下完照记录的完成标记 (下完且做种结束),
 *   或此刻列着的这一份缓存对象打开的正是这个文件、照下载进度报下完了 —— 记录刚改成新文件、列着的还是开着旧文件的那个对象时不算新文件下完;
 * - 片库里的: 文件照搬进片库时记下的路径, 当然下完了; 没记路径的 (外面放进片库的) 认不出, 为 null;
 * - 非种子资源或本机没有这一份: null
 */
suspend fun MediaDownloadManager.copyFileStateOf(key: MediaCacheKey): CopyFileState? {
    for (storage in storages) {
        val cache = storage.listFlow.first().firstOrNull { it.mediaCacheKey == key } ?: continue
        val engine = storage.engine as? TorrentMediaCacheEngine
        return when {
            storage is LibraryMediaCacheStorage -> libraryPathInTorrentOf(key.mediaId, key.episodeId)?.let { CopyFileState(it, downloaded = true) }
            storage is TorrentMediaCacheStorage && engine != null -> engine.fileStateOf(cache)
            else -> null
        }
    }
    return null
}
