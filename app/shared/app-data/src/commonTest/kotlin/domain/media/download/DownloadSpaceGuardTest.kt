/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.app.domain.media.cache.MediaCacheState
import me.him188.ani.app.domain.media.cache.location.UnavailableMediaCache
import me.him188.ani.utils.io.SystemPath
import me.him188.ani.utils.io.SystemPaths
import me.him188.ani.utils.io.createTempDirectory
import me.him188.ani.utils.io.deleteRecursively
import me.him188.ani.utils.io.exists
import me.him188.ani.utils.io.inSystem
import me.him188.ani.utils.io.readText
import me.him188.ani.utils.io.resolve
import me.him188.ani.utils.io.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.seconds

/**
 * 存储快满时暂停全部正在进行的下载 (见 [DownloadSpaceGuard]).
 */
class DownloadSpaceGuardTest {
    private val dir = Path("downloads").inSystem

    @Test
    fun `pauses every running download once the storage is nearly full`() = runTest {
        val running = testDownload(1)
        val paused = testDownload(2).apply { state.value = MediaCacheState.PAUSED }
        val storage = DownloadTestStorage().apply { listFlow.value = listOf(running, paused) }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()
        val events = mutableListOf<DownloadSpaceGuard.LowSpacePause>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            DownloadSpaceGuard.lowSpacePauses.collect { events += it }
        }

        var free = 2L shl 30
        val guard = DownloadSpaceGuard(manager, { dir }, backgroundScope, freeBytes = { free })
        assertEquals(0, guard.check())
        assertEquals(0, running.pauseCalls)

        free = 512L shl 20
        assertEquals(1, guard.check())
        runCurrent()
        assertEquals(1, running.pauseCalls)
        assertEquals(0, paused.pauseCalls)
        assertEquals(listOf(DownloadSpaceGuard.LowSpacePause(freeBytes = 512L shl 20, paused = 1)), events)

        // 全停下之后不再提示
        assertEquals(0, guard.check())
    }

    @Test
    fun `downloads paused for space go on by themselves once the space is back`() = runTest {
        val running = testDownload(1)
        val other = testDownload(2)
        val storage = DownloadTestStorage().apply { listFlow.value = listOf(running, other) }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()
        var free = 512L shl 20
        val guard = DownloadSpaceGuard(manager, { dir }, backgroundScope, freeBytes = { free })
        assertEquals(2, guard.check())
        runCurrent()
        assertEquals(setOf(running.cacheId, other.cacheId), guard.pausedForSpace.value)
        // 用户自己继续了一个: 之后不再替他管
        other.state.value = MediaCacheState.IN_PROGRESS
        // 腾出一点 (还不到两倍): 不接着下
        free = (1L shl 30) + 1
        guard.check()
        assertEquals(0, running.resumeCalls)
        // 空间回来了: 停下的接着下, 不再记
        free = 3L shl 30
        guard.check()
        runCurrent()
        assertEquals(1, running.resumeCalls)
        assertEquals(0, other.resumeCalls)
        assertEquals(emptySet(), guard.pausedForSpace.value)
    }

    @Test
    fun `downloads paused for space go on after they are moved to a drive with room`() = runTest {
        val download = testDownload(1)
        val storage = DownloadTestStorage().apply { listFlow.value = listOf(download) }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()
        val usbDir = Path("usb").inSystem
        val roots = mapOf(null to dir, "usb" to usbDir)
        val guard = DownloadSpaceGuard(
            manager, rootOf = { roots[it] }, scope = backgroundScope,
            freeBytes = { if (it == usbDir) 1L shl 40 else 512L shl 20 },
        )
        assertEquals(1, guard.check())
        assertEquals(1, download.pauseCalls)

        // 正在搬: 列表里换成占位, 状态是失败
        storage.listFlow.value = listOf(UnavailableMediaCache(download.origin, download.metadata, location = null, moving = true) {})
        runCurrent()
        guard.check()
        assertEquals(setOf(download.cacheId), guard.pausedForSpace.value)

        // 搬完按暂停恢复出来, 那个盘空间够
        download.state.value = MediaCacheState.PAUSED
        storage.listFlow.value = listOf(OnLocation(download, "usb"))
        runCurrent()
        guard.check()
        assertEquals(1, download.resumeCalls)
        assertEquals(emptySet(), guard.pausedForSpace.value)
    }

    @Test
    fun `downloads not restored yet after a restart are still remembered`() = runTest {
        val first = testDownload(1).apply { state.value = MediaCacheState.PAUSED }
        val late = testDownload(2).apply { state.value = MediaCacheState.PAUSED }
        val tempDir = SystemPaths.createTempDirectory("space-paused")
        val pausedFile = tempDir.resolve("paused.txt")
        try {
            pausedFile.writeText("${first.cacheId}\n${late.cacheId}")
            val storage = DownloadTestStorage()
            val manager = MediaDownloadManager(listOf(storage), backgroundScope)
            DownloadSpaceGuard(manager, { dir }, backgroundScope, freeBytes = { 3L shl 30 }, pausedFile = pausedFile).start()
            // 第一次检查时一条都还没恢复出来, 第二次只恢复了一条
            advanceTimeBy(DownloadSpaceGuard.CHECK_INTERVAL + 1.seconds)
            storage.listFlow.value = listOf(first)
            advanceTimeBy(DownloadSpaceGuard.CHECK_INTERVAL)
            runCurrent()
            assertEquals(1, first.resumeCalls)
            assertEquals(late.cacheId, pausedFile.readText())

            storage.listFlow.value = listOf(first, late)
            advanceTimeBy(DownloadSpaceGuard.CHECK_INTERVAL)
            runCurrent()
            assertEquals(1, late.resumeCalls)
            assertFalse(pausedFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `a deleted download is forgotten`() = runTest {
        val download = testDownload(1)
        val storage = DownloadTestStorage().apply { listFlow.value = listOf(download) }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()
        val guard = DownloadSpaceGuard(manager, { dir }, backgroundScope, freeBytes = { 512L shl 20 })
        assertEquals(1, guard.check())
        storage.listFlow.value = emptyList()
        runCurrent()
        guard.check()
        assertEquals(emptySet(), guard.pausedForSpace.value)
    }

    @Test
    fun `nothing is paused when the free space is unknown`() = runTest {
        val running = testDownload(1)
        val storage = DownloadTestStorage().apply { listFlow.value = listOf(running) }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()

        assertEquals(0, DownloadSpaceGuard(manager, { dir }, backgroundScope, freeBytes = { null }).check())
        assertEquals(0, running.pauseCalls)
    }

    @Test
    fun `a download whose state never arrives does not keep the others running`() = runTest {
        val stuck = StuckStateCache(testDownload(1))
        val running = testDownload(2)
        val storage = DownloadTestStorage().apply { listFlow.value = listOf(stuck, running) }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()

        val guard = DownloadSpaceGuard(manager, { dir }, backgroundScope, freeBytes = { 512L shl 20 })
        assertEquals(1, guard.check())
        assertEquals(1, running.pauseCalls)
    }

    @Test
    fun `the guard keeps checking after a check fails`() = runTest {
        val running = testDownload(1)
        val storage = DownloadTestStorage().apply { listFlow.value = listOf(running) }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()

        var checks = 0
        val freeBytes = { _: SystemPath ->
            checks++
            if (checks == 1) error("storage unavailable")
            512L shl 20
        }
        DownloadSpaceGuard(manager, { dir }, backgroundScope, freeBytes = freeBytes).start()
        advanceTimeBy(DownloadSpaceGuard.CHECK_INTERVAL * 2)
        runCurrent()
        assertEquals(2, checks)
        assertEquals(1, running.pauseCalls)
    }

    @Test
    fun `only the downloads on the nearly full drive are paused`() = runTest {
        val internal = testDownload(1)
        val onUsb = testDownload(2)
        val onMissingDrive = testDownload(3)
        val storage = DownloadTestStorage().apply {
            listFlow.value = listOf(internal, OnLocation(onUsb, "usb"), OnLocation(onMissingDrive, "gone"))
        }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()
        val events = mutableListOf<DownloadSpaceGuard.LowSpacePause>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            DownloadSpaceGuard.lowSpacePauses.collect { events += it }
        }
        val usbDir = Path("usb").inSystem
        val roots = mapOf(null to dir, "usb" to usbDir)

        val guard = DownloadSpaceGuard(
            manager,
            rootOf = { roots[it] },
            scope = backgroundScope,
            freeBytes = { if (it == usbDir) 512L shl 20 else 8L shl 30 },
        )
        assertEquals(1, guard.check())
        runCurrent()
        assertEquals(0, internal.pauseCalls)
        assertEquals(1, onUsb.pauseCalls)
        assertEquals(0, onMissingDrive.pauseCalls)
        assertEquals(listOf(DownloadSpaceGuard.LowSpacePause(freeBytes = 512L shl 20, paused = 1, location = "usb")), events)
    }

    @Test
    fun `a download merging its segments is not paused`() = runTest {
        val downloading = testDownload(1)
        val merging = testDownload(2)
        val storage = DownloadTestStorage().apply { listFlow.value = listOf(downloading, Merging(merging)) }
        val manager = MediaDownloadManager(listOf(storage), backgroundScope)
        runCurrent()

        val guard = DownloadSpaceGuard(manager, { dir }, backgroundScope, freeBytes = { 512L shl 20 })
        assertEquals(1, guard.check())
        runCurrent()
        assertEquals(1, downloading.pauseCalls)
        assertEquals(0, merging.pauseCalls)
    }

    private class OnLocation(delegate: DownloadTestCache, override val locationId: String?) : MediaCache by delegate

    /** 下完了在合并分段 (状态仍是进行中). */
    private class Merging(delegate: DownloadTestCache) : MediaCache by delegate {
        override val isMerging: Flow<Boolean> = flowOf(true)
    }

    /** 读状态一直等不到结果, 像 torrent 服务断开时那样. */
    private class StuckStateCache(delegate: DownloadTestCache) : MediaCache by delegate {
        override val state: Flow<MediaCacheState> = flow { awaitCancellation() }
    }
}
