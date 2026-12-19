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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * 一部想要选版本 (见 [selectionWantOf]): 为什么 ([kind]、[reason]); 在这台电视上按的、导入的 ([userAsked]: 查询照用户按的档、全部源都查,
 * 排在后台的补查前面), 要的时刻 [requestedAtMillis];
 * 从 [sinceMillis] 起想要 (后台排队的先后), 查不成的 [retryAtMillis] 以后再来. 选的时候照第 [episodeId] 集查, 结果要晚于 [fetchedAfter].
 * [regroup]: 偏好变了照存着的结果重分 (见 [SelectionRun.regroup]).
 */
data class SelectionWant(
    val subjectId: Int,
    val title: String,
    val kind: SelectionKind,
    val reason: String,
    val userAsked: Boolean,
    val requestedAtMillis: Long,
    val sinceMillis: Long,
    val retryAtMillis: Long,
    val episodeId: Int,
    val fetchedAfter: Long,
    val regroup: Boolean = false,
)

/**
 * 选版本的先后 (产品设计「限流」): 一次一部 (正在选的那一部到头了才开始下一部, 进度照「排第几」写), 不另算一小时、一天几部 ——
 * 发多少请求、多快由查询中心管 (各站每小时的额度、冷却、按站排队、存着的结果够新不发), 什么时候停照它的挡 (没网、内存低; 后台的在播放页开着时也停).
 * 用户按的 ([SelectionWant.userAsked]) 排在前面 (照要的先后), 其余照想要的先后; 查不成、还没到再来时刻的排在最后.
 * 选一部至多 [TIMEOUT]; 一个源都没答上来的 [RETRY] 以后再来.
 */
internal object SelectionQueue {
    val TIMEOUT: Duration = 10.minutes
    val RETRY: Duration = 30.minutes

    /** 想要选版本的这几部轮到的先后 */
    fun ordered(wanting: Collection<SelectionWant>, now: Long): List<SelectionWant> = wanting.sortedWith(
        compareBy<SelectionWant> { if (it.retryAtMillis > now) 1 else 0 }
            .thenBy { if (it.userAsked) 0 else 1 }
            .thenBy { if (it.userAsked) it.requestedAtMillis else it.sinceMillis }
            .thenBy { it.subjectId },
    )

    /** 没有正在选的 ([running] 为 false) 时, 此刻该开始的那一部; 没有为 null */
    fun next(wanting: Collection<SelectionWant>, running: Boolean, now: Long): SelectionWant? {
        if (running) return null
        return ordered(wanting, now).firstOrNull { it.retryAtMillis <= now }
    }

    /** 排着的下一部最早几点能开始 (只有查不成、等着再来的会晚于此刻); 没有排着的为 null */
    fun nextStartAt(wanting: Collection<SelectionWant>, now: Long): Long? =
        wanting.minOfOrNull { maxOf(it.retryAtMillis, now) }
}
