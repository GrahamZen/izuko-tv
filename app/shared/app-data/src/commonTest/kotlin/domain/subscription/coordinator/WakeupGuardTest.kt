/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.him188.ani.app.domain.subscription.SubscribedVersion
import me.him188.ani.app.domain.subscription.schedule.SubscriptionWakeup
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/** 后台运行的叫醒: 系统随时会收掉进程, 除非真的没有下一个时刻, 任何时候都得有一个排着的闹钟 */
class WakeupGuardTest {
    /** 只响一次的闹钟, 同系统的一样; 记下每一轮开始 (持锁) 与算完 (放锁) 时它排在哪 */
    private class Alarm(private val scope: TestScope, override var allowed: Boolean = true) : SubscriptionWakeup {
        var at: Long? = null
            private set
        private var onWake: () -> Unit = {}

        /** 一轮里那两刻离闹钟响还有多久; 没有排着的为 null */
        val duringRounds = mutableListOf<Duration?>()

        override val inForeground get() = false

        override fun schedule(atMillis: Long, onWake: () -> Unit) {
            at = atMillis
            this.onWake = onWake
        }

        override fun cancel() {
            at = null
        }

        override fun holdAwake(timeout: Duration) = note()
        override fun releaseAwake() = note()

        private fun note() {
            duringRounds += at?.let { it - scope.testScheduler.currentTime }?.milliseconds
        }

        /** 系统叫响它: 响过就没了 */
        fun ring() {
            at = null
            onWake()
        }
    }

    private val createdAt = 19.days.inWholeMilliseconds

    private fun TestScope.bench() = coordinatorBench(RecordedSubject(1, subscribedAtMillis = createdAt, version = SubscribedVersion(createdAtMillis = createdAt))).also {
        it.fixture.results = emptyList()
    }

    /** 每一轮的头尾都排着闹钟, 而且不晚于保底的那么久 */
    private fun assertGuarded(alarm: Alarm) {
        assertTrue(alarm.duringRounds.isNotEmpty())
        alarm.duringRounds.forEach {
            assertNotNull(it, "a round ran without an alarm")
            assertTrue(it > Duration.ZERO && it <= SubscriptionWakeup.GUARD, "the alarm is in $it")
        }
    }

    @Test
    fun `an alarm stays set while a round runs whatever woke it`() = runTest {
        val bench = bench()
        val alarm = Alarm(this)
        bench.coordinator.attachWakeup(alarm)
        bench.coordinator.start()
        advanceTimeBy(2.hours)
        runCurrent()
        assertGuarded(alarm)

        // 有动静醒的
        alarm.duringRounds.clear()
        bench.coordinator.recomputeNow()
        runCurrent()
        assertGuarded(alarm)

        // 闹钟自己响的: 响过就没了, 这一轮得先补一个
        alarm.duringRounds.clear()
        alarm.ring()
        runCurrent()
        assertGuarded(alarm)
    }

    @Test
    fun `the guard is replaced by the next time once the round is done`() = runTest {
        val bench = bench()
        val alarm = Alarm(this)
        bench.coordinator.attachWakeup(alarm)
        bench.coordinator.start()
        var near = 0
        repeat(3 * 60) {
            advanceTimeBy(1.minutes)
            runCurrent()
            val next = assertNotNull(bench.coordinator.snapshot().nextWakeAtMillis)
            val at = assertNotNull(alarm.at)
            assertTrue(at <= next, "the alarm is ${(at - next).milliseconds} after the next time")
            if (at == next) near++
        }
        // 下一个时刻近到不用分段睡时, 闹钟正好排在它上面
        assertTrue(near > 0)
    }

    @Test
    fun `no alarm is left when nothing is subscribed`() = runTest {
        val bench = bench()
        bench.records.gone = true
        val alarm = Alarm(this)
        bench.coordinator.attachWakeup(alarm)
        bench.coordinator.start()
        advanceTimeBy(1.minutes)
        runCurrent()
        assertTrue(alarm.duringRounds.isNotEmpty())
        assertNull(alarm.at)
    }

    @Test
    fun `turning background running off takes the alarm back at the next round and sets none`() = runTest {
        val bench = bench()
        val alarm = Alarm(this)
        bench.coordinator.attachWakeup(alarm)
        bench.coordinator.start()
        advanceTimeBy(1.minutes)
        runCurrent()
        assertNotNull(alarm.at)
        alarm.allowed = false
        bench.coordinator.recomputeNow()
        runCurrent()
        assertNull(alarm.at)
        advanceTimeBy(1.hours)
        runCurrent()
        assertNull(alarm.at)
    }
}
