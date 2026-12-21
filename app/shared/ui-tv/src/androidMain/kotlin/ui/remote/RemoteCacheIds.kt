/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import me.him188.ani.app.domain.media.cache.MediaCacheKey
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Web 控制台「缓存」里一集的 id (列表的 `cid`; 点播、暂停 / 继续、删除、多选回传的就是它): 这一份的完整身份 ([MediaCacheKey]: 资源 + 作品 + 分集)
 * 编成的令牌. 展示用的 cacheId 是名字加散列, 两份不同的下载会撞上同一个 (手动缓存的一份、订阅的一份); 控制台选、确认、交接、删全程照令牌认那一份.
 *
 * 令牌以 [PREFIX] 开头, 后面是 URL 安全的 Base64, 不含逗号 (多选用逗号连起来). 不是令牌的 id 一份都不认.
 */
@OptIn(ExperimentalEncodingApi::class)
internal object RemoteCacheIds {
    private const val PREFIX = "~"
    private const val SEPARATOR = '\u0000'

    fun of(key: MediaCacheKey): String =
        PREFIX + Base64.UrlSafe.encode(listOf(key.mediaId, key.subjectId, key.episodeId).joinToString(SEPARATOR.toString()).encodeToByteArray())

    /** [id] 是令牌时解出完整身份; 不是令牌或解不出来为 null */
    fun keyOf(id: String): MediaCacheKey? {
        if (!id.startsWith(PREFIX)) return null
        val parts = runCatching { Base64.UrlSafe.decode(id.substring(PREFIX.length)).decodeToString() }.getOrNull()?.split(SEPARATOR) ?: return null
        return if (parts.size == 3) MediaCacheKey(parts[0], parts[1], parts[2]) else null
    }

    /** 网页给的 [ids] 在 [items] 里认出是哪几份: 照令牌里的完整身份认, 不是令牌的不认 */
    fun <T> resolve(ids: Set<String>, items: List<T>, key: (T) -> MediaCacheKey): List<T> {
        val wanted = ids.mapNotNullTo(HashSet()) { keyOf(it) }
        return items.filter { key(it) in wanted }.distinctBy(key)
    }
}
