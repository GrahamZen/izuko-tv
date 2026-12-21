/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.episode

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.data.models.preference.VideoScaffoldConfig
import me.him188.ani.app.domain.media.TestMediaList
import me.him188.ani.app.domain.media.hls.HlsPlaybackOptions
import me.him188.ani.app.domain.media.hls.HlsPlaybackPreparer
import me.him188.ani.app.domain.media.hls.HlsPlaybackPreparerResult
import me.him188.ani.app.domain.media.player.data.MediaDataProvider
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.app.domain.media.resolver.MediaResolver
import me.him188.ani.app.domain.mediasource.instance.GetMediaSourceInstancesUseCase
import me.him188.ani.app.domain.mediasource.instance.MediaSourceInstance
import me.him188.ani.app.domain.settings.GetVideoScaffoldConfigUseCase
import me.him188.ani.app.videoplayer.link.PlayerMediaSwap
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.Media
import org.koin.core.Koin
import org.koin.dsl.module
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.PlaybackErrorCode
import org.openani.mediamp.PlaybackException
import org.openani.mediamp.source.MediaExtraFiles
import org.openani.mediamp.source.UriMediaData
import org.openani.mediamp.test.TestMediampPlayer
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [PlayerSession.loadMedia] 换视频时告诉平台 ([PlayerMediaSwap]): 停下旧的之前说一声, 装好、没装成、被取消了都再说一声.
 * iOS 的系统小窗靠这个留着不关: 少说了开头小窗会关, 少说了结尾小窗一直停在转圈.
 */
class PlayerSessionMediaSwapTest {
    private val episode = EpisodeMetadata(title = "EP1", ep = EpisodeSort(1), sort = EpisodeSort(1))
    private val events = mutableListOf<String>()

    @AfterTest
    fun tearDown() {
        PlayerMediaSwap.listener = null
    }

    @Test
    fun `reload tells before the old media is stopped and after the new one is open`() = runTest {
        val session = createPlayerSession()
        session.loadMedia(TestMediaList.first(), episode)
        events.clear()

        session.loadMedia(TestMediaList.first(), episode)

        assertEquals(listOf("begin Ready", "end Ready"), events)
    }

    @Test
    fun `tells the end when the new media fails to open`() = runTest {
        val session = createPlayerSession()
        session.loadMedia(TestMediaList.first(), episode)
        events.clear()
        (session.player as TestMediampPlayer).openBehavior =
            TestMediampPlayer.OpenBehavior.Fail(PlaybackException(PlaybackErrorCode.INTERNAL, "cannot open"))

        session.loadMedia(TestMediaList.first(), episode)

        assertEquals("begin Ready", events.first())
        assertEquals("end Idle", events.last())
        assertEquals(2, events.size)
    }

    @Test
    fun `tells the end when loading is cancelled halfway`() = runTest {
        val session = createPlayerSession()
        session.loadMedia(TestMediaList.first(), episode)
        events.clear()
        (session.player as TestMediampPlayer).openBehavior = TestMediampPlayer.OpenBehavior.Hold()

        val loading = launch { session.loadMedia(TestMediaList.first(), episode) }
        advanceUntilIdle()
        assertEquals(listOf("begin Ready"), events)
        loading.cancel()
        advanceUntilIdle()

        assertEquals(2, events.size)
        assertEquals("end", events.last().substringBefore(' '))
    }

    @Test
    fun `stopping without loading another does not begin a swap`() = runTest {
        val session = createPlayerSession()
        session.loadMedia(TestMediaList.first(), episode)
        events.clear()

        session.stopPlayback()
        session.loadMedia(null, episode)

        assertEquals(emptyList(), events.filter { it.startsWith("begin") })
    }

    private fun TestScope.createPlayerSession(): PlayerSession {
        val koin = Koin()
        koin.loadModules(
            listOf(
                module {
                    single<MediaResolver> { StaticMediaResolver(UriMediaData("https://example.com/video.mp4", emptyMap())) }
                    single<GetVideoScaffoldConfigUseCase> {
                        GetVideoScaffoldConfigUseCase { flowOf(VideoScaffoldConfig.AllDisabled) }
                    }
                    single<GetMediaSourceInstancesUseCase> {
                        object : GetMediaSourceInstancesUseCase {
                            override fun invoke(): Flow<List<MediaSourceInstance>> = flowOf(emptyList())
                        }
                    }
                    single<HlsPlaybackPreparer> { UnusedHlsPlaybackPreparer }
                },
            ),
        )
        val player = TestMediampPlayer(StandardTestDispatcher(testScheduler))
        PlayerMediaSwap.listener = object : PlayerMediaSwap.Listener {
            override fun onBegin(player: Any) = record("begin", player)
            override fun onEnd(player: Any) = record("end", player)

            private fun record(event: String, player: Any) {
                val status = (player as MediampPlayer).state.value.mediaStatus
                events += "$event " + if (status == MediaStatus.Ready) "Ready" else if (status == MediaStatus.Idle) "Idle" else "Other"
            }
        }
        return PlayerSession(player, koin, backgroundScope, mainDispatcher = EmptyCoroutineContext)
    }

    private class StaticMediaResolver(
        private val data: UriMediaData,
    ) : MediaResolver {
        override fun supports(media: Media): Boolean = true

        override suspend fun resolve(media: Media, episode: EpisodeMetadata): MediaDataProvider<*> {
            return object : MediaDataProvider<UriMediaData> {
                override val extraFiles: MediaExtraFiles = MediaExtraFiles.EMPTY

                override suspend fun open(scopeForCleanup: CoroutineScope): UriMediaData = data
            }
        }
    }

    private object UnusedHlsPlaybackPreparer : HlsPlaybackPreparer {
        override suspend fun prepare(
            data: UriMediaData,
            options: HlsPlaybackOptions,
            startPositionHintMillis: Long?,
        ): HlsPlaybackPreparerResult = error("HLS preparation is off in these tests")
    }
}
