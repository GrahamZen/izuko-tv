/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import me.him188.ani.app.domain.media.query.QueryState
import me.him188.ani.app.domain.subscription.rules.LONG_DOWN_AFTER

/**
 * J3a 长期不通的站: 各源从几点起一直没答上来 (查不成、要过验证码、冷却着; 真发了一次请求答上来就清掉). 连着 [LONG_DOWN_AFTER] 以上的
 * ([longDown]) 不算进「外站都答了」(选版本、所有来源里另找), 恢复了再算回来. 内存里先记 ([observed]), 每一遍照协调器记的补上、写回
 * ([CoordinatorMemoryState.failingSince], 重启后接着算).
 */
internal class SourceOutages {
    private val lock = SynchronizedObject()
    private val since = HashMap<String, Long>()
    private val seen = HashSet<String>()
    private var loaded = false

    /** 源 [sourceId] 这一次的结果是 [state] (在 [now]) */
    fun observed(sourceId: String, state: QueryState, now: Long) = synchronized(lock) {
        when {
            state is QueryState.Done -> if (state.sent) since.remove(sourceId) else return
            state is QueryState.Failed || state == QueryState.NeedsCaptcha || state is QueryState.Cooling -> {
                if (sourceId !in since) since[sourceId] = now
            }
            else -> return
        }
        seen += sourceId
    }

    /** 照协调器记的 [stored] 补上这个进程里还没见过的源 (只补一次), 给出此刻的 (要写回的) */
    fun merged(stored: Map<String, Long>): Map<String, Long> = synchronized(lock) {
        if (!loaded) {
            loaded = true
            for ((id, at) in stored) if (id !in seen) since[id] = at
        }
        HashMap(since)
    }

    /** 到 [now] 连着没答上来 [LONG_DOWN_AFTER] 以上的源 */
    fun longDown(now: Long): Set<String> = synchronized(lock) {
        since.filterValues { now - it >= LONG_DOWN_AFTER.inWholeMilliseconds }.keys.toSet()
    }
}
