/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.media.selection

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.him188.ani.app.domain.media.selector.MediaFilterMemo

/**
 * 选源服务逐条筛选的记忆表 ([MediaFilterMemo]: 偏好、设置、上下文都没变时同一条资源的结论不变): 同一部同一集、同一遍筛法 ([Pass]) 各一张,
 * 一部的结果分几批交来 (版本列表一批批出行、后台挑版本先定下后又答回来几个源) 时只筛新来的那些, 结论跟整份重筛一样.
 * [MediaFilterMemo] 不能并发, 每张表一次只给一个调用用; 至多记 [capacity] 张, 最久没用的先清.
 */
internal class FilterMemos(private val capacity: Int) {
    /** 哪一遍筛法: 认季 (不套偏好里的排除) 与分组 (照这套偏好; 整部与单集的筛法不同) 各记各的 */
    enum class Pass { SEASON, WHOLE, EPISODE }

    data class Key(val pass: Pass, val subjectId: Int, val episodeId: Int)

    private class Table {
        val mutex = Mutex()
        val memo = MediaFilterMemo()
    }

    private val lock = SynchronizedObject()

    /** 最久没用的在前 */
    private val tables = LinkedHashMap<Key, Table>()

    /** 用 [key] 那张表跑 [block] (同一张表的调用一个个来) */
    suspend fun <T> with(key: Key, block: (MediaFilterMemo) -> T): T {
        val table = synchronized(lock) {
            tables.remove(key)?.also { tables[key] = it } ?: Table().also {
                tables[key] = it
                while (tables.size > capacity) tables.remove(tables.keys.first())
            }
        }
        return table.mutex.withLock { block(table.memo) }
    }
}
