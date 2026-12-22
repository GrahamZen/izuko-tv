/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * 协调器手里到头了的查询 (按需要的键): 在等的子协程各在自己的线程上交答案, 循环每一遍同时在去掉不要了的, 所以每一次改都是原子的 ——
 * 读了再整份写回会盖掉另一边刚交的, 那个答案再没人交, 等它的 (比如选版本) 只能等到超时. [flow] 变了叫醒循环.
 */
internal class SettledAnswers<K, V> {
    private val state = MutableStateFlow<Map<K, V>>(emptyMap())

    val flow: StateFlow<Map<K, V>> get() = state

    val value: Map<K, V> get() = state.value

    fun put(key: K, value: V) = state.update { it + (key to value) }

    /** 只留 [keys] 里的 */
    fun retain(keys: Set<K>) = state.update { current -> current.filterKeys { it in keys } }

    fun remove(keys: Set<K>) = state.update { it - keys }

    fun clear() {
        state.value = emptyMap()
    }
}
