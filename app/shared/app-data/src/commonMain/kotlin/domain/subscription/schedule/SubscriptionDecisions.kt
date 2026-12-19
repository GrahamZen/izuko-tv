/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

package me.him188.ani.app.domain.subscription.schedule

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.him188.ani.utils.logging.info
import me.him188.ani.utils.logging.logger

/**
 * 协调器做的一次决定: 在 [atMillis], 对作品 [subjectId] (整机的事为 0) 做了 [action] (见 [SubscriptionDecisions] 的几种), 为什么 [reason];
 * 照哪一次查询定的 ([queryKey], 能对到查询中心的日志; 不是照查询定的为 null).
 */
data class SubscriptionDecision(val atMillis: Long, val subjectId: Int, val action: String, val reason: String, val queryKey: String? = null)

/**
 * 协调器最近的决定 (控制台调试区看, 排查用): 开始选版本 (`select`)、选版本 (`pick` / `miss` / `pick-unreachable`)、找到一集 (`found`)、
 * 断更 (`late`)、查不成 (`look-unreachable`)、用户要下 (`request`)、在全部源里挑 (`asked`)、建下载 (`download` / `create-failed`)、
 * 撤下载 (`cancel`)、整机停下 (`hold`)、换资源 (`replace` / `replace-failed` / `failed`)、记跳过 (`skip`)、换版本 (`switch`)、对进度 (`progress`).
 * 只在内存里, 最近的在前, 至多 [capacity] 条; 每条也写进应用日志 (进程重启后照日志查).
 */
class SubscriptionDecisions(private val clock: () -> Long, private val capacity: Int = 200) {
    private val mutable = MutableStateFlow<List<SubscriptionDecision>>(emptyList())

    /** 最近的在前 */
    val decisions: StateFlow<List<SubscriptionDecision>> = mutable.asStateFlow()

    fun record(subjectId: Int, action: String, reason: String, queryKey: String? = null) {
        val decision = SubscriptionDecision(clock(), subjectId, action, reason, queryKey)
        mutable.update { (listOf(decision) + it).take(capacity) }
        logger.info { "Subscription decision [$action] subject $subjectId: $reason" + queryKey?.let { " (query $it)" }.orEmpty() }
    }

    /** 清空 (每轮测试从干净状态开始) */
    fun clear() {
        mutable.value = emptyList()
    }

    private companion object {
        private val logger = logger<SubscriptionDecisions>()
    }
}
