/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.rules

import me.him188.ani.app.domain.subscription.schedule.SelectionKind

/** 选版本的一批 (同一种原因): 有哪几部 [members], 其中选完了的 [done]; 任务格的进度与「这一批查完了再弹」照它 */
internal data class SelectionBatchState(val members: Set<Int> = emptySet(), val done: Set<Int> = emptySet())

/**
 * 这一刻的各批: 想要选的 ([wants]) 与正在选的 ([running]: 作品 → 原因) 进它那一批; 一批里只算还订着 ([subscribed]) 而且
 * 还要选或已经选完的 —— 取消了的、清空了的、改成不用选又没选完的 (比如改成指定的版本) 拿掉; 一批全选完了 (或空了) 就去掉,
 * 之后想要的开始新的一批.
 */
internal fun alignedBatches(
    batches: Map<SelectionKind, SelectionBatchState>,
    wants: Collection<SelectionWant>,
    running: Map<Int, SelectionKind>,
    subscribed: Set<Int>,
): Map<SelectionKind, SelectionBatchState> {
    val kinds = batches.keys + wants.map { it.kind } + running.values
    return kinds.mapNotNull { kind ->
        val old = batches[kind] ?: SelectionBatchState()
        val wanting = wants.filter { it.kind == kind }.mapTo(HashSet()) { it.subjectId } + running.filterValues { it == kind }.keys
        val members = (old.members + wanting).filterTo(HashSet()) { it in subscribed && (it in old.done || it in wanting) }
        val done = old.done.filterTo(HashSet()) { it in members }
        if (members.isEmpty() || done.size >= members.size) null else kind to SelectionBatchState(members, done)
    }.toMap()
}
