/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.mediasource.codec

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.fetch.MediaFetcher
import me.him188.ani.app.domain.media.fetch.MediaSourceManager
import me.him188.ani.app.domain.media.selector.MediaSelectorSourceTiers
import me.him188.ani.app.domain.mediasource.MediaSourceTags
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.mediasource.instance.MediaSourceSave
import me.him188.ani.datasources.api.matcher.MediaSourceWebVideoMatcherLoader
import me.him188.ani.datasources.api.source.FactoryId
import me.him188.ani.datasources.api.source.MediaSource
import me.him188.ani.datasources.api.source.MediaSourceConfig
import me.him188.ani.datasources.api.source.MediaSourceFactory
import me.him188.ani.datasources.api.source.MediaSourceInfo
import me.him188.ani.utils.ktor.ScopedHttpClient
import kotlin.test.Test
import kotlin.test.assertEquals

/** [MediaSourceImporter.import]: 认不出的、导出的配置、部分导不进、规则地址下载失败. 解析的几种形状见 MediaSourceImporterParseTest. */
class MediaSourceImporterTest {
    private val codec = createTestMediaSourceCodecManager()

    private fun rss(name: String) = """{"factoryId":"rss","version":1,"arguments":{"name":"$name","description":"","iconUrl":""}}"""

    private fun importer(sources: RecordingSources, download: suspend (String) -> String = { error("not used") }) =
        MediaSourceImporter(sources, codec, download)

    @Test
    fun `text that is neither rules nor exported json is not recognized`() = runTest {
        assertEquals(MediaSourceImportResult.NotRecognized, importer(RecordingSources()).import("hello"))
    }

    @Test
    fun `exported sources are added as local sources`() = runTest {
        val sources = RecordingSources()
        val result = importer(sources).import("""{"mediaSources":[${rss("A")},${rss("B")}]}""")
        assertEquals(MediaSourceImportResult.Done(2, emptyList()), result)
        assertEquals(listOf(FactoryId("rss"), FactoryId("rss")), sources.saves.map { it.factoryId })
    }

    @Test
    fun `tags of an imported source are kept`() = runTest {
        val sources = RecordingSources()
        val tagged = rss("A").dropLast(1) + ""","tags":["${MediaSourceTags.HLS_ADS}"]}"""
        importer(sources).import("[$tagged,${rss("B")}]")
        assertEquals(listOf(listOf(MediaSourceTags.HLS_ADS), emptyList()), sources.saves.map { it.config.tags })
    }

    @Test
    fun `unknown types are reported and the rest are still added`() = runTest {
        val sources = RecordingSources()
        val unknown = """{"factoryId":"unknown","version":1,"arguments":{}}"""
        val result = importer(sources).import("[${rss("A")},$unknown]")
        assertEquals(MediaSourceImportResult.Done(1, listOf(MediaSourceImportFailure.UnsupportedType("unknown"))), result)
    }

    @Test
    fun `a rule address that fails to download is reported`() = runTest {
        val result = importer(RecordingSources()) { error("offline") }.import("https://example.com/rules.json")
        assertEquals(MediaSourceImportResult.Done(0, listOf(MediaSourceImportFailure.Other("下载失败: offline"))), result)
    }

    private class RssFactory : MediaSourceFactory {
        override val factoryId: FactoryId = FactoryId("rss")
        override val allowMultipleInstances: Boolean get() = true
        override val info: MediaSourceInfo = MediaSourceInfo("RSS")
        override fun create(mediaSourceId: String, config: MediaSourceConfig, client: ScopedHttpClient): MediaSource = error("not used")
    }

    private class RecordingSources : MediaSourceManager {
        var saves: List<MediaSourceSave> = emptyList()

        override val allInstances: Flow<List<MediaSourceInstance>> = flowOf(emptyList())
        override val allFactories: List<MediaSourceFactory> = listOf(RssFactory())
        override val allFactoryIds: List<FactoryId> = allFactories.map { it.factoryId }
        override val mediaFetcher: Flow<MediaFetcher> = flowOf()
        override val webVideoMatcherLoader = MediaSourceWebVideoMatcherLoader(flowOf(emptyList()))
        override fun instanceConfigFlow(instanceId: String): Flow<MediaSourceConfig?> = flowOf(null)
        override fun mediaSourceTiersFlow() = flowOf(MediaSelectorSourceTiers.Empty)
        override suspend fun addInstance(instanceId: String, mediaSourceId: String, factoryId: FactoryId, config: MediaSourceConfig) {
            saves = saves + MediaSourceSave(instanceId, mediaSourceId, factoryId, true, config)
        }

        override suspend fun getListBySubscriptionId(subscriptionId: String) = emptyList<MediaSourceSave>()
        override suspend fun partiallyReorderInstances(instanceIds: List<String>) {}
        override suspend fun updateConfig(instanceId: String, config: MediaSourceConfig): Boolean = true
        override suspend fun setEnabled(instanceId: String, enabled: Boolean) = error("not used")
        override suspend fun removeInstance(instanceId: String) {}
    }
}
