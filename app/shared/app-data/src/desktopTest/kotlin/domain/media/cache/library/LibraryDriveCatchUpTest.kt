/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.cache.library

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest as runCoroutineTest
import me.him188.ani.app.data.models.preference.MediaCacheSettings
import me.him188.ani.app.data.persistent.MemoryDataStore
import me.him188.ani.app.data.repository.user.Settings
import me.him188.ani.app.domain.media.cache.engine.HttpMediaCacheEngine
import me.him188.ani.app.domain.media.cache.engine.LocationFakeDownloader
import me.him188.ani.app.domain.media.cache.engine.daoOf
import me.him188.ani.app.domain.media.cache.engine.locationTestHttpEngine
import me.him188.ani.app.domain.media.cache.location.MediaCacheLocation
import me.him188.ani.app.domain.media.cache.location.MediaCacheMover
import me.him188.ani.app.domain.media.cache.location.TestMediaCacheLocations
import me.him188.ani.app.domain.media.cache.storage.HttpMediaCacheStorage
import me.him188.ani.app.domain.media.cache.storage.MediaCacheSave
import me.him188.ani.app.domain.media.createTestDefaultMedia
import me.him188.ani.app.domain.media.createTestMediaProperties
import me.him188.ani.app.domain.media.download.MediaDownloadManager
import me.him188.ani.app.domain.media.resolver.EpisodeMetadata
import me.him188.ani.datasources.api.EpisodeSort
import me.him188.ani.datasources.api.MediaCacheMetadata
import me.him188.ani.datasources.api.source.MediaSourceKind
import me.him188.ani.datasources.api.source.MediaSourceLocation
import me.him188.ani.datasources.api.topic.EpisodeRange
import me.him188.ani.datasources.api.topic.ResourceLocation
import me.him188.ani.utils.httpdownloader.DownloadState
import me.him188.ani.utils.httpdownloader.DownloadStatus
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.toKtPath
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** 片库在外接盘上时, 那块盘接上后没下完的下载搬过去 ([LibraryDriveCatchUp]) */
class LibraryDriveCatchUpTest {
    @TempDir
    lateinit var dir: File

    private val internalRoot: File get() = File(dir, "internal").apply { mkdirs() }
    private val usbRoot: File get() = File(dir, "usb").apply { mkdirs() }
    private val locations by lazy { TestMediaCacheLocations(internalRoot.toKtPath().inSystem) }
    private val settings = object : Settings<MediaCacheSettings> {
        override val flow = MutableStateFlow(MediaCacheSettings(defaultLocation = "usb", libraryEnabled = true))
        override suspend fun set(value: MediaCacheSettings) {
            flow.value = value
            locations.selected = value.defaultLocation
        }
    }
    private val access = object : MediaLibraryAccess {
        override val isSupported: Boolean get() = true
        override fun isGranted(): Boolean = true
        override fun volumeRootOf(location: MediaCacheLocation): SystemPath = location.root
    }
    private val downloader = LocationFakeDownloader()

    /** 在播的番 (条目 id) */
    private val playing = MutableStateFlow<String?>(null)
    private val results = mutableListOf<MediaCacheMover.Result>()

    private inner class Env(private val scope: TestScope) {
        val datastore = MemoryDataStore(emptyList<MediaCacheSave>())
        val library = createLibraryMediaCacheStorage(
            mediaSourceId = MediaDownloadManager.LOCAL_FS_MEDIA_SOURCE_ID,
            datastore = datastore,
            indexFile = File(dir, "index.json").toKtPath().inSystem,
            locations = locations,
            access = access,
            enabled = { settings.flow.value.libraryEnabled },
            parentCoroutineContext = scope.backgroundScope.coroutineContext,
        )
        val saveDir = File(internalRoot, HttpMediaCacheEngine.MEDIA_CACHE_DIR).apply { mkdirs() }
        val downloads = HttpMediaCacheStorage(
            mediaSourceId = "test-storage",
            store = datastore,
            dao = daoOf(downloader),
            httpEngine = locationTestHttpEngine(downloader, saveDir.toKtPath(), locations),
            displayName = "Test",
            parentCoroutineContext = scope.backgroundScope.coroutineContext,
        )
        val storages = { listOf(downloads, library) }
        val mover = MediaCacheMover(
            locations, storages, isPlayingSubject = { it == playing.value }, scope = scope.backgroundScope, settleDelay = Duration.ZERO,
            freeBytes = { null },
        )
        private val publisher = MediaLibraryPublisher(
            library, storages, locations, isPlayingSubject = { false }, isMoving = { mover.isRunning }, freeBytes = { null },
        )
        val setup = MediaStorageSetup(settings, mover, publisher, library)

        /** 应用跑起来: 盘接上时搬 */
        fun start() {
            setup.start(scope.backgroundScope, playing)
            LibraryDriveCatchUp(setup, locations, { listOf(downloads) }, flowContext = EmptyCoroutineContext).start(scope.backgroundScope)
        }

        /** 新建一个下载, 盘上有一段 */
        suspend fun download(episodeId: String): DownloadState {
            locations.forNewCache = locations.selected.takeIf { locations.selectedLocationReady() }
            val before = downloader.states.keys.toSet()
            downloads.cache(media(episodeId), metadata(episodeId), EpisodeMetadata("", EpisodeSort("1"), EpisodeSort("1")), resume = true)
            val state = downloader.states.getValue((downloader.states.keys - before).single())
            val root = if (state.location == null) internalRoot else usbRoot
            File(root, "${HttpMediaCacheEngine.MEDIA_CACHE_DIR}/${state.relativeSegmentCacheDir}/0.ts").apply { parentFile.mkdirs() }
                .writeBytes(ByteArray(64))
            return state
        }

        fun nextResult(): Deferred<MediaCacheMover.Result> =
            scope.backgroundScope.async(start = CoroutineStart.UNDISPATCHED) { mover.finished.first() }
    }

    private fun runTest(testBody: suspend TestScope.(Env) -> Unit) = runCoroutineTest(timeout = 30.seconds) {
        locations.selected = "usb"
        val env = Env(this)
        val collecting = backgroundScope.async(start = CoroutineStart.UNDISPATCHED) { env.mover.finished.collect { results += it } }
        try {
            env.library.restorePersistedCaches()
            env.downloads.restorePersistedCaches()
            testBody(env)
        } finally {
            collecting.cancel()
            env.library.close()
            env.downloads.close()
        }
    }

    private fun connect() = locations.connect("usb", usbRoot.toKtPath().inSystem)
    private fun locationOf(state: DownloadState) = downloader.states.getValue(state.downloadId).location

    @Test
    fun `a download created while the drive is away moves to it once the drive is connected`() = runTest { env ->
        env.start()
        val state = env.download("1")
        assertEquals(null, locationOf(state), "it starts on the internal storage")

        val result = env.nextResult()
        connect()

        assertEquals(1, result.await().moved)
        assertEquals("usb", locationOf(state))
        assertTrue(File(usbRoot, "${HttpMediaCacheEngine.MEDIA_CACHE_DIR}/${state.relativeSegmentCacheDir}/0.ts").exists())
    }

    @Test
    fun `a drive connected while the app was closed gets the downloads when the app starts`() = runTest { env ->
        val state = env.download("1")
        connect()

        val result = env.nextResult()
        env.start()

        assertEquals(1, result.await().moved)
        assertEquals("usb", locationOf(state))
    }

    @Test
    fun `downloads left behind by a drive pulled during the move follow when it is back`() = runTest { env ->
        settings.set(settings.flow.value.copy(defaultLocation = null))
        connect()
        env.start()
        val state = env.download("1")
        locations.disconnect("usb")
        assertEquals(MediaCacheMover.StopReason.TARGET_UNAVAILABLE, env.nextResult().also {
            env.setup.apply(MediaStorageSetup.Choice("usb", library = true), moveExisting = false)
        }.await().stopReason)
        delay(10.seconds)
        assertEquals(null, locationOf(state))

        val result = env.nextResult()
        connect()

        assertEquals(1, result.await().moved)
        assertEquals("usb", locationOf(state))
    }

    @Test
    fun `finished downloads are left to the library`() = runTest { env ->
        val finished = env.download("1")
        downloader.states[finished.downloadId] = finished.copy(status = DownloadStatus.COMPLETED)
        File(env.saveDir, finished.relativeOutputPath).writeBytes(ByteArray(64))
        env.downloads.refreshCache()
        env.start()
        connect()
        delay(10.seconds)

        assertTrue(results.isEmpty())
        assertEquals(null, locationOf(finished))
    }

    @Test
    fun `nothing moves when the library is off or on the internal storage`() = runTest { env ->
        val state = env.download("1")
        env.start()
        settings.set(MediaCacheSettings(defaultLocation = "usb", libraryEnabled = false))
        connect()
        delay(10.seconds)
        settings.set(MediaCacheSettings(defaultLocation = null, libraryEnabled = true))
        delay(10.seconds)

        assertTrue(results.isEmpty())
        assertEquals(null, locationOf(state))
    }

    @Test
    fun `a batch the user stops is not started again until the drive is reconnected`() = runTest { env ->
        settings.set(settings.flow.value.copy(defaultLocation = null))
        connect()
        env.start()
        val state = env.download("1")
        delay(10.seconds)

        assertTrue(env.setup.apply(MediaStorageSetup.Choice("usb", library = true), moveExisting = false))
        env.mover.cancel()
        delay(30.seconds)
        assertFalse(env.mover.isRunning)
        assertEquals(null, locationOf(state))

        locations.disconnect("usb")
        delay(10.seconds)
        val result = env.nextResult()
        connect()
        assertEquals(1, result.await().moved)
        assertEquals("usb", locationOf(state))
    }

    @Test
    fun `a download being played moves after playback stops`() = runTest { env ->
        env.start()
        val state = env.download("1")
        playing.value = SUBJECT_ID
        val skipped = env.nextResult()
        connect()
        assertEquals(1, skipped.await().skipped)
        assertEquals(1, env.mover.waiting.value?.units)

        val result = env.nextResult()
        playing.value = null

        assertEquals(1, result.await().moved)
        assertEquals("usb", locationOf(state))
        assertEquals(null, env.mover.waiting.value)
    }

    @Test
    fun `a download created while another waits for playback keeps the other one waiting`() = runTest { env ->
        env.start()
        val waiting = env.download("1")
        playing.value = SUBJECT_ID
        val skipped = env.nextResult()
        connect()
        skipped.await()

        // 这部不在播, 却落在内部存储
        locations.selected = null
        val other = env.download("2", subjectId = "2")
        val result = env.nextResult()
        locations.selected = "usb"

        assertEquals(1, result.await().moved)
        assertEquals("usb", locationOf(other))
        assertEquals(null, locationOf(waiting))
        assertEquals(1, env.mover.waiting.value?.units)
    }

    private suspend fun Env.download(episodeId: String, subjectId: String): DownloadState {
        currentSubject = subjectId
        return try {
            download(episodeId)
        } finally {
            currentSubject = SUBJECT_ID
        }
    }

    private var currentSubject = SUBJECT_ID

    private fun metadata(episodeId: String) = MediaCacheMetadata(
        subjectId = currentSubject,
        episodeId = episodeId,
        subjectNameCN = "番",
        subjectNames = listOf("番"),
        episodeSort = EpisodeSort(episodeId),
        episodeName = "",
    )

    private fun media(episodeId: String) = createTestDefaultMedia(
        mediaId = "web.$episodeId",
        mediaSourceId = "web",
        originalUrl = "https://example.com/$episodeId",
        download = ResourceLocation.HttpStreamingFile("https://example.com/$episodeId.mp4"),
        originalTitle = "番 $episodeId",
        publishedTime = 0,
        properties = createTestMediaProperties(),
        episodeRange = EpisodeRange.single(EpisodeSort(episodeId)),
        location = MediaSourceLocation.Online,
        kind = MediaSourceKind.WEB,
    )

    private companion object {
        const val SUBJECT_ID = "1"
    }
}
