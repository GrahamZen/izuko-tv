/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.downloads

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/**
 * 订阅界面读的两份下载 ([TvSubscribeDownloadFlows]): 订着的番一直收着不带计时器的那一份, 带计时器的只在看着时订、离开后放掉,
 * 打开时先出不带速度的那一份 (不先空一下).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TvSubscribeDownloadFlowsTest {
    /** 一份下载: 不带计时器的快照 [steady] 与带计时器的 [live] (数得出各被订了几次) */
    private class Fake {
        val steady = MutableStateFlow<TvSubscribeDownload?>(download(speed = null))
        val live = MutableSharedFlow<TvSubscribeDownload?>(replay = 1)
    }

    private companion object {
        val KEEP = 5.seconds

        fun download(speed: Long?) = TvSubscribeDownload(101, "c1", "m1", completed = false, totalBytes = 100, progress = 0.5f, speedBytes = speed)
    }

    private fun TestScope.flowsOf(fake: Fake) = TvSubscribeDownloadFlows<Fake>(
        backgroundScope,
        downloadsOf = { flowOf(listOf(fake)) },
        steadySnapshot = { it.steady },
        liveSnapshot = { it.live },
        finishedOf = { flowOf(emptyMap()) },
        keep = KEEP,
    )

    @Test
    fun `subscribed works kept all the time never subscribe the timed snapshot`() = runTest {
        val fake = Fake()
        val flows = flowsOf(fake)
        flows.keepOnly(setOf(1))
        runCurrent()
        assertEquals(1, fake.steady.subscriptionCount.value)
        assertEquals(0, fake.live.subscriptionCount.value, "没人看着时不订带计时器的快照")
        assertEquals(listOf(download(speed = null)), flows.steady(1).value)
        // 不再订阅的放开
        flows.keepOnly(emptySet())
        advanceTimeBy(KEEP + 1.seconds)
        runCurrent()
        assertEquals(0, fake.steady.subscriptionCount.value)
    }

    @Test
    fun `the timed snapshot is subscribed while the details are shown and released after leaving`() = runTest {
        val fake = Fake()
        val flows = flowsOf(fake)
        flows.keepOnly(setOf(1))
        val looking = backgroundScope.launch { flows.live(1).collect { } }
        runCurrent()
        assertEquals(1, fake.live.subscriptionCount.value)
        fake.live.emit(download(speed = 2048))
        runCurrent()
        assertEquals(listOf(download(speed = 2048)), flows.live(1).value)

        looking.cancel()
        // 离开一会儿 (弹窗关了又开) 还订着
        advanceTimeBy(KEEP - 1.seconds)
        runCurrent()
        assertEquals(1, fake.live.subscriptionCount.value)
        // 过了就放掉, 记着的值也放掉 (再开不先露出停下前那一份); 不带计时器的那一份照旧一直收着
        advanceTimeBy(2.seconds)
        runCurrent()
        assertEquals(0, fake.live.subscriptionCount.value)
        assertNull(flows.live(1).value)
        assertEquals(1, fake.steady.subscriptionCount.value)
    }

    @Test
    fun `opening the details first shows the list without speed until the timed snapshot ticks`() = runTest {
        val fake = Fake()
        val flows = flowsOf(fake)
        flows.keepOnly(setOf(1))
        runCurrent()
        backgroundScope.launch { flows.live(1).collect { } }
        runCurrent()
        // 带计时器的还没出第一拍: 先是不带速度的那一份, 不是 null
        assertEquals(listOf(download(speed = null)), flows.live(1).value)
        fake.live.emit(download(speed = 512))
        runCurrent()
        assertEquals(listOf(download(speed = 512)), flows.live(1).value)
    }
}
