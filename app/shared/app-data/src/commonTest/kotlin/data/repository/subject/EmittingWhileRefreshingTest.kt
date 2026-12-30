/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.repository.subject

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EmittingWhileRefreshingTest {
    @Test
    fun `changes keep coming out while a refresh is running`() = runTest {
        val rows = MutableStateFlow<String?>("old")
        val refreshing = CompletableDeferred<Unit>()
        val seen = mutableListOf<String>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            rows.emittingWhileRefreshing { refreshing.await() }.collect { seen += it }
        }
        runCurrent()
        rows.value = "changed by the user"
        runCurrent()
        assertEquals(listOf("old", "changed by the user"), seen)
    }

    @Test
    fun `one refresh at a time and only the latest row is looked at next`() = runTest {
        val rows = MutableSharedFlow<String?>()
        val gates = List(2) { CompletableDeferred<Unit>() }
        val refreshed = mutableListOf<String?>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            rows.emittingWhileRefreshing { row ->
                refreshed += row
                gates.getOrNull(refreshed.size - 1)?.await()
            }.collect { }
        }
        runCurrent()
        for (row in listOf(null, "a", "b", "c")) {
            rows.emit(row)
            runCurrent()
        }
        assertEquals(listOf<String?>(null), refreshed)
        gates[0].complete(Unit)
        runCurrent()
        assertEquals(listOf(null, "c"), refreshed)
    }

    @Test
    fun `a failed refresh fails the flow`() = runTest {
        assertFailsWith<IllegalStateException> {
            flow<String?> { emit(null) }.emittingWhileRefreshing { error("not found") }.toList()
        }
    }
}
