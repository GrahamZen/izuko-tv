/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.query

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import me.him188.ani.utils.platform.currentTimeMillis

/**
 * 查询日志: 每个查询一条一条记 (提交、并进谁、照存着的答、被什么挡、排队、真发、结果多少条、用时、查不成的原因), 带键 ([QueryKey]),
 * 订阅的决定日志照键对过来. 只在内存里, 留最近 [capacity] 条.
 */
class QueryLog(
    private val capacity: Int = 500,
    private val clock: () -> Long = { currentTimeMillis() },
) {
    /** [event] 是什么事, [detail] 是给人看的补充 (并进谁、多少条、挡的原因…) */
    data class Entry(val atMillis: Long, val key: QueryKey, val urgency: Urgency, val event: Event, val detail: String)

    enum class Event { Submitted, Merged, FromStore, NotAllowed, Held, Queued, Sent, Done, Failed, Cooling, Captcha, Relocated, Withdrawn }

    private val lock = SynchronizedObject()
    private val entries = ArrayDeque<Entry>()

    fun add(key: QueryKey, urgency: Urgency, event: Event, detail: String = "") {
        synchronized(lock) {
            entries.addLast(Entry(clock(), key, urgency, event, detail))
            while (entries.size > capacity) entries.removeFirst()
        }
    }

    /** 从旧到新 */
    fun entries(): List<Entry> = synchronized(lock) { entries.toList() }

    /** [key] 的那几条, 从旧到新 */
    fun entriesOf(key: QueryKey): List<Entry> = synchronized(lock) { entries.filter { it.key == key } }
}
