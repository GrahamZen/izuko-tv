/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.comment

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 发出评论后让那一集正在用的评论分页源失效, 列表重拉. 对象是进程里共用的, 每条测试用自己的分集号. */
class EpisodeCommentsRefreshTest {
    private class Source : PagingSource<Int, Int>() {
        override fun getRefreshKey(state: PagingState<Int, Int>): Int? = null
        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Int> = LoadResult.Page(emptyList(), null, null)
    }

    @Test
    fun `invalidates the sources of that episode only`() {
        val a = Source()
        val b = Source()
        val other = Source()
        EpisodeCommentsRefresh.track(9_000_001, a)
        EpisodeCommentsRefresh.track(9_000_001, b)
        EpisodeCommentsRefresh.track(9_000_002, other)

        EpisodeCommentsRefresh.invalidate(9_000_001)

        assertTrue(a.invalid)
        assertTrue(b.invalid)
        assertFalse(other.invalid)
    }

    @Test
    fun `keeps only the latest few sources of an episode`() {
        val sources = List(6) { Source() }
        sources.forEach { EpisodeCommentsRefresh.track(9_000_003, it) }

        EpisodeCommentsRefresh.invalidate(9_000_003)

        assertFalse(sources[0].invalid)
        assertFalse(sources[1].invalid)
        assertTrue(sources.drop(2).all { it.invalid })
    }
}
