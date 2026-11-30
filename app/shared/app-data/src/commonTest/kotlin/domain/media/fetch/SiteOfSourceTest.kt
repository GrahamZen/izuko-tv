/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.fetch

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.KSerializer
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchArguments
import me.him188.ani.app.domain.mediasource.clouddrive.CloudDriveShareSearchMediaSource
import me.him188.ani.app.domain.mediasource.clouddrive.DriveShareSearchConfig
import me.him188.ani.app.domain.mediasource.directapi.DirectApiConfig
import me.him188.ani.app.domain.mediasource.directapi.DirectApiMediaSource
import me.him188.ani.app.domain.mediasource.directapi.DirectApiMediaSourceArguments
import me.him188.ani.app.domain.mediasource.instance.createTestMediaSourceInstance
import me.him188.ani.app.domain.mediasource.jsonapi.JsonApiMediaSource
import me.him188.ani.app.domain.mediasource.jsonapi.JsonApiMediaSourceArguments
import me.him188.ani.app.domain.mediasource.jsonapi.SampleSite
import me.him188.ani.app.domain.mediasource.rss.RssMediaSource
import me.him188.ani.app.domain.mediasource.rss.RssMediaSourceArguments
import me.him188.ani.app.domain.mediasource.rss.RssSearchConfig
import me.him188.ani.app.domain.mediasource.rule.RuleConfig
import me.him188.ani.app.domain.mediasource.rule.RuleMediaSource
import me.him188.ani.app.domain.mediasource.rule.RuleMediaSourceArguments
import me.him188.ani.app.domain.mediasource.web.SelectorMediaSource
import me.him188.ani.app.domain.mediasource.web.SelectorMediaSourceArguments
import me.him188.ani.app.domain.mediasource.web.SelectorSearchConfig
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.TestHttpMediaSource
import me.him188.ani.datasources.api.source.serializeArguments
import me.him188.ani.datasources.jellyfin.JellyfinMediaSource
import me.him188.ani.utils.ktor.asScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SiteOfSourceTest {
    private fun rss(id: String, searchUrl: String) = configured(
        id, RssMediaSource.FactoryId, RssMediaSourceArguments.serializer(),
        RssMediaSourceArguments(name = id, description = "", iconUrl = "", searchConfig = RssSearchConfig(searchUrl = searchUrl)),
    )

    private fun <A> configured(id: String, factoryId: FactoryId, serializer: KSerializer<A>, arguments: A) = createTestMediaSourceInstance(
        TestHttpMediaSource(mediaSourceId = id),
        factoryId = factoryId,
        config = MediaSourceConfig(serializedArguments = MediaSourceConfig.serializeArguments(serializer, arguments)),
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
    fun `each kind of configured source is read from its own address`() {
        val selector = configured(
            "selector", SelectorMediaSource.FactoryId, SelectorMediaSourceArguments.serializer(),
            SelectorMediaSourceArguments.Default.copy(searchConfig = SelectorSearchConfig(searchUrl = "https://www.selector.test/search?wd={keyword}")),
        )
        assertEquals("www.selector.test", siteOf(selector))
        val rule = configured(
            "rule", RuleMediaSource.FactoryId, RuleMediaSourceArguments.serializer(),
            RuleMediaSourceArguments.Default.copy(rule = RuleConfig(baseUrl = "https://rule.test")),
        )
        assertEquals("rule.test", siteOf(rule))
        val json = configured(
            "json", JsonApiMediaSource.FactoryId, JsonApiMediaSourceArguments.serializer(),
            JsonApiMediaSourceArguments.Default.copy(searchConfig = SampleSite.config),
        )
        assertEquals("api.example.com", siteOf(json))
        val direct = configured(
            "direct", DirectApiMediaSource.FactoryId, DirectApiMediaSourceArguments.serializer(),
            DirectApiMediaSourceArguments.Default.copy(config = DirectApiConfig(baseUrl = "https://direct.test/api")),
        )
        assertEquals("direct.test", siteOf(direct))
    }

    @Test
    fun `share search sources are the site they search and have none with only fixed shares`() {
        fun shareSearch(id: String, searchUrl: String) = configured(
            id, CloudDriveShareSearchMediaSource.FactoryId, CloudDriveShareSearchArguments.serializer(),
            CloudDriveShareSearchArguments(name = id, drive = "pan", config = DriveShareSearchConfig(searchUrl = searchUrl)),
        )
        assertEquals("pan-search.test", siteOf(shareSearch("a", "https://pan-search.test/api.php/provide/vod?ac=detail&wd={keyword}")))
        assertEquals("pan-search.test", siteOf(shareSearch("b", "https://pan-search.test/search?q={keyword}")))
        // 只查固定分享: 查的是网盘, 同网盘源
        assertNull(siteOf(shareSearch("c", "")))
    }

    @Test
    fun `the built in site-wide address and an rss source on the same site share it`() {
        val builtIn = createTestMediaSourceInstance(
            TestHttpMediaSource(mediaSourceId = "dmhy", info = MediaSourceInfo(displayName = "動漫花園", websiteUrl = "https://share.dmhy.org")),
        )
        assertEquals(siteOf(rss("rss-dmhy", "https://share.dmhy.org/topics/rss/rss.xml?keyword={keyword}")), siteOf(builtIn))
    }

    @Test
    fun `own media servers have no site`() {
        val client = HttpClient(MockEngine { respondError(HttpStatusCode.NotFound) }).asScopedHttpClient()
        val jellyfin = JellyfinMediaSource(MediaSourceConfig(arguments = mapOf("baseUrl" to "https://jellyfin.home.test")), client)
        assertNull(siteOf(createTestMediaSourceInstance(jellyfin)))
    }

    @Test
    fun `local caches have no site`() {
        assertNull(siteOf(createTestMediaSourceInstance(TestHttpMediaSource(mediaSourceId = "local-file-system", kind = MediaSourceKind.LocalCache))))
    }

    @Test
    fun `hosts are read through templates and credentials`() {
        assertEquals("example.com", hostOf("https://example.com/search/{keyword}/"))
        assertEquals("example.com", hostOf("https://user:pass@example.com:8080/a"))
        assertNull(hostOf("not a url"))
    }
}
