/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.coordinator

import me.him188.ani.app.domain.subscription.rules.RuleInput
import me.him188.ani.app.domain.subscription.rules.SelectionQueue
import me.him188.ani.app.domain.subscription.rules.SelectionWant
import me.him188.ani.app.domain.subscription.rules.SubjectMemory

/**
 * 存着的正在选版本的那一次 ([SubjectMemory.selection], 一次一部) 怎么算: 只算这一轮拿得到输入 (条目、分集读得出) 的那几部;
 * 拿不到输入的 (条目读不出、换了用户档) 不堵别的, 超过 [SelectionQueue.TIMEOUT] 照样收回、过 [SelectionQueue.RETRY] 再来.
 */
internal object SelectionRuns {
    /** 这一轮拿得到输入 ([inputs]) 的作品里有没有正在选的 */
    fun running(stored: CoordinatorMemoryState, inputs: Set<Int>): Boolean =
        stored.subjects.any { (id, subject) -> subject.selection != null && id in inputs }

    /** 正在选、这一轮拿不到输入、已经超时的那几部 */
    fun stale(stored: CoordinatorMemoryState, inputs: Set<Int>, now: Long): Set<Int> =
        stored.subjects.filter { (id, subject) ->
            id !in inputs && subject.selection?.let { now >= it.startedAtMillis + SelectionQueue.TIMEOUT.inWholeMilliseconds } == true
        }.keys

    /**
     * 正在后台选 (不是在这台电视上点的、导入的) 的那几部 (这一轮拿得到输入的, [inputs]), 而此刻有在这台电视上点的、导入的能开始: [wants] 里别的作品、
     * 到了再来时刻的, 或同一部后来又按了 (它的请求晚于那一次, 不受那一次的再来时刻挡): 让出名额 (后台那一次多半正被播放挡着, 一个答复都没有), 先办你要的.
     * 你要的还在等再来时刻的不让, 后台那一次接着选
     */
    fun yielding(stored: CoordinatorMemoryState, inputs: Map<Int, RuleInput>, wants: Collection<SelectionWant>, now: Long): Set<Int> =
        stored.subjects.filter { (id, subject) ->
            val run = subject.selection
            val input = inputs[id]
            if (run == null || run.userAsked || input == null) return@filter false
            val request = input.subject.request
            wants.any { it.userAsked && it.subjectId != id && it.retryAtMillis <= now } || request?.userAsked == true && request.requestedAtMillis > run.requestedAtMillis
        }.keys

    /** 收回 [subject] 没选完的那一次: 清掉, 过 [SelectionQueue.RETRY] 再来 */
    fun reclaimed(subject: SubjectMemory, now: Long): SubjectMemory =
        subject.copy(
            selection = null,
            selectionRetryAt = now + SelectionQueue.RETRY.inWholeMilliseconds,
            selectionRetryFor = subject.selection?.requestedAtMillis ?: 0,
        )
}
