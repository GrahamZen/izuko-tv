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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Web 控制台缓存列表的 id ([RemoteCacheIds]): 照完整身份认那一份, 展示用的 cacheId 撞了的两份各是各的. */
class RemoteCacheIdsTest {
    /** 一份缓存: 完整身份 + 展示用的 cacheId */
    private data class Copy(val key: MediaCacheKey, val cacheId: String)

    private val manual = Copy(MediaCacheKey("dmhy.1", "100", "1000"), "Title-42")
    private val subscribed = Copy(MediaCacheKey("mikan.9", "100", "1000"), "Title-42")
    private val other = Copy(MediaCacheKey("dmhy.2", "100", "1001"), "Title-43")
    private val all = listOf(manual, subscribed, other)

    private fun resolve(vararg ids: String) = RemoteCacheIds.resolve(ids.toSet(), all) { it.key }

    @Test
    fun `a token carries the full identity and has no comma`() {
        val key = MediaCacheKey("web:https://example.org/a,b?x=1", "100", "1000")
        val id = RemoteCacheIds.of(key)
        assertFalse(',' in id, "多选用逗号连起来")
        assertEquals(key, RemoteCacheIds.keyOf(id))
    }

    @Test
    fun `an id that is not a token picks nothing`() {
        assertNull(RemoteCacheIds.keyOf("Title-42"))
        assertNull(RemoteCacheIds.keyOf("~not base64!"))
        assertEquals(emptyList(), resolve("Title-43"))
    }

    @Test
    fun `two copies sharing a cache id are told apart by their tokens`() {
        assertEquals(listOf(subscribed), resolve(RemoteCacheIds.of(subscribed.key)))
        assertEquals(listOf(manual, other), resolve(RemoteCacheIds.of(manual.key), RemoteCacheIds.of(other.key)))
    }

    @Test
    fun `a token for a copy that is gone picks nothing`() {
        assertEquals(emptyList(), resolve(RemoteCacheIds.of(MediaCacheKey("gone", "100", "1000"))))
    }
}
