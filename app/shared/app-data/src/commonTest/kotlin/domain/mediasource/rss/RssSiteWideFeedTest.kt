/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.rss

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * RSS 源的全站最新列表地址 ([rssSiteWideFeedUrlOf]): 关键词单独占一个查询参数的整个去掉 (有的站不认空的 `q=`), 别的换成空串.
 */
class RssSiteWideFeedTest {
    @Test
    fun `a keyword that is a whole query parameter is dropped`() {
        assertEquals("https://example.org/rss/magnets.xml", rssSiteWideFeedUrlOf("https://example.org/rss/magnets.xml?q={keyword}"))
        assertEquals("https://example.org/rss.xml?sort=2", rssSiteWideFeedUrlOf("https://example.org/rss.xml?keyword={keyword}&sort=2"))
        assertEquals("https://example.org/rss.xml?sort=2&page=1", rssSiteWideFeedUrlOf("https://example.org/rss.xml?sort=2&q={keyword}&page={page}"))
    }

    @Test
    fun `a keyword inside the path or another value becomes empty`() {
        assertEquals("https://example.org/search//rss", rssSiteWideFeedUrlOf("https://example.org/search/{keyword}/rss"))
        assertEquals("https://example.org/rss?q=tag-", rssSiteWideFeedUrlOf("https://example.org/rss?q=tag-{keyword}"))
    }

    @Test
    fun `a search url without a keyword has no site-wide feed`() {
        assertNull(rssSiteWideFeedUrlOf("https://example.org/rss.xml"))
    }
}
