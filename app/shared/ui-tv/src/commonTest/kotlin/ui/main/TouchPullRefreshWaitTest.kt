/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.main

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 下拉刷新的圈转多久 (见 [touchPullRefreshWait]) */
class TouchPullRefreshWaitTest {
    private var busy by mutableStateOf(false)

    /** 转了多久; 页面从一开始就在忙, 忙 [busyFor] 毫秒 (null = 一直没开始忙) */
    private suspend fun TestScope.spun(busyFor: Long?): Long {
        busy = busyFor != null
        val start = currentTime
        val spun = async { touchPullRefreshWait { busy }; currentTime - start }
        if (busyFor != null) {
            advanceTimeBy(busyFor)
            busy = false
            Snapshot.sendApplyNotifications()
        }
        return spun.await()
    }

    @Test
    fun `a quick refresh spins for the shortest time only`() = runTest {
        assertEquals(700, spun(busyFor = 300))
    }

    @Test
    fun `a longer refresh spins until it is done`() = runTest {
        assertEquals(1_000, spun(busyFor = 1_000))
    }

    @Test
    fun `a page that never starts and one that never ends are given up on`() = runTest {
        assertEquals(1_500, spun(busyFor = null))
        assertEquals(10_000, spun(busyFor = 20_000))
    }
}
