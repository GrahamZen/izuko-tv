/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.app.domain.mediasource.rss.RssMediaSource
import me.him188.ani.app.domain.mediasource.rss.RssMediaSourceArguments
import me.him188.ani.app.domain.mediasource.rss.RssSearchConfig
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.TestHttpMediaSource
import me.him188.ani.datasources.api.source.serializeArguments
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SiteOfSourceTest {
    private fun rss(id: String, searchUrl: String) = createTestMediaSourceInstance(
        TestHttpMediaSource(mediaSourceId = id),
        factoryId = RssMediaSource.FactoryId,
        config = MediaSourceConfig(
            serializedArguments = MediaSourceConfig.serializeArguments(
                RssMediaSourceArguments.serializer(),
                RssMediaSourceArguments(name = id, description = "", iconUrl = "", searchConfig = RssSearchConfig(searchUrl = searchUrl)),
            ),
        ),
    )

    @Test
    fun `two sources configured on the same site share it`() {
        assertEquals("nyaa.land", siteOf(rss("a", "https://nyaa.land/?page=rss&q={keyword}")))
        assertEquals("nyaa.land", siteOf(rss("b", "https://NYAA.land/?page=rss&q={keyword}&c=1_3")))
    }

    @Test
    fun `built in sources use their website`() {
        val mikan = createTestMediaSourceInstance(
            TestHttpMediaSource(mediaSourceId = "mikan", info = MediaSourceInfo(displayName = "蜜柑", websiteUrl = "https://mikanani.me")),
        )
        assertEquals("mikanani.me", siteOf(mikan))
    }

    @Test
    fun `a source without an address is its own site`() {
        assertEquals("plain", siteOf(createTestMediaSourceInstance(TestHttpMediaSource(mediaSourceId = "plain"))))
        assertEquals("broken", siteOf(rss("broken", "{keyword}")))
    }

    @Test
    fun `hosts are read through templates and credentials`() {
        assertEquals("example.com", hostOf("https://example.com/search/{keyword}/"))
        assertEquals("example.com", hostOf("https://user:pass@example.com:8080/a"))
        assertNull(hostOf("not a url"))
    }
}
