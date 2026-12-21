/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

@file:OptIn(UnsafeEpisodeSessionApi::class)

package me.him188.ani.app.domain.player.extension

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.him188.ani.app.domain.episode.EpisodeFetchSelectPlayState
import me.him188.ani.app.domain.episode.EpisodePlayerTestSuite
import me.him188.ani.app.domain.episode.UnsafeEpisodeSessionApi
import me.him188.ani.app.domain.episode.mediaFetchSessionFlow
import me.him188.ani.app.domain.episode.mediaSelectorFlow
import me.him188.ani.app.domain.media.player.data.MediaDataProvider
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.coroutines.childScope
import org.openani.mediamp.source.MediaData
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * @see BareMagnetSwapExtension
 */
class BareMagnetSwapExtensionTest : AbstractPlayerExtensionTest() {
    private val hash = "74f7e24af5c173a7a48f5fa49efe37569a56007a"

    /** BT 资源一直在取种子信息: 解析不完 */
    private object GettingTorrentInfo : MediaResolver {
        override fun supports(media: Media): Boolean = true
        override suspend fun resolve(media: Media, episode: EpisodeMetadata): MediaDataProvider<MediaData> = awaitCancellation()
    }

    private class Case(val scope: CoroutineScope, val suite: EpisodePlayerTestSuite, val state: EpisodeFetchSelectPlayState)

    private fun TestScope.createCase(sources: (EpisodePlayerTestSuite) -> Unit): Case {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val testScope = this.childScope()
        val suite = EpisodePlayerTestSuite(this, testScope)
        suite.registerComponent<MediaResolver> { GettingTorrentInfo }
        sources(suite)
        val state = suite.createState(listOf(BareMagnetSwapExtension))
        state.onUIReady()
        state.mediaFetchSessionFlow.filterNotNull().flatMapLatest { it.cumulativeResults }.launchIn(testScope)
        return Case(testScope, suite, state)
    }

    private fun EpisodePlayerTestSuite.bt(sourceId: String, download: ResourceLocation) =
        mediaSelectorTestBuilder.createMedia(sourceId, kind = MediaSourceKind.BitTorrent).copy(download = download)

    @Test
    fun `a bare magnet still getting the torrent info is swapped once another site answers the same torrent with a torrent file`() = runTest {
        lateinit var first: CompletableDeferred<List<Media>>
        lateinit var second: CompletableDeferred<List<Media>>
        val case = createCase { suite ->
            first = suite.mediaSelectorTestBuilder.delayedMediaSource("bt1", kind = MediaSourceKind.BitTorrent)
            second = suite.mediaSelectorTestBuilder.delayedMediaSource("bt2", kind = MediaSourceKind.BitTorrent)
        }
        val bare = case.suite.bt("bt1", ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$hash"))
        val file = case.suite.bt("bt2", ResourceLocation.HttpTorrentFile("https://example.com/Download/20261211/$hash.torrent"))
        first.complete(listOf(bare))
        advanceUntilIdle()
        val selector = case.state.mediaSelectorFlow.filterNotNull().first()
        selector.selectAutomatically(selector.filteredCandidatesMedia.first().single(), expectedSelection = null)
        advanceUntilIdle()
        assertEquals(bare.mediaId, selector.selected.value?.mediaId)
        // 别的站随后交回了同一个种子的种子文件: 当场换过去
        second.complete(listOf(file))
        advanceUntilIdle()
        assertEquals(file.mediaId, selector.selected.value?.mediaId)
        case.scope.cancel()
    }

    @Test
    fun `a bare magnet with nothing better keeps waiting`() = runTest {
        lateinit var first: CompletableDeferred<List<Media>>
        lateinit var second: CompletableDeferred<List<Media>>
        val case = createCase { suite ->
            first = suite.mediaSelectorTestBuilder.delayedMediaSource("bt1", kind = MediaSourceKind.BitTorrent)
            second = suite.mediaSelectorTestBuilder.delayedMediaSource("bt2", kind = MediaSourceKind.BitTorrent)
        }
        val bare = case.suite.bt("bt1", ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$hash"))
        // 另一个站也只有裸磁力, 还有别的种子
        val alsoBare = case.suite.bt("bt2", ResourceLocation.MagnetLink("magnet:?xt=urn:btih:$hash&dn=x"))
        val otherTorrent = case.suite.bt("bt2", ResourceLocation.HttpTorrentFile("https://example.com/Download/20261211/${"1".repeat(40)}.torrent")).copy(mediaId = "bt2.2")
        first.complete(listOf(bare))
        advanceUntilIdle()
        val selector = case.state.mediaSelectorFlow.filterNotNull().first()
        selector.selectAutomatically(selector.filteredCandidatesMedia.first().single(), expectedSelection = null)
        second.complete(listOf(alsoBare, otherTorrent))
        advanceUntilIdle()
        assertEquals(bare.mediaId, selector.selected.value?.mediaId)
        case.scope.cancel()
    }
}
