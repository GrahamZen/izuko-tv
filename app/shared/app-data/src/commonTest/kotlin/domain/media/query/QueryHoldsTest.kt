/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QueryHoldsTest {
    private class Case(scope: TestScope) {
        val online = MutableStateFlow(true)
        val playing = MutableStateFlow(false)
        var lowMemory = false
        val accounts = MutableSharedFlow<Unit>()
        val holds = QueryHolds(online, playing, { lowMemory }, accounts, scope.backgroundScope)
    }

    @Test
    fun `while playing only bulk queries stop`() = runTest {
        val case = Case(this)
        case.playing.value = true
        assertEquals(QueryHold.Playing, case.holds.holdOf(Urgency.Bulk, null))
        assertNull(case.holds.holdOf(Urgency.Periodic, null))
        assertNull(case.holds.holdOf(Urgency.Event, null))
        assertNull(case.holds.holdOf(Urgency.Interactive, null))
    }

    @Test
    fun `bulk queries go on the moment playback stops`() = runTest {
        val case = Case(this)
        case.playing.value = true
        val held = mutableListOf<QueryHold>()
        var released = false
        launch { case.holds.awaitRelease(MutableStateFlow(Urgency.Bulk), null) { held += it }; released = true }
        runCurrent()
        assertEquals(listOf<QueryHold>(QueryHold.Playing), held)
        case.playing.value = false
        runCurrent()
        assertTrue(released)
    }

    @Test
    fun `offline stops everything and going back online lets them go`() = runTest {
        val case = Case(this)
        case.online.value = false
        for (urgency in Urgency.entries) assertEquals(QueryHold.Offline, case.holds.holdOf(urgency, null))
        var released = false
        launch { case.holds.awaitRelease(MutableStateFlow(Urgency.Interactive), null) {}; released = true }
        runCurrent()
        case.online.value = true
        runCurrent()
        assertTrue(released)
    }

    @Test
    fun `an expired drive login holds that drive until its account changes`() = runTest {
        val case = Case(this)
        case.holds.driveLoginExpired("pan")
        assertEquals(QueryHold.DriveLogin("pan"), case.holds.holdOf(Urgency.Interactive, "pan"))
        assertNull(case.holds.holdOf(Urgency.Bulk, "other"))
        assertNull(case.holds.holdOf(Urgency.Bulk, null))
        var released = false
        launch { case.holds.awaitRelease(MutableStateFlow(Urgency.Periodic), "pan") {}; released = true }
        runCurrent()
        // 登录好了: 账号有变动
        case.accounts.emit(Unit)
        runCurrent()
        assertTrue(released)
    }

    @Test
    fun `a query held for its urgency goes as soon as it is raised`() = runTest {
        val case = Case(this)
        case.playing.value = true
        val urgency = MutableStateFlow(Urgency.Bulk)
        var released = false
        launch { case.holds.awaitRelease(urgency, null) {}; released = true }
        runCurrent()
        assertEquals(false, released)
        // 用户按的并进来了: 不等挡放开
        urgency.value = Urgency.Interactive
        runCurrent()
        assertTrue(released)
    }

    @Test
    fun `low memory stops every query and the console can simulate holds`() = runTest {
        val case = Case(this)
        case.lowMemory = true
        assertEquals(QueryHold.LowMemory, case.holds.holdOf(Urgency.Bulk, null))
        assertEquals(QueryHold.LowMemory, case.holds.holdOf(Urgency.Periodic, null))
        assertEquals(QueryHold.LowMemory, case.holds.holdOf(Urgency.Interactive, null), "用户按的也停")
        case.lowMemory = false
        case.holds.simulate(QueryHolds.Simulated.Offline, on = true)
        assertEquals(QueryHold.Offline, case.holds.holdOf(Urgency.Interactive, null))
        case.holds.simulate(QueryHolds.Simulated.Offline, on = false)
        assertNull(case.holds.holdOf(Urgency.Interactive, null))
    }
}
