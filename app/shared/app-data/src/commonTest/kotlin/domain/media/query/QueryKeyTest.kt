/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import me.him188.ani.app.domain.media.continuation.WebSourceLineage
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.source.MediaFetchRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class QueryKeyTest {
    private fun episodes(count: Int, from: Int = 1) = (from until from + count).map {
        MediaFetchRequest.Episode(episodeId = "${1000 + it}", sort = EpisodeSort(it))
    }

    private fun request(
        names: List<String> = listOf("葬送的芙莉莲"),
        episode: Int = 2,
        episodes: List<MediaFetchRequest.Episode> = episodes(12),
        fallback: List<String> = emptyList(),
    ) = MediaFetchRequest(
        subjectId = "400602",
        episodeId = "${1000 + episode}",
        subjectNames = names,
        episodeSort = EpisodeSort(episode),
        episodeName = "",
        episodes = episodes,
        fallbackSearchKeywords = fallback,
    )

    private fun search(request: MediaFetchRequest, urgency: Urgency = Urgency.Periodic, source: String = "dmhy") =
        Query(source, QueryWhat.Search(request), fetchedAfter = 0, urgency = urgency)

    @Test
    fun `the same search from anyone is one query`() {
        // 回前台的与打开下载的: 档不同、要的时刻不同, 照样是同一个查询
        assertEquals(search(request(), Urgency.Event).key, search(request(), Urgency.Interactive).key)
        assertEquals(search(request()).key, Query("dmhy", QueryWhat.Search(request()), fetchedAfter = 5_000, urgency = Urgency.Bulk).key)
    }

    @Test
    fun `another set of search names or another scope is another query`() {
        val base = search(request()).key
        // 用户为这部改过的搜索名
        assertNotEquals(base, search(request(names = listOf("フリーレン"))).key)
        assertNotEquals(base, search(request(fallback = listOf("葬送的芙莉蓮"))).key)
        // 另一个源
        assertNotEquals(base, search(request(), source = "mikan").key)
        // 整部与第几集: 长番 (分集多于整部的上限) 按集查
        val long = request(episodes = episodes(1500))
        assertNotEquals(base, search(long).key)
        assertNotEquals(search(long).key, search(request(episode = 3, episodes = episodes(1500))).key)
    }

    @Test
    fun `a changed episode list keeps the key and is written on the result`() {
        // 新的一集开播, 分集列表多了一集: 还是同一个查询
        val before = request(episodes = episodes(12))
        val after = request(episodes = episodes(13))
        assertEquals(search(before).key, search(after).key)
        assertNotEquals(episodesDigestOf(before), episodesDigestOf(after))
        // 整部范围下第几集不进键 (整部的结果各集都有)
        assertEquals(search(request(episode = 2)).key, search(request(episode = 5)).key)
    }

    @Test
    fun `locations are keyed by the place`() {
        val page = WebSourceLineage("girigiri", "葬送的芙莉莲", "线路1", subjectUrl = "https://example.com/a")
        val other = page.copy(channel = "线路2")
        fun location(lineage: WebSourceLineage) = Query("girigiri", QueryWhat.Location(lineage, request()), 0, Urgency.Periodic).key
        assertEquals(location(page), location(page.copy(subjectUrl = "https://example.com/b")))
        assertNotEquals(location(page), location(other))
        assertEquals(QueryKey("dmhy", "latest"), Query("dmhy", QueryWhat.Latest, 0, Urgency.Periodic).key)
    }

    @Test
    fun `the digest is stable`() {
        assertEquals("cbf29ce484222325", stableDigest(""))
        assertEquals("af63dc4c8601ec8c", stableDigest("a"))
    }
}
