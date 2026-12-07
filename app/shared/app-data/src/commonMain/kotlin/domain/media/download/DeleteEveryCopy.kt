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
import me.him188.ani.app.domain.media.cache.mediaCacheKey
import me.him188.ani.app.domain.media.cache.storage.MediaCacheStorage

/**
 * 删掉下载列表里的一行: [listedIn] 里列出的 [cache], 加上别的存储里同一集同一资源的记录.
 *
 * 列表按 `cacheId` 去重 ([MediaDownloadManager.downloads]), 一行背后可能不止一条: 片库认下了一份、原缓存还没删掉时两边各有一条
 * (原缓存删不动、在播的番要播完才删, 见 MediaLibraryPublisher). 只删列出的那条的话, 藏在后面的那条接着显示成同一行, 看起来是没删掉.
 * 先删列出的那条, 再删别的存储里的; 别的存储里没有这一集这个资源时不去碰它 (BT 存储删除要拿它的锁).
 *
 * @param listedIn `null` = 还没列出来, 每个存储都按同一集同一资源删
 * @return 删掉了至少一条
 */
internal suspend fun deleteEveryCopy(storages: List<MediaCacheStorage>, cache: MediaCache, listedIn: MediaCacheStorage?): Boolean {
    var deleted = listedIn?.delete(cache) == true
    val key = cache.mediaCacheKey
    val sameRecord: (MediaCache) -> Boolean = { it === cache || it.mediaCacheKey == key }
    for (storage in storages) {
        if (storage === listedIn) continue
        if (storage.listFlow.first().none(sameRecord)) continue
        if (storage.deleteFirst(sameRecord)) deleted = true
    }
    return deleted
}
