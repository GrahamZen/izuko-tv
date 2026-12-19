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
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * 控制台缓存页只数集 ([remoteEpisodeCount], [remoteEpisodeTally]): 同一部同一集的几份算一集, 下好了 = 这一集有一份下好了.
 */
class RemoteCacheEpisodesTest {
    private class Copy(val key: MediaCacheKey, val done: Boolean)

    private val ep5Old = Copy(MediaCacheKey("mikan.5", "634708", "1005"), done = true)
    private val ep5New = Copy(MediaCacheKey("web.5", "634708", "1005"), done = false)
    private val ep7 = Copy(MediaCacheKey("mikan.7", "634708", "1007"), done = true)
    private val otherWork = Copy(MediaCacheKey("mikan.x", "100", "1005"), done = true)

    @Test
    fun `two copies of one episode count as one episode`() {
        assertEquals(2, remoteEpisodeCount(listOf(ep5Old, ep5New, ep7)) { it.key })
    }

    @Test
    fun `the same episode id in another work is another episode`() {
        assertEquals(2, remoteEpisodeCount(listOf(ep5Old, otherWork)) { it.key })
        assertNotEquals(remoteEpisodeId(ep5Old.key), remoteEpisodeId(otherWork.key))
        assertEquals(remoteEpisodeId(ep5Old.key), remoteEpisodeId(ep5New.key))
    }

    @Test
    fun `an episode counts as finished when one of its copies is finished`() {
        val tally = remoteEpisodeTally(listOf(ep5Old, ep5New, ep7), { it.key }) { it.done }
        assertEquals(2, tally.episodes)
        assertEquals(2, tally.done)
        val unfinished = remoteEpisodeTally(listOf(ep5New, ep7), { it.key }) { it.done }
        assertEquals(1, unfinished.done)
    }

    /** 网页那一层: 整部删除的确认照集数写, 多选删除的确认把选中的几份照集数数 */
    @Test
    fun `the cache page confirms deletions in episodes`() {
        val page = renderRemoteControlPage(initialTab = "cache", searchFormHtml = "", requestSectionHtml = "")
        assertContains(page, "'\" data-count=\"' + g.episodes + '\"'")
        assertContains(page, "confirm(o.ask(ids.length, ids))")
    }
}
