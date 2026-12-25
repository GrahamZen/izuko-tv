/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.ui.remote

import kotlin.test.Test
import kotlin.test.assertEquals

/** 进程起来时的保底闹钟与协调器排的闹钟是同一个, 先后不定 */
class SubscriptionWakeSlotTest {
    private val calls = mutableListOf<String>()
    private val slot = SubscriptionWakeSlot()

    @Test
    fun `the guard is set before the coordinator takes over and replaced by it`() {
        slot.guard { calls += "guard" }
        slot.take { calls += "next" }
        assertEquals(listOf("guard", "next"), calls)
    }

    @Test
    fun `a guard arriving after the coordinator does not replace its time`() {
        slot.take { calls += "next" }
        slot.guard { calls += "guard" }
        assertEquals(listOf("next"), calls)
    }

    @Test
    fun `a guard arriving after the coordinator found nothing to wait for is not set`() {
        slot.takeEmpty { calls += "cancel" }
        slot.guard { calls += "guard" }
        assertEquals(listOf("cancel"), calls)
    }

    @Test
    fun `the alarm is cancelled once until another one is set`() {
        slot.guard { calls += "guard" }
        repeat(3) { slot.takeEmpty { calls += "cancel" } }
        slot.take { calls += "next" }
        repeat(3) { slot.takeEmpty { calls += "cancel" } }
        assertEquals(listOf("guard", "cancel", "next", "cancel"), calls)
    }
}
