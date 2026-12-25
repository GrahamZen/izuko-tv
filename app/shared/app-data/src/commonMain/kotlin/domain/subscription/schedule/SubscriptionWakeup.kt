/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 后台运行时把订阅的调度从睡眠里叫醒. 由有常驻服务的平台提供: 常驻服务保住进程和网络, 但不保 CPU, 设备睡着时计时器不走.
 * 没有提供的平台只在进程醒着时跑. 订阅只为下一次要查的事排唤醒, 在下的下载不另排 (订阅设计 P1).
 */
interface SubscriptionWakeup {
    /** 用户开了后台运行. 没开时不排闹钟、不持锁. */
    val allowed: Boolean

    /** 应用在前台 (界面在用户眼前). BT 服务只在前台时按需连上, 后台要另外请求. */
    val inForeground: Boolean

    /** 到 [atMillis] 前后叫醒一次并调 [onWake]; 再调一次覆盖上一次. */
    fun schedule(atMillis: Long, onWake: () -> Unit)

    fun cancel()

    /** 接下来这段时间 CPU 不睡, 最长 [timeout]; 再调一次覆盖上一次. */
    fun holdAwake(timeout: Duration)

    fun releaseAwake()

    companion object {
        /**
         * 保底的叫醒隔这么久: 一轮正在算、下一个时刻还没定下来时先排它, 进程刚起来 (循环还没跑到) 时平台也先排它.
         * 叫醒只响一次, 系统缺内存时会在这些空当里收掉进程; 没有它就再没有东西把应用叫起来.
         */
        val GUARD: Duration = 15.minutes
    }
}

/**
 * 一轮跑着的时候续着唤醒锁: 每 [renewEvery] 续一次 [hold] (要比 [renewEvery] 长), 续满 [limit] 不再续 (一轮真卡住时不一直耗电).
 * 一轮可能比一次锁的期限长; 锁一到期 CPU 就睡下, 这一轮停在半路. 由调用方在一轮结束时取消.
 */
internal suspend fun keepAwake(wakeup: SubscriptionWakeup, hold: Duration, renewEvery: Duration, limit: Duration) {
    var held = Duration.ZERO
    while (held < limit) {
        delay(renewEvery)
        held += renewEvery
        wakeup.holdAwake(hold)
    }
}

/**
 * 跑 [block]; 冒上来的 [CancellationException] 而这个协程自己并没被取消 (下层把别处的取消漏了上来) 时交给 [onStray], 不往外抛:
 * 往外抛的话后台循环会按「被取消」结束, 这个进程里再也不自动跑. 真被取消的照样抛.
 */
internal suspend inline fun <T> surviveStrayCancellation(onStray: (CancellationException) -> T, block: () -> T): T =
    try {
        block()
    } catch (e: CancellationException) {
        if (currentCoroutineContext().isActive) onStray(e) else throw e
    }
