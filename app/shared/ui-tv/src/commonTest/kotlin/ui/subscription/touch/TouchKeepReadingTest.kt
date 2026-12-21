/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.subscription.touch

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** 一部作品读失败后: 留着上次的, 隔一会儿或动态刷新完一轮再读 (见 keepReading). */
class TouchKeepReadingTest {
    private val refreshed = MutableStateFlow(0)
    private var reads = 0
    private var failures = 0

    /** 第 [failing] 次读之前都失败, 之后读出 "ok" */
    private fun source(failing: Int, before: String? = null): Flow<String> = flow {
        reads++
        if (reads <= failing) {
            before?.let { emit(it) }
            throw IllegalStateException("offline")
        }
        emit("ok")
    }

    private fun TestScope.collect(source: Flow<String>): List<String?> {
        val seen = mutableListOf<String?>()
        backgroundScope.launch { source.keepReading(refreshed, 3.minutes) { failures++ }.toList(seen) }
        runCurrent()
        return seen
    }

    @Test
    fun `reads again after a while`() = runTest {
        val seen = collect(source(failing = 2))
        assertEquals(listOf<String?>(null), seen)
        advanceTimeBy(3.minutes + 1.seconds)
        assertEquals(2, reads)
        advanceTimeBy(3.minutes)
        assertEquals(listOf(null, "ok"), seen)
        assertEquals(2, failures)
    }

    @Test
    fun `reads again as soon as a refresh finishes`() = runTest {
        val seen = collect(source(failing = 1))
        refreshed.value++
        runCurrent()
        assertEquals(listOf(null, "ok"), seen)
    }

    @Test
    fun `keeps the last value while reading fails`() = runTest {
        val seen = collect(source(failing = 1, before = "old"))
        assertEquals(listOf(null, "old"), seen)
        advanceTimeBy(3.minutes + 1.seconds)
        assertEquals(listOf(null, "old", "ok"), seen)
    }
}
