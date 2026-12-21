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

/**
 * 各数据源最近一次答上来 (真发了一次、查成了或拉到了全站列表) 的时刻, 只在内存里. 查询中心每真发一次照结果记 ([QueryCenter] 里一行钩子),
 * 谁发的都算 (订阅、播放选源、版本列表). 订阅照它分「这一路打不开」与「断网」(产品设计 J4.2 / J4.3).
 */
internal class SourceAnswerTimes {
    private val lock = SynchronizedObject()
    private val last = HashMap<String, Long>()

    /** 源 [sourceId] 这一次真发的结果是 [outcome] (在 [atMillis]): 答上来的记下 */
    fun record(sourceId: String, outcome: QueryExecution.Outcome, atMillis: Long) {
        if (outcome !is QueryExecution.Outcome.Found && outcome !is QueryExecution.Outcome.Feed) return
        synchronized(lock) { last[sourceId] = maxOf(last[sourceId] ?: 0, atMillis) }
    }

    /** [sinceMillis] 以后有 [except] 以外的源答上来过 */
    fun answeredSince(sinceMillis: Long, except: Set<String> = emptySet()): Boolean =
        synchronized(lock) { last.any { (source, at) -> source !in except && at >= sinceMillis } }
}
