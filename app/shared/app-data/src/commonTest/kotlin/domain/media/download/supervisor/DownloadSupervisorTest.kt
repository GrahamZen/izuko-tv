/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download.supervisor

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import me.him188.ani.app.data.models.episode.EpisodeInfo
import me.him188.ani.app.data.models.subject.SplitSeason
import me.him188.ani.app.data.models.subject.SubjectInfo
import me.him188.ani.app.domain.media.TestMediaList
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.engine.MediaCacheEngineKey
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocation
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocations
import me.him188.ani.app.domain.media.cache.location.SelectedCacheLocationState
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.download.AddDownloadUseCase
import me.him188.ani.app.domain.media.download.DownloadTestCache
import me.him188.ani.app.domain.media.download.DownloadTestStorage
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.download.testMetadata
import me.him188.ani.datasources.api.CachedMedia
import me.him188.ani.datasources.api.DefaultMedia
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.EpisodeType
import me.him188.ani.datasources.api.Media
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.topic.ResourceLocation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.minutes

class DownloadSupervisorTest {
    private val subject = SubjectInfo.Empty.copy(subjectId = 1)
    private val episode = EpisodeInfo(episodeId = 2, type = EpisodeType.MainStory, sort = EpisodeSort(2))
    private val owner = DownloadOwner.Subscription(subjectId = 1, subscribedAtMillis = 100)
    private fun media(id: String, magnet: String? = null): DefaultMedia =
        TestMediaList.first().copy(mediaId = id, download = magnet?.let { ResourceLocation.MagnetLink(it) } ?: ResourceLocation.LocalFile("/$id"))

    private class Case(scope: TestScope, locations: MediaCacheLocations? = null) {
        val storage = DownloadTestStorage()
        val manager = MediaDownloadManager(listOf(storage), scope.backgroundScope)
        val records = MutableStateFlow<List<MediaCacheSave>>(emptyList())
        var creates = 0
        /** 建的时候出这个错 (不为 null 时) */
        var failure: (() -> Exception)? = null

        val supervisor = DownloadSupervisor(
            manager = manager,
            records = records,
            owners = DownloadOwners(DownloadOwnersTest.MemoryStore()),
            addDownload = object : AddDownloadUseCase {
                override suspend fun invoke(
                    subject: SubjectInfo,
                    episode: EpisodeInfo,
                    media: Media,
                    metadata: MediaCacheMetadata,
                    splitSeason: SplitSeason?,
                ): MediaCache {
                    creates++
                    failure?.let { throw it() }
                    return add(media, metadata)
                }
            },
            torrent = null,
            locations = locations,
            pausedForSpace = flowOf(emptySet()),
            scope = scope.backgroundScope,
            clock = { scope.testScheduler.currentTime },
            ioContext = EmptyCoroutineContext,
        )

        /** 一份缓存连同它的持久记录 */
        fun add(media: Media, metadata: MediaCacheMetadata): DownloadTestCache {
            val cache = DownloadTestCache(CachedMedia(media, storage.mediaSourceId, ResourceLocation.LocalFile("/cache/${media.mediaId}")), metadata)
            storage.listFlow.value += cache
            records.value += MediaCacheSave(media, metadata, MediaCacheEngineKey("test"))
            return cache
        }

        suspend fun copies(): List<SupervisedDownload> = supervisor.downloads.filterNotNull().first()
    }

    @Test
    fun `ensure creates once and gives the same copy again`() = runTest {
        val case = Case(this)
        val created = assertIs<EnsureResult.Created>(case.supervisor.ensure(owner, subject, episode, media("m1")))
        assertEquals(EnsureResult.Exists(created.cacheId, owner), case.supervisor.ensure(owner, subject, episode, media("m1")))
        assertEquals(1, case.creates)
    }

    @Test
    fun `a copy someone else made counts as there with its owner`() = runTest {
        val case = Case(this)
        val mine = case.add(media("m1"), testMetadata(episodeId = 2, subjectId = 1))
        runCurrent()
        assertEquals(EnsureResult.Exists(mine.cacheId, DownloadOwner.Other), case.supervisor.ensure(owner, subject, episode, media("m1")))
        assertEquals(0, case.creates)
        assertEquals(DownloadOwner.Other, case.copies().single().owner)
    }

    @Test
    fun `failed creations count up for the same resource`() = runTest {
        val case = Case(this)
        case.failure = { IllegalStateException("bad link") }
        for (attempt in 1..DownloadProblems.CREATE_ATTEMPTS) {
            assertEquals(EnsureResult.Failed("bad link", attempt), case.supervisor.ensure(owner, subject, episode, media("m1")))
        }
    }

    @Test
    fun `a missing copy is pending then unreadable while its record is kept then gone`() = runTest {
        val case = Case(this)
        val created = assertIs<EnsureResult.Created>(case.supervisor.ensure(owner, subject, episode, media("m1")))
        runCurrent()
        assertEquals(Presence.PRESENT, case.copies().single().presence)

        // 下载列表里一时没有 (刚接回来的盘、BT 还没恢复): 刚建时是 PENDING, 过了 SETTLE 记录还在就是 UNREADABLE
        case.storage.listFlow.value = emptyList()
        runCurrent()
        assertEquals(Presence.PENDING, case.copies().single().presence)
        advanceTimeBy(DownloadProblems.SETTLE + 1.minutes)
        runCurrent()
        assertEquals(Presence.UNREADABLE, case.copies().single().presence)

        // 记录也没了: 在下载管理里删的
        case.records.value = emptyList()
        advanceTimeBy(1.minutes)
        runCurrent()
        val gone = case.copies().single()
        assertEquals(created.cacheId, gone.cacheId)
        assertEquals(Presence.GONE, gone.presence)
        assertEquals(owner, gone.owner)
    }

    @Test
    fun `cancel keeps a finished copy and deletes an unfinished one`() = runTest {
        val case = Case(this)
        val finished = assertIs<EnsureResult.Created>(case.supervisor.ensure(owner, subject, episode, media("m1")))
        case.storage.listFlow.value.single().let { (it as DownloadTestCache).state.value = MediaCacheState.COMPLETED }
        val other = EpisodeInfo(episodeId = 3, type = EpisodeType.MainStory, sort = EpisodeSort(3))
        val running = assertIs<EnsureResult.Created>(case.supervisor.ensure(owner, subject, other, media("m3")))

        assertEquals(true, case.supervisor.cancel(finished.cacheId))
        assertEquals(true, case.supervisor.cancel(running.cacheId))
        assertEquals(listOf(finished.cacheId), case.storage.listFlow.value.map { it.cacheId })
        // 已经不在的当成功
        assertEquals(true, case.supervisor.cancel(running.cacheId))
        assertEquals(true, case.supervisor.delete("never-there"))
    }

    @Test
    fun `episodes of one torrent share a slot`() = runTest {
        val case = Case(this)
        val magnet = "magnet:?xt=urn:btih:" + "a".repeat(40)
        case.add(media("e1", magnet), testMetadata(episodeId = 1))
        case.add(media("e2", magnet), testMetadata(episodeId = 2))
        case.add(media("e3", "magnet:?xt=urn:btih:" + "b".repeat(40)), testMetadata(episodeId = 3))
        runCurrent()
        val slots = case.copies().associate { it.mediaId to it.slotKey }
        assertEquals(slots["e1"], slots["e2"])
        assertEquals(2, slots.values.toSet().size)
    }

    @Test
    fun `new downloads are held while the selected location cannot take them`() = runTest {
        val locations = FakeLocations()
        val case = Case(this, locations)
        runCurrent()
        assertEquals(null, case.supervisor.deviceHold.value)

        locations.state.value = SelectedCacheLocationState.NOT_CONNECTED
        runCurrent()
        assertEquals(DeviceHold.STORAGE, case.supervisor.deviceHold.value)
        assertEquals(EnsureResult.Held(DeviceHold.STORAGE), case.supervisor.ensure(owner, subject, episode, media("m1")))
        assertEquals(0, case.creates)
    }

    @Test
    fun `an io error while the location is gone holds instead of failing`() = runTest {
        val locations = FakeLocations()
        val case = Case(this, locations)
        // 建到一半盘拔了
        case.failure = {
            locations.state.value = SelectedCacheLocationState.NOT_CONNECTED
            IOException("disk removed")
        }
        assertEquals(EnsureResult.Held(DeviceHold.STORAGE), case.supervisor.ensure(owner, subject, episode, media("m1")))
    }

    /** 没有接着的盘 (新缓存放内部存储); [state] 是设置里选的位置现在怎样 */
    private class FakeLocations : MediaCacheLocations {
        val state = MutableStateFlow(SelectedCacheLocationState.READY)

        override val locations: StateFlow<List<MediaCacheLocation>> = MutableStateFlow(emptyList())
        override suspend fun locationForNewCache(): String? = null
        override suspend fun selectedLocationReady(): Boolean = state.value == SelectedCacheLocationState.READY

        override val selectedLocationState = state
        override val moving: MutableStateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val moveLock: Mutex = Mutex()
    }
}
