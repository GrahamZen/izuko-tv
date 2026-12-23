/*
 * Copyright (C) 2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.data.persistent.database

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

/** 给 `RoomDatabase.Builder.setQueryCoroutineContext` 用的调度器, 见 [RoomQueryDispatcher] */
fun CoroutineDispatcher.forRoomQueries(): CoroutineDispatcher = RoomQueryDispatcher(this)

/**
 * 在 [delegate] 上跑, 但其中的 `withTimeout` 永远不到点.
 *
 * Room 2.8 的连接池等连接时套了 30 秒的 `withTimeout`, 到点只打一行日志再重新排队. 如果到点的那一刻刚好已经拿到了连接, 这个连接既不用也不还
 * (`ConnectionPoolImpl.acquireWithTimeout`). 写连接只有一个, 丢了之后所有写入、所有刚开始收集的 Room Flow 都一直等下去, 直到重启应用: 下载记录
 * 存不上, 界面停在加载中. 排队超过 30 秒 (很多写入排着、iOS 把应用挂起后再恢复) 就可能碰上. 计时走的是这里给的调度器, 不让它到点, 等待者就按
 * 先后一直排到轮到自己.
 *
 * 所以在 Room 的事务块里写 `withTimeout` 不起作用; `delay` 照常. 调用方在外面套的时限不受影响: 它们用调用方自己的调度器计时.
 */
@OptIn(InternalCoroutinesApi::class)
private class RoomQueryDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher(), Delay {
    override fun dispatch(context: CoroutineContext, block: Runnable) = delegate.dispatch(context, block)

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = delegate.isDispatchNeeded(context)

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle =
        DisposableHandle { }

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val timer = CoroutineScope(Dispatchers.Default).launch {
            delay(timeMillis.milliseconds)
            continuation.resume(Unit)
        }
        continuation.invokeOnCancellation { timer.cancel() }
    }

    override fun toString(): String = "RoomQueryDispatcher($delegate)"
}
