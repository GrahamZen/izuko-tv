/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * 按站排队: 同一个站 (见 siteOf; 用账号查的源与本地缓存按源自己) 一次只真发一个查询, 前一个查完隔 [gap] 才轮到下一个.
 * 排队的按 [Urgency] 的先后 (高档插到前面), 同档先来先查; 排着时档提高了跟着往前挪. 翻页这类 HTTP 级的间隔在源里, 不在这里.
 * 只有要真发请求的查询进来排: 照存着的答的、冷却里的、被挡着的不排.
 */
internal class SiteQueue(
    private val scope: CoroutineScope,
    private val gap: Duration = SITE_GAP,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {
    private class Ticket(var urgency: Urgency, val seq: Long, val onPosition: (Int) -> Unit) {
        val turn = CompletableDeferred<Unit>()
        var started = false
    }

    private class Site {
        val waiting = mutableListOf<Ticket>()
        var current: Ticket? = null
        var lastEnd: ComparableTimeMark? = null
        var pending: Job? = null
    }

    private val lock = Mutex()
    private val sites = HashMap<String, Site>()
    private var seq = 0L

    /** 在站 [site] 上排到了才调 [block]; 排的先后照 [urgency] (排着时变了跟着挪), 第几个经 [onPosition] 告知 (从 1 起) */
    suspend fun <T> run(site: String, urgency: StateFlow<Urgency>, onPosition: (Int) -> Unit = {}, block: suspend () -> T): T {
        val (state, ticket) = lock.withLock {
            val state = sites.getOrPut(site) { Site() }
            state to Ticket(urgency.value, seq++, onPosition).also {
                state.waiting += it
                sortLocked(state)
                dispatchLocked(site, state)
                notifyPositionsLocked(state)
            }
        }
        try {
            coroutineScope {
                val raising = launch {
                    urgency.collect { now ->
                        lock.withLock {
                            if (now == ticket.urgency || ticket !in state.waiting) return@withLock
                            ticket.urgency = now
                            sortLocked(state)
                            notifyPositionsLocked(state)
                        }
                    }
                }
                ticket.turn.await()
                raising.cancel()
            }
            ticket.started = true
            return block()
        } finally {
            withContext(NonCancellable) { release(site, ticket) }
        }
    }

    /** 站 [site] 排着的个数 (不含在查的) */
    suspend fun waitingOf(site: String): Int = lock.withLock { sites[site]?.waiting?.size ?: 0 }

    /** 站 [site] 此刻有没有在查的 */
    suspend fun isRunning(site: String): Boolean = lock.withLock { sites[site]?.current != null }

    private suspend fun release(site: String, ticket: Ticket) = lock.withLock {
        val state = sites[site] ?: return@withLock
        if (state.current === ticket) {
            state.current = null
            // 真发过才要隔开; 轮到了却没开查 (撤回了) 的不算
            if (ticket.started) state.lastEnd = timeSource.markNow()
        } else {
            state.waiting.remove(ticket)
        }
        dispatchLocked(site, state)
        notifyPositionsLocked(state)
    }

    /** 没有在查的时候, 离上一个查完够 [gap] 了就放排在最前的; 不够就到点再放 */
    private fun dispatchLocked(site: String, state: Site) {
        if (state.current != null || state.waiting.isEmpty() || state.pending != null) return
        val wait = state.lastEnd?.let { gap - it.elapsedNow() } ?: Duration.ZERO
        if (wait.isPositive()) {
            state.pending = scope.launch {
                delay(wait)
                lock.withLock {
                    state.pending = null
                    dispatchLocked(site, state)
                    notifyPositionsLocked(state)
                }
            }
            return
        }
        val next = state.waiting.removeAt(0)
        state.current = next
        next.turn.complete(Unit)
    }

    private fun sortLocked(state: Site) {
        state.waiting.sortWith(compareBy<Ticket> { it.urgency.ordinal }.thenBy { it.seq })
    }

    private fun notifyPositionsLocked(state: Site) {
        state.waiting.forEachIndexed { index, ticket -> ticket.onPosition(index + 1) }
    }

    companion object {
        /** 同一个站两个查询之间至少隔这么久 */
        val SITE_GAP: Duration = 3.seconds
    }
}
