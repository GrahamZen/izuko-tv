/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.facts

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 每个键查一次就记住 (查到的是 null 也记); [revision] 变了全部重查. 查到一半变了的, 这一次照旧返回, 不记. */
internal class RevisionMemo<K, V>(private val revision: () -> Int) {
    private val lock = Mutex()
    private val kept = HashMap<K, V>()
    private var keptAt = revision()

    /** [read] 抛的照抛, 不记 */
    suspend fun get(key: K, read: suspend () -> V): V {
        val now = revision()
        lock.withLock {
            if (keptAt != now) {
                kept.clear()
                keptAt = now
            }
            @Suppress("UNCHECKED_CAST")
            if (key in kept) return kept[key] as V
        }
        val value = read()
        lock.withLock { if (keptAt == now && revision() == now) kept[key] = value }
        return value
    }
}
