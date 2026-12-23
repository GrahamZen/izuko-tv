/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.download

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.media.cache.MediaCache
import me.him188.ani.datasources.api.topic.FileSize.Companion.bytes
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 验收 A139: 下载监督常年订着各份下载时读的快照 ([supervisionSnapshot]) 不起计时器、不读引擎内部状态 */
class SupervisionSnapshotTest {
    /** 记下派了多少次活的调度器; 定时交给测试调度器 (虚拟时间) */
    @OptIn(InternalCoroutinesApi::class)
    private class CountingDispatcher(private val delegate: TestDispatcher) : CoroutineDispatcher(), Delay {
        var dispatches = 0
            private set

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            dispatches++
            delegate.dispatch(context, block)
        }

        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) =
            (delegate as Delay).scheduleResumeAfterDelay(timeMillis, continuation)

        override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle =
            (delegate as Delay).invokeOnTimeout(timeMillis, block, context)
    }

    private fun TestScope.counting() = CountingDispatcher(StandardTestDispatcher(testScheduler))

    @Test
    fun `a supervision snapshot runs no timer and follows pushed progress at once`() = runTest {
        val cache = testDownload(1)
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 0.bytes)
        val dispatcher = counting()
        val download = MediaDownload(cache, DownloadTestStorage(), backgroundScope)
        val seen = mutableListOf<DownloadSnapshot>()
        backgroundScope.launch(dispatcher) { download.supervisionSnapshot(flowOf(emptySet())).collect { seen += it } }
        runCurrent()
        assertEquals(1, seen.size)
        val settled = dispatcher.dispatches
        advanceTimeBy(10.minutes)
        runCurrent()
        // 每秒一拍的计时器 10 分钟要醒 600 次; 没有推送时至多是收尾的零星几次
        assertTrue(dispatcher.dispatches - settled < 10, "没有推送时不按时醒: ${dispatcher.dispatches - settled}")
        assertEquals(1, seen.size)
        // 推来的进度当场就在 (不等采样)
        cache.fileStats.value = MediaCache.FileStats(totalSize = 1000.bytes, downloadedBytes = 500.bytes)
        runCurrent()
        assertEquals(0.5f, seen.last().progress.getOrNull() ?: 0f, 0.01f)
        assertEquals(0, cache.downloaderStatusCollections)
    }

    @Test
    fun `the regular snapshot does tick so the count would catch a timer`() = runTest {
        val cache = testDownload(1)
        val dispatcher = counting()
        val download = MediaDownload(cache, DownloadTestStorage(), CoroutineScope(backgroundScope.coroutineContext + dispatcher))
        backgroundScope.launch(dispatcher) { download.snapshot.collect { } }
        runCurrent()
        val settled = dispatcher.dispatches
        advanceTimeBy(10.seconds)
        runCurrent()
        assertTrue(dispatcher.dispatches - settled >= 10, "速度均值与采样每秒醒: ${dispatcher.dispatches - settled}")
    }
}
